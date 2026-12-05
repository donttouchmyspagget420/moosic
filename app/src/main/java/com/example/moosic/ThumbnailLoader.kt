package com.example.moosic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

internal object ThumbnailLoader {
    private val executor = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun bind(image: ImageView, imageUrl: String?, placeholder: Int) {
        image.tag = imageUrl
        if (imageUrl.isNullOrBlank()) {
            showPlaceholder(image, placeholder)
            return
        }

        cache.get(imageUrl)?.let {
            showBitmap(image, it)
            return
        }

        showPlaceholder(image, placeholder)
        executor.execute {
            val bitmap = runCatching { download(imageUrl) }.getOrNull()
            if (bitmap != null) cache.put(imageUrl, bitmap)
            image.post {
                if (image.tag == imageUrl) {
                    if (bitmap == null) showPlaceholder(image, placeholder) else showBitmap(image, bitmap)
                }
            }
        }
    }

    private fun showPlaceholder(image: ImageView, resource: Int) {
        val padding = (14 * image.resources.displayMetrics.density).toInt()
        image.setPadding(padding, padding, padding, padding)
        image.setColorFilter(image.resources.getColor(R.color.purple, null))
        image.setImageResource(resource)
    }

    private fun showBitmap(image: ImageView, bitmap: Bitmap) {
        image.setPadding(0, 0, 0, 0)
        image.clearColorFilter()
        image.setImageBitmap(bitmap)
    }

    private fun download(imageUrl: String): Bitmap? {
        val connection = URL(imageUrl).openConnection() as? HttpURLConnection ?: return null
        return try {
            connection.connectTimeout = 4_000
            connection.readTimeout = 4_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Mozilla/5.0")
            connection.inputStream.use { input ->
                val original = BitmapFactory.decodeStream(input) ?: return null
                val preview = Bitmap.createScaledBitmap(original, 160, 90, true)
                if (preview !== original) original.recycle()
                preview
            }
        } finally {
            connection.disconnect()
        }
    }
}
