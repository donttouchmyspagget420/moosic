package com.example.moosic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.moosic.player.PlayerService

class NowPlayingActivity : AppCompatActivity() {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val title = intent?.getStringExtra("title") ?: "Nothing playing"
            val artist = intent?.getStringExtra("artist") ?: "Choose a track from your library"
            val status = intent?.getStringExtra("status") ?: "Ready"
            val playing = intent?.getBooleanExtra("playing", false) == true
            val preparing = intent?.getBooleanExtra("preparing", false) == true
            saveState(title, artist, status, playing, preparing)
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
        findViewById<ImageButton>(R.id.fullPrevious).setOnClickListener { command(PlayerService.ACTION_PREVIOUS) }
        findViewById<ImageButton>(R.id.fullPlay).setOnClickListener { command(PlayerService.ACTION_TOGGLE) }
        findViewById<ImageButton>(R.id.fullNext).setOnClickListener { command(PlayerService.ACTION_NEXT) }
        findViewById<ImageButton>(R.id.openQueue).setOnClickListener {
            startActivity(Intent(this, QueueActivity::class.java))
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(PlayerService.ACTION_STATE)
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val state = getSharedPreferences("player", MODE_PRIVATE)
        render(
            state.getString("title", "Nothing playing") ?: "Nothing playing",
            state.getString("artist", "Choose a track from your library") ?: "Choose a track from your library",
            state.getString("status", "Ready") ?: "Ready",
            state.getBoolean("playing", false),
            state.getBoolean("preparing", false)
        )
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
}
