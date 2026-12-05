# moosic - the everything app

Dark, local-first Android music player written in Kotlin. It plays folders selected by the user, maintains a persistent queue, and uses a foreground media service so music continues while the app is in the background.

See [third-party notices](THIRD_PARTY_NOTICES.md) for the embedded downloader's licence.

## What it does

- Select and persist access to a music directory; recursively indexes MP3, M4A, AAC, FLAC, OGG, WAV, and Opus files.
- Select a separate video directory; recursively indexes common MP4, MKV, WebM, MOV, AVI, and 3GP videos alongside music.
- Play a track or whole queue, skip tracks, and shuffle the queue.
- Open the play queue to jump between tracks, shuffle it, and drag tracks to reorder them.
- Play local videos in an in-app video player, using the same queue controls as music.
- Seek through audio and video.
- Adjust the device audio equalizer and apply a saved loudness boost to playback.
- Create playlists by long-pressing a track and entering a playlist name.
- Keeps playback alive through a media notification with previous/play-pause/next controls.
- Searches the YouTube Music songs section and downloads audio on-device through embedded `yt-dlp` and FFmpeg runtimes.
- Searches YouTube videos separately and saves video downloads to the selected video folder.
- Shows track duration, estimated download size when available, and YouTube preview thumbnails in search results.
- Searches local music by default and shows all tracks when the query is empty.
- Sorts library, playlist, and search results by name, file size, or track length when that metadata is available.

## Build

Open the project in Android Studio or run:

```sh
./gradlew :app:assembleDebug
```

The generated APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Using local music

Tap the `+` button, choose a folder, and grant access. Tap a result to play it. Long-press a track to add it to a playlist. The selected folder permission survives app restarts. In **Search**, **Local library** is selected by default and shows all indexed tracks until you enter a query. Tap a result to play it.

In **Library**, switch between **Music** and **Videos**. Each tab has its own selected folder and playlists; use the `+` button or the matching folder option in **Settings** to choose its directory. Tap a video to open the video player. Music and video items share playback queue controls.

In **Search**, use **YouTube Videos** to search general YouTube results and download videos to your selected video folder. Use **YouTube Music** to download audio to the music folder, or **Local library** to search local tracks.

## YouTube search and downloads

`yt-dlp`, its embedded Python runtime, and FFmpeg are packaged in the APK and initialized at startup. For an installed runtime under 90 days old, the app checks for a stable yt-dlp update at most once every 24 hours. If GitHub's update check fails, it continues with that recent runtime; an older runtime shows the underlying update error. In **Search**, choose **YouTube Music**, submit a query, then tap a song result to download its audio. Search is limited to YouTube Music's songs section unless **Include non-music videos** is enabled; after changing the toggle, press **Search** to run the query. Download progress appears in the search screen, and a completion notification is posted when the download finishes. Downloads are copied into the selected music folder and automatically rescanned.

The initial APK is considerably larger because it contains native runtimes for supported phone architectures. Download only material you are authorized to download and comply with YouTube’s terms and applicable law.

## Screens and controls

- **Library** contains your indexed folder, playlists, and shuffle. Tap a local track to play it; long-press it to add it to a playlist or delete it.
- **Search** has two sources: **YouTube Music** searches songs and lets you download a result; **Local library** searches the selected folder and plays a result. Enable **Include non-music videos** to use general YouTube results. Press the visible Search button or the keyboard search key to submit a query.
- Sort controls in **Library** (including the selected playlist) and **Search** offer name, file size, and track length ordering when the results include that metadata.
- **Settings** contains music and video folder selection and download-location guidance.
- Tap the purple mini-player to open the full now-playing view.
- Use the seek bar in the full music player or the video player's built-in controls to jump through media.
- Open **Audio settings** from the full music player to enable the device equalizer and adjust per-band levels or loudness boost.
- Open the queue from the top-right control in the full player. Tap a queue track to play it, use **Shuffle queue**, or drag its handle to move it. The current track is highlighted.
