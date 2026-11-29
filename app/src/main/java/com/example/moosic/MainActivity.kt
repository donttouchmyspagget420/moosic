package com.example.moosic

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.EditText
import android.widget.Toast
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.moosic.data.LibraryScanner
import com.example.moosic.data.Song
import com.example.moosic.data.PlaylistStore
import com.example.moosic.data.OnlineClient
import com.example.moosic.player.PlayerService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
 private val songs=mutableListOf<Song>(); private val library=mutableListOf<Song>(); private lateinit var adapter: SongAdapter; private val worker=Executors.newSingleThreadExecutor(); private lateinit var playlists:PlaylistStore; private var onlineMode=false
 private val folderPicker=registerForActivityResult(ActivityResultContracts.OpenDocumentTree()){ it?.let(::loadFolder) }
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContentView(R.layout.activity_main)
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7)
  ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)){v,i->val s=i.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(s.left,s.top,s.right,s.bottom);i}
  playlists=PlaylistStore(this);adapter=SongAdapter(songs,{ play(it) }){addToPlaylist(it)}; findViewById<RecyclerView>(R.id.songList).apply{layoutManager=LinearLayoutManager(this@MainActivity);adapter=this@MainActivity.adapter}
  findViewById<View>(R.id.pickFolder).setOnClickListener{folderPicker.launch(null)}
  findViewById<View>(R.id.playPause).setOnClickListener{command(PlayerService.ACTION_TOGGLE)};findViewById<View>(R.id.next).setOnClickListener{command(PlayerService.ACTION_NEXT)};findViewById<View>(R.id.previous).setOnClickListener{command(PlayerService.ACTION_PREVIOUS)}
  findViewById<View>(R.id.shuffle).setOnClickListener{if(songs.isNotEmpty()){songs.shuffle();adapter.notifyDataSetChanged();play(songs.first())}}
  findViewById<View>(R.id.tabLibrary).setOnClickListener{onlineMode=false;songs.clear();songs.addAll(library);adapter.notifyDataSetChanged();findViewById<TextView>(R.id.librarySubtitle).text="${library.size} tracks in your library"};findViewById<View>(R.id.tabPlaylists).setOnClickListener{showPlaylistPicker()};findViewById<View>(R.id.tabOnline).setOnClickListener{onlineMode=true;findViewById<TextView>(R.id.librarySubtitle).text="Online search — enter a query and tap search"};findViewById<View>(R.id.tabOnline).setOnLongClickListener{configureEndpoint();true}
  findViewById<EditText>(R.id.search).setOnEditorActionListener{v,id,_->if(id==EditorInfo.IME_ACTION_SEARCH||id==EditorInfo.IME_ACTION_DONE){if(onlineMode)searchOnline(v.text.toString())else filterLibrary(v.text.toString());true}else false}
  getSharedPreferences("library",MODE_PRIVATE).getString("tree",null)?.let{loadFolder(Uri.parse(it))}
 }
 private fun loadFolder(uri:Uri){ contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);findViewById<TextView>(R.id.librarySubtitle).text="Scanning your folder…";worker.execute{val found=runCatching{LibraryScanner.scan(contentResolver,uri)}.getOrDefault(emptyList());runOnUiThread{library.clear();library.addAll(found);songs.clear();songs.addAll(found);adapter.notifyDataSetChanged();getSharedPreferences("library",MODE_PRIVATE).edit().putString("tree",uri.toString()).apply();findViewById<TextView>(R.id.librarySubtitle).text="${songs.size} tracks in your library"}} }
 private fun play(song:Song){if(song.uri.scheme=="youtube"){downloadOnline(song);return};val at=songs.indexOf(song);val i=Intent(this,PlayerService::class.java).setAction(PlayerService.ACTION_PLAY).putStringArrayListExtra(PlayerService.EXTRA_URIS,ArrayList(songs.map{it.uri.toString()})).putStringArrayListExtra(PlayerService.EXTRA_TITLES,ArrayList(songs.map{it.title})).putExtra(PlayerService.EXTRA_INDEX,at);startForegroundService(i)}
 private fun filterLibrary(q:String){songs.clear();songs.addAll(library.filter{it.title.contains(q,true)||it.artist.contains(q,true)});adapter.notifyDataSetChanged();findViewById<TextView>(R.id.librarySubtitle).text="${songs.size} matching tracks (clear query to browse)"}
 private fun endpoint()=getSharedPreferences("online",MODE_PRIVATE).getString("endpoint","http://10.0.2.2:8080")!!
 private fun configureEndpoint(){val input=EditText(this);input.setText(endpoint());input.hint="http://computer-ip:8080";AlertDialog.Builder(this).setTitle("yt-dlp bridge address").setMessage("Run tools/yt_dlp_bridge.py on your computer. Long press Online to change this later.").setView(input).setPositiveButton("Save"){_,_->getSharedPreferences("online",MODE_PRIVATE).edit().putString("endpoint",input.text.toString()).apply()}.setNegativeButton("Cancel",null).show()}
 private fun searchOnline(q:String){if(q.isBlank())return;findViewById<TextView>(R.id.librarySubtitle).text="Searching YouTube…";worker.execute{val results=runCatching{OnlineClient.search(endpoint(),q)};runOnUiThread{results.onSuccess{found->songs.clear();songs.addAll(found.map{Song(android.net.Uri.parse("youtube:${it.id}"),it.title,it.channel)});adapter.notifyDataSetChanged();findViewById<TextView>(R.id.librarySubtitle).text="${found.size} YouTube results — tap to download"}.onFailure{findViewById<TextView>(R.id.librarySubtitle).text="Could not reach yt-dlp bridge: ${it.message}"}}}}
 private fun downloadOnline(song:Song){Toast.makeText(this,"Sending download request…",Toast.LENGTH_SHORT).show();worker.execute{val result=runCatching{OnlineClient.download(endpoint(),song.uri.schemeSpecificPart)};runOnUiThread{Toast.makeText(this,if(result.isSuccess)"Download queued. Rescan your music folder when it finishes." else "Download failed: ${result.exceptionOrNull()?.message}",Toast.LENGTH_LONG).show()}}}
 private fun addToPlaylist(song:Song){val input=EditText(this);input.hint="Playlist name";AlertDialog.Builder(this).setTitle("Add ${song.title}").setView(input).setPositiveButton("Save"){_,_->playlists.add(input.text.toString(),song)}.setNegativeButton("Cancel",null).show()}
 private fun showPlaylistPicker(){val names=playlists.names();if(names.isEmpty()){AlertDialog.Builder(this).setMessage("Long press any song to create a playlist and add it.").setPositiveButton("OK",null).show()}else AlertDialog.Builder(this).setTitle("Playlists").setItems(names.toTypedArray()){_,which->val tracks=playlists.songs(names[which],library);if(tracks.isNotEmpty()){songs.clear();songs.addAll(tracks);adapter.notifyDataSetChanged();play(tracks.first())}}.show()}
 private fun command(action:String){startService(Intent(this,PlayerService::class.java).setAction(action))}
 private val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,i:Intent?){findViewById<TextView>(R.id.nowTitle).text=i?.getStringExtra("title")?:"Nothing playing";findViewById<TextView>(R.id.nowArtist).text=if(i?.getBooleanExtra("playing",false)==true)"Playing in background" else "Paused"}}
 override fun onStart(){super.onStart();registerReceiver(receiver,IntentFilter(PlayerService.ACTION_STATE),Context.RECEIVER_NOT_EXPORTED)}
 override fun onStop(){unregisterReceiver(receiver);super.onStop()}
}
private class SongAdapter(private val items:List<Song>,private val click:(Song)->Unit,private val longClick:(Song)->Unit):RecyclerView.Adapter<SongAdapter.Holder>(){
 class Holder(v:TextView):RecyclerView.ViewHolder(v)
 override fun onCreateViewHolder(p:ViewGroup,t:Int)=Holder(TextView(p.context).apply{setTextColor(resources.getColor(R.color.text_primary,null));textSize=16f;setPadding(16,22,16,22);layoutParams=RecyclerView.LayoutParams(-1,-2)})
 override fun getItemCount()=items.size
 override fun onBindViewHolder(h:Holder,p:Int){(h.itemView as TextView).text=items[p].title;h.itemView.setOnClickListener{click(items[p])};h.itemView.setOnLongClickListener{longClick(items[p]);true}}
}
