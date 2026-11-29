package com.example.moosic.data

import android.content.Context
import android.net.Uri

class PlaylistStore(context: Context) {
 private val prefs=context.getSharedPreferences("playlists",Context.MODE_PRIVATE)
 fun names()=prefs.getString("names","")!!.split("\n").filter{it.isNotBlank()}
 fun create(name:String){if(name.isNotBlank()&&!names().contains(name))prefs.edit().putString("names",(names()+name).joinToString("\n")).apply()}
 fun add(name:String,song:Song){create(name);val old=prefs.getString("items:$name","")!!.split("\n").filter{it.isNotBlank()};if(song.uri.toString() !in old)prefs.edit().putString("items:$name",(old+song.uri).joinToString("\n")).apply()}
 fun songs(name:String,library:List<Song>):List<Song>{val uris=prefs.getString("items:$name","")!!.split("\n");return uris.mapNotNull{u->library.find{it.uri==Uri.parse(u)}}}
}
