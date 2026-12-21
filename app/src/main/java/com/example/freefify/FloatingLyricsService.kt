package com.example.freefify

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class FloatingLyricsService : MediaSessionService(), PlayerManager.Listener {

    companion object {
        const val PREFS = "freefify"
        const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        const val KEY_LYRICS_POSITION = "lyrics_position"
        const val KEY_AUTO_DOWNLOAD = "auto_download_lyrics"
        const val KEY_ROMANIZE = "romanize_lyrics" // true = lirik non-Latin ditampilkan dalam huruf Latin
        private const val TAG = "FloatingLyrics"

        private const val ACTION_PREV = "com.example.freefify.ACTION_PREV"
        private const val ACTION_PLAY_PAUSE = "com.example.freefify.ACTION_PLAY_PAUSE"
        private const val ACTION_NEXT = "com.example.freefify.ACTION_NEXT"
        private const val ACTION_TOGGLE_OVERLAY = "com.example.freefify.ACTION_TOGGLE_OVERLAY"

        private const val NOTIF_ID = 1001

        @SuppressLint("StaticFieldLeak")
        @Volatile
        var instance: FloatingLyricsService? = null
    }

    // ==================== FLOATING VIEW ====================
    private lateinit var windowManager: WindowManager
    @Volatile private var overlayRoot: LinearLayout? = null
    private var tvCurrent: TextView? = null
    private var tvNext: TextView? = null
    private var colorAnimator: ValueAnimator? = null

    private val colorActive = Color.WHITE
    private val colorUpcoming = Color.parseColor("#A0A0A0")

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
                CoroutineExceptionHandler { _, e -> Log.e(TAG, "error di coroutine", e) }
    )
    private var lyricsJob: Job? = null

    @Volatile private var currentLyrics: Lyrics? = null
    @Volatile private var romanized: List<String>? = null // hasil romanisasi per baris (sejajar dengan lyrics.lines)
    private val romanizeLock = Any() // cache TextTransliterator bukan thread-safe
    @Volatile private var autoAttemptedThisPlay = false
    @Volatile private var lastLyricIndex = -1
    @Volatile private var lastPositionMs = 0

    // ==================== MEDIA SESSION ====================
    private var mediaSession: MediaSession? = null
    private var basePlayer: CustomPlayer? = null

    // ==================== LIFECYCLE ====================
    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate")

        startAsForeground()
        instance = this

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        setMediaNotificationProvider(PlayerNotificationProvider())

        val player = CustomPlayer()
        basePlayer = player
        mediaSession = MediaSession.Builder(this, player).build()

        PlayerManager.addListener(this)
        updateNotification()

        // Kuromoji butuh 1-2 detik saat pertama dipakai: panaskan di thread latar
        serviceScope.launch {
            synchronized(romanizeLock) {
                try { TextTransliterator.transliterate("日本語のテスト") } catch (_: Exception) {}
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action}")
        when (intent?.action) {
            ACTION_PREV -> PlayerManager.previous(this)
            ACTION_PLAY_PAUSE -> if (PlayerManager.currentSong() != null) PlayerManager.togglePlayPause(this)
            ACTION_NEXT -> PlayerManager.next(this)
            ACTION_TOGGLE_OVERLAY -> toggleOverlayFromNotification()
            else -> refreshOverlay()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        instance = null
        serviceScope.cancel()
        PlayerManager.removeListener(this)
        removeFloatingView()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        basePlayer = null
        super.onDestroy()
    }

    // ==================== NOTIFIKASI KUSTOM ====================

    private fun piFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun actionPi(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, FloatingLyricsService::class.java).setAction(action),
            piFlags()
        )

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "Pemutar Musik", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    private fun startAsForeground() {
        ensureNotificationChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildPlayerNotification(), type)
    }

    private fun updateNotification() {
        if (instance == null) return
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildPlayerNotification())
        } catch (e: Exception) {
            Log.w(TAG, "gagal memperbarui notifikasi", e)
        }
    }

    private fun buildPlayerNotification(): Notification {
        val song = PlayerManager.currentSong()
        val isPlaying = PlayerManager.isPlaying()
        val overlayOn = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getBoolean(KEY_OVERLAY_ENABLED, false)

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val iconColor = if (night) Color.WHITE else Color.parseColor("#424242")
        val activeColor = Color.parseColor("#1DB954")

        val views = RemoteViews(packageName, R.layout.notification_player).apply {
            setTextViewText(R.id.notifTitle, song?.title ?: "Freefify")
            setTextViewText(R.id.notifArtist, song?.artist ?: "Pilih lagu untuk diputar")

            setImageViewResource(R.id.notifBtnPrev, R.drawable.ic_prev)
            setImageViewResource(R.id.notifBtnPlay, if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            setImageViewResource(R.id.notifBtnNext, R.drawable.ic_next)
            setImageViewResource(R.id.notifBtnLyrics, R.drawable.ic_lyrics)

            setInt(R.id.notifBtnPrev, "setColorFilter", iconColor)
            setInt(R.id.notifBtnPlay, "setColorFilter", iconColor)
            setInt(R.id.notifBtnNext, "setColorFilter", iconColor)
            setInt(R.id.notifBtnLyrics, "setColorFilter", if (overlayOn) activeColor else iconColor)

            setContentDescription(R.id.notifBtnPrev, "Sebelumnya")
            setContentDescription(R.id.notifBtnPlay, if (isPlaying) "Jeda" else "Putar")
            setContentDescription(R.id.notifBtnNext, "Berikutnya")
            setContentDescription(
                R.id.notifBtnLyrics,
                if (overlayOn) "Matikan lirik melayang" else "Nyalakan lirik melayang"
            )

            setOnClickPendingIntent(R.id.notifBtnPrev, actionPi(ACTION_PREV, 1))
            setOnClickPendingIntent(R.id.notifBtnPlay, actionPi(ACTION_PLAY_PAUSE, 2))
            setOnClickPendingIntent(R.id.notifBtnNext, actionPi(ACTION_NEXT, 3))
            setOnClickPendingIntent(R.id.notifBtnLyrics, actionPi(ACTION_TOGGLE_OVERLAY, 4))
        }

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            piFlags()
        )

        return NotificationCompat.Builder(this, DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(song?.title ?: "Freefify")
            .setContentText(song?.artist ?: "")
            .setCustomContentView(views)
            .setCustomBigContentView(views)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun toggleOverlayFromNotification() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
        if (!enabled && !Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Buka app Freefify dan aktifkan izin 'Tampil di atas aplikasi lain' dulu",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, !enabled).apply()
        refreshOverlay()
    }

    private inner class PlayerNotificationProvider : MediaNotification.Provider {
        override fun createNotification(
            mediaSession: MediaSession,
            customLayout: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback
        ): MediaNotification {
            return MediaNotification(NOTIF_ID, buildPlayerNotification())
        }

        override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean = false
    }

    // ==================== PLAYER JEMBATAN ====================
    inner class CustomPlayer : SimpleBasePlayer(Looper.getMainLooper()) {

        override fun getState(): State {
            val song = PlayerManager.currentSong()
            val isPlaying = PlayerManager.isPlaying()

            val playlist = if (song != null) {
                val mediaItem = MediaItem.Builder()
                    .setMediaId(song.id.toString())
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).build())
                    .build()

                val durMs = PlayerManager.durationMs()
                listOf(
                    MediaItemData.Builder(song.id).setMediaItem(mediaItem)
                        .setDurationUs(if (durMs > 0) durMs * 1000L else C.TIME_UNSET).build()
                )
            } else emptyList()

            return State.Builder()
                .setAvailableCommands(
                    Player.Commands.Builder().addAll(
                        Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA
                    ).build()
                )
                .setPlayWhenReady(isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(if (song != null) Player.STATE_READY else Player.STATE_IDLE)
                // Playlist jembatan hanya berisi 1 lagu. Tanpa ini Media3 menganggap "tidak ada lagu berikutnya"
                // dan mengabaikan tombol NEXT dari earphone/Bluetooth/lock screen. REPEAT_ALL membuat
                // "berikutnya" selalu tersedia; yang benar-benar pindah lagu tetap PlayerManager.next().
                .setRepeatMode(Player.REPEAT_MODE_ALL)
                .setPlaylist(playlist)
                .setContentPositionMs(lastPositionMs.toLong())
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady != PlayerManager.isPlaying()) PlayerManager.togglePlayPause(this@FloatingLyricsService)
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                    PlayerManager.next(this@FloatingLyricsService)
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                    PlayerManager.previous(this@FloatingLyricsService)
                else -> if (positionMs >= 0) PlayerManager.seekTo(positionMs.toInt())
            }
            return Futures.immediateVoidFuture()
        }

        fun refreshState() { invalidateState() }
    }

    // ==================== OVERLAY LIRIK ====================
    fun refreshOverlay() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_OVERLAY_ENABLED, false) || !Settings.canDrawOverlays(this)) {
            removeFloatingView()
            updateNotification()
            return
        }
        val position = prefs.getString(KEY_LYRICS_POSITION, "bottom") ?: "bottom"
        val root = overlayRoot
        if (root == null) {
            showFloatingView(position)
        } else {
            tvCurrent?.gravity = textGravityFor(position)
            tvNext?.gravity = textGravityFor(position)
            try { windowManager.updateViewLayout(root, buildParams(position)) } catch (_: Exception) {}
        }
        updateNotification()
    }

    /** Dipanggil saat pengaturan romanisasi berubah: hitung ulang lalu tampilkan ulang baris yang sedang tampil. */
    fun redrawLyrics() {
        val lyrics = currentLyrics ?: return
        if (lyrics.lines.isEmpty()) return
        serviceScope.launch {
            // Romanisasi (Kuromoji) cukup berat, jadi dihitung di thread latar
            romanized = if (isRomanizeEnabled()) buildRomanized(lyrics) else null
            if (currentLyrics !== lyrics) return@launch // lagu sudah berganti saat dihitung
            val idx = lastLyricIndex
            if (idx in lyrics.lines.indices) {
                showLines(lineText(lyrics, idx), lineText(lyrics, idx + 1), animate = false)
            } else {
                showLines("♪", lineText(lyrics, 0), animate = false)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun textGravityFor(position: String): Int = when (position) {
        "left" -> Gravity.START
        "right" -> Gravity.END
        else -> Gravity.CENTER_HORIZONTAL
    }

    private fun buildParams(position: String): WindowManager.LayoutParams {
        val screenW = resources.displayMetrics.widthPixels
        val width = if (position == "left" || position == "right")
            (screenW * 0.45f).toInt() else WindowManager.LayoutParams.MATCH_PARENT
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )

        when (position) {
            "top" -> { params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; params.y = dp(8) }
            "left" -> { params.gravity = Gravity.START or Gravity.CENTER_VERTICAL; params.x = dp(8) }
            "right" -> { params.gravity = Gravity.END or Gravity.CENTER_VERTICAL; params.x = dp(8) }
            else -> { params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; params.y = dp(48) }
        }
        return params
    }

    private fun styledLine(color: Int, position: String) = TextView(this).apply {
        setTextColor(color)
        textSize = 20f
        setTypeface(typeface, Typeface.BOLD)
        setShadowLayer(10f, 0f, 0f, Color.BLACK)
        setPadding(dp(16), dp(2), dp(16), dp(2))
        gravity = textGravityFor(position)
    }

    private fun showFloatingView(position: String) {
        if (overlayRoot != null) return
        val cur = styledLine(colorActive, position)
        val nxt = styledLine(colorUpcoming, position).apply { visibility = View.GONE }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            addView(cur, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(nxt, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        try {
            windowManager.addView(root, buildParams(position))
            overlayRoot = root
            tvCurrent = cur
            tvNext = nxt
            PlayerManager.currentSong()?.let { if (lyricsJob?.isActive != true) loadLyricsForSong(it) }
        } catch (e: Exception) {
            Log.e(TAG, "addView gagal", e)
        }
    }

    private fun removeFloatingView() {
        colorAnimator?.cancel()
        colorAnimator = null
        overlayRoot?.let {
            it.animate().cancel()
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        overlayRoot = null
        tvCurrent = null
        tvNext = null
    }

    // ==================== LIRIK ====================
    private fun isCurrent(song: Song) = PlayerManager.currentSong()?.id == song.id

    private fun loadLyricsForSong(song: Song) {
        currentLyrics = null
        romanized = null
        lastLyricIndex = -1
        lyricsJob?.cancel()
        setLyricText("")
        lyricsJob = serviceScope.launch {
            var lyrics: Lyrics? = try {
                LyricsManager.getLyricsSyncParse(this@FloatingLyricsService, song)
            } catch (e: Exception) {
                null
            }
            if (!isCurrent(song)) return@launch
            if (lyrics == null || lyrics.lines.isEmpty()) {
                lyrics = tryAutoDownload(song)
                if (!isCurrent(song)) return@launch
            }
            applyLoadedLyrics(lyrics)
        }
    }

    /** Hanya lirik bersinkron yang ditampilkan; langsung disinkronkan ke posisi lagu saat ini. */
    private fun applyLoadedLyrics(lyrics: Lyrics?) {
        if (lyrics != null && lyrics.lines.isNotEmpty() && lyrics.isSynced) {
            romanized = if (isRomanizeEnabled()) buildRomanized(lyrics) else null
            currentLyrics = lyrics
            val idx = lyrics.activeIndexAt(lastPositionMs)
            if (idx in lyrics.lines.indices) {
                lastLyricIndex = idx
                showLines(lineText(lyrics, idx), lineText(lyrics, idx + 1), animate = false)
            } else {
                lastLyricIndex = -1
                showLines("♪", lineText(lyrics, 0), animate = false)
            }
        } else {
            lastLyricIndex = -1
            currentLyrics = null
            romanized = null
            setLyricText("")
        }
    }

    private fun isAutoDownloadEnabled(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_AUTO_DOWNLOAD, true)

    private fun isRomanizeEnabled(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ROMANIZE, false)

    private suspend fun tryAutoDownload(song: Song): Lyrics? {
        if (!isAutoDownloadEnabled()) {
            Log.d(TAG, "auto-download dilewati: dimatikan di pengaturan")
            return null
        }
        if (autoAttemptedThisPlay) {
            Log.d(TAG, "auto-download dilewati: sudah dicoba di putaran lagu ini")
            return null
        }
        if (!isOnline()) {
            Log.d(TAG, "auto-download dilewati: offline")
            return null
        }
        autoAttemptedThisPlay = true
        setLyricText("♪ Mencari lirik…")
        val result = LyricsManager.autoDownload(this, song)
        Log.d(TAG, "auto-download '${song.artist} - ${song.title}': $result")
        return if (result == DownloadResult.SAVED) LyricsManager.getLyricsSyncParse(this, song) else null
    }

    private fun isOnline(): Boolean = try {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    } catch (e: SecurityException) {
        true
    }

    /** Romanisasi semua baris memakai TextTransliterator (Kuromoji untuk Jepang). Jalankan di thread latar. */
    private fun buildRomanized(lyrics: Lyrics): List<String> = lyrics.lines.map { line ->
        synchronized(romanizeLock) {
            try { TextTransliterator.transliterate(line.text) } catch (e: Exception) { null }
        } ?: line.text // null = tidak perlu / gagal diromanisasi: pakai teks asli
    }

    /** Teks satu baris lirik; hasil romanisasi dipakai kalau opsinya hidup dan sudah dihitung. */
    private fun lineText(lyrics: Lyrics, index: Int): String {
        val t = lyrics.lines.getOrNull(index)?.text ?: return ""
        val shown = if (isRomanizeEnabled()) (romanized?.getOrNull(index) ?: t) else t
        return shown.ifBlank { "♪" }
    }

    private fun setLyricText(text: String) = showLines(text, "", animate = false)

    private fun showLines(current: String, next: String, animate: Boolean) {
        val root = overlayRoot ?: return
        root.post {
            val cur = tvCurrent ?: return@post
            val nxt = tvNext ?: return@post
            colorAnimator?.cancel()
            root.animate().cancel()
            nxt.animate().cancel()

            val distance = cur.height.toFloat()
            cur.text = current
            nxt.text = next
            nxt.visibility = if (next.isEmpty()) View.GONE else View.VISIBLE

            if (!animate || distance <= 0f) {
                root.translationY = 0f
                cur.setTextColor(colorActive)
                nxt.alpha = 1f
                return@post
            }

            root.translationY = distance
            root.animate().translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator()).start()
            colorAnimator = ValueAnimator.ofArgb(colorUpcoming, colorActive).apply {
                duration = 320
                addUpdateListener { cur.setTextColor(it.animatedValue as Int) }
                start()
            }
            nxt.alpha = 0f
            nxt.animate().alpha(1f).setDuration(320).start()
        }
    }

    private fun updateLyricForPosition(positionMs: Int) {
        val lyrics = currentLyrics ?: return
        if (lyrics.lines.isEmpty()) return
        val idx = lyrics.activeIndexAt(positionMs)
        if (idx != lastLyricIndex && idx in lyrics.lines.indices) {
            // Hitung SEBELUM lastLyricIndex diganti, kalau tidak selisihnya selalu 0 (animasi tidak jalan)
            val animate = idx - lastLyricIndex == 1
            lastLyricIndex = idx
            showLines(lineText(lyrics, idx), lineText(lyrics, idx + 1), animate)
        }
    }

    // ==================== PlayerManager.Listener ====================
    override fun onSongChanged(song: Song?) {
        currentLyrics = null
        romanized = null
        lastLyricIndex = -1
        lastPositionMs = 0
        autoAttemptedThisPlay = false
        if (song != null) loadLyricsForSong(song) else { lyricsJob?.cancel(); setLyricText("") }
        basePlayer?.refreshState()
        updateNotification()
    }

    override fun onPlayStateChanged(isPlaying: Boolean) {
        basePlayer?.refreshState()
        updateNotification()
    }

    override fun onProgress(positionMs: Int, durationMs: Int) {
        lastPositionMs = positionMs
        updateLyricForPosition(positionMs)
    }

    override fun onModeChanged(mode: PlayerManager.PlayMode) {}
}