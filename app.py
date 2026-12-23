"""Mzika Downloader: a small local web page on top of spotDL.

Run `python app.py`; your browser opens at http://127.0.0.1:8765
"""

import argparse
import json
import os
import re
import signal
import subprocess
import sys
import tempfile
import threading
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HERE = Path(__file__).resolve().parent
DEFAULT_FOLDER = Path.home() / "Music" / "Mzika Downloader"
SETTINGS_FILE = Path.home() / ".mzika-downloader.json"
# The portable version ships ffmpeg.exe and deno.exe here.
BUNDLED_TOOLS = HERE.parent / "bin"
LOG_FILE = Path(tempfile.gettempdir()) / "mzika-downloader.log"
# Windows: don't flash console windows when running from the desktop window.
NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)
FORMATS = ("mp3", "m4a", "opus")
SPOTIFY_URL = re.compile(
    r"^https://open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]+)"
)


PAGES = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/style.css": ("style.css", "text/css; charset=utf-8"),
    "/app.js": ("app.js", "text/javascript; charset=utf-8"),
    "/tape.js": ("tape.js", "text/javascript; charset=utf-8"),
    "/icon.png": ("icon.png", "image/png"),
    "/fonts/PressStart2P-Regular.ttf": ("fonts/PressStart2P-Regular.ttf", "font/ttf"),
}


def load_settings():
    """The last used folder, format and theme."""
    settings = {"folder": str(DEFAULT_FOLDER), "format": "mp3", "theme": "arcade"}
    try:
        settings.update(json.loads(SETTINGS_FILE.read_text(encoding="utf-8")))
    except (OSError, ValueError):
        pass
    return settings


def save_settings(**changes):
    try:
        SETTINGS_FILE.write_text(json.dumps({**load_settings(), **changes}), encoding="utf-8")
    except OSError:
        pass  # forgetting a preference must not stop a download


class Job:
    """The current (or last) download. Only one runs at a time."""

    def __init__(self):
        self.lock = threading.RLock()
        self.process = None
        self.reader = None
        self.partial = {}  # song id -> file being written
        self.state = {
            "running": False, "status": "", "error": "",
            "name": "", "songs": [],
        }

    def snapshot(self):
        with self.lock:
            return json.dumps(self.state).encode()

    def start(self, url, folder, audio_format):
        with self.lock:
            if self.state["running"]:
                raise ValueError("A download is already running.")
            self.partial = {}
            python = sys.executable
            if os.name == "nt":  # the desktop app itself runs on pythonw.exe
                python = str(Path(python).with_name("python.exe"))
            path = os.environ.get("PATH", "")
            if BUNDLED_TOOLS.is_dir():
                path = str(BUNDLED_TOOLS) + os.pathsep + path
            # Without a terminal (desktop app), details go to a log file.
            log = open(LOG_FILE, "w", encoding="utf-8") if sys.stderr is None else None
            self.process = subprocess.Popen(
                [python, str(HERE / "worker.py"), url, folder, audio_format],
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=log,
                encoding="utf-8",
                env={**os.environ, "PATH": path, "PYTHONIOENCODING": "utf-8"},
                creationflags=NO_WINDOW,
                start_new_session=os.name != "nt",
            )
            if log:
                log.close()  # the worker has its own copy
            self.state = {
                "running": True, "status": "Starting…", "error": "",
                "name": "", "songs": [],
            }
            self.reader = threading.Thread(target=self._read, args=(self.process,), daemon=True)
            self.reader.start()

    def stop(self):
        with self.lock:
            process = self.process
            if not self.state["running"]:
                return
            self.state["status"] = "Stopping…"
        # Kill the whole tree: the worker may have FFmpeg children.
        if os.name == "nt":
            subprocess.run(
                ["taskkill", "/F", "/T", "/PID", str(process.pid)],
                capture_output=True, creationflags=NO_WINDOW,
            )
        else:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass

    def close(self):
        """Stop, and wait until half-written files are gone. For quitting."""
        self.stop()
        if self.reader:
            self.reader.join(timeout=10)

    def _read(self, process):
        finished = False
        for line in process.stdout:
            message = json.loads(line)
            finished = finished or message["event"] == "finished"
            with self.lock:
                self._apply(message)
        process.wait()

        with self.lock:
            for path in self.partial.values():
                try:
                    Path(path).unlink(missing_ok=True)
                except OSError:
                    pass
            songs = self.state["songs"]
            for song in songs:
                if song["state"] in ("waiting", "active"):
                    song.update(state="stopped", percent=0, text="Not downloaded")
            done = sum(song["state"] == "done" for song in songs)
            if finished:
                self.state["status"] = f"Finished: {done} of {len(songs)} songs saved"
            elif self.state["status"] == "Stopping…":
                self.state["status"] = f"Stopped: {done} of {len(songs)} songs saved"
            else:
                self.state["status"] = "Something went wrong"
                self.state["error"] = self.state["error"] or "spotDL quit unexpectedly."
            if self.state["error"]:
                where = LOG_FILE if sys.stderr is None else "the terminal"
                self.state["error"] += f" (details: {where})"
            self.state["running"] = False

    def _apply(self, message):
        event = message["event"]
        if event == "status":
            self.state["status"] = message["text"]
        elif event == "fatal":
            self.state["error"] = message["error"]
        elif event == "songs":
            self.state["name"] = message["name"]
            self.state["status"] = "Downloading…"
            self.state["songs"] = [
                {**song, "state": "waiting", "percent": 0, "text": "Waiting"}
                for song in message["songs"]
            ]
        elif "id" in message:
            song = next(s for s in self.state["songs"] if s["id"] == message["id"])
            if event == "writing":
                self.partial[song["id"]] = message["path"]
            elif event == "progress":
                song.update(state="active", percent=message["percent"], text=message["text"])
            elif event == "done":
                self.partial.pop(song["id"], None)
                song.update(state="done", percent=100, text=message["text"])
            elif event == "failed":
                # Not popped from partial: leftovers of a failed song go too.
                song.update(state="failed", percent=0, text=message["error"])


job = Job()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, code, body, kind="application/json"):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def local(self):
        """Only answer this machine's own page, not other sites in the browser."""
        port = self.server.server_port
        hosts = (f"127.0.0.1:{port}", f"localhost:{port}")
        origin = self.headers.get("Origin")
        if self.headers.get("Host") in hosts and (
            origin is None or origin in [f"http://{h}" for h in hosts]
        ):
            return True
        self.reply(403, b"{}")
        return False

    def do_GET(self):
        if not self.local():
            return
        if self.path in PAGES:
            name, kind = PAGES[self.path]
            self.reply(200, (HERE / "ui" / name).read_bytes(), kind)
        elif self.path == "/api/settings":
            self.reply(200, json.dumps(load_settings()).encode())
        elif self.path == "/api/state":
            self.reply(200, job.snapshot())
        else:
            self.reply(404, b"{}")

    def do_POST(self):
        if not self.local():
            return
        try:
            data = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            if self.path == "/api/start":
                match = SPOTIFY_URL.match(data.get("url", "").strip())
                if not match:
                    raise ValueError("That doesn't look like a Spotify playlist, album or song link.")
                if data.get("format") not in FORMATS:
                    raise ValueError("Unknown format.")
                folder = Path(data.get("folder", "").strip() or DEFAULT_FOLDER).expanduser()
                if not folder.is_absolute():
                    raise ValueError("Please give the full path of the folder.")
                url = "https://open.spotify.com/{}/{}".format(*match.groups())
                job.start(url, str(folder), data["format"])
                save_settings(folder=str(folder), format=data["format"])
            elif self.path == "/api/stop":
                job.stop()
            elif self.path == "/api/theme":
                save_settings(theme=str(data.get("theme", "")))
            else:
                return self.reply(404, b"{}")
            self.reply(200, job.snapshot())
        except ValueError as exc:
            self.reply(400, json.dumps({"error": str(exc)}).encode())


def main():
    parser = argparse.ArgumentParser(description="Download Spotify playlists with spotDL.")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--no-browser", action="store_true", help="don't open the browser")
    args = parser.parse_args()

    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    address = f"http://127.0.0.1:{args.port}"
    print(f"Mzika Downloader is running at {address}  (Ctrl+C to quit)")
    if not args.no_browser:
        webbrowser.open(address)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        job.close()


if __name__ == "__main__":
    main()
