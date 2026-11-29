package com.example.moosic.player

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.moosic.MainActivity
import com.example.moosic.R

class PlayerService : Service() {
 companion object { const val ACTION_PLAY="com.example.moosic.PLAY"; const val ACTION_TOGGLE="com.example.moosic.TOGGLE"; const val ACTION_NEXT="com.example.moosic.NEXT"; const val ACTION_PREVIOUS="com.example.moosic.PREVIOUS"; const val ACTION_STATE="com.example.moosic.STATE"; const val EXTRA_URIS="uris"; const val EXTRA_INDEX="index"; const val EXTRA_TITLES="titles"; private const val CHANNEL="playback" }
 private var player:MediaPlayer?=null; private var queue= arrayListOf<String>(); private var titles=arrayListOf<String>(); private var index=0; private val audioManager by lazy { getSystemService(AudioManager::class.java) }
 override fun onCreate(){super.onCreate();createChannel()}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int { when(intent?.action){ACTION_PLAY->{queue=intent.getStringArrayListExtra(EXTRA_URIS)?:arrayListOf();titles=intent.getStringArrayListExtra(EXTRA_TITLES)?:arrayListOf();index=intent.getIntExtra(EXTRA_INDEX,0);startTrack()};ACTION_TOGGLE->player?.let{if(it.isPlaying)it.pause()else it.start();publish()};ACTION_NEXT->move(1);ACTION_PREVIOUS->move(-1)};return START_STICKY }
 private fun startTrack(){ if(queue.isEmpty())return; player?.release(); val attrs=AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setUsage(AudioAttributes.USAGE_MEDIA).build(); audioManager.requestAudioFocus(AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).build()); player=MediaPlayer().apply{setAudioAttributes(attrs);setDataSource(this@PlayerService,Uri.parse(queue[index]));setOnPreparedListener{it.start();publish()};setOnCompletionListener{move(1)};setOnErrorListener{_,what,extra->sendBroadcast(Intent(ACTION_STATE).putExtra("title",titles.getOrElse(index){"Playback error"}).putExtra("error","Player error $what/$extra"));true};prepareAsync()};publish() }
 private fun move(delta:Int){if(queue.isEmpty())return;index=(index+delta+queue.size)%queue.size;startTrack()}
 private fun publish(){ val playing=player?.isPlaying==true; val title=titles.getOrElse(index){"moosic"}; val notification=NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(if(playing)"Playing" else "Paused").setOnlyAlertOnce(true).setOngoing(playing).addAction(android.R.drawable.ic_media_previous,"Previous",command(ACTION_PREVIOUS)).addAction(if(playing)android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,if(playing)"Pause" else "Play",command(ACTION_TOGGLE)).addAction(android.R.drawable.ic_media_next,"Next",command(ACTION_NEXT)).setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)).build();startForeground(11,notification);sendBroadcast(Intent(ACTION_STATE).putExtra("title",title).putExtra("playing",playing)) }
 private fun command(action:String)=PendingIntent.getService(this,action.hashCode(),Intent(this,PlayerService::class.java).setAction(action),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
 private fun createChannel(){(getSystemService(NotificationManager::class.java)).createNotificationChannel(NotificationChannel(CHANNEL,"Playback",NotificationManager.IMPORTANCE_LOW))}
 override fun onDestroy(){player?.release();super.onDestroy()};override fun onBind(intent:Intent?):IBinder?=null
}
