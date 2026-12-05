package com.example.moosic.data

import android.content.ContentResolver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract

object LibraryScanner {
    private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "opus")
    private val videoExtensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "mpeg", "mpg", "ts")

    fun scan(resolver: ContentResolver, tree: Uri): List<Song> =
        scanMedia(resolver, tree, audioExtensions, isVideo = false)

    fun scanVideos(resolver: ContentResolver, tree: Uri): List<Song> =
        scanMedia(resolver, tree, videoExtensions, isVideo = true)

    private fun scanMedia(
        resolver: ContentResolver,
        tree: Uri,
        extensions: Set<String>,
        isVideo: Boolean
    ): List<Song> {
        val result = mutableListOf<Song>()

        fun visit(uri: Uri) {
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val typeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getString(idColumn)
                    val name = cursor.getString(nameColumn)
                    val type = cursor.getString(typeColumn)
                    val child = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                        visit(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id))
                    } else if (name.substringAfterLast('.', "").lowercase() in extensions) {
                        val fileTitle = name.substringBeforeLast('.')
                        val metadata = readMetadata(resolver, child, fileTitle, isVideo)
                        val size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                            cursor.getLong(sizeColumn).coerceAtLeast(0)
                        } else 0L
                        result += Song(
                            uri = child,
                            title = metadata.title,
                            artist = metadata.artist,
                            duration = metadata.duration,
                            sizeBytes = size,
                            isVideo = isVideo
                        )
                    }
                }
            }
        }

        val root = DocumentsContract.getTreeDocumentId(tree)
        visit(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root))
        return result.sortedBy { it.title.lowercase() }
    }

    private fun readMetadata(
        resolver: ContentResolver,
        uri: Uri,
        fileTitle: String,
        isVideo: Boolean
    ): AudioMetadata {
        val retriever = MediaMetadataRetriever()
        val fallbackArtist = if (isVideo) "Video file" else "Local file"
        return try {
            val descriptor = resolver.openFileDescriptor(uri, "r") ?: return AudioMetadata(fileTitle, fallbackArtist)
            descriptor.use {
                retriever.setDataSource(it.fileDescriptor)
                AudioMetadata(
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf(String::isNotBlank) ?: fileTitle,
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf(String::isNotBlank) ?: fallbackArtist,
                    duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.coerceAtLeast(0) ?: 0L
                )
            }
        } catch (_: Exception) {
            AudioMetadata(fileTitle, fallbackArtist)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class AudioMetadata(
        val title: String,
        val artist: String = "Local file",
        val duration: Long = 0
    )
}
