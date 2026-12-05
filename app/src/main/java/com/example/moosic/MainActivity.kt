package com.example.moosic

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.moosic.data.LibraryScanner
import com.example.moosic.data.OnlineClient
import com.example.moosic.data.PlaylistStore
import com.example.moosic.data.Song
import com.example.moosic.player.PlayerService
import java.util.concurrent.Executors

private enum class TrackSort(val label: String) {
    NAME("Name A–Z"),
    SIZE("Size · largest"),
    LENGTH("Length · longest")
}

class MainActivity : AppCompatActivity() {
    companion object {
        private const val DOWNLOAD_CHANNEL = "downloads"
    }

    private val library = mutableListOf<Song>()
    private val videoLibrary = mutableListOf<Song>()
    private val visibleLibrary = mutableListOf<Song>()
    private val onlineSongs = mutableListOf<Song>()
    private val localResults = mutableListOf<Song>()
    private lateinit var libraryAdapter: SongAdapter
    private lateinit var onlineAdapter: SongAdapter
    private lateinit var localAdapter: SongAdapter
    private lateinit var playlists: PlaylistStore
    private lateinit var videoPlaylists: PlaylistStore
    private val worker = Executors.newSingleThreadExecutor()
    private var localSearchMode = false
    private var videoSearchMode = false
    private var showingVideos = false
    private var currentPlaylistName: String? = null
    private var downloadInProgress = false
    private var librarySort = TrackSort.NAME
    private var searchSort = TrackSort.NAME

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(::loadFolder)
    }
    private val videoFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(::loadVideoFolder)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        createDownloadChannel()

        val root = findViewById<View>(R.id.main)
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                initialLeft + systemBars.left,
                initialTop + systemBars.top,
                initialRight + systemBars.right,
                initialBottom + systemBars.bottom
            )
            insets
        }

        playlists = PlaylistStore(this)
        videoPlaylists = PlaylistStore(this, "video_playlists")
        libraryAdapter = SongAdapter(visibleLibrary, ::playLocal, ::addToPlaylist)
        onlineAdapter = SongAdapter(onlineSongs, ::downloadOnline) {}
        localAdapter = SongAdapter(localResults, ::playFromSearch, ::addToPlaylist)
        findViewById<RecyclerView>(R.id.libraryList).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = libraryAdapter
        }
        findViewById<RecyclerView>(R.id.onlineList).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = onlineAdapter
        }

        findViewById<View>(R.id.pickFolder).setOnClickListener {
            if (showingVideos) videoFolderPicker.launch(null) else folderPicker.launch(null)
        }
        findViewById<View>(R.id.settingsFolder).setOnClickListener { folderPicker.launch(null) }
        findViewById<View>(R.id.settingsVideoFolder).setOnClickListener { videoFolderPicker.launch(null) }
        findViewById<View>(R.id.nowPlaying).setOnClickListener {
            val video = getSharedPreferences("player", MODE_PRIVATE).getBoolean("isVideo", false)
            startActivity(Intent(this, if (video) VideoPlayerActivity::class.java else NowPlayingActivity::class.java))
        }
        findViewById<View>(R.id.libraryMusicTab).setOnClickListener { showLibraryType(videos = false) }
        findViewById<View>(R.id.libraryVideoTab).setOnClickListener { showLibraryType(videos = true) }
        findViewById<View>(R.id.bnavLibrary).setOnClickListener { showPanel(R.id.libraryPanel) }
        findViewById<View>(R.id.bnavSearch).setOnClickListener { showPanel(R.id.searchPanel) }
        findViewById<View>(R.id.bnavSettings).setOnClickListener { showPanel(R.id.settingsPanel) }
        findViewById<View>(R.id.showPlaylists).setOnClickListener { showPlaylistPicker() }
        findViewById<View>(R.id.shuffle).setOnClickListener { shuffle() }
        findViewById<View>(R.id.searchButton).setOnClickListener {
            search(findViewById<EditText>(R.id.search).text.toString())
        }
        findViewById<View>(R.id.searchMusicMode).setOnClickListener { setSearchMode(local = false) }
        findViewById<View>(R.id.searchVideoMode).setOnClickListener { setSearchMode(local = false, videos = true) }
        findViewById<View>(R.id.searchLibraryMode).setOnClickListener { setSearchMode(local = true) }
        findViewById<View>(R.id.sortLibrary).setOnClickListener { anchor ->
            showSortMenu(anchor) { sort ->
                librarySort = sort
                applyLibrarySort()
                updateSortButton(R.id.sortLibrary, librarySort)
            }
        }
        findViewById<View>(R.id.sortSearch).setOnClickListener { anchor ->
            showSortMenu(anchor) { sort ->
                if (!localSearchMode && sort == TrackSort.SIZE && onlineSongs.none { it.sizeBytes > 0 }) {
                    Toast.makeText(this, "File size is not available for these YouTube results", Toast.LENGTH_SHORT).show()
                    return@showSortMenu
                }
                searchSort = sort
                applySearchSort()
                updateSortButton(R.id.sortSearch, searchSort)
            }
        }
        findViewById<SwitchCompat>(R.id.includeNonMusic).apply {
            isChecked = getSharedPreferences("search", MODE_PRIVATE).getBoolean("include_non_music", false)
            setOnCheckedChangeListener { _, checked ->
                getSharedPreferences("search", MODE_PRIVATE).edit().putBoolean("include_non_music", checked).apply()
                updateSearchDescription()
            }
        }
        findViewById<EditText>(R.id.search).setOnEditorActionListener { field, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                search(field.text.toString())
                true
            } else false
        }
        findViewById<View>(R.id.playPause).setOnClickListener { command(PlayerService.ACTION_TOGGLE) }
        findViewById<View>(R.id.previous).setOnClickListener { command(PlayerService.ACTION_PREVIOUS) }
        findViewById<View>(R.id.next).setOnClickListener { command(PlayerService.ACTION_NEXT) }

        setSearchMode(local = true)
        showLibraryType(getSharedPreferences("library", MODE_PRIVATE).getBoolean("videos_tab", false))
        showPanel(R.id.libraryPanel)
        getSharedPreferences("library", MODE_PRIVATE).getString("tree", null)?.let {
            loadFolder(Uri.parse(it))
        }
        getSharedPreferences("video_library", MODE_PRIVATE).getString("tree", null)?.let {
            loadVideoFolder(Uri.parse(it))
        }
    }

    private fun showPanel(id: Int) {
        listOf(R.id.libraryPanel, R.id.searchPanel, R.id.settingsPanel).forEach { panel ->
            findViewById<View>(panel).visibility = if (panel == id) View.VISIBLE else View.GONE
        }
        val selected = resources.getColor(R.color.purple, theme)
        val unselected = resources.getColor(R.color.text_muted, theme)
        listOf(
            R.id.bnavLibrary to R.id.libraryPanel,
            R.id.bnavSearch to R.id.searchPanel,
            R.id.bnavSettings to R.id.settingsPanel
        ).forEach { (buttonId, panelId) ->
            val button = findViewById<TextView>(buttonId)
            val color = if (panelId == id) selected else unselected
            button.setTextColor(color)
            button.compoundDrawableTintList = ColorStateList.valueOf(color)
        }
    }

    private fun showLibraryType(videos: Boolean) {
        showingVideos = videos
        currentPlaylistName = null
        getSharedPreferences("library", MODE_PRIVATE).edit().putBoolean("videos_tab", videos).apply()
        val selected = resources.getColor(R.color.text_primary, theme)
        val unselected = resources.getColor(R.color.text_muted, theme)
        findViewById<TextView>(R.id.libraryMusicTab).apply {
            setBackgroundResource(if (videos) R.drawable.round_surface else R.drawable.round_purple)
            setTextColor(if (videos) unselected else selected)
        }
        findViewById<TextView>(R.id.libraryVideoTab).apply {
            setBackgroundResource(if (videos) R.drawable.round_purple else R.drawable.round_surface)
            setTextColor(if (videos) selected else unselected)
        }

        val folderPreferences = if (videos) "video_library" else "library"
        val folder = getSharedPreferences(folderPreferences, MODE_PRIVATE).getString("tree", null)
        val items = if (videos) videoLibrary else library
        visibleLibrary.clear()
        visibleLibrary.addAll(items)
        sortSongs(visibleLibrary, librarySort)
        libraryAdapter.notifyDataSetChanged()

        findViewById<TextView>(R.id.libraryTitle).text = if (videos) "Your videos" else "Your library"
        findViewById<TextView>(R.id.librarySubtitle).text = when {
            folder == null -> if (videos) "Choose a folder to find your videos" else "Choose a folder to find your music"
            videos -> if (items.isEmpty()) "No videos found in this folder" else "${items.size} videos ready to play"
            else -> if (items.isEmpty()) "No tracks found in this folder" else "${items.size} tracks ready to play"
        }
        if (folder != null && items.isNotEmpty()) updateLibrarySubtitle()
        findViewById<View>(R.id.pickFolder).contentDescription =
            if (videos) "Choose video folder" else "Choose music folder"
        findViewById<TextView>(R.id.shuffle).text = if (videos) "Shuffle videos" else "Shuffle play"
        findViewById<ImageView>(R.id.libraryEmptyIcon).setImageResource(
            if (videos) android.R.drawable.ic_media_play else R.drawable.ic_music_logo
        )
        findViewById<TextView>(R.id.libraryEmptyTitle).text = when {
            folder == null && videos -> "Make room for videos"
            folder == null -> "Make room for the music"
            videos -> "No videos in this folder"
            else -> "No tracks in this folder"
        }
        findViewById<TextView>(R.id.libraryEmptyDescription).text = if (videos) {
            "Choose a video folder and moosic will build your library here."
        } else {
            "Pick a folder on your device and moosic will build your library here."
        }
        findViewById<View>(R.id.libraryEmpty).visibility = if (visibleLibrary.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setSearchMode(local: Boolean, videos: Boolean = false) {
        localSearchMode = local
        videoSearchMode = videos
        val musicButton = findViewById<TextView>(R.id.searchMusicMode)
        val videoButton = findViewById<TextView>(R.id.searchVideoMode)
        val libraryButton = findViewById<TextView>(R.id.searchLibraryMode)
        val selected = resources.getColor(R.color.text_primary, theme)
        val unselected = resources.getColor(R.color.text_muted, theme)
        val musicSelected = !local && !videos

        musicButton.setBackgroundResource(if (musicSelected) R.drawable.round_purple else R.drawable.round_surface)
        musicButton.setTextColor(if (musicSelected) selected else unselected)
        videoButton.setBackgroundResource(if (videos) R.drawable.round_purple else R.drawable.round_surface)
        videoButton.setTextColor(if (videos) selected else unselected)
        libraryButton.setBackgroundResource(if (local) R.drawable.round_purple else R.drawable.round_surface)
        libraryButton.setTextColor(if (local) selected else unselected)

        findViewById<TextView>(R.id.searchTitle).text = when {
            local -> "Your library"
            videos -> "YouTube Videos"
            else -> "YouTube Music"
        }
        findViewById<SwitchCompat>(R.id.includeNonMusic).visibility =
            if (musicSelected) View.VISIBLE else View.GONE
        findViewById<EditText>(R.id.search).hint = when {
            local -> "Track name or file name"
            videos -> "Video title or channel"
            else -> "Track or artist"
        }
        findViewById<RecyclerView>(R.id.onlineList).adapter = if (local) localAdapter else onlineAdapter
        updateSearchDescription()

        val query = findViewById<EditText>(R.id.search).text.toString()
        if (local) searchLocal(query)
        else if (query.isNotBlank()) searchOnline(query, videos)
        else {
            onlineSongs.clear()
            onlineAdapter.notifyDataSetChanged()
        }
    }

    private fun updateSearchDescription() {
        val description = when {
            localSearchMode -> "Search tracks in your selected folder"
            videoSearchMode -> "Search and download videos to your video folder"
            !videoSearchMode && getSharedPreferences("search", MODE_PRIVATE).getBoolean("include_non_music", false) ->
                "Include videos in results, then press Search"
            else -> "Search songs and save audio to your music folder"
        }
        findViewById<TextView>(R.id.searchSubtitle).text = description
    }

    private fun showSortMenu(anchor: View, onSelected: (TrackSort) -> Unit) {
        PopupMenu(this, anchor).apply {
            TrackSort.values().forEachIndexed { index, sort ->
                menu.add(0, index, index, sort.label)
            }
            setOnMenuItemClickListener { item ->
                TrackSort.values().getOrNull(item.itemId)?.let(onSelected)
                true
            }
            show()
        }
    }

    private fun applyLibrarySort() {
        sortSongs(visibleLibrary, librarySort)
        libraryAdapter.notifyDataSetChanged()
    }

    private fun applySearchSort() {
        if (localSearchMode) {
            sortSongs(localResults, searchSort)
            localAdapter.notifyDataSetChanged()
        } else {
            sortSongs(onlineSongs, searchSort)
            onlineAdapter.notifyDataSetChanged()
        }
    }

    private fun updateSortButton(id: Int, sort: TrackSort) {
        findViewById<TextView>(id).text = "Sort: ${sort.label}"
    }

    private fun sortSongs(songs: MutableList<Song>, sort: TrackSort) {
        val nameComparator = compareBy<Song> { it.title.lowercase(java.util.Locale.ROOT) }
        val comparator = when (sort) {
            TrackSort.NAME -> nameComparator
            TrackSort.SIZE -> compareByDescending<Song> { it.sizeBytes }.then(nameComparator)
            TrackSort.LENGTH -> compareByDescending<Song> { it.duration }.then(nameComparator)
        }
        songs.sortWith(comparator)
    }

    private fun search(query: String) {
        if (query.isBlank() && !localSearchMode) {
            onlineSongs.clear()
            onlineAdapter.notifyDataSetChanged()
            findViewById<TextView>(R.id.searchSubtitle).text = if (videoSearchMode) {
                "Enter a video title or channel to search YouTube"
            } else {
                "Enter a track or artist to search YouTube Music"
            }
            return
        }
        if (localSearchMode) searchLocal(query) else searchOnline(query, videoSearchMode)
    }

    private fun loadFolder(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        if (!showingVideos) findViewById<TextView>(R.id.librarySubtitle).text = "Scanning your folder…"
        worker.execute {
            val found = runCatching { LibraryScanner.scan(contentResolver, uri) }.getOrDefault(emptyList())
            runOnUiThread {
                library.clear()
                library.addAll(found)
                getSharedPreferences("library", MODE_PRIVATE).edit().putString("tree", uri.toString()).apply()
                if (!showingVideos) showLibraryType(videos = false)
                if (localSearchMode) {
                    val query = findViewById<EditText>(R.id.search).text.toString()
                    searchLocal(query)
                }
            }
        }
    }

    private fun loadVideoFolder(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        if (showingVideos) findViewById<TextView>(R.id.librarySubtitle).text = "Scanning your video folder…"
        worker.execute {
            val found = runCatching { LibraryScanner.scanVideos(contentResolver, uri) }.getOrDefault(emptyList())
            runOnUiThread {
                videoLibrary.clear()
                videoLibrary.addAll(found)
                getSharedPreferences("video_library", MODE_PRIVATE).edit().putString("tree", uri.toString()).apply()
                if (showingVideos) showLibraryType(videos = true)
            }
        }
    }

    private fun playLocal(song: Song) {
        val at = visibleLibrary.indexOf(song)
        if (at < 0) return
        startQueue(visibleLibrary, at, song)
    }

    private fun playFromSearch(song: Song) {
        val at = library.indexOf(song)
        if (at < 0) return
        startQueue(library, at, song)
    }

    private fun startQueue(queue: List<Song>, at: Int, song: Song) {
        val intent = Intent(this, PlayerService::class.java)
            .setAction(PlayerService.ACTION_PLAY)
            .putStringArrayListExtra(PlayerService.EXTRA_URIS, ArrayList(queue.map { it.uri.toString() }))
            .putStringArrayListExtra(PlayerService.EXTRA_TITLES, ArrayList(queue.map { it.title }))
            .putStringArrayListExtra(PlayerService.EXTRA_ARTISTS, ArrayList(queue.map { it.artist }))
            .putExtra(PlayerService.EXTRA_VIDEOS, BooleanArray(queue.size) { queue[it].isVideo })
            .putExtra(PlayerService.EXTRA_INDEX, at)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        findViewById<TextView>(R.id.nowTitle).text = song.title
        findViewById<TextView>(R.id.nowArtist).text = "Loading…"
        if (song.isVideo) startActivity(Intent(this, VideoPlayerActivity::class.java))
    }

    private fun shuffle() {
        if (visibleLibrary.isEmpty()) {
            Toast.makeText(this, "Your library is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val shuffled = visibleLibrary.shuffled()
        startQueue(shuffled, 0, shuffled.first())
    }

    private fun searchOnline(query: String, videos: Boolean = false) {
        if (query.isBlank()) return
        onlineSongs.clear()
        onlineAdapter.notifyDataSetChanged()
        val includeNonMusic = videos ||
            getSharedPreferences("search", MODE_PRIVATE).getBoolean("include_non_music", false)
        findViewById<TextView>(R.id.searchSubtitle).text =
            when {
                videos -> "Searching YouTube videos…"
                includeNonMusic -> "Searching YouTube…"
                else -> "Searching YouTube Music…"
            }
        worker.execute {
            val result = runCatching {
                OnlineClient.search(this, query, includeNonMusic, videosOnly = videos)
            }
            runOnUiThread {
                if (localSearchMode || videoSearchMode != videos) return@runOnUiThread
                result.onSuccess { tracks ->
                    onlineSongs.clear()
                    onlineSongs.addAll(tracks.map {
                        Song(
                            uri = Uri.parse(it.url),
                            title = it.title,
                            artist = it.channel,
                            duration = it.durationMillis,
                            sizeBytes = it.sizeBytes,
                            isVideo = videos,
                            thumbnailUrl = it.thumbnailUrl,
                            sizeIsApproximate = it.sizeBytes > 0L,
                            showSize = videos || includeNonMusic
                        )
                    })
                    sortSongs(onlineSongs, searchSort)
                    onlineAdapter.notifyDataSetChanged()
                    findViewById<TextView>(R.id.searchSubtitle).text = if (tracks.isEmpty()) {
                        "No results. Try a more specific search."
                    } else {
                        "${tracks.size} results · tap one to download ${if (videos) "a video" else "audio"}"
                    }
                }.onFailure {
                    findViewById<TextView>(R.id.searchSubtitle).text = "Search failed: ${it.message ?: "unknown error"}"
                }
            }
        }
    }

    private fun searchLocal(query: String) {
        if (library.isEmpty()) {
            findViewById<TextView>(R.id.searchSubtitle).text = "Choose a music folder to search local tracks"
            localResults.clear()
            localAdapter.notifyDataSetChanged()
            return
        }

        val normalizedQuery = query.trim().lowercase(java.util.Locale.ROOT)
        findViewById<TextView>(R.id.searchSubtitle).text =
            if (normalizedQuery.isEmpty()) "Showing all local tracks" else "Searching your library…"
        val snapshot = library.toList()
        worker.execute {
            val matches = if (normalizedQuery.isEmpty()) snapshot else snapshot.filter { song ->
                    val artist = song.artist.takeUnless { it.equals("Local file", ignoreCase = true) }
                    song.title.lowercase(java.util.Locale.ROOT).contains(normalizedQuery) ||
                        artist?.lowercase(java.util.Locale.ROOT)?.contains(normalizedQuery) == true
                }
            runOnUiThread {
                localResults.clear()
                localResults.addAll(matches)
                sortSongs(localResults, searchSort)
                localAdapter.notifyDataSetChanged()
                findViewById<TextView>(R.id.searchSubtitle).text = when (matches.size) {
                    0 -> "No local tracks match that search"
                    1 -> "1 track found · tap to play"
                    else -> "${matches.size} tracks found · tap to play"
                }
            }
        }
    }

    private fun downloadOnline(song: Song) {
        if (downloadInProgress) {
            Toast.makeText(this, "A download is already in progress", Toast.LENGTH_SHORT).show()
            return
        }
        val isVideo = song.isVideo
        val libraryPreferences = if (isVideo) "video_library" else "library"
        val folderLabel = if (isVideo) "video" else "music"
        val tree = getSharedPreferences(libraryPreferences, MODE_PRIVATE).getString("tree", null)
        if (tree == null) {
            Toast.makeText(this, "Choose a $folderLabel folder first", Toast.LENGTH_LONG).show()
            showPanel(R.id.settingsPanel)
            return
        }
        downloadInProgress = true
        findViewById<View>(R.id.downloadProgressPanel).visibility = View.VISIBLE
        findViewById<TextView>(R.id.downloadStatus).text = "Starting ${song.title}…"
        findViewById<TextView>(R.id.downloadPercent).text = "0%"
        findViewById<ProgressBar>(R.id.downloadProgress).progress = 0
        findViewById<RecyclerView>(R.id.onlineList).isEnabled = false
        worker.execute {
            val result = runCatching {
                val onProgress: (Int, String) -> Unit = { progress, line ->
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            findViewById<ProgressBar>(R.id.downloadProgress).progress = progress
                            findViewById<TextView>(R.id.downloadPercent).text = "$progress%"
                            findViewById<TextView>(R.id.downloadStatus).text =
                                line.takeIf(String::isNotBlank) ?: "Downloading ${song.title}…"
                        }
                    }
                }
                if (isVideo) {
                    OnlineClient.downloadVideo(this, Uri.parse(tree), song.uri.toString(), onProgress)
                } else {
                    OnlineClient.download(this, Uri.parse(tree), song.uri.toString(), onProgress)
                }
            }
            runOnUiThread {
                downloadInProgress = false
                findViewById<RecyclerView>(R.id.onlineList).isEnabled = true
                val success = result.isSuccess
                val message = if (success) {
                    "Saved ${result.getOrNull()} to your $folderLabel folder"
                } else {
                    "Download failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                }
                findViewById<TextView>(R.id.downloadStatus).text = message
                if (success) {
                    findViewById<ProgressBar>(R.id.downloadProgress).progress = 100
                    findViewById<TextView>(R.id.downloadPercent).text = "100%"
                    if (isVideo) loadVideoFolder(Uri.parse(tree)) else loadFolder(Uri.parse(tree))
                } else {
                    findViewById<TextView>(R.id.downloadPercent).text = "Failed"
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                showDownloadNotification(success, song.title, message)
            }
        }
    }

    private fun createDownloadChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(DOWNLOAD_CHANNEL, "Downloads", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun showDownloadNotification(success: Boolean, title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val icon = if (success) android.R.drawable.ic_menu_save else android.R.drawable.ic_dialog_alert
        val notification = NotificationCompat.Builder(this, DOWNLOAD_CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle(if (success) "Download complete" else "Download failed")
            .setContentText(if (success) title else message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (success) title else message))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, title.hashCode(), Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
        getSystemService(NotificationManager::class.java)
            .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }

    private fun addToPlaylist(song: Song) {
        val input = EditText(this).apply { hint = "Playlist name" }
        val store = if (song.isVideo) videoPlaylists else playlists
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setView(input)
            .setPositiveButton("Add to playlist") { _, _ -> store.add(input.text.toString(), song) }
            .setNeutralButton("Delete track") { _, _ -> deleteTrack(song) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteTrack(song: Song) {
        AlertDialog.Builder(this)
            .setTitle("Delete this track?")
            .setMessage(song.title)
            .setPositiveButton("Delete") { _, _ ->
                worker.execute {
                    val deleted = runCatching { DocumentsContract.deleteDocument(contentResolver, song.uri) }
                        .getOrDefault(false)
                    runOnUiThread {
                        if (deleted) {
                            library.remove(song)
                            videoLibrary.remove(song)
                            visibleLibrary.remove(song)
                            localResults.remove(song)
                            libraryAdapter.notifyDataSetChanged()
                            localAdapter.notifyDataSetChanged()
                            findViewById<View>(R.id.libraryEmpty).visibility =
                                if (visibleLibrary.isEmpty()) View.VISIBLE else View.GONE
                            updateLibrarySubtitle()
                            Toast.makeText(this, "Track deleted", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Could not delete this track", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPlaylistPicker() {
        val store = if (showingVideos) videoPlaylists else playlists
        val source = if (showingVideos) videoLibrary else library
        val names = store.names().sortedBy { it.lowercase(java.util.Locale.ROOT) }
        if (names.isEmpty()) {
            Toast.makeText(this, "Long press a track to make a playlist", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Playlists")
            .setItems(names.toTypedArray()) { _, index ->
                val tracks = store.songs(names[index], source)
                currentPlaylistName = names[index]
                visibleLibrary.clear()
                visibleLibrary.addAll(tracks)
                applyLibrarySort()
                findViewById<View>(R.id.libraryEmpty).visibility = if (tracks.isEmpty()) View.VISIBLE else View.GONE
                updateLibrarySubtitle()
            }
            .show()
    }

    private fun updateLibrarySubtitle() {
        val type = if (showingVideos) "videos" else "tracks"
        val playlistName = currentPlaylistName
        val summary = if (playlistName != null) {
            "$playlistName · ${visibleLibrary.size} $type"
        } else {
            "${visibleLibrary.size} ${if (showingVideos) "videos" else "tracks"} ready to play"
        }
        val totalDuration = visibleLibrary.sumOf { it.duration.coerceAtLeast(0L) }
        val durationText = if (totalDuration > 0L) "${formatTotalDuration(totalDuration)} total" else null
        findViewById<TextView>(R.id.librarySubtitle).text = listOfNotNull(summary, durationText).joinToString(" · ")
    }

    private fun formatTotalDuration(milliseconds: Long): String {
        val totalSeconds = milliseconds / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
            hours > 0L -> "${hours}h"
            minutes > 0L -> "${minutes}m"
            else -> "${seconds}s"
        }
    }

    private fun command(action: String) {
        startService(Intent(this, PlayerService::class.java).setAction(action))
    }

    private fun renderPlayerState(title: String, artist: String, status: String, playing: Boolean, preparing: Boolean) {
        findViewById<TextView>(R.id.nowTitle).text = title
        findViewById<TextView>(R.id.nowArtist).text = when {
            status.startsWith("Can't") -> status
            preparing -> "Loading…"
            else -> artist
        }
        findViewById<ImageButton>(R.id.playPause).setImageResource(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun restorePlayerState() {
        val state = getSharedPreferences("player", MODE_PRIVATE)
        renderPlayerState(
            state.getString("title", "Nothing playing") ?: "Nothing playing",
            state.getString("artist", "Choose a track to begin") ?: "Choose a track to begin",
            state.getString("status", "Ready") ?: "Ready",
            state.getBoolean("playing", false),
            state.getBoolean("preparing", false)
        )
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val title = intent?.getStringExtra("title") ?: "Nothing playing"
            val artist = intent?.getStringExtra("artist") ?: "Your music"
            val status = intent?.getStringExtra("status") ?: "Ready"
            val playing = intent?.getBooleanExtra("playing", false) == true
            val preparing = intent?.getBooleanExtra("preparing", false) == true
            getSharedPreferences("player", MODE_PRIVATE).edit()
                .putString("title", title)
                .putString("artist", artist)
                .putString("status", status)
                .putBoolean("playing", playing)
                .putBoolean("preparing", preparing)
                .apply()
            renderPlayerState(title, artist, status, playing, preparing)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(PlayerService.ACTION_STATE)
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        restorePlayerState()
    }

    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }
}

private class SongAdapter(
    private val items: List<Song>,
    private val click: (Song) -> Unit,
    private val hold: (Song) -> Unit
) : RecyclerView.Adapter<SongAdapter.Holder>() {
    class Holder(
        view: View,
        val thumbnail: ImageView,
        val title: TextView,
        val artist: TextView,
        val metadata: TextView
    ) : RecyclerView.ViewHolder(view)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val row = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(12), dp(10))
            setBackgroundResource(R.drawable.track_card)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(9) }
        }
        val thumbnail = ImageView(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundResource(R.drawable.round_surface)
            clipToOutline = true
        }
        val details = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12) }
        }
        val title = TextView(parent.context).apply {
            setTextColor(resources.getColor(R.color.text_primary, null))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val artist = TextView(parent.context).apply {
            setTextColor(resources.getColor(R.color.text_muted, null))
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val metadata = TextView(parent.context).apply {
            setTextColor(resources.getColor(R.color.text_muted, null))
            textSize = 11f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        details.addView(title)
        details.addView(artist)
        details.addView(metadata)
        row.addView(thumbnail)
        row.addView(details)
        return Holder(row, thumbnail, title, artist, metadata)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val song = items[position]
        holder.title.text = song.title
        holder.artist.text = song.artist
        val duration = song.duration.takeIf { it > 0L }?.let(::formatDuration) ?: "Length unavailable"
        val size = song.sizeBytes.takeIf { it > 0L }?.let {
            "${if (song.sizeIsApproximate) "~" else ""}${formatSize(it)}"
        } ?: "Size unavailable"
        holder.metadata.text = if (song.showSize) "$duration · $size" else duration
        holder.thumbnail.contentDescription = if (song.thumbnailUrl.isNullOrBlank()) null else "${song.title} preview"
        ThumbnailLoader.bind(
            holder.thumbnail,
            song.thumbnailUrl,
            if (song.isVideo) android.R.drawable.ic_media_play else R.drawable.ic_music_logo
        )
        holder.itemView.setOnClickListener { click(song) }
        holder.itemView.setOnLongClickListener { hold(song); true }
    }

    private fun formatDuration(milliseconds: Long): String {
        val totalSeconds = milliseconds / 1000L
        val seconds = totalSeconds % 60L
        val minutes = totalSeconds / 60L
        return if (minutes >= 60L) {
            "%d:%02d:%02d".format(minutes / 60L, minutes % 60L, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    private fun formatSize(bytes: Long): String {
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var size = bytes.toDouble()
        var unit = 0
        while (size >= 1024.0 && unit < units.lastIndex) {
            size /= 1024.0
            unit++
        }
        return if (unit == 0) "$bytes ${units[unit]}" else "%.1f %s".format(size, units[unit])
    }
}
