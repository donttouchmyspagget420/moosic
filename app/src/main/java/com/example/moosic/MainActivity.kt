package com.example.moosic

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.moosic.data.LibraryScanner
import com.example.moosic.data.OnlineClient
import com.example.moosic.data.PlaylistStore
import com.example.moosic.data.Song
import com.example.moosic.player.PlayerService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
 private val library=mutableListOf<Song>(); private val visibleLibrary=mutableListOf<Song>(); private val onlineSongs=mutableListOf<Song>()
 private lateinit var libraryAdapter:SongAdapter; private lateinit var onlineAdapter:SongAdapter; private lateinit var playlists:PlaylistStore; private val worker=Executors.newSingleThreadExecutor()
 private val folderPicker=registerForActivityResult(ActivityResultContracts.OpenDocumentTree()){it?.let(::loadFolder)}
 override fun onCreate(state:Bundle?){super.onCreate(state);setContentView(R.layout.activity_main)
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7)
  ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)){v,i->val s=i.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(s.left,s.top,s.right,s.bottom);i}
  playlists=PlaylistStore(this);libraryAdapter=SongAdapter(visibleLibrary,::playLocal,::addToPlaylist);onlineAdapter=SongAdapter(onlineSongs,::downloadOnline){}
  findViewById<RecyclerView>(R.id.libraryList).apply{layoutManager=LinearLayoutManager(this@MainActivity);adapter=libraryAdapter};findViewById<RecyclerView>(R.id.onlineList).apply{layoutManager=LinearLayoutManager(this@MainActivity);adapter=onlineAdapter}
  findViewById<View>(R.id.pickFolder).setOnClickListener{folderPicker.launch(null)};findViewById<View>(R.id.settingsFolder).setOnClickListener{folderPicker.launch(null)}
  findViewById<View>(R.id.navLibrary).setOnClickListener{showPanel(R.id.libraryPanel)};findViewById<View>(R.id.navSearch).setOnClickListener{showPanel(R.id.searchPanel)};findViewById<View>(R.id.navSettings).setOnClickListener{showPanel(R.id.settingsPanel)};findViewById<View>(R.id.nowPlaying).setOnClickListener{startActivity(Intent(this,NowPlayingActivity::class.java))}
  findViewById<View>(R.id.bnavLibrary).setOnClickListener{showPanel(R.id.libraryPanel)};findViewById<View>(R.id.bnavSearch).setOnClickListener{showPanel(R.id.searchPanel)};findViewById<View>(R.id.bnavSettings).setOnClickListener{showPanel(R.id.settingsPanel)}
  findViewById<View>(R.id.showPlaylists).setOnClickListener{showPlaylistPicker()};findViewById<View>(R.id.shuffle).setOnClickListener{shuffle()}
  findViewById<View>(R.id.searchButton).setOnClickListener{searchOnline(findViewById<EditText>(R.id.search).text.toString())};findViewById<EditText>(R.id.search).setOnEditorActionListener{v,id,_->if(id==EditorInfo.IME_ACTION_SEARCH){searchOnline(v.text.toString());true}else false}
  findViewById<View>(R.id.playPause).setOnClickListener{command(PlayerService.ACTION_TOGGLE)};findViewById<View>(R.id.previous).setOnClickListener{command(PlayerService.ACTION_PREVIOUS)};findViewById<View>(R.id.next).setOnClickListener{command(PlayerService.ACTION_NEXT)}
  getSharedPreferences("library",MODE_PRIVATE).getString("tree",null)?.let{loadFolder(Uri.parse(it))}
 }
 private fun showPanel(id:Int){listOf(R.id.libraryPanel,R.id.searchPanel,R.id.settingsPanel).forEach{findViewById<View>(it).visibility=if(it==id)View.VISIBLE else View.GONE}}
 private fun loadFolder(uri:Uri){runCatching{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)};findViewById<TextView>(R.id.librarySubtitle).text="Scanning your folder…";worker.execute{val found=runCatching{LibraryScanner.scan(contentResolver,uri)}.getOrDefault(emptyList());runOnUiThread{library.clear();library.addAll(found);visibleLibrary.clear();visibleLibrary.addAll(found);libraryAdapter.notifyDataSetChanged();getSharedPreferences("library",MODE_PRIVATE).edit().putString("tree",uri.toString()).apply();findViewById<TextView>(R.id.librarySubtitle).text="${found.size} tracks ready to play"}}}
 private fun playLocal(song:Song){val at=visibleLibrary.indexOf(song);if(at<0)return;val intent=Intent(this,PlayerService::class.java).setAction(PlayerService.ACTION_PLAY).putStringArrayListExtra(PlayerService.EXTRA_URIS,ArrayList(visibleLibrary.map{it.uri.toString()})).putStringArrayListExtra(PlayerService.EXTRA_TITLES,ArrayList(visibleLibrary.map{it.title})).putStringArrayListExtra(PlayerService.EXTRA_ARTISTS,ArrayList(visibleLibrary.map{it.artist})).putExtra(PlayerService.EXTRA_INDEX,at);if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O)startForegroundService(intent)else startService(intent);findViewById<TextView>(R.id.nowTitle).text=song.title;findViewById<TextView>(R.id.nowArtist).text="Loading…"}
 private fun shuffle(){if(visibleLibrary.isEmpty()){Toast.makeText(this,"Your library is empty",Toast.LENGTH_SHORT).show();return};visibleLibrary.shuffle();libraryAdapter.notifyDataSetChanged();playLocal(visibleLibrary.first())}
 private fun searchOnline(query:String){if(query.isBlank())return;findViewById<TextView>(R.id.searchSubtitle).text="Searching YouTube…";worker.execute{val result=runCatching{OnlineClient.search(query)};runOnUiThread{result.onSuccess{tracks->onlineSongs.clear();onlineSongs.addAll(tracks.map{Song(Uri.parse(it.url),it.title,it.channel)});onlineAdapter.notifyDataSetChanged();findViewById<TextView>(R.id.searchSubtitle).text=if(tracks.isEmpty())"No results. Try a more specific search." else "${tracks.size} results · tap one to download"}.onFailure{findViewById<TextView>(R.id.searchSubtitle).text="Search failed: ${it.message ?: "unknown error"}"}}}}
 private fun downloadOnline(song:Song){val tree=getSharedPreferences("library",MODE_PRIVATE).getString("tree",null);if(tree==null){Toast.makeText(this,"Choose a music folder first",Toast.LENGTH_LONG).show();showPanel(R.id.settingsPanel);return};Toast.makeText(this,"Downloading ${song.title}",Toast.LENGTH_SHORT).show();worker.execute{val result=runCatching{OnlineClient.download(this,Uri.parse(tree),song.uri.toString())};runOnUiThread{Toast.makeText(this,if(result.isSuccess)"Saved ${result.getOrNull()} to your music folder" else "Download failed: ${result.exceptionOrNull()?.message}",Toast.LENGTH_LONG).show();if(result.isSuccess)loadFolder(Uri.parse(tree))}}}
 private fun addToPlaylist(song:Song){val input=EditText(this);input.hint="Playlist name";AlertDialog.Builder(this).setTitle(song.title).setView(input).setPositiveButton("Add to playlist"){_,_->playlists.add(input.text.toString(),song)}.setNeutralButton("Delete track"){_,_->deleteTrack(song)}.setNegativeButton("Cancel",null).show()}
 private fun deleteTrack(song:Song){AlertDialog.Builder(this).setTitle("Delete this track?").setMessage(song.title).setPositiveButton("Delete"){_,_->worker.execute{val ok=runCatching{DocumentsContract.deleteDocument(contentResolver,song.uri)}.getOrDefault(false);runOnUiThread{if(ok){library.remove(song);visibleLibrary.remove(song);libraryAdapter.notifyDataSetChanged();Toast.makeText(this,"Track deleted",Toast.LENGTH_SHORT).show()}else Toast.makeText(this,"Could not delete this track",Toast.LENGTH_LONG).show()}}}.setNegativeButton("Cancel",null).show()}
 private fun showPlaylistPicker(){val names=playlists.names();if(names.isEmpty()){Toast.makeText(this,"Long press a track to make a playlist",Toast.LENGTH_LONG).show();return};AlertDialog.Builder(this).setTitle("Playlists").setItems(names.toTypedArray()){_,i->val tracks=playlists.songs(names[i],library);visibleLibrary.clear();visibleLibrary.addAll(tracks);libraryAdapter.notifyDataSetChanged();findViewById<TextView>(R.id.librarySubtitle).text="${names[i]} · ${tracks.size} tracks"}.show()}
 private fun command(action:String){startService(Intent(this,PlayerService::class.java).setAction(action))}
 private val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,i:Intent?){findViewById<TextView>(R.id.nowTitle).text=i?.getStringExtra("title")?:"Nothing playing";findViewById<TextView>(R.id.nowArtist).text=i?.getStringExtra("status")?:"Select a track from your library";findViewById<android.widget.ImageButton>(R.id.playPause).setImageResource(if(i?.getBooleanExtra("playing",false)==true)android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)}}
 override fun onStart(){super.onStart();registerReceiver(receiver,IntentFilter(PlayerService.ACTION_STATE),Context.RECEIVER_NOT_EXPORTED)}
 override fun onStop(){unregisterReceiver(receiver);super.onStop()}
}
private class SongAdapter(private val items:List<Song>,private val click:(Song)->Unit,private val hold:(Song)->Unit):RecyclerView.Adapter<SongAdapter.Holder>(){
 class Holder(v:TextView):RecyclerView.ViewHolder(v)
 override fun onCreateViewHolder(p:ViewGroup,t:Int)=Holder(TextView(p.context).apply{setTextColor(resources.getColor(R.color.text_primary,null));textSize=16f;setLineSpacing(4f,1f);setPadding(18,24,18,24);compoundDrawablePadding=16;setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_music_logo,0,0,0);layoutParams=RecyclerView.LayoutParams(-1,-2).apply{bottomMargin=10};setBackgroundResource(R.drawable.track_card)})
 override fun getItemCount()=items.size
 override fun onBindViewHolder(h:Holder,p:Int){val s=items[p];(h.itemView as TextView).text="${s.title}\n${s.artist}";h.itemView.setOnClickListener{click(s)};h.itemView.setOnLongClickListener{hold(s);true}}
}
