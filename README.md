# moosic

Dark, local-first Android music player written in Kotlin. It plays folders selected by the user, maintains a persistent queue, and uses a foreground media service so music continues while the app is in the background.

## What it does

- Select and persist access to a music directory; recursively indexes MP3, M4A, AAC, FLAC, OGG, WAV, and Opus files.
- Search the local library, play a track or whole queue, skip tracks, and shuffle the queue.
- Create playlists by long-pressing a track and entering a playlist name.
- Keeps playback alive through a media notification with previous/play-pause/next controls.
- Searches YouTube and queues an audio download through a personally run `yt-dlp` bridge.

## Build

Open the project in Android Studio or run:

```sh
./gradlew :app:assembleDebug
```

The generated APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Using local music

Tap the `+` button, choose a folder, and grant access. Tap a result to play it. Long-press a track to add it to a playlist. The selected folder permission survives app restarts.

## YouTube search and downloads

For safety and portability, the Android app does not bundle or execute a native downloader. It talks to a small `yt-dlp` process that **you** run on a trusted computer or Android terminal.

1. Install Python and `yt-dlp`: `python3 -m pip install -U yt-dlp`.
2. Set a download directory if desired: `export MOOSIC_DOWNLOAD_DIR="$HOME/Music/Moosic"`.
3. Run `python3 tools/yt_dlp_bridge.py`.
4. In the app, long-press **Online**, enter `http://YOUR_COMPUTER_LAN_IP:8080`, then tap **Online**.
5. Enter a query in the search box and submit from the keyboard. Tap a result to queue its download. Rescan the local music folder when it finishes.

The default `http://10.0.2.2:8080` works only for an Android emulator whose host runs the bridge. The bridge has no authentication; bind/run it only on a network you trust. Download only material you are authorized to download and comply with YouTube’s terms and applicable law.

## Controls

- **Library** restores the indexed folder view.
- **Playlists** shows stored playlists; long-press a local track to create/add.
- **Shuffle** randomizes and starts the visible queue.
- **Online** switches searches to the yt-dlp bridge; long-press it to configure the bridge address.
