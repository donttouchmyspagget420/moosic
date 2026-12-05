package com.example.moosic.data

import android.net.Uri

data class Song(
    val uri: Uri,
    val title: String,
    val artist: String = "Local file",
    val duration: Long = 0,
    val sizeBytes: Long = 0,
    val isVideo: Boolean = false,
    val thumbnailUrl: String? = null,
    val sizeIsApproximate: Boolean = false,
    val showSize: Boolean = true
)
