package com.example.moosic.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import org.json.JSONObject

data class OnlineTrack(
    val id: String,
    val title: String,
    val channel: String,
    val url: String,
    val durationMillis: Long = 0,
    val sizeBytes: Long = 0,
    val thumbnailUrl: String? = null
)

/** Embedded yt-dlp facade. Calls must be made from a worker thread. */
object OnlineClient {
    private const val TAG = "OnlineClient"
    private const val UPDATE_PREFERENCES = "youtubedl-android"
    private const val UPDATE_VERSION_KEY = "dlpVersion"
    private const val UPDATE_ATTEMPT_KEY = "dlpLastUpdateAttempt"
    private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val MAX_RUNTIME_AGE_DAYS = 90L
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    private val youtubeDlLock = Any()
    private var runtimeReady = false

    fun search(
        context: Context,
        query: String,
        includeNonMusic: Boolean = false,
        videosOnly: Boolean = false
    ): List<OnlineTrack> =
        synchronized(youtubeDlLock) {
            updateRuntimeIfNeeded(context)
            val searchUrl = if (includeNonMusic) {
                "https://www.youtube.com/results?search_query=${Uri.encode(query.trim())}"
            } else {
                "https://music.youtube.com/search?q=${Uri.encode(query.trim())}#songs"
            }
            val musicOnly = !includeNonMusic && !videosOnly
            val musicTracks = parseSearchResults(
                executeFlatSearch(searchUrl, resultLimit = 10),
                videosOnly = videosOnly,
                preferMusicArtist = musicOnly
            )
            if (!musicOnly || musicTracks.isEmpty()) return@synchronized musicTracks

            // Music search's flat entries only contain title and ID. Enrich their metadata
            // from a flat YouTube search instead of extracting formats for every song.
            val metadataTracks = parseSearchResults(
                executeFlatSearch("ytsearch20:${query.trim()}", resultLimit = 20),
                videosOnly = false,
                preferMusicArtist = false
            ).associateBy(OnlineTrack::id)
            musicTracks.map { track ->
                val metadata = metadataTracks[track.id] ?: return@map track
                track.copy(
                    channel = metadata.channel,
                    durationMillis = metadata.durationMillis,
                    thumbnailUrl = metadata.thumbnailUrl ?: track.thumbnailUrl
                )
            }
        }

    private fun executeFlatSearch(url: String, resultLimit: Int): String {
        val request = YoutubeDLRequest(url)
            .addOption("--flat-playlist")
            .addOption("--playlist-end", resultLimit.toString())
            .addOption("--socket-timeout", "10")
            .addOption("--retries", "1")
            .addOption("--extractor-retries", "1")
            .addOption("--no-check-formats")
            .addOption("--dump-json")
        return YoutubeDL.getInstance().execute(request).out
    }

    private fun parseSearchResults(
        output: String,
        videosOnly: Boolean,
        preferMusicArtist: Boolean
    ): List<OnlineTrack> = output.lineSequence().mapNotNull { line ->
        runCatching { JSONObject(line) }.getOrNull()?.let { json ->
            val id = json.optString("id")
            if (id.isBlank()) null else {
                val url = json.optString("webpage_url").takeIf(String::isNotBlank)
                    ?: "https://www.youtube.com/watch?v=$id"
                OnlineTrack(
                    id = id,
                    title = json.optString("title", "Unknown title"),
                    channel = trackAuthor(json, preferMusicArtist),
                    url = url,
                    durationMillis = durationMillis(json),
                    sizeBytes = approximateFileSize(json, videoDownload = videosOnly),
                    thumbnailUrl = thumbnailUrl(json, id)
                )
            }
        }
    }.toList()

    fun download(
        context: Context,
        tree: Uri,
        input: String,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): String = downloadMedia(context, tree, input, false, onProgress)

    fun downloadVideo(
        context: Context,
        tree: Uri,
        input: String,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): String = downloadMedia(context, tree, input, true, onProgress)

    private fun downloadMedia(
        context: Context,
        tree: Uri,
        input: String,
        isVideo: Boolean,
        onProgress: (Int, String) -> Unit
    ): String = synchronized(youtubeDlLock) {
        updateRuntimeIfNeeded(context)
        val url = normalizeVideoUrl(input)
        val workDirectory = File(
            context.getExternalFilesDir("downloads") ?: context.filesDir,
            "yt-dlp-${UUID.randomUUID()}"
        ).apply {
            check(mkdirs() || isDirectory) { "Could not prepare a temporary download folder" }
        }
        val outputTemplate = File(workDirectory, "%(title).160B-%(id)s.%(ext)s").absolutePath

        try {
            val request = YoutubeDLRequest(url)
                .addOption("--no-playlist")
                .addOption("--no-mtime")
                .addOption("-o", outputTemplate)
            if (isVideo) {
                request.addOption(
                    "-f",
                    "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
                ).addOption("--merge-output-format", "mp4")
            } else {
                request.addOption("-x").addOption("--audio-format", "mp3")
            }
            YoutubeDL.getInstance().execute(request, "download-${UUID.randomUUID()}") { progress, _, line ->
                onProgress(progress.toInt().coerceIn(0, 100), line)
            }

            val source = workDirectory.listFiles()
                ?.filter {
                    it.isFile && if (isVideo) {
                        it.extension.lowercase(Locale.ROOT) in videoExtensions
                    } else {
                        it.extension.equals("mp3", ignoreCase = true)
                    }
                }
                ?.maxByOrNull(File::lastModified)
                ?: error(if (isVideo) {
                    "yt-dlp finished without producing a supported video file"
                } else {
                    "yt-dlp finished without producing an MP3 file"
                })
            val rootDocument = DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree)
            )
            val target = DocumentsContract.createDocument(
                context.contentResolver,
                rootDocument,
                if (isVideo) videoMimeType(source.extension) else "audio/mpeg",
                source.name
            ) ?: error(if (isVideo) {
                "Could not create a file in the selected video folder"
            } else {
                "Could not create a file in the selected music folder"
            })

            context.contentResolver.openOutputStream(target, "w")?.use { output ->
                source.inputStream().use { inputStream -> inputStream.copyTo(output) }
            } ?: error(if (isVideo) "Could not write the downloaded video" else "Could not write the downloaded track")

            source.name
        } finally {
            workDirectory.listFiles()?.forEach(File::delete)
            workDirectory.delete()
        }
    }

    private val videoExtensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "mpeg", "mpg", "ts")

    private fun videoMimeType(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "3gp" -> "video/3gpp"
        else -> "video/mp4"
    }

    private fun trackAuthor(info: JSONObject, preferMusicArtist: Boolean): String {
        val keys = if (preferMusicArtist) {
            listOf("artist", "artists", "channel", "uploader", "creator", "creators")
        } else {
            listOf("channel", "uploader", "creator", "creators", "artist", "artists")
        }
        return keys.firstNotNullOfOrNull { key -> metadataText(info.opt(key)) } ?: "YouTube"
    }

    private fun metadataText(value: Any?): String? = when (value) {
        is String -> value.trim().takeIf { it.isNotEmpty() && it != "null" }
        is org.json.JSONArray -> (0 until value.length())
            .mapNotNull { index -> metadataText(value.opt(index)) }
            .joinToString(", ")
            .takeIf(String::isNotBlank)
        is JSONObject -> sequenceOf("name", "text")
            .mapNotNull { key -> value.optString(key).takeIf { it.isNotBlank() && it != "null" } }
            .firstOrNull()
        else -> null
    }

    private fun durationMillis(info: JSONObject): Long {
        val numericSeconds = sequenceOf("duration", "durationSeconds", "lengthSeconds")
            .mapNotNull { key -> info.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 } }
            .firstOrNull()
        val seconds = numericSeconds ?: sequenceOf("duration_string", "durationString")
            .mapNotNull { key -> parseDurationSeconds(info.optString(key)) }
            .firstOrNull()
            ?: return 0L
        return (seconds * 1000.0).toLong()
    }

    private fun parseDurationSeconds(value: String): Double? {
        val parts = value.trim().split(':')
        if (parts.size !in 2..3) return null
        val values = parts.map { it.toDoubleOrNull() ?: return null }
        if (values.any { it < 0.0 || !it.isFinite() }) return null
        return values.fold(0.0) { total, part -> total * 60.0 + part }
    }

    private fun approximateFileSize(info: JSONObject, videoDownload: Boolean): Long {
        val formats = info.optJSONArray("formats")
        val formatCount = formats?.length() ?: 0
        fun formatSize(index: Int): Long {
            val format = formats?.optJSONObject(index) ?: return 0L
            return sequenceOf("filesize_approx", "filesize")
                .map { format.optLong(it, 0L) }
                .firstOrNull { it > 0L } ?: 0L
        }
        fun codec(formatIndex: Int, key: String): String =
            formats?.optJSONObject(formatIndex)?.optString(key)
                ?.takeUnless { it == "null" }
                .orEmpty()

        if (!videoDownload) {
            var bestAudioSize = 0L
            var bestAudioBitrate = 0.0
            for (index in 0 until formatCount) {
                val audioCodec = codec(index, "acodec")
                if (audioCodec.isBlank() || audioCodec == "none") continue
                val videoCodec = codec(index, "vcodec")
                val format = formats?.optJSONObject(index) ?: continue
                if (videoCodec.isBlank() || videoCodec == "none") {
                    bestAudioSize = maxOf(bestAudioSize, formatSize(index))
                    bestAudioBitrate = maxOf(bestAudioBitrate, format.optDouble("tbr", 0.0))
                } else {
                    bestAudioBitrate = maxOf(bestAudioBitrate, format.optDouble("abr", 0.0))
                }
            }
            if (bestAudioSize > 0L) return bestAudioSize
            val durationSeconds = info.optDouble("duration", 0.0)
            if (durationSeconds > 0.0 && bestAudioBitrate > 0.0) {
                return (durationSeconds * bestAudioBitrate * 125.0).toLong()
            }
            return sequenceOf("filesize_approx", "filesize")
                .map { info.optLong(it, 0L) }
                .firstOrNull { it > 0L } ?: 0L
        }

        val directSize = sequenceOf("filesize_approx", "filesize")
            .map { info.optLong(it, 0L) }
            .firstOrNull { it > 0L }
        if (directSize != null) return directSize

        var bestCombined = 0L
        var bestVideo = 0L
        var bestAudio = 0L
        for (index in 0 until formatCount) {
            val size = formatSize(index)
            if (size <= 0L) continue
            val format = formats?.optJSONObject(index) ?: continue
            val videoCodec = codec(index, "vcodec")
            val audioCodec = codec(index, "acodec")
            if (videoCodec.isNotBlank() && videoCodec != "none") {
                if (audioCodec.isNotBlank() && audioCodec != "none") {
                    bestCombined = maxOf(bestCombined, size)
                } else if (format.optString("ext") == "mp4") {
                    bestVideo = maxOf(bestVideo, size)
                }
            } else if (audioCodec.isNotBlank() && audioCodec != "none" && format.optString("ext") == "m4a") {
                bestAudio = maxOf(bestAudio, size)
            }
        }
        if (bestCombined > 0L) return bestCombined
        return if (bestVideo > 0L && bestAudio > 0L) bestVideo + bestAudio else 0L
    }

    private fun thumbnailUrl(info: JSONObject, videoId: String): String? {
        info.optString("thumbnail").takeIf { it.isNotBlank() && it != "null" }?.let { return it }
        val thumbnails = info.optJSONArray("thumbnails") ?: return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return (0 until thumbnails.length())
            .mapNotNull { thumbnails.optJSONObject(it) }
            .maxByOrNull { it.optInt("width", 0) * it.optInt("height", 0) }
            ?.optString("url")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    }

    private fun updateRuntimeIfNeeded(context: Context) {
        if (runtimeReady) return
        val appContext = context.applicationContext
        val installedVersion = readRuntimeVersion()
        val storedVersion = YoutubeDL.getInstance().version(appContext)
        val updatePreferences = appContext.getSharedPreferences(UPDATE_PREFERENCES, Context.MODE_PRIVATE)

        // The updater trusts this preference. Reconcile it with the actual bundled/installed binary.
        if (storedVersion != installedVersion) {
            val repaired = updatePreferences
                .edit()
                .putString(UPDATE_VERSION_KEY, installedVersion)
                .commit()
            check(repaired) { "Could not refresh the saved yt-dlp version" }
        }

        val now = System.currentTimeMillis()
        val ageDays = runtimeAgeDays(installedVersion)
        val runtimeIsRecent = ageDays != null && ageDays <= MAX_RUNTIME_AGE_DAYS
        val lastAttempt = updatePreferences.getLong(UPDATE_ATTEMPT_KEY, 0L)
        if (runtimeIsRecent && now >= lastAttempt && now - lastAttempt < UPDATE_CHECK_INTERVAL_MS) {
            runtimeReady = true
            Log.i(TAG, "Skipping yt-dlp update check; $installedVersion was checked within the last 24 hours")
            return
        }

        updatePreferences.edit().putLong(UPDATE_ATTEMPT_KEY, now).apply()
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
        } catch (error: Exception) {
            if (runtimeIsRecent) {
                runtimeReady = true
                Log.w(
                    TAG,
                    "yt-dlp update check failed; continuing with recent runtime $installedVersion " +
                        "($ageDays days old): ${describeError(error)}",
                    error
                )
                return
            }

            val ageDescription = ageDays?.let { "$it days old" } ?: "age could not be determined"
            val message = "Could not update yt-dlp from $installedVersion; the installed runtime is " +
                "$ageDescription (maximum allowed is $MAX_RUNTIME_AGE_DAYS days). ${describeError(error)}"
            Log.e(TAG, message, error)
            throw IllegalStateException(message, error)
        }
    }

    private fun runtimeAgeDays(version: String): Long? {
        val dateText = Regex("^\\d{4}\\.\\d{2}\\.\\d{2}").find(version)?.value ?: return null
        val parser = SimpleDateFormat("yyyy.MM.dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val position = ParsePosition(0)
        val releaseDate = parser.parse(dateText, position)?.time ?: return null
        if (position.index != dateText.length) return null
        return ((System.currentTimeMillis() - releaseDate).coerceAtLeast(0L) / MILLIS_PER_DAY)
    }

    private fun describeError(error: Throwable): String {
        val messages = mutableListOf<String>()
        val seen = mutableSetOf<Throwable>()
        var current: Throwable? = error
        while (current != null && seen.add(current)) {
            current.message?.takeIf(String::isNotBlank)?.let { messages.add(it) }
            current = current.cause
        }
        return messages.distinct().joinToString(" → ").ifBlank { error.javaClass.simpleName }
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
