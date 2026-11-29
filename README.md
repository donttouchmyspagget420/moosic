# moosic

Dark, local-first Android music player written in Kotlin. It plays folders selected by the user, maintains a persistent queue, and uses a foreground media service so music continues while the app is in the background.

See [third-party notices](THIRD_PARTY_NOTICES.md) for the embedded downloader's licence.

## What it does

- Select and persist access to a music directory; recursively indexes MP3, M4A, AAC, FLAC, OGG, WAV, and Opus files.
- Play a track or whole queue, skip tracks, and shuffle the queue.
- Create playlists by long-pressing a track and entering a playlist name.
- Keeps playback alive through a media notification with previous/play-pause/next controls.
- Searches the YouTube Music songs section and downloads audio on-device through embedded `yt-dlp` and FFmpeg runtimes.
- Searches track and file names in the selected local music folder.

## Build

Open the project in Android Studio or run:

```sh
./gradlew :app:assembleDebug
```

The generated APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Using local music

Tap the `+` button, choose a folder, and grant access. Tap a result to play it. Long-press a track to add it to a playlist. The selected folder permission survives app restarts. In **Search**, choose **Local library** to find tracks by name in the indexed folder; tap a result to play it.

## YouTube search and downloads

`yt-dlp`, its embedded Python runtime, and FFmpeg are packaged in the APK and initialized at startup. In **Search**, choose **YouTube Music**, submit a query, then tap a song result to download its audio. Search is limited to YouTube Music's songs section rather than general YouTube videos. Downloads are copied into the selected music folder and automatically rescanned. The app does not update yt-dlp automatically; a refreshed app build may be needed when YouTube changes its delivery mechanisms.

The initial APK is considerably larger because it contains native runtimes for supported phone architectures. Download only material you are authorized to download and comply with YouTube’s terms and applicable law.

## Screens and controls

- **Library** contains your indexed folder, playlists, and shuffle. Tap a local track to play it; long-press it to add it to a playlist or delete it.
- **Search** has two sources: **YouTube Music** searches songs and lets you download a result; **Local library** searches the selected folder and plays a result. Press the visible Search button or the keyboard search key to submit a query.
- **Settings** contains music-folder selection and download-location guidance.
- Tap the purple mini-player to open the full now-playing view.
