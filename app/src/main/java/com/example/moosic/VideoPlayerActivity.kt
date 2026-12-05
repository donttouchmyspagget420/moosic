package com.example.moosic

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.ui.PlayerView
import com.example.moosic.player.PlayerService

class VideoPlayerActivity : AppCompatActivity() {
    private var playerService: PlayerService? = null
    private var bound = false
    private lateinit var playerView: PlayerView

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val local = (service as? PlayerService.PlaybackBinder)?.service() ?: return
            playerService = local
            playerView.player = local.getAudioPlayer()
            findViewById<TextView>(R.id.videoTitle).text =
                getSharedPreferences("player", MODE_PRIVATE).getString("title", "Video") ?: "Video"
            if (!local.currentIsVideo()) finish()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playerView.player = null
            playerService = null
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.getBooleanExtra(PlayerService.EXTRA_IS_VIDEO, false) != true) {
                finish()
                return
            }
            findViewById<TextView>(R.id.videoTitle).text = intent.getStringExtra("title") ?: "Video"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_video_player)
        playerView = findViewById(R.id.videoPlayerView)
        findViewById<ImageButton>(R.id.videoBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.videoQueue).setOnClickListener {
            startActivity(Intent(this, QueueActivity::class.java))
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(PlayerService.ACTION_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        startService(Intent(this, PlayerService::class.java).setAction(PlayerService.ACTION_REQUEST_STATE))
        bound = bindService(
            Intent(this, PlayerService::class.java),
            serviceConnection,
            Context.BIND_AUTO_CREATE
        )
    }

    override fun onStop() {
        playerView.player = null
        playerService = null
        if (bound) {
            unbindService(serviceConnection)
            bound = false
        }
        unregisterReceiver(stateReceiver)
        super.onStop()
    }
}
