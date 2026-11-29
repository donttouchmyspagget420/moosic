package com.example.moosic.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

object LibraryScanner {
    private val extensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "opus")
    fun scan(resolver: ContentResolver, tree: Uri): List<Song> {
        val result = mutableListOf<Song>()
        fun visit(uri: Uri) {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val typeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val id = cursor.getString(idCol); val name = cursor.getString(nameCol); val type = cursor.getString(typeCol)
                    val child = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    if (type == DocumentsContract.Document.MIME_TYPE_DIR) visit(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id))
                    else if (name.substringAfterLast('.', "").lowercase() in extensions) result += Song(child, name.substringBeforeLast('.'))
                }
            }
        }
        val root = DocumentsContract.getTreeDocumentId(tree)
        visit(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root))
        return result.sortedBy { it.title.lowercase() }
    }
}
