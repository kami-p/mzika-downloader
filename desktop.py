"""The desktop version: the same page as app.py, in its own window."""

import os
import sys
import threading
import traceback
import webbrowser
from http.server import ThreadingHTTPServer
from pathlib import Path

from app import LOG_FILE, Handler, job

TITLE = "Mzika Downloader"


class Api:
    """Functions the page can call."""

    def choose_folder(self, current):
        import webview

        start = current if os.path.isdir(current) else ""
        chosen = webview.windows[0].create_file_dialog(webview.FileDialog.FOLDER, directory=start)
        return chosen[0] if chosen else None


def unblock_libraries():
    """Windows marks files from a downloaded zip as "from the internet", and
    .NET then refuses to load the window library. Remove that mark."""
    for library in (Path(sys.prefix) / "Lib" / "site-packages").rglob("*.dll"):
        try:
            os.remove(f"{library}:Zone.Identifier")
        except OSError:
            pass


def message_box(text):
    import ctypes

    ctypes.windll.user32.MessageBoxW(None, text, TITLE, 0x40)


def open_window(address):
    """Show the window until it is closed. False if this PC can't show one."""
    try:
        import webview

        if os.name == "nt":
            from webview.platforms import winforms

            if winforms.renderer != "edgechromium":  # old IE can't run the page
                return False
        webview.create_window(
            TITLE, address, js_api=Api(), width=1120, height=760, min_size=(480, 560), background_color="#0b0b1a"
        )
        webview.start()
        return True
    except Exception:
        LOG_FILE.write_text(traceback.format_exc(), encoding="utf-8")
        return False


def main():
    if os.name == "nt":
        unblock_libraries()
    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    address = f"http://127.0.0.1:{server.server_port}"
    try:
        if not open_window(address):
            webbrowser.open(address)
            if os.name == "nt":
                message_box("The app is open in your web browser.\n\nClick OK here to quit it.")
            else:
                threading.Event().wait()
    finally:
        job.close()


if __name__ == "__main__":
    main()
