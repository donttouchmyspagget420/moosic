package com.example.moosic

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.Executors

class MoosicApplication : Application() {
 override fun onCreate() { super.onCreate(); runCatching { YoutubeDL.getInstance().init(this); FFmpeg.getInstance().init(this) }.onSuccess { Executors.newSingleThreadExecutor().execute { runCatching { YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE) }.onFailure { Log.w("moosic", "yt-dlp update skipped", it) } } }.onFailure { Log.e("moosic", "Could not initialize embedded yt-dlp", it) } }
}
