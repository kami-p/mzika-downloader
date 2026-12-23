# Mzika Downloader

**Download Spotify playlists, albums and songs to your PC or Android phone, in the pixel-art style of
[Mzika](https://github.com/kami-p/mzika).**

![Mzika Downloader saving a playlist](docs/screenshot.png)

Paste a link and press DOWNLOAD. On the PC, [spotDL](https://github.com/spotDL/spotify-downloader)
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

## Android app

For Android 10 and newer. Paste a link, or press **Share** in the Spotify app and pick
Mzika Downloader. It keeps downloading with the screen off, and songs go to
`Music/Mzika Downloader`, where Mzika and other players find them.

It shares the page in `ui/` with the PC app, but not spotDL, which doesn't run on phones.
The code in `android/` reads the list from Spotify, finds each song on YouTube Music, and
uses [yt-dlp and FFmpeg for Android](https://github.com/JunkFood02/youtubedl-android) to
save it. It updates yt-dlp by itself once a day.

Differences from the PC app: MP3 and M4A only, 2 songs at a time, a fixed folder, and no
`.m3u8` file.

To build it, open `android/` in Android Studio, or run this there with JDK 17+ and the
Android SDK installed:

```bash
./gradlew assembleRelease
```

The APKs land in `android/app/build/outputs/apk/release/`. Nearly every phone needs the
`arm64-v8a` one. To sign them, put your key in `android/` with a `keystore.properties`
(neither goes into git):

```properties
storeFile=mzika-release.jks
storePassword=...
keyAlias=mzika
```

Always use the same key: Android refuses an update signed with another one.

When lookups stop working, this checks them against the real Spotify and YouTube Music:

```bash
LIVE=1 ./gradlew testDebugUnitTest
```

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
| `android/` | The Android app |

## Good to know

- Playlists must be public or shared by link.
- Songs are matched by searching YouTube, so now and then you may get the wrong version.
- Only download music you have the right to copy.

The Press Start 2P font is under the [SIL Open Font License](ui/fonts/OFL.txt).
