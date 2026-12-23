"""Downloads one Spotify link with spotDL, printing progress as JSON lines.

Run by app.py as a separate process, so "Stop" can simply kill it.
Usage: python worker.py <spotify-url> <output-folder> <format>
"""

import asyncio
import json
import os
import sys
import threading
from pathlib import Path

# Keep the real stdout for JSON; anything the libraries print goes to stderr.
_out = os.fdopen(os.dup(1), "w", encoding="utf-8", buffering=1)
os.dup2(2, 1)
_lock = threading.Lock()

LOOKUP_FAILED = "Couldn't get this song's details from Spotify"


def emit(event, **data):
    with _lock:
        _out.write(json.dumps({"event": event, **data}) + "\n")
        _out.flush()


def main(url, folder, audio_format):
    emit("status", text="Starting spotDL…")

    from spotdl.download.downloader import Downloader
    from spotdl.utils.config import SPOTIFY_OPTIONS
    from spotdl.utils.deno import download_deno, get_local_deno, is_deno_installed
    from spotdl.utils.ffmpeg import download_ffmpeg, is_ffmpeg_installed
    from spotdl.utils.formatter import create_file_name, sanitize_string
    from spotdl.utils.search import get_simple_songs, reinit_song
    from spotdl.utils.spotify import SpotifyClient

    if not is_ffmpeg_installed():
        emit("status", text="Downloading FFmpeg (first run only)…")
        download_ffmpeg()

    # yt-dlp needs Deno for some YouTube videos; most work without it.
    if not is_deno_installed() and get_local_deno() is None:
        emit("status", text="Downloading Deno (first run only)…")
        try:
            download_deno()
        except Exception as exc:
            print(f"Could not download Deno, continuing without it: {exc}", file=sys.stderr)

    # Work inside the output folder so spotDL's templates stay relative.
    Path(folder).mkdir(parents=True, exist_ok=True)
    os.chdir(folder)

    emit("status", text="Reading the playlist from Spotify…")
    SpotifyClient.init(**SPOTIFY_OPTIONS)
    # This only gets names, so the list shows quickly. The slow part, looking up
    # each song's album details, happens below as each song's turn comes.
    # The dict drops repeats, which playlists can hold.
    songs = list({song.url: song for song in get_simple_songs([url])}.values())
    if not songs:
        raise RuntimeError("No songs found. Is the playlist empty or private?")

    list_name = songs[0].list_name
    template = "{artists} - {title}.{output-ext}"
    if list_name:
        template = "{list-name}/" + template

    emit(
        "songs",
        name=list_name or songs[0].display_name,
        songs=[
            {"id": s.url, "title": s.name, "artist": ", ".join(s.artists)}
            for s in songs
        ],
    )

    class ReportingDownloader(Downloader):
        async def async_search_and_download(self, song):
            path = create_file_name(song, template, audio_format).absolute()
            if path.exists():
                emit("done", id=song.url, text="Already had it")
                return song, path

            emit("progress", id=song.url, percent=5, text="Getting details")
            try:
                loop = asyncio.get_running_loop()
                song = await loop.run_in_executor(None, reinit_song, song)
            except Exception as exc:
                print(f"Lookup failed for {song.display_name}: {exc}", file=sys.stderr)
                emit("failed", id=song.url, error=LOOKUP_FAILED)
                return song, None

            # spotDL fails to tag a song when one of these is None.
            song.isrc = song.isrc or ""
            song.date = song.date or ""
            song.publisher = song.publisher or ""

            # Tell app.py which file is being written, so that a half-written
            # one can be removed if we are stopped.
            path = create_file_name(song, template, audio_format).absolute()
            if not path.exists():
                emit("writing", id=song.url, path=str(path))
            result = await super().async_search_and_download(song)
            if result[1]:
                emit("done", id=song.url, text="Saved")
            else:
                errors = [e for e in self.errors if song.url in e]
                reason = errors[-1].split(" - ", 1)[-1] if errors else LOOKUP_FAILED
                if reason.startswith("LookupError"):
                    reason = "No match found on YouTube"
                emit("failed", id=song.url, error=reason)
            return result

    downloader = ReportingDownloader(
        {
            "audio_providers": ["youtube-music", "youtube"],
            "lyrics_providers": [],
            "format": audio_format,
            "bitrate": "auto",
            "output": template,
            "simple_tui": True,
            "threads": 4,
        }
    )
    downloader.progress_handler.web_ui = True  # fine-grained progress updates

    last = {}

    def on_progress(tracker, message):
        state = (int(tracker.progress), message)
        if message != "Error" and last.get(tracker.song.url) != state:
            last[tracker.song.url] = state
            emit("progress", id=tracker.song.url, percent=state[0], text=message)

    downloader.progress_handler.update_callback = on_progress
    results = downloader.download_multiple_songs(songs)

    if list_name and any(path for _, path in results):
        lines = ["#EXTM3U"]
        for song, path in results:
            if path:
                lines.append(f"#EXTINF:{int(song.duration)},{song.display_name}")
                lines.append(Path(path).name)
        parent = create_file_name(songs[0], template, audio_format).parent
        playlist = parent / f"{sanitize_string(list_name)}.m3u8"
        playlist.write_text("\n".join(lines) + "\n", encoding="utf-8")

    emit("finished")


if __name__ == "__main__":
    try:
        main(*sys.argv[1:4])
    except Exception as exc:  # shown in the page; traceback goes to the terminal
        import traceback

        traceback.print_exc()
        emit("fatal", error=f"{type(exc).__name__}: {exc}")
        sys.exit(1)
