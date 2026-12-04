package com.example.moosic.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.moosic.MainActivity
import com.example.moosic.R
import org.json.JSONArray
import org.json.JSONObject

class PlayerService : Service() {
    companion object {
        const val ACTION_PLAY = "com.example.moosic.PLAY"
        const val ACTION_TOGGLE = "com.example.moosic.TOGGLE"
        const val ACTION_NEXT = "com.example.moosic.NEXT"
        const val ACTION_PREVIOUS = "com.example.moosic.PREVIOUS"
        const val ACTION_STATE = "com.example.moosic.STATE"
        const val ACTION_REQUEST_STATE = "com.example.moosic.REQUEST_STATE"
        const val ACTION_PLAY_INDEX = "com.example.moosic.PLAY_INDEX"
        const val ACTION_MOVE_QUEUE = "com.example.moosic.MOVE_QUEUE"
        const val ACTION_SHUFFLE_QUEUE = "com.example.moosic.SHUFFLE_QUEUE"
        const val EXTRA_URIS = "uris"
        const val EXTRA_INDEX = "index"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_ARTISTS = "artists"
        const val EXTRA_FROM = "from"
        const val EXTRA_TO = "to"

        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 11
    }

    private var player: MediaPlayer? = null
    private var queue = arrayListOf<String>()
    private var titles = arrayListOf<String>()
    private var artists = arrayListOf<String>()
    private var index = 0
    private var preparing = false
    private var resumeAfterFocus = false
    private var focusRequest: Any? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterFocus = false
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                resumeAfterFocus = player?.isPlaying == true
                if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pausePlayback()
                else player?.setVolume(0.25f, 0.25f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                player?.setVolume(1f, 1f)
                if (resumeAfterFocus) player?.start()
                resumeAfterFocus = false
                publish()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        restoreQueue()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                queue = intent.getStringArrayListExtra(EXTRA_URIS) ?: arrayListOf()
                titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
                artists = intent.getStringArrayListExtra(EXTRA_ARTISTS) ?: arrayListOf()
                index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                startTrack()
            }
            ACTION_TOGGLE -> {
                val current = player
                when {
                    current == null && queue.isNotEmpty() -> startTrack()
                    current?.isPlaying == true -> pausePlayback()
                    current != null && !preparing -> requestFocusAndPlay(current)
                }
            }
            ACTION_NEXT -> move(1)
            ACTION_PREVIOUS -> move(-1)
            ACTION_REQUEST_STATE -> if (queue.isNotEmpty()) publish() else stopSelf(startId)
            ACTION_PLAY_INDEX -> {
                val requested = intent.getIntExtra(EXTRA_INDEX, -1)
                if (requested in queue.indices) {
                    index = requested
                    startTrack()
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

    private fun startTrack() {
        if (queue.isEmpty()) {
            publish("Choose a track to start playback")
            stopSelf()
            return
        }

        releasePlayer()
        val attrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .build()

        try {
            requestAudioFocus(attrs)
            preparing = true
            val nextPlayer = MediaPlayer()
            player = nextPlayer
            nextPlayer.setAudioAttributes(attrs)
            nextPlayer.setOnPreparedListener { prepared ->
                if (prepared !== player) return@setOnPreparedListener
                preparing = false
                prepared.start()
                publish()
            }
            nextPlayer.setOnCompletionListener { if (queue.size > 1) move(1) else publish("Track finished") }
            nextPlayer.setOnErrorListener { failedPlayer, what, extra ->
                if (failedPlayer === player) {
                    preparing = false
                    releasePlayer()
                    publish("Can't play this track (error $what/$extra)")
                }
                true
            }
            nextPlayer.setDataSource(this, Uri.parse(queue[index]))
            nextPlayer.prepareAsync()
            publish("Loading track…")
        } catch (error: Exception) {
            preparing = false
            releasePlayer()
            publish("Can't open this track: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun requestAudioFocus(attrs: AudioAttributes) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .setWillPauseWhenDucked(true)
                .build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun requestFocusAndPlay(current: MediaPlayer) {
        val attrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .build()
        requestAudioFocus(attrs)
        runCatching { current.start() }
            .onSuccess { publish() }
            .onFailure { publish("Can't resume playback: ${it.message ?: "player is not ready"}") }
    }

    private fun pausePlayback() {
        runCatching { player?.pause() }
        publish()
    }

    private fun move(delta: Int) {
        if (queue.isEmpty()) return
        index = (index + delta + queue.size) % queue.size
        startTrack()
    }

    private fun moveQueue(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val current = index
        moveEntry(queue, from, to)
        moveEntry(titles, from, to)
        moveEntry(artists, from, to)
        if (from < current && to >= current) index--
        else if (from > current && to <= current) index++
        else if (from == current) index = to
    }

    private fun shuffleQueue() {
        if (queue.size < 2) return
        val order = queue.indices.toMutableList().apply { shuffle() }
        val oldIndex = index
        queue = ArrayList(order.map(queue::get))
        titles = ArrayList(order.map { titles.getOrElse(it) { "" } })
        artists = ArrayList(order.map { artists.getOrElse(it) { "" } })
        index = order.indexOf(oldIndex).coerceAtLeast(0)
    }

    private fun moveEntry(values: ArrayList<String>, from: Int, to: Int) {
        if (from !in values.indices || to !in values.indices) return
        val value = values.removeAt(from)
        values.add(to, value)
    }

    private fun releasePlayer() {
        player?.setOnPreparedListener(null)
        player?.setOnCompletionListener(null)
        player?.setOnErrorListener(null)
        runCatching { player?.release() }
        player = null
        preparing = false
    }

    private fun publish(message: String? = null) {
        persistQueue()
        val playing = player?.isPlaying == true
        val title = titles.getOrElse(index) { "moosic" }
        val artist = artists.getOrElse(index) { "Your music" }
        val status = message ?: if (preparing) "Loading track…" else if (playing) "Playing" else "Paused"
        getSharedPreferences("player", MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("status", status)
            .putBoolean("playing", playing)
            .putBoolean("preparing", preparing)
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
        sendBroadcast(
            Intent(ACTION_STATE).setPackage(packageName)
                .putExtra("title", title)
                .putExtra("artist", artist)
                .putExtra("playing", playing)
                .putExtra("preparing", preparing)
                .putExtra("status", status)
                .putStringArrayListExtra(EXTRA_URIS, ArrayList(queue))
                .putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                .putStringArrayListExtra(EXTRA_ARTISTS, ArrayList(artists))
                .putExtra(EXTRA_INDEX, index)
        )
    }

    private fun persistQueue() {
        val entries = JSONArray()
        queue.forEachIndexed { queueIndex, uri ->
            entries.put(
                JSONObject()
                    .put("uri", uri)
                    .put("title", titles.getOrNull(queueIndex).orEmpty())
                    .put("artist", artists.getOrNull(queueIndex).orEmpty())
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
        queue.clear()
        titles.clear()
        artists.clear()
        for (entryIndex in 0 until savedEntries.length()) {
            val entry = savedEntries.optJSONObject(entryIndex) ?: continue
            val uri = entry.optString("uri").takeIf(String::isNotBlank) ?: continue
            queue.add(uri)
            titles.add(entry.optString("title"))
            artists.add(entry.optString("artist"))
        }
        index = state.getInt("queueIndex", 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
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

    override fun onDestroy() {
        releasePlayer()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (focusRequest as? AudioFocusRequest)?.let(audioManager::abandonAudioFocusRequest)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
