# moosic

Dark, local-first Android music player written in Kotlin. It plays folders selected by the user, maintains a persistent queue, and uses a foreground media service so music continues while the app is in the background.

See [third-party notices](THIRD_PARTY_NOTICES.md) for the embedded downloader's licence.

## What it does

- Select and persist access to a music directory; recursively indexes MP3, M4A, AAC, FLAC, OGG, WAV, and Opus files.
- Play a track or whole queue, skip tracks, and shuffle the queue.
- Create playlists by long-pressing a track and entering a playlist name.
- Keeps playback alive through a media notification with previous/play-pause/next controls.
- Searches YouTube and downloads audio on-device through an embedded `yt-dlp` and FFmpeg runtime.

## Build

Open the project in Android Studio or run:

```sh
./gradlew :app:assembleDebug
```

The generated APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Using local music

Tap the `+` button, choose a folder, and grant access. Tap a result to play it. Long-press a track to add it to a playlist. The selected folder permission survives app restarts.

## YouTube search and downloads

`yt-dlp`, its embedded Python runtime, and FFmpeg are packaged in the APK. The app checks for a stable yt-dlp update after startup. Tap **Search**, submit a query, then tap a result to download its audio. Downloads are copied into the exact music folder selected through the folder picker and automatically rescanned.

The initial APK is considerably larger because it contains native runtimes for supported phone architectures. Keep the app updated: YouTube can change its delivery mechanisms, and extractor updates may be required. Download only material you are authorized to download and comply with YouTube’s terms and applicable law.

## Screens and controls

- **Library** contains your indexed folder, playlists, and shuffle. Tap a local track to play it; long-press it to add it to a playlist or delete it.
- **Search** is dedicated to YouTube search. Press the visible Search button or the keyboard search key, then tap a result to download its audio.
- **Settings** contains music-folder selection and download-location guidance.
- Tap the purple mini-player to open the full now-playing view.
