package com.example.moosic

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.moosic.player.PlayerService

class NowPlayingActivity:AppCompatActivity(){
 override fun onCreate(state:Bundle?){super.onCreate(state);setContentView(R.layout.activity_now_playing);findViewById<View>(R.id.fullPrevious).setOnClickListener{command(PlayerService.ACTION_PREVIOUS)};findViewById<View>(R.id.fullPlay).setOnClickListener{command(PlayerService.ACTION_TOGGLE)};findViewById<View>(R.id.fullNext).setOnClickListener{command(PlayerService.ACTION_NEXT)}}
 private fun command(action:String){startService(Intent(this,PlayerService::class.java).setAction(action))}
}
