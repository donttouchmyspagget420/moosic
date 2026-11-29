package com.example.moosic

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.moosic.data.LibraryScanner
import com.example.moosic.data.Song
import com.example.moosic.player.PlayerService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
 private val songs=mutableListOf<Song>(); private lateinit var adapter: SongAdapter; private val worker=Executors.newSingleThreadExecutor()
 private val folderPicker=registerForActivityResult(ActivityResultContracts.OpenDocumentTree()){ it?.let(::loadFolder) }
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContentView(R.layout.activity_main)
  ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)){v,i->val s=i.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(s.left,s.top,s.right,s.bottom);i}
  adapter=SongAdapter(songs){ play(it) }; findViewById<RecyclerView>(R.id.songList).apply{layoutManager=LinearLayoutManager(this@MainActivity);adapter=this@MainActivity.adapter}
  findViewById<View>(R.id.pickFolder).setOnClickListener{folderPicker.launch(null)}
  findViewById<View>(R.id.playPause).setOnClickListener{command(PlayerService.ACTION_TOGGLE)};findViewById<View>(R.id.next).setOnClickListener{command(PlayerService.ACTION_NEXT)};findViewById<View>(R.id.previous).setOnClickListener{command(PlayerService.ACTION_PREVIOUS)}
  getSharedPreferences("library",MODE_PRIVATE).getString("tree",null)?.let{loadFolder(Uri.parse(it))}
 }
 private fun loadFolder(uri:Uri){ contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);findViewById<TextView>(R.id.librarySubtitle).text="Scanning your folder…";worker.execute{val found=runCatching{LibraryScanner.scan(contentResolver,uri)}.getOrDefault(emptyList());runOnUiThread{songs.clear();songs.addAll(found);adapter.notifyDataSetChanged();getSharedPreferences("library",MODE_PRIVATE).edit().putString("tree",uri.toString()).apply();findViewById<TextView>(R.id.librarySubtitle).text="${songs.size} tracks in your library"}} }
 private fun play(song:Song){val at=songs.indexOf(song);val i=Intent(this,PlayerService::class.java).setAction(PlayerService.ACTION_PLAY).putStringArrayListExtra(PlayerService.EXTRA_URIS,ArrayList(songs.map{it.uri.toString()})).putStringArrayListExtra(PlayerService.EXTRA_TITLES,ArrayList(songs.map{it.title})).putExtra(PlayerService.EXTRA_INDEX,at);startForegroundService(i)}
 private fun command(action:String){startService(Intent(this,PlayerService::class.java).setAction(action))}
 private val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,i:Intent?){findViewById<TextView>(R.id.nowTitle).text=i?.getStringExtra("title")?:"Nothing playing";findViewById<TextView>(R.id.nowArtist).text=if(i?.getBooleanExtra("playing",false)==true)"Playing in background" else "Paused"}}
 override fun onStart(){super.onStart();registerReceiver(receiver,IntentFilter(PlayerService.ACTION_STATE),Context.RECEIVER_NOT_EXPORTED)}
 override fun onStop(){unregisterReceiver(receiver);super.onStop()}
}
private class SongAdapter(private val items:List<Song>,private val click:(Song)->Unit):RecyclerView.Adapter<SongAdapter.Holder>(){
 class Holder(v:TextView):RecyclerView.ViewHolder(v)
 override fun onCreateViewHolder(p:ViewGroup,t:Int)=Holder(TextView(p.context).apply{setTextColor(resources.getColor(R.color.text_primary,null));textSize=16f;setPadding(16,22,16,22);layoutParams=RecyclerView.LayoutParams(-1,-2)})
 override fun getItemCount()=items.size
 override fun onBindViewHolder(h:Holder,p:Int){(h.itemView as TextView).text=items[p].title;h.itemView.setOnClickListener{click(items[p])}}
}
