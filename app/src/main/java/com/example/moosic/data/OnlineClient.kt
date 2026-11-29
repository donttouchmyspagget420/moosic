package com.example.moosic.data

import android.os.Environment
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
 fun download(context:Context,tree:Uri,id:String):String{
  val destination=File(context.getExternalFilesDir("downloads"),"yt-dlp").apply{mkdirs()}
  val started=System.currentTimeMillis()
  val request=YoutubeDLRequest("https://www.youtube.com/watch?v=$id").addOption("-x").addOption("--audio-format","mp3").addOption("-o",File(destination,"%(title)s.%(ext)s").absolutePath)
  YoutubeDL.getInstance().execute(request,"download-$id")
  val source=destination.listFiles()?.filter{it.isFile&&it.lastModified()>=started-2_000}?.maxByOrNull{it.lastModified()} ?: error("yt-dlp finished without an audio file")
  val target=DocumentsContract.createDocument(context.contentResolver,tree,"audio/mpeg",source.name) ?: error("Could not create destination file")
  context.contentResolver.openOutputStream(target)?.use{out->source.inputStream().use{it.copyTo(out)}} ?: error("Could not write destination file")
  source.delete();return source.name
 }
}
