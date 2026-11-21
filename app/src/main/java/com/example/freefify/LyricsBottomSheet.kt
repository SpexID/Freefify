package com.example.freefify

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch

class LyricsBottomSheet : BottomSheetDialogFragment() {

    private var song: Song? = null
    private var lyrics: Lyrics? = null
    private var showTranslit = false
    private var activeIndex = -1

    private lateinit var rvLyrics: RecyclerView
    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var btnTranslit: ImageButton
    private lateinit var adapter: LyricsLineAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_lyrics, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvTitle = view.findViewById(R.id.tvLyricsTitle)
        tvArtist = view.findViewById(R.id.tvLyricsArtist)
        tvEmpty = view.findViewById(R.id.tvLyricsEmpty)
        rvLyrics = view.findViewById(R.id.rvLyrics)
        btnTranslit = view.findViewById(R.id.btnTranslit)

        tvTitle.text = song?.title
        tvArtist.text = song?.artist

        adapter = LyricsLineAdapter()
        rvLyrics.layoutManager = LinearLayoutManager(requireContext())
        rvLyrics.adapter = adapter

        // Load lirik
        lifecycleScope.launch {
            val l = song?.let { LyricsManager.getLyrics(requireContext(), it) }
            lyrics = l
            val lines = l?.lines ?: emptyList()
            if (lines.isEmpty()) {
                tvEmpty.visibility = View.VISIBLE
                rvLyrics.visibility = View.GONE
            } else {
                tvEmpty.visibility = View.GONE
                rvLyrics.visibility = View.VISIBLE
                adapter.setData(lines, showTranslit)
            }
        }

        btnTranslit.setOnClickListener {
            showTranslit = !showTranslit
            btnTranslit.setImageResource(
                if (showTranslit) R.drawable.ic_translate_active
                else R.drawable.ic_translate
            )
            adapter.setData(lyrics?.lines ?: emptyList(), showTranslit)
        }

        PlayerManager.addListener(progressListener)
    }

    private val progressListener = object : PlayerManager.Listener {
        override fun onSongChanged(song: Song?) {}
        override fun onPlayStateChanged(isPlaying: Boolean) {}
        override fun onProgress(positionMs: Int, durationMs: Int) {
            val l = lyrics ?: return
            if (!l.isSynced) return
            val idx = l.activeIndexAt(positionMs)
            if (idx != activeIndex) {
                activeIndex = idx
                adapter.setActive(idx)
                if (idx >= 0) rvLyrics.smoothScrollToPosition(idx)
            }
        }
        override fun onModeChanged(mode: PlayerManager.PlayMode) {}
    }

    override fun onDestroyView() {
        super.onDestroyView()
        PlayerManager.removeListener(progressListener)
    }

    companion object {
        fun newInstance(song: Song): LyricsBottomSheet {
            return LyricsBottomSheet().apply { this.song = song }
        }
    }
}