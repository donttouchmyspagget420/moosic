package com.example.moosic.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.moosic.MainActivity
import com.example.moosic.R
import org.json.JSONArray
import org.json.JSONObject

@OptIn(UnstableApi::class)
class PlayerService : Service() {
    companion object {
        const val ACTION_PLAY = "com.example.moosic.PLAY"
        const val ACTION_TOGGLE = "com.example.moosic.TOGGLE"
        const val ACTION_NEXT = "com.example.moosic.NEXT"
        const val ACTION_PREVIOUS = "com.example.moosic.PREVIOUS"
        const val ACTION_STATE = "com.example.moosic.STATE"
        const val ACTION_PROGRESS = "com.example.moosic.PROGRESS"
        const val ACTION_REQUEST_STATE = "com.example.moosic.REQUEST_STATE"
        const val ACTION_PLAY_INDEX = "com.example.moosic.PLAY_INDEX"
        const val ACTION_MOVE_QUEUE = "com.example.moosic.MOVE_QUEUE"
        const val ACTION_SHUFFLE_QUEUE = "com.example.moosic.SHUFFLE_QUEUE"
        const val ACTION_SEEK = "com.example.moosic.SEEK"
        const val EXTRA_URIS = "uris"
        const val EXTRA_INDEX = "index"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_ARTISTS = "artists"
        const val EXTRA_VIDEOS = "videos"
        const val EXTRA_IS_VIDEO = "isVideo"
        const val EXTRA_FROM = "from"
        const val EXTRA_TO = "to"
        const val EXTRA_POSITION = "position"
        const val EXTRA_DURATION = "duration"

        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 11
        private const val EFFECT_PREFERENCES = "audio_effects"
    }

    inner class PlaybackBinder : Binder() {
        fun service(): PlayerService = this@PlayerService
    }

    private val binder = PlaybackBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val queue = arrayListOf<String>()
    private val titles = arrayListOf<String>()
    private val artists = arrayListOf<String>()
    private val videos = arrayListOf<Boolean>()
    private var index = 0
    private lateinit var playbackPlayer: ExoPlayer
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var effectsSessionId = 0

    private val progressTicker = object : Runnable {
        override fun run() {
            if (playbackPlayer.isPlaying) {
                sendProgress()
                handler.postDelayed(this, 500)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            index = playbackPlayer.currentMediaItemIndex.coerceAtLeast(0)
            publish()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            publish(if (playbackState == Player.STATE_ENDED && queue.size == 1) "Track finished" else null)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            attachAudioEffects(audioSessionId)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateProgressTicker()
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            publish("Can't play this track: ${error.message ?: "unsupported media"}")
        }

    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        playbackPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .build()
        playbackPlayer.addListener(playerListener)
        restoreQueue()
        if (queue.isNotEmpty()) playbackPlayer.setMediaItems(mediaItems(), index, 0L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                queue.clear()
                queue.addAll(intent.getStringArrayListExtra(EXTRA_URIS).orEmpty())
                titles.clear()
                titles.addAll(intent.getStringArrayListExtra(EXTRA_TITLES).orEmpty())
                artists.clear()
                artists.addAll(intent.getStringArrayListExtra(EXTRA_ARTISTS).orEmpty())
                videos.clear()
                intent.getBooleanArrayExtra(EXTRA_VIDEOS)?.forEach { videos.add(it) }
                while (titles.size < queue.size) titles.add("")
                while (artists.size < queue.size) artists.add("")
                while (videos.size < queue.size) videos.add(false)
                index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                if (queue.isEmpty()) {
                    playbackPlayer.clearMediaItems()
                } else {
                    playbackPlayer.setMediaItems(mediaItems(), index, 0L)
                    playbackPlayer.prepare()
                    playbackPlayer.play()
                }
                publish(if (queue.isEmpty()) "Choose a track to start playback" else "Loading track…")
            }
            ACTION_TOGGLE -> {
                if (queue.isNotEmpty()) {
                    if (playbackPlayer.isPlaying || playbackPlayer.playWhenReady) playbackPlayer.pause()
                    else {
                        if (playbackPlayer.playbackState == Player.STATE_IDLE) playbackPlayer.prepare()
                        playbackPlayer.play()
                    }
                    publish()
                }
            }
            ACTION_NEXT -> move(1)
            ACTION_PREVIOUS -> move(-1)
            ACTION_SEEK -> {
                if (queue.isNotEmpty()) {
                    val position = intent.getLongExtra(EXTRA_POSITION, 0L).coerceAtLeast(0)
                    playbackPlayer.seekTo(position)
                    publish()
                }
            }
            ACTION_REQUEST_STATE -> if (queue.isNotEmpty()) publish() else stopSelf(startId)
            ACTION_PLAY_INDEX -> {
                val requested = intent.getIntExtra(EXTRA_INDEX, -1)
                if (requested in queue.indices) {
                    index = requested
                    playbackPlayer.seekTo(requested, 0L)
                    if (playbackPlayer.playbackState == Player.STATE_IDLE) playbackPlayer.prepare()
                    playbackPlayer.play()
                    publish("Loading track…")
                }
            }
            ACTION_MOVE_QUEUE -> {
                moveQueue(intent.getIntExtra(EXTRA_FROM, -1), intent.getIntExtra(EXTRA_TO, -1))
                publish()
            }
            ACTION_SHUFFLE_QUEUE -> {
                shuffleQueue()
                publish()
            }
            else -> publish("Choose a track to start playback")
        }
        return START_NOT_STICKY
    }

    private fun move(delta: Int) {
        if (queue.isEmpty()) return
        val next = (currentQueueIndex() + delta + queue.size) % queue.size
        index = next
        playbackPlayer.seekTo(next, 0L)
        if (playbackPlayer.playbackState == Player.STATE_IDLE) playbackPlayer.prepare()
        playbackPlayer.play()
        publish("Loading track…")
    }

    private fun moveQueue(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val current = currentQueueIndex()
        moveEntry(queue, from, to)
        moveEntry(titles, from, to)
        moveEntry(artists, from, to)
        moveEntry(videos, from, to)
        playbackPlayer.moveMediaItem(from, to)
        index = when {
            from == current -> to
            from < current && to >= current -> current - 1
            from > current && to <= current -> current + 1
            else -> current
        }
    }

    private fun shuffleQueue() {
        if (queue.size < 2) return
        val currentPosition = playbackPlayer.currentPosition
        val wasPlaying = playbackPlayer.playWhenReady
        val order = queue.indices.toMutableList().apply { shuffle() }
        val oldIndex = currentQueueIndex()
        val oldQueues = queue.toList()
        val oldTitles = titles.toList()
        val oldArtists = artists.toList()
        val oldVideos = videos.toList()
        queue.clear()
        titles.clear()
        artists.clear()
        videos.clear()
        order.forEach { oldIndexInQueue ->
            queue.add(oldQueues[oldIndexInQueue])
            titles.add(oldTitles.getOrElse(oldIndexInQueue) { "" })
            artists.add(oldArtists.getOrElse(oldIndexInQueue) { "" })
            videos.add(oldVideos.getOrElse(oldIndexInQueue) { false })
        }
        index = order.indexOf(oldIndex).coerceAtLeast(0)
        playbackPlayer.setMediaItems(mediaItems(), index, currentPosition)
        playbackPlayer.prepare()
        playbackPlayer.playWhenReady = wasPlaying
    }

    private fun mediaItems(): List<MediaItem> = queue.mapIndexed { itemIndex, uri ->
        MediaItem.Builder()
            .setUri(Uri.parse(uri))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(titles.getOrElse(itemIndex) { "" })
                    .setArtist(artists.getOrElse(itemIndex) { "" })
                    .build()
            )
            .build()
    }

    private fun moveEntry(values: ArrayList<String>, from: Int, to: Int) {
        val value = values.removeAt(from)
        values.add(to, value)
    }

    private fun moveEntry(values: ArrayList<Boolean>, from: Int, to: Int) {
        val value = values.removeAt(from)
        values.add(to, value)
    }

    private fun persistQueue() {
        val entries = JSONArray()
        queue.forEachIndexed { queueIndex, uri ->
            entries.put(
                JSONObject()
                    .put("uri", uri)
                    .put("title", titles.getOrNull(queueIndex).orEmpty())
                    .put("artist", artists.getOrNull(queueIndex).orEmpty())
                    .put("video", videos.getOrElse(queueIndex) { false })
            )
        }
        getSharedPreferences("player", MODE_PRIVATE).edit()
            .putString("queue", entries.toString())
            .putInt("queueIndex", index)
            .apply()
    }

    private fun restoreQueue() {
        val state = getSharedPreferences("player", MODE_PRIVATE)
        val savedEntries = runCatching { JSONArray(state.getString("queue", "[]")) }.getOrNull()
            ?: return
        for (entryIndex in 0 until savedEntries.length()) {
            val entry = savedEntries.optJSONObject(entryIndex) ?: continue
            val uri = entry.optString("uri").takeIf(String::isNotBlank) ?: continue
            queue.add(uri)
            titles.add(entry.optString("title"))
            artists.add(entry.optString("artist"))
            videos.add(entry.optBoolean("video", false))
        }
        index = state.getInt("queueIndex", 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    }

    private fun publish(message: String? = null) {
        if (!::playbackPlayer.isInitialized) return
        index = currentQueueIndex()
        persistQueue()
        val playing = playbackPlayer.isPlaying
        val preparing = playbackPlayer.playbackState == Player.STATE_BUFFERING
        val title = titles.getOrElse(index) { "moosic" }
        val artist = artists.getOrElse(index) { "Your music" }
        val isVideo = videos.getOrElse(index) { false }
        val status = message ?: when {
            preparing -> "Loading track…"
            playing -> "Playing"
            playbackPlayer.playbackState == Player.STATE_ENDED -> "Track finished"
            else -> "Paused"
        }
        getSharedPreferences("player", MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("status", status)
            .putBoolean("playing", playing)
            .putBoolean("preparing", preparing)
            .putBoolean("isVideo", isVideo)
            .putLong("position", playbackPlayer.currentPosition.coerceAtLeast(0L))
            .putLong("duration", playbackPlayer.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
            .apply()

        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(status)
            .setOnlyAlertOnce(true)
            .setOngoing(playing || preparing)
            .addAction(android.R.drawable.ic_media_previous, "Previous", command(ACTION_PREVIOUS))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                command(ACTION_TOGGLE)
            )
            .addAction(android.R.drawable.ic_media_next, "Next", command(ACTION_NEXT))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
        startForeground(NOTIFICATION_ID, notification)
        sendBroadcast(stateIntent(title, artist, status, playing, preparing, isVideo, includeQueue = true))
        updateProgressTicker()
    }

    private fun stateIntent(
        title: String,
        artist: String,
        status: String,
        playing: Boolean,
        preparing: Boolean,
        isVideo: Boolean,
        includeQueue: Boolean
    ): Intent = Intent(ACTION_STATE).setPackage(packageName)
        .putExtra("title", title)
        .putExtra("artist", artist)
        .putExtra("status", status)
        .putExtra("playing", playing)
        .putExtra("preparing", preparing)
        .putExtra(EXTRA_IS_VIDEO, isVideo)
        .putExtra(EXTRA_INDEX, index)
        .putExtra(EXTRA_POSITION, playbackPlayer.currentPosition.coerceAtLeast(0L))
        .putExtra(EXTRA_DURATION, playbackPlayer.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
        .apply {
            if (includeQueue) {
                putStringArrayListExtra(EXTRA_URIS, ArrayList(queue))
                putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                putStringArrayListExtra(EXTRA_ARTISTS, ArrayList(artists))
                putExtra(EXTRA_VIDEOS, BooleanArray(videos.size) { videos[it] })
            }
        }

    private fun sendProgress() {
        sendBroadcast(
            Intent(ACTION_PROGRESS).setPackage(packageName)
                .putExtra(EXTRA_POSITION, playbackPlayer.currentPosition.coerceAtLeast(0L))
                .putExtra(EXTRA_DURATION, playbackPlayer.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
        )
    }

    private fun updateProgressTicker() {
        handler.removeCallbacks(progressTicker)
        if (playbackPlayer.isPlaying) handler.postDelayed(progressTicker, 500)
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(
        this,
        action.hashCode(),
        Intent(this, PlayerService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    fun getAudioPlayer(): ExoPlayer = playbackPlayer

    fun equalizerBandCount(): Int = runCatching { equalizer?.numberOfBands?.toInt() ?: 0 }.getOrDefault(0)

    fun equalizerBandLevelRange(): ShortArray? = runCatching { equalizer?.bandLevelRange }.getOrNull()

    fun equalizerCenterFrequency(band: Int): Int? = runCatching {
        equalizer?.getCenterFreq(band.toShort())
    }.getOrNull()

    fun equalizerBandLevel(band: Int): Int = runCatching {
        equalizer?.getBandLevel(band.toShort())?.toInt() ?: 0
    }.getOrDefault(0)

    fun isEqualizerEnabled(): Boolean = getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE)
        .getBoolean("enabled", false)

    fun setEqualizerEnabled(enabled: Boolean) {
        getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        runCatching { equalizer?.enabled = enabled }
    }

    fun setEqualizerBandLevel(band: Int, level: Int) {
        val preferences = getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE)
        val range = runCatching { equalizer?.bandLevelRange }.getOrNull()
        val boundedLevel = level.coerceIn(
            range?.getOrNull(0)?.toInt() ?: Short.MIN_VALUE.toInt(),
            range?.getOrNull(1)?.toInt() ?: Short.MAX_VALUE.toInt()
        )
        preferences.edit().putInt("band:$band", boundedLevel).apply()
        runCatching { equalizer?.setBandLevel(band.toShort(), boundedLevel.toShort()) }
    }

    fun loudnessGain(): Int = getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE)
        .getInt("loudness_gain", 0)

    fun setLoudnessGain(gain: Int) {
        val boundedGain = gain.coerceIn(0, 1200)
        getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE).edit()
            .putInt("loudness_gain", boundedGain)
            .apply()
        runCatching {
            loudnessEnhancer?.setTargetGain(boundedGain)
            loudnessEnhancer?.enabled = boundedGain > 0
        }
    }

    private fun attachAudioEffects(audioSessionId: Int) {
        if (audioSessionId <= 0 || effectsSessionId == audioSessionId) return
        releaseAudioEffects()
        effectsSessionId = audioSessionId
        val preferences = getSharedPreferences(EFFECT_PREFERENCES, MODE_PRIVATE)
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()?.also { effect ->
            runCatching {
                val range = effect.bandLevelRange
                repeat(effect.numberOfBands.toInt()) { band ->
                    val level = preferences.getInt("band:$band", effect.getBandLevel(band.toShort()).toInt())
                    effect.setBandLevel(
                        band.toShort(),
                        level.coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                    )
                }
                effect.enabled = preferences.getBoolean("enabled", false)
            }
        }
        loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()?.also { effect ->
            runCatching {
                val gain = preferences.getInt("loudness_gain", 0).coerceIn(0, 1200)
                effect.setTargetGain(gain)
                effect.enabled = gain > 0
            }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { equalizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        loudnessEnhancer = null
        effectsSessionId = 0
    }

    fun currentIsVideo(): Boolean = videos.getOrElse(currentQueueIndex()) { false }

    private fun currentQueueIndex(): Int =
        playbackPlayer.currentMediaItemIndex.takeIf { it in queue.indices }
            ?: index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        handler.removeCallbacks(progressTicker)
        if (::playbackPlayer.isInitialized) {
            persistQueue()
            playbackPlayer.removeListener(playerListener)
            releaseAudioEffects()
            playbackPlayer.release()
        }
        super.onDestroy()
    }
}
