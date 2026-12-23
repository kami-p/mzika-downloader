# Mzika Downloader

**Download Spotify playlists, albums and songs to your PC, in the pixel-art style of
[Mzika](https://github.com/kami-p/mzika).**

![Mzika Downloader saving a playlist](docs/screenshot.png)

Paste a link and press DOWNLOAD. [spotDL](https://github.com/spotDL/spotify-downloader)
reads the track list from Spotify, then finds the matching audio on YouTube and saves it
with tags and cover art. No Spotify login or API key needed.

- Saves MP3, M4A or Opus, up to 4 songs at a time, with progress for each song.
- Each playlist gets its own folder, with an `.m3u8` file that keeps the order. Add that
  folder to Mzika to play it.
- Songs you already have are skipped, so use the same link again to retry failures or get
  new songs.
- Mzika's 13 themes. Your theme, folder and format are remembered.

## Portable Windows app

`build_portable.py` makes a folder with everything inside (Python, spotDL, FFmpeg, Deno)
and a `Mzika Downloader.exe` that opens in its own window. It works on Windows, macOS and
Linux, and needs [Python](https://www.python.org) with pip:

```bash
pip install uv lief
```

```bash
python build_portable.py
```

The result is `dist/Mzika-Downloader-portable.zip`. Build it again to get newer versions
of spotDL and yt-dlp, which helps when YouTube changes something and downloads fail.

## Run from source

Needs Python 3.11 to 3.15. The page opens in your browser.

```bash
pip install -r requirements.txt
```

```bash
python app.py
```

FFmpeg and Deno are downloaded on the first run if you don't have them.

## How it works

| File | What it does |
|---|---|
| `desktop.py` | Opens the page in its own window (pywebview) |
| `app.py` | Small local web server; starts and stops downloads |
| `worker.py` | Runs spotDL in a separate process and reports progress as JSON lines |
| `ui/` | The page. `tape.js` draws the cassette on a 320px-wide canvas |

## Good to know

- Playlists must be public or shared by link.
- Songs are matched by searching YouTube, so now and then you may get the wrong version.
- Only download music you have the right to copy.

The Press Start 2P font is under the [SIL Open Font License](ui/fonts/OFL.txt).
