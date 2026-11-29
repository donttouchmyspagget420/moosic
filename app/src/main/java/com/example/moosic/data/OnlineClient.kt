package com.example.moosic.data

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

data class OnlineTrack(val id:String,val title:String,val channel:String)
object OnlineClient {
 private fun request(url:String):String{val c=URL(url).openConnection() as HttpURLConnection;c.connectTimeout=8000;c.readTimeout=15000;return c.inputStream.bufferedReader().use{it.readText()}}
 fun search(endpoint:String,query:String):List<OnlineTrack>{val a=JSONArray(request("${endpoint.trimEnd('/')}/search?q=${URLEncoder.encode(query,"UTF-8")}"));return List(a.length()){n->a.getJSONObject(n).let{OnlineTrack(it.getString("id"),it.getString("title"),it.optString("channel","YouTube"))}}}
 fun download(endpoint:String,id:String){request("${endpoint.trimEnd('/')}/download?id=${URLEncoder.encode(id,"UTF-8")}")}
}
