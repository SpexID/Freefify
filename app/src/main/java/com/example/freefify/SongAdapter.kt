package com.example.freefify

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class SongAdapter(
    private var songs: MutableList<Song>,
    private val onMoveUp: (Int) -> Unit,
    private val onDownload: (Int) -> Unit,
    private val onQueue: (Int) -> Unit,
    private val onDownloadLyrics: (Int) -> Unit
) : RecyclerView.Adapter<SongAdapter.VH>() {

    private var onItemClick: ((Int) -> Unit)? = null

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        val tvArtist: TextView = view.findViewById(R.id.tvArtist)
        val btnUp: ImageButton = view.findViewById(R.id.btnUp)
        val btnDownload: ImageButton = view.findViewById(R.id.btnDownload)
        val btnQueue: ImageButton = view.findViewById(R.id.btnQueue)
        val btnLyrics: ImageButton = view.findViewById(R.id.btnLyrics)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_song, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val song = songs[position]
        holder.tvTitle.text = song.title
        holder.tvArtist.text = song.artist

        // Klik item → putar lagu
        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onItemClick?.invoke(pos)
        }

        // Tombol naik ke atas
        holder.btnUp.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onMoveUp(pos)
        }

        // Tombol download
        holder.btnDownload.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onDownload(pos)
        }

        // Tombol queue
        holder.btnQueue.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onQueue(pos)
        }

        // Tombol lirik (download)
        holder.btnLyrics.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onDownloadLyrics(pos)
        }

        // Indikator: sudah punya lirik atau belum
        val hasLyrics = LyricsManager.hasLyrics(holder.itemView.context, song)
        holder.btnLyrics.setImageResource(
            if (hasLyrics) R.drawable.ic_lyrics_filled
            else R.drawable.ic_lyrics
        )
    }

    override fun getItemCount() = songs.size

    /** Set listener klik item */
    fun setOnItemClick(listener: (Int) -> Unit) {
        onItemClick = listener
    }

    /** Pindahkan lagu ke paling atas */
    fun moveToTop(position: Int) {
        if (position <= 0 || position >= songs.size) return
        val song = songs.removeAt(position)
        songs.add(0, song)
        notifyItemMoved(position, 0)
        notifyItemChanged(0)
    }

    /** Ganti seluruh data (untuk filter search) */
    fun submitList(newList: List<Song>) {
        songs = newList.toMutableList()
        notifyDataSetChanged()
    }

    /** Ambil snapshot list sekarang */
    fun currentList(): List<Song> = songs.toList()
}