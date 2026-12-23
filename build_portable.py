"""Builds the portable Windows version. Works from Linux, macOS or Windows.

    pip install uv lief
    python build_portable.py

Everything comes from PyPI and NuGet. Result: dist/Mzika-Downloader-portable.zip
"""

import io
import shutil
import struct
import subprocess
import urllib.request
import zipfile
from pathlib import Path

import lief
from pip._vendor import distlib

PYTHON = "3.13.17"
NAME = "Mzika Downloader"
HERE = Path(__file__).resolve().parent
DIST = HERE / "dist"
OUT = DIST / NAME
PACKAGES = OUT / "python" / "Lib" / "site-packages"

LAUNCHER = '''import os, runpy, sys
app = os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])), "app")
sys.path.insert(0, app)
runpy.run_path(os.path.join(app, "desktop.py"), run_name="__main__")
'''


def fetch(url):
    with urllib.request.urlopen(url) as response:
        return response.read()


def uv_install(target, *packages):
    subprocess.run(
        ["uv", "pip", "install", "-q", "--python-platform", "x86_64-pc-windows-msvc",
         "--python-version", PYTHON, "--only-binary", ":all:",
         "--no-binary", "pykakasi", "--no-binary", "proxy-tools",
         "--target", str(target), *packages],
        check=True,
    )


def main():
    shutil.rmtree(OUT, ignore_errors=True)
    (OUT / "bin").mkdir(parents=True)

    print("Python…")
    nupkg = fetch(f"https://api.nuget.org/v3-flatcontainer/python/{PYTHON}/python.{PYTHON}.nupkg")
    with zipfile.ZipFile(io.BytesIO(nupkg)) as archive:
        for name in archive.namelist():
            part = name.removeprefix("tools/")
            if part == name or part.startswith(("include/", "libs/", "Lib/ensurepip/", "Lib/site-packages/")):
                continue
            path = OUT / "python" / part
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(archive.read(name))

    print("spotDL and the window library…")
    uv_install(PACKAGES, "-r", str(HERE / "requirements.txt"), "pywebview>=6,<7")

    print("FFmpeg and Deno…")
    tools = DIST / "tools"
    shutil.rmtree(tools, ignore_errors=True)
    uv_install(tools, "imageio-ffmpeg", "deno")
    shutil.copy(next(tools.rglob("ffmpeg-win*.exe")), OUT / "bin" / "ffmpeg.exe")
    shutil.copy(next(tools.rglob("deno.exe")), OUT / "bin" / "deno.exe")
    shutil.rmtree(tools)

    print("App…")
    (OUT / "app").mkdir()
    for name in ("app.py", "desktop.py", "worker.py"):
        shutil.copy(HERE / name, OUT / "app")
    shutil.copytree(HERE / "ui", OUT / "app" / "ui")
    shutil.copy(HERE / "portable-readme.txt", OUT / "README.txt")
    make_exe(OUT / f"{NAME}.exe")

    print("Zipping…")
    print(shutil.make_archive(str(DIST / "Mzika-Downloader-portable"), "zip", DIST, NAME))


def make_exe(path):
    """pip's own script launcher + our icon + a tiny Python script."""
    launcher = Path(distlib.__file__).parent / "w64.exe"
    binary = lief.PE.parse(str(launcher))
    kinds = {kind.id: kind for kind in binary.resources.childs}
    images = {node.id: next(iter(node.childs)) for node in kinds[3].childs}  # RT_ICON
    group = next(iter(next(iter(kinds[14].childs)).childs))  # RT_GROUP_ICON

    # Swap the launcher's icon images for ours; icon.ico has equally many.
    ico = (HERE / "icon.ico").read_bytes()
    count = struct.unpack_from("<H", ico, 4)[0]
    assert count == len(images), "icon.ico needs as many sizes as the launcher's icon"
    header = bytearray(ico[:6])
    for index, number in enumerate(sorted(images)):
        entry = ico[6 + 16 * index : 22 + 16 * index]
        size, offset = struct.unpack_from("<II", entry, 8)
        images[number].content = ico[offset : offset + size]
        header += entry[:12] + struct.pack("<H", number)
    group.content = bytes(header)
    config = lief.PE.Builder.config_t()
    config.resources = True
    binary.write(str(path), config)

    script = io.BytesIO()
    with zipfile.ZipFile(script, "w") as archive:
        archive.writestr("__main__.py", LAUNCHER)
    with path.open("ab") as exe:
        exe.write(b"#!<launcher_dir>\\python\\pythonw.exe\r\n" + script.getvalue())


if __name__ == "__main__":
    main()
