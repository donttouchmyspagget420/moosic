package com.example.moosic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.moosic.player.PlayerService

class NowPlayingActivity : AppCompatActivity() {
    private var timelineDuration = 0L
    private var draggingTimeline = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PlayerService.ACTION_PROGRESS) {
                updateTimeline(
                    intent.getLongExtra(PlayerService.EXTRA_POSITION, 0L),
                    intent.getLongExtra(PlayerService.EXTRA_DURATION, 0L)
                )
                return
            }
            val title = intent?.getStringExtra("title") ?: "Nothing playing"
            val artist = intent?.getStringExtra("artist") ?: "Choose a track from your library"
            val status = intent?.getStringExtra("status") ?: "Ready"
            val playing = intent?.getBooleanExtra("playing", false) == true
            val preparing = intent?.getBooleanExtra("preparing", false) == true
            saveState(title, artist, status, playing, preparing)
            updateTimeline(
                intent?.getLongExtra(PlayerService.EXTRA_POSITION, 0L) ?: 0L,
                intent?.getLongExtra(PlayerService.EXTRA_DURATION, 0L) ?: 0L
            )
            render(
                title,
                artist,
                status,
                playing,
                preparing
            )
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.activity_now_playing)
        val root = findViewById<android.view.View>(R.id.nowPlayingRoot)
        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            insets
        }
        findViewById<ImageButton>(R.id.fullBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.openEqualizer).setOnClickListener {
            startActivity(Intent(this, EqualizerActivity::class.java))
        }
        findViewById<ImageButton>(R.id.fullPrevious).setOnClickListener { command(PlayerService.ACTION_PREVIOUS) }
        findViewById<ImageButton>(R.id.fullPlay).setOnClickListener { command(PlayerService.ACTION_TOGGLE) }
        findViewById<ImageButton>(R.id.fullNext).setOnClickListener { command(PlayerService.ACTION_NEXT) }
        findViewById<SeekBar>(R.id.fullTimeline).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) findViewById<TextView>(R.id.fullPosition).text = formatTime(progress.toLong())
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                draggingTimeline = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                draggingTimeline = false
                startService(
                    Intent(this@NowPlayingActivity, PlayerService::class.java)
                        .setAction(PlayerService.ACTION_SEEK)
                        .putExtra(PlayerService.EXTRA_POSITION, seekBar.progress.toLong())
                )
            }
        })
        findViewById<ImageButton>(R.id.openQueue).setOnClickListener {
            startActivity(Intent(this, QueueActivity::class.java))
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(PlayerService.ACTION_STATE)
        filter.addAction(PlayerService.ACTION_PROGRESS)
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val state = getSharedPreferences("player", MODE_PRIVATE)
        render(
            state.getString("title", "Nothing playing") ?: "Nothing playing",
            state.getString("artist", "Choose a track from your library") ?: "Choose a track from your library",
            state.getString("status", "Ready") ?: "Ready",
            state.getBoolean("playing", false),
            state.getBoolean("preparing", false)
        )
        updateTimeline(state.getLong("position", 0L), state.getLong("duration", 0L))
        command(PlayerService.ACTION_REQUEST_STATE)
    }

    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }

    private fun render(title: String, artist: String, status: String, playing: Boolean, preparing: Boolean) {
        findViewById<TextView>(R.id.fullTitle).text = title
        findViewById<TextView>(R.id.fullArtist).text = artist
        findViewById<TextView>(R.id.fullStatus).text = when {
            status.startsWith("Can't") -> "Error"
            preparing -> "Loading"
            playing -> "Playing"
            else -> status
        }
        findViewById<ImageButton>(R.id.fullPlay).setImageResource(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun saveState(title: String, artist: String, status: String, playing: Boolean, preparing: Boolean) {
        getSharedPreferences("player", MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("status", status)
            .putBoolean("playing", playing)
            .putBoolean("preparing", preparing)
            .apply()
    }

    private fun command(action: String) {
        startService(Intent(this, PlayerService::class.java).setAction(action))
    }

    private fun updateTimeline(position: Long, duration: Long) {
        timelineDuration = duration.coerceAtLeast(0L)
        val seekBar = findViewById<SeekBar>(R.id.fullTimeline)
        seekBar.max = timelineDuration.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        seekBar.isEnabled = timelineDuration > 0
        if (!draggingTimeline) {
            seekBar.progress = position.coerceIn(0L, timelineDuration.coerceAtLeast(0L)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            findViewById<TextView>(R.id.fullPosition).text = formatTime(position)
        }
        findViewById<TextView>(R.id.fullDuration).text = formatTime(timelineDuration)
    }

    private fun formatTime(milliseconds: Long): String {
        val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000
        val seconds = totalSeconds % 60
        val minutes = totalSeconds / 60
        return if (minutes >= 60) {
            "%d:%02d:%02d".format(minutes / 60, minutes % 60, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
