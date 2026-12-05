package com.example.moosic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.moosic.player.PlayerService

private data class QueueTrack(val uri: String, val title: String, val artist: String, val isVideo: Boolean)

class QueueActivity : AppCompatActivity() {
    private val tracks = mutableListOf<QueueTrack>()
    private lateinit var queueAdapter: QueueAdapter
    private lateinit var dragHelper: ItemTouchHelper

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val uris = intent?.getStringArrayListExtra(PlayerService.EXTRA_URIS).orEmpty()
            val titles = intent?.getStringArrayListExtra(PlayerService.EXTRA_TITLES).orEmpty()
            val artists = intent?.getStringArrayListExtra(PlayerService.EXTRA_ARTISTS).orEmpty()
            val videos = intent?.getBooleanArrayExtra(PlayerService.EXTRA_VIDEOS) ?: booleanArrayOf()
            val currentIndex = intent?.getIntExtra(PlayerService.EXTRA_INDEX, -1) ?: -1

            tracks.clear()
            uris.forEachIndexed { index, uri ->
                tracks += QueueTrack(
                    uri = uri,
                    title = titles.getOrNull(index)?.takeIf(String::isNotBlank) ?: "Unknown track",
                    artist = artists.getOrNull(index)?.takeIf(String::isNotBlank) ?: "Local file",
                    isVideo = videos.getOrElse(index) { false }
                )
            }
            queueAdapter.setCurrentIndex(currentIndex)
            queueAdapter.notifyDataSetChanged()
            updateQueueSummary(currentIndex)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.activity_queue)

        val root = findViewById<View>(R.id.queueRoot)
        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            insets
        }

        findViewById<ImageButton>(R.id.queueBack).setOnClickListener { finish() }
        findViewById<View>(R.id.queueShuffle).setOnClickListener { command(PlayerService.ACTION_SHUFFLE_QUEUE) }
        findViewById<RecyclerView>(R.id.queueList).layoutManager = LinearLayoutManager(this)

        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                queueAdapter.moveItem(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun isLongPressDragEnabled() = false

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                queueAdapter.finishDrag(viewHolder.bindingAdapterPosition)
            }
        }
        dragHelper = ItemTouchHelper(callback)
        queueAdapter = QueueAdapter(
            tracks = tracks,
            onPlay = { index ->
                startService(
                    Intent(this, PlayerService::class.java)
                        .setAction(PlayerService.ACTION_PLAY_INDEX)
                        .putExtra(PlayerService.EXTRA_INDEX, index)
                )
                if (tracks.getOrNull(index)?.isVideo == true) {
                    startActivity(Intent(this, VideoPlayerActivity::class.java))
                }
            },
            onDragStart = { holder -> dragHelper.startDrag(holder) },
            onReorder = { from, to ->
                val intent = Intent(this, PlayerService::class.java)
                    .setAction(PlayerService.ACTION_MOVE_QUEUE)
                    .putExtra(PlayerService.EXTRA_FROM, from)
                    .putExtra(PlayerService.EXTRA_TO, to)
                startService(intent)
            }
        )
        findViewById<RecyclerView>(R.id.queueList).adapter = queueAdapter
        dragHelper.attachToRecyclerView(findViewById(R.id.queueList))
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(PlayerService.ACTION_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        tracks.clear()
        queueAdapter.setCurrentIndex(-1)
        queueAdapter.notifyDataSetChanged()
        updateQueueSummary(-1)
        command(PlayerService.ACTION_REQUEST_STATE)
    }

    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }

    private fun updateQueueSummary(currentIndex: Int) {
        findViewById<View>(R.id.queueEmpty).visibility = if (tracks.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.queueShuffle).isEnabled = tracks.size > 1
        val currentTitle = tracks.getOrNull(currentIndex)?.title
        findViewById<TextView>(R.id.queueSubtitle).text = when {
            tracks.isEmpty() -> "Start a track from your library to build a queue"
            currentTitle == null -> "${tracks.size} tracks · drag to change playback order"
            else -> "${tracks.size} tracks · now playing: $currentTitle"
        }
    }

    private fun command(action: String) {
        startService(Intent(this, PlayerService::class.java).setAction(action))
    }
}

private class QueueAdapter(
    private val tracks: MutableList<QueueTrack>,
    private val onPlay: (Int) -> Unit,
    private val onDragStart: (RecyclerView.ViewHolder) -> Unit,
    private val onReorder: (Int, Int) -> Unit
) : RecyclerView.Adapter<QueueAdapter.Holder>() {
    private var currentIndex = -1
    private var dragStartIndex = -1

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val row: View = view.findViewById(R.id.queueRow)
        val position: TextView = view.findViewById(R.id.queuePosition)
        val title: TextView = view.findViewById(R.id.queueTrackTitle)
        val artist: TextView = view.findViewById(R.id.queueTrackArtist)
        val drag: ImageButton = view.findViewById(R.id.queueDrag)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder =
        Holder(android.view.LayoutInflater.from(parent.context).inflate(R.layout.item_queue_track, parent, false))

    override fun getItemCount() = tracks.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val track = tracks[position]
        val isCurrent = position == currentIndex
        holder.title.text = track.title
        holder.artist.text = track.artist
        holder.position.text = if (isCurrent) "▶" else (position + 1).toString()
        holder.row.setBackgroundResource(if (isCurrent) R.drawable.round_purple else R.drawable.track_card)
        holder.row.setOnClickListener {
            val currentPosition = holder.bindingAdapterPosition
            if (currentPosition != RecyclerView.NO_POSITION) onPlay(currentPosition)
        }
        holder.drag.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val currentPosition = holder.bindingAdapterPosition
                if (currentPosition != RecyclerView.NO_POSITION) beginDrag(currentPosition, holder)
                true
            } else false
        }
    }

    fun setCurrentIndex(index: Int) {
        currentIndex = index
    }

    private fun beginDrag(index: Int, holder: Holder) {
        if (dragStartIndex == -1) dragStartIndex = index
        onDragStart(holder)
    }

    fun moveItem(from: Int, to: Int) {
        if (from !in tracks.indices || to !in tracks.indices || from == to) return
        val track = tracks.removeAt(from)
        tracks.add(to, track)
        if (from < currentIndex && to >= currentIndex) currentIndex--
        else if (from > currentIndex && to <= currentIndex) currentIndex++
        else if (from == currentIndex) currentIndex = to
        notifyItemMoved(from, to)
        notifyItemChanged(from)
        notifyItemChanged(to)
    }

    fun finishDrag(finalIndex: Int) {
        if (dragStartIndex >= 0 && finalIndex >= 0 && dragStartIndex != finalIndex) {
            onReorder(dragStartIndex, finalIndex)
        }
        dragStartIndex = -1
    }
}
