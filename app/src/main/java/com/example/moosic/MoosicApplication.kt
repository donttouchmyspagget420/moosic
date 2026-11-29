package com.example.moosic

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class MoosicApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { YoutubeDL.getInstance().init(this) }
            .onFailure { Log.e("moosic", "Could not initialize embedded yt-dlp", it) }
        runCatching { FFmpeg.getInstance().init(this) }
            .onFailure { Log.e("moosic", "Could not initialize embedded FFmpeg", it) }
    }
}
