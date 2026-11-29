package com.example.moosic.data

import android.os.Environment
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

data class OnlineTrack(val id:String,val title:String,val channel:String)

/** Embedded yt-dlp facade. Calls must be made from a worker thread. */
object OnlineClient {
 fun search(query:String):List<OnlineTrack>{
  val request=YoutubeDLRequest("ytsearch10:$query").addOption("--flat-playlist").addOption("--print", "%(id)s\\t%(title)s\\t%(uploader)s")
  return YoutubeDL.getInstance().execute(request).out.lineSequence().mapNotNull { line -> line.split('\t',limit=3).takeIf{it.size==3}?.let{OnlineTrack(it[0],it[1],it[2])} }.toList()
 }
 fun download(id:String):File{
  val destination=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"Moosic").apply{mkdirs()}
  val request=YoutubeDLRequest("https://www.youtube.com/watch?v=$id").addOption("-x").addOption("--audio-format","mp3").addOption("-o",File(destination,"%(title)s.%(ext)s").absolutePath)
  YoutubeDL.getInstance().execute(request,"download-$id")
  return destination
 }
}
