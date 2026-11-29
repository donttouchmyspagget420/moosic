package com.example.moosic.data

import android.os.Environment
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import org.json.JSONObject

data class OnlineTrack(val id:String,val title:String,val channel:String)

/** Embedded yt-dlp facade. Calls must be made from a worker thread. */
object OnlineClient {
 fun search(query:String):List<OnlineTrack>{
  val request=YoutubeDLRequest("ytsearch10:$query").addOption("--flat-playlist").addOption("--dump-json")
  val output=YoutubeDL.getInstance().execute(request).out
  return output.lineSequence().mapNotNull { line -> runCatching { JSONObject(line) }.getOrNull()?.let { json ->
   val id=json.optString("id"); if(id.isBlank()) null else OnlineTrack(id,json.optString("title","Unknown title"),json.optString("uploader",json.optString("channel","YouTube")))
  } }.toList()
 }
 fun download(id:String):File{
  val destination=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"Moosic").apply{mkdirs()}
  val request=YoutubeDLRequest("https://www.youtube.com/watch?v=$id").addOption("-x").addOption("--audio-format","mp3").addOption("-o",File(destination,"%(title)s.%(ext)s").absolutePath)
  YoutubeDL.getInstance().execute(request,"download-$id")
  return destination
 }
}
