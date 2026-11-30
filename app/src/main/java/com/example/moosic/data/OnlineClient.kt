package com.example.moosic.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import org.json.JSONObject

data class OnlineTrack(
    val id: String,
    val title: String,
    val channel: String,
    val url: String,
    val durationMillis: Long = 0,
    val sizeBytes: Long = 0
)

/** Embedded yt-dlp facade. Calls must be made from a worker thread. */
object OnlineClient {
    private const val TAG = "OnlineClient"
    private const val UPDATE_PREFERENCES = "youtubedl-android"
    private const val UPDATE_VERSION_KEY = "dlpVersion"
    private val youtubeDlLock = Any()
    private var runtimeReady = false

    fun search(context: Context, query: String, includeNonMusic: Boolean = false): List<OnlineTrack> =
        synchronized(youtubeDlLock) {
            updateRuntimeIfNeeded(context)
            val searchUrl = if (includeNonMusic) {
                "https://www.youtube.com/results?search_query=${Uri.encode(query.trim())}"
            } else {
                "https://music.youtube.com/search?q=${Uri.encode(query.trim())}#songs"
            }
            val request = YoutubeDLRequest(searchUrl)
                .addOption("--flat-playlist")
                .addOption("--playlist-end", "10")
                .addOption("--dump-json")
            val output = YoutubeDL.getInstance().execute(request).out

            output.lineSequence().mapNotNull { line ->
                runCatching { JSONObject(line) }.getOrNull()?.let { json ->
                    val id = json.optString("id")
                    if (id.isBlank()) null else {
                        val url = json.optString("webpage_url").takeIf(String::isNotBlank)
                            ?: "https://www.youtube.com/watch?v=$id"
                        OnlineTrack(
                            id = id,
                            title = json.optString("title", "Unknown title"),
                            channel = json.optString("uploader", json.optString("channel", "YouTube")),
                            url = url,
                            durationMillis = (json.optDouble("duration", 0.0).takeIf { it.isFinite() && it > 0 }
                                ?.times(1000)?.toLong()) ?: 0L,
                            sizeBytes = json.optLong("filesize_approx", 0L).coerceAtLeast(0)
                        )
                    }
                }
            }.toList()
        }

    fun download(
        context: Context,
        tree: Uri,
        input: String,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): String = synchronized(youtubeDlLock) {
        updateRuntimeIfNeeded(context)
        val url = normalizeVideoUrl(input)
        val workDirectory = File(context.getExternalFilesDir("downloads") ?: context.filesDir,
            "yt-dlp-${UUID.randomUUID()}").apply {
            check(mkdirs() || isDirectory) { "Could not prepare a temporary download folder" }
        }
        val outputTemplate = File(workDirectory, "%(title).160B-%(id)s.%(ext)s").absolutePath

        try {
            val request = YoutubeDLRequest(url)
                .addOption("--no-playlist")
                .addOption("--no-mtime")
                .addOption("-x")
                .addOption("--audio-format", "mp3")
                .addOption("-o", outputTemplate)
            YoutubeDL.getInstance().execute(request, "download-${UUID.randomUUID()}") { progress, _, line ->
                onProgress(progress.toInt().coerceIn(0, 100), line)
            }

            val source = workDirectory.listFiles()
                ?.filter { it.isFile && it.extension.equals("mp3", ignoreCase = true) }
                ?.maxByOrNull(File::lastModified)
                ?: error("yt-dlp finished without producing an MP3 file")
            val rootDocument = DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree)
            )
            val target = DocumentsContract.createDocument(
                context.contentResolver,
                rootDocument,
                "audio/mpeg",
                source.name
            ) ?: error("Could not create a file in the selected music folder")

            context.contentResolver.openOutputStream(target, "w")?.use { output ->
                source.inputStream().use { inputStream -> inputStream.copyTo(output) }
            } ?: error("Could not write the downloaded track")

            source.name
        } finally {
            workDirectory.listFiles()?.forEach(File::delete)
            workDirectory.delete()
        }
    }

    private fun updateRuntimeIfNeeded(context: Context) {
        if (runtimeReady) return
        val appContext = context.applicationContext
        val installedVersion = readRuntimeVersion()
        val storedVersion = YoutubeDL.getInstance().version(appContext)

        // The updater trusts this preference. Repair it if app data was restored without the binary.
        if (storedVersion != null && storedVersion != installedVersion) {
            val repaired = appContext.getSharedPreferences(UPDATE_PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putString(UPDATE_VERSION_KEY, installedVersion)
                .commit()
            check(repaired) { "Could not refresh the saved yt-dlp version" }
        }

        var lastError: Exception? = null
        repeat(2) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    appContext,
                    YoutubeDL.UpdateChannel.STABLE
                )
                val updatedVersion = readRuntimeVersion()
                val recordedVersion = YoutubeDL.getInstance().version(appContext)
                check(updatedVersion == recordedVersion) {
                    "yt-dlp update did not replace the installed $installedVersion runtime"
                }
                runtimeReady = true
                Log.i(TAG, "yt-dlp stable update check finished: $status ($updatedVersion)")
                return
            } catch (error: Exception) {
                lastError = error
            }
        }

        val message = "Could not update yt-dlp from $installedVersion. Check your connection and retry. " +
            (lastError?.message ?: "Unknown update error")
        Log.e(TAG, message, lastError)
        throw IllegalStateException(message, lastError)
    }

    private fun readRuntimeVersion(): String {
        val version = YoutubeDL.getInstance().execute(YoutubeDLRequest("--version")).out.trim()
        check(version.isNotEmpty()) { "yt-dlp did not report its installed version" }
        return version
    }

    private fun normalizeVideoUrl(input: String): String {
        val value = input.trim()
        require(value.isNotEmpty()) { "No video URL was provided" }

        val candidate = when {
            value.startsWith("youtube:", ignoreCase = true) -> value.substringAfter(':')
            value.matches(Regex("[A-Za-z0-9_-]{6,}")) -> value
            else -> null
        }
        if (candidate != null) {
            require(candidate.matches(Regex("[A-Za-z0-9_-]{6,}"))) { "Invalid YouTube video ID" }
            return "https://www.youtube.com/watch?v=$candidate"
        }

        val uri = Uri.parse(value)
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme == "https" && (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be")) {
            "Unsupported video URL: $value"
        }

        val videoId = when {
            host == "youtu.be" -> uri.lastPathSegment
            uri.path == "/watch" -> uri.getQueryParameter("v")
            uri.path?.startsWith("/shorts/") == true -> uri.pathSegments.getOrNull(1)
            uri.path?.startsWith("/live/") == true -> uri.pathSegments.getOrNull(1)
            else -> null
        }
        require(!videoId.isNullOrBlank() && videoId.matches(Regex("[A-Za-z0-9_-]{6,}"))) {
            "The YouTube URL does not contain a valid video ID"
        }
        return "https://www.youtube.com/watch?v=$videoId"
    }
}
