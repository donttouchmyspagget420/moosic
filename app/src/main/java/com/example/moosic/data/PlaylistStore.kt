package com.example.moosic.data

import android.content.Context
import android.net.Uri

class PlaylistStore(context: Context, preferenceName: String = "playlists") {
    private val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)

    fun names(): List<String> = prefs.getString("names", "").orEmpty()
        .split("\n")
        .filter(String::isNotBlank)

    fun create(name: String) {
        if (name.isNotBlank() && name !in names()) {
            prefs.edit().putString("names", (names() + name).joinToString("\n")).apply()
        }
    }

    fun add(name: String, song: Song) {
        create(name)
        val old = prefs.getString("items:$name", "").orEmpty()
            .split("\n")
            .filter(String::isNotBlank)
        val uri = song.uri.toString()
        if (uri !in old) prefs.edit().putString("items:$name", (old + uri).joinToString("\n")).apply()
    }

    fun songs(name: String, library: List<Song>): List<Song> {
        val uris = prefs.getString("items:$name", "").orEmpty().split("\n")
        return uris.mapNotNull { uri -> library.find { it.uri == Uri.parse(uri) } }
    }
}
