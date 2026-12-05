package com.example.moosic

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.example.moosic.player.PlayerService
import kotlin.math.roundToInt

class EqualizerActivity : AppCompatActivity() {
    private var playerService: PlayerService? = null
    private var bound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            playerService = (binder as? PlayerService.PlaybackBinder)?.service()
            playerService?.let(::renderControls)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playerService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_equalizer)
        findViewById<ImageButton>(R.id.equalizerBack).setOnClickListener { finish() }
        findViewById<SeekBar>(R.id.loudnessBoost).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                val gain = if (fromUser) progress else playerService?.loudnessGain() ?: progress
                findViewById<TextView>(R.id.loudnessTitle).text = "Loudness boost · ${gain / 1000f} dB"
                if (fromUser) playerService?.setLoudnessGain(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
    }

    override fun onStart() {
        super.onStart()
        startService(Intent(this, PlayerService::class.java).setAction(PlayerService.ACTION_REQUEST_STATE))
        bound = bindService(Intent(this, PlayerService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        if (bound) {
            unbindService(serviceConnection)
            bound = false
        }
        playerService = null
        super.onStop()
    }

    private fun renderControls(service: PlayerService) {
        val toggle = findViewById<SwitchCompat>(R.id.equalizerEnabled)
        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = service.isEqualizerEnabled()
        toggle.setOnCheckedChangeListener { _, enabled -> service.setEqualizerEnabled(enabled) }

        val bands = findViewById<LinearLayout>(R.id.equalizerBands)
        bands.removeAllViews()
        val count = service.equalizerBandCount()
        val range = service.equalizerBandLevelRange()
        val unavailable = findViewById<TextView>(R.id.equalizerUnavailable)
        unavailable.visibility = if (count == 0 || range == null || range.size < 2) View.VISIBLE else View.GONE
        if (range != null && range.size >= 2 && count > 0) {
            val minimum = range[0].toInt()
            val maximum = range[1].toInt()
            for (band in 0 until count) {
                val bandRow = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                }
                val frequencyLabel = TextView(this).apply {
                    val hz = (service.equalizerCenterFrequency(band) ?: 0) / 1000
                    text = if (hz >= 1000) "${hz / 1000f} kHz" else "$hz Hz"
                    setTextColor(getColor(R.color.text_primary))
                    textSize = 13f
                }
                val levelLabel = TextView(this).apply {
                    text = formatBandLevel(service.equalizerBandLevel(band))
                    setTextColor(getColor(R.color.text_muted))
                    textSize = 11f
                }
                val slider = SeekBar(this).apply {
                    max = (maximum - minimum).coerceAtLeast(1)
                    progress = (service.equalizerBandLevel(band) - minimum).coerceIn(0, max)
                    progressTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.purple))
                    thumbTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.purple))
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            val level = progress + minimum
                            levelLabel.text = formatBandLevel(level)
                            service.setEqualizerBandLevel(band, level)
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                        override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                    })
                }
                bandRow.addView(frequencyLabel)
                bandRow.addView(levelLabel)
                bandRow.addView(slider)
                bands.addView(
                    bandRow,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
            }
        }

        val loudness = findViewById<SeekBar>(R.id.loudnessBoost)
        loudness.progress = service.loudnessGain().coerceIn(0, loudness.max)
        findViewById<TextView>(R.id.loudnessTitle).text =
            "Loudness boost · ${service.loudnessGain() / 1000f} dB"
    }

    private fun formatBandLevel(level: Int): String {
        val decibels = level / 100f
        return "${if (decibels > 0) "+" else ""}${"%.1f".format(decibels)} dB"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
