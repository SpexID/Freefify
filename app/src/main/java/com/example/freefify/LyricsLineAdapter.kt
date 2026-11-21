package com.example.freefify

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class LyricsLineAdapter : RecyclerView.Adapter<LyricsLineAdapter.VH>() {

    private var lines: List<LyricLine> = emptyList()
    private var showTranslit = false
    private var activeIndex = -1
    private val translitCache = mutableMapOf<Long, String?>()

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val original: TextView = view.findViewById(R.id.tvOriginal)
        val translit: TextView = view.findViewById(R.id.tvTranslit)
    }

    fun setData(newLines: List<LyricLine>, withTranslit: Boolean) {
        lines = newLines
        showTranslit = withTranslit
        notifyDataSetChanged()
    }

    fun setActive(index: Int) {
        val old = activeIndex
        activeIndex = index
        if (old >= 0) notifyItemChanged(old)
        if (index >= 0) notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_lyric_line, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val line = lines[position]

        holder.original.text = line.text
        holder.original.alpha = if (position == activeIndex) 1f else 0.6f
        holder.original.setTextColor(
            if (position == activeIndex) 0xFFFFFFFF.toInt()
            else 0xFFB3B3B3.toInt()
        )
        holder.original.textSize = if (position == activeIndex) 18f else 16f

        if (showTranslit) {
            val translit = translitCache.getOrPut(line.timeMs) {
                TextTransliterator.transliterate(line.text)
            }
            if (translit != null) {
                holder.translit.visibility = View.VISIBLE
                holder.translit.text = translit
                holder.translit.alpha = if (position == activeIndex) 1f else 0.5f
            } else {
                holder.translit.visibility = View.GONE
            }
        } else {
            holder.translit.visibility = View.GONE
        }
    }

    override fun getItemCount() = lines.size
}