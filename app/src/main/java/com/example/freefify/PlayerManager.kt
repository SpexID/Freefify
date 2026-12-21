package com.example.freefify

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

object PlayerManager {

    enum class PlayMode { LINEAR, LOOP_ALL, LOOP_ONE, SHUFFLE }

    private var mediaPlayer: MediaPlayer? = null
    private var currentSong: Song? = null
    private var currentIsFromQueue: Boolean = false

    var mode: PlayMode = PlayMode.LINEAR
        private set

    // === Main list dari MainActivity ===
    private var mainList: List<Song> = emptyList()
    private var currentMainIndex: Int = -1
    private var shuffleOrder: MutableList<Int> = mutableListOf()
    private var shufflePos: Int = -1

    private val handler = Handler(Looper.getMainLooper())
    private var progressUpdater: Runnable? = null
    private val listeners = mutableListOf<Listener>()

    interface Listener {
        fun onSongChanged(song: Song?)
        fun onPlayStateChanged(isPlaying: Boolean)
        fun onProgress(positionMs: Int, durationMs: Int)
        fun onModeChanged(mode: PlayMode)
    }

    // ==================== LISTENER ====================

    fun addListener(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    // ==================== STATE ====================

    fun currentSong(): Song? = currentSong
    fun currentPositionMs(): Int = mediaPlayer?.currentPosition ?: 0
    fun durationMs(): Int = mediaPlayer?.duration ?: 0
    fun isPlaying(): Boolean = mediaPlayer?.isPlaying == true

    /** Set main list dari folder utama (dipanggil MainActivity saat scan folder) */
    fun setMainList(songs: List<Song>) {
        mainList = songs.toList()
        rebuildShuffleOrder()
    }

    // ==================== PLAYBACK ====================

    /**
     * Putar lagu dari main list (dipanggil saat klik item di list utama).
     * currentMainIndex di-set ke posisi lagu ini.
     */
    fun playFromMainList(context: Context, song: Song, allSongs: List<Song>) {
        if (mainList != allSongs) setMainList(allSongs)
        val idx = mainList.indexOfFirst { it.id == song.id }
        currentMainIndex = if (idx >= 0) idx else 0
        currentIsFromQueue = false

        // Sinkronkan shufflePos
        if (mode == PlayMode.SHUFFLE) {
            shufflePos = shuffleOrder.indexOf(currentMainIndex).coerceAtLeast(0)
        }

        currentSong = song
        playCurrent(context)
    }

    private fun playCurrent(context: Context) {
        val song = currentSong ?: return
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(context, Uri.parse(song.uri))
                setOnPreparedListener { mp ->
                    mp.start()
                    notifyPlayState(true)
                    startProgressUpdates()
                }
                setOnCompletionListener { onTrackComplete(context) }
                setOnErrorListener { _, _, _ ->
                    notifyPlayState(false)
                    true
                }
                prepareAsync()
            }
            notifySongChanged(song)
        } catch (e: Exception) {
            notifyPlayState(false)
            e.printStackTrace()
        }
    }

    /**
     * Lagu selesai diputar. Aturan:
     *   1. Kalau LOOP_ONE → ulangi lagu yang sama.
     *   2. Kalau lagu ini berasal dari queue → hapus dari queue (kecuali LOOP_ONE).
     *   3. Cek queue: kalau ada lagu → putar lagu pertama dari queue (FIFO).
     *   4. Kalau queue kosong → lanjut main list (LINEAR/SHUFFLE/LOOP_ALL).
     */
    private fun onTrackComplete(context: Context) {
        // 1. LOOP_ONE → ulangi lagu yang sama
        if (mode == PlayMode.LOOP_ONE) {
            mediaPlayer?.seekTo(0)
            mediaPlayer?.start()
            return
        }

        // 2. Cek queue: kalau ada, putar dari queue
        val nextFromQueue = QueueManager.pollFirst()
        if (nextFromQueue != null) {
            currentSong = nextFromQueue
            currentIsFromQueue = true
            playCurrent(context)
            return
        }

        // 3. Queue kosong → lanjut main list
        playNextFromMainList(context)
    }

    /**
     * Pindah ke lagu berikutnya di main list, sesuai mode.
     */
    private fun playNextFromMainList(context: Context) {
        if (mainList.isEmpty()) {
            notifyPlayState(false)
            mediaPlayer?.seekTo(0)
            return
        }
        currentIsFromQueue = false

        val nextSong = when (mode) {
            PlayMode.SHUFFLE -> {
                shufflePos++
                if (shufflePos >= shuffleOrder.size) {
                    rebuildShuffleOrder()
                    shufflePos = 0
                }
                currentMainIndex = shuffleOrder[shufflePos]
                mainList[currentMainIndex]
            }
            PlayMode.LINEAR, PlayMode.LOOP_ALL -> {
                currentMainIndex = (currentMainIndex + 1) % mainList.size
                mainList[currentMainIndex]
            }
            PlayMode.LOOP_ONE -> mainList[currentMainIndex] // tidak akan sampai sini
        }

        currentSong = nextSong
        playCurrent(context)
    }

    /**
     * Pindah ke lagu SEBELUMNYA di main list, sesuai mode.
     * Dipanggil oleh previous() jika lagu berjalan ≤ 5 detik.
     */
    private fun playPreviousFromMainList(context: Context) {
        if (mainList.isEmpty()) {
            mediaPlayer?.seekTo(0)
            notifyProgress(0, mediaPlayer?.duration ?: 0)
            return
        }
        currentIsFromQueue = false

        val prevSong = when (mode) {
            PlayMode.SHUFFLE -> {
                shufflePos--
                if (shufflePos < 0) {
                    // Jika sudah di awal antrean shuffle, buat antrean baru dan ambil yang terakhir
                    rebuildShuffleOrder()
                    shufflePos = shuffleOrder.size - 1
                }
                currentMainIndex = shuffleOrder[shufflePos]
                mainList[currentMainIndex]
            }
            PlayMode.LINEAR, PlayMode.LOOP_ALL -> {
                currentMainIndex--
                if (currentMainIndex < 0) {
                    currentMainIndex = mainList.size - 1
                }
                mainList[currentMainIndex]
            }
            PlayMode.LOOP_ONE -> mainList[currentMainIndex] // Tidak seharusnya sampai sini
        }

        currentSong = prevSong
        playCurrent(context)
    }

    // ==================== KONTROL ====================

    fun togglePlayPause(context: Context) {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            mp.pause()
            notifyPlayState(false)
        } else {
            mp.start()
            notifyPlayState(true)
            startProgressUpdates()
        }
    }

    /**
     * Tombol Next:
     *   - Kalau lagu sekarang dari queue → hapus dari queue (tapi lagu yang dimainkan tetap).
     *   - Kalau queue masih ada → putar lagu pertama dari queue.
     *   - Kalau queue kosong → lanjut main list.
     */
    fun next(context: Context) {
        if (mode == PlayMode.LOOP_ONE) {
            val nextFromQueue = QueueManager.pollFirst()
            if (nextFromQueue != null) {
                currentSong = nextFromQueue
                currentIsFromQueue = true
                playCurrent(context)
                return
            }
            playNextFromMainList(context)
            return
        }

        val nextFromQueue = QueueManager.pollFirst()
        if (nextFromQueue != null) {
            currentSong = nextFromQueue
            currentIsFromQueue = true
            playCurrent(context)
            return
        }

        playNextFromMainList(context)
    }

    /**
     * Tombol Previous (DIPERBAIKI):
     *   - Jika posisi > 5 detik → reset ke 0.
     *   - Jika posisi ≤ 5 detik → pindah ke lagu sebelumnya di Main List.
     */
    fun previous(context: Context) {
        val mp = mediaPlayer ?: return

        // Jika lagu sudah berjalan lebih dari 5 detik, reset ke awal
        if (mp.currentPosition > 5000) {
            mp.seekTo(0)
            notifyProgress(0, mp.duration)
            return
        }

        // Jika kurang dari 5 detik, pindah ke lagu sebelumnya
        playPreviousFromMainList(context)
    }

    /** Siklus mode: LINEAR → LOOP_ALL → LOOP_ONE → SHUFFLE → LINEAR */
    fun cycleMode() {
        mode = when (mode) {
            PlayMode.LINEAR   -> PlayMode.LOOP_ALL
            PlayMode.LOOP_ALL -> PlayMode.LOOP_ONE
            PlayMode.LOOP_ONE -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE  -> PlayMode.LINEAR
        }
        if (mode == PlayMode.SHUFFLE) rebuildShuffleOrder()
        listeners.forEach { it.onModeChanged(mode) }
    }

    fun seekTo(ms: Int) {
        mediaPlayer?.seekTo(ms)
        notifyProgress(ms, mediaPlayer?.duration ?: 0)
    }

    fun release() {
        mediaPlayer?.release()
        mediaPlayer = null
        progressUpdater?.let { handler.removeCallbacks(it) }
        currentSong = null
        listeners.clear()
    }

    // ==================== SHUFFLE ====================

    private fun rebuildShuffleOrder() {
        shuffleOrder = mainList.indices.toMutableList()
        shuffleOrder.shuffle()
        shufflePos = -1
    }

    // ==================== PROGRESS ====================

    private fun startProgressUpdates() {
        progressUpdater?.let { handler.removeCallbacks(it) }
        progressUpdater = object : Runnable {
            override fun run() {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying) notifyProgress(mp.currentPosition, mp.duration)
                }
                handler.postDelayed(this, 300)
            }
        }
        handler.post(progressUpdater!!)
    }

    // ==================== NOTIFY ====================

    private fun notifySongChanged(song: Song?) =
        listeners.forEach { it.onSongChanged(song) }
    private fun notifyPlayState(playing: Boolean) =
        listeners.forEach { it.onPlayStateChanged(playing) }
    private fun notifyProgress(pos: Int, dur: Int) =
        listeners.forEach { it.onProgress(pos, dur) }
}