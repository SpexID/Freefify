package com.example.freefify

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

class MainActivity : AppCompatActivity(), PlayerManager.Listener {

    // ---------- Data & views ----------
    private lateinit var adapter: SongAdapter
    private val allSongs = mutableListOf<Song>()
    private lateinit var tvSongCount: TextView
    private lateinit var etSearch: EditText
    private var tvQueueBadge: TextView? = null

    // Mini player
    private lateinit var miniPlayer: LinearLayout
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniArtist: TextView
    private lateinit var tvMiniTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnShuffle: ImageButton

    // ✅ FITUR LIRIK MELAYANG
    private var pendingOverlayStart = false

    private var isUserSeeking = false
    private val idGen = AtomicLong(1L)

    private companion object {
        const val MAX_LYRIC_RESULTS = 10 // jumlah maksimal hasil pencarian lirik yang ditampilkan
    }

    private val audioExtensions = setOf(
        "mp3", "m4a", "aac", "wav", "flac", "ogg", "opus",
        "wma", "mid", "midi", "amr", "3gp", "mp4", "mka", "aiff", "aif"
    )

    private val queueListener: (List<Song>) -> Unit = { songs ->
        runOnUiThread { updateQueueBadge(songs.size) }
    }

    private val pickFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                persistUriPermission(uri)
                scanFolder(uri)
            } else {
                Toast.makeText(this, "Tidak ada folder dipilih", Toast.LENGTH_SHORT).show()
            }
        }

    // =====================================================================
    //  LIFECYCLE
    // =====================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // ✅ Minta izin notifikasi (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }

        // Toolbar + drawer
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        val drawer = findViewById<DrawerLayout>(R.id.drawer_layout)
//        // Toolbar + drawer
//        val toolbar = findViewById<Toolbar>(R.id.toolbar)
//        setSupportActionBar(toolbar)
//        val drawer = findViewById<DrawerLayout>(R.id.drawer_layout)
//        supportActionBar?.setDisplayHomeAsUpEnabled(true)
//        toolbar.setNavigationOnClickListener {
//            drawer.openDrawer(androidx.core.view.GravityCompat.START)
//        }

        // Tombol pilih folder
        findViewById<ImageButton>(R.id.btnPickFolder).setOnClickListener {
            pickFolderLauncher.launch(null)
        }

        // Views
        val rvSongs = findViewById<RecyclerView>(R.id.rvSongs)
        tvSongCount = findViewById(R.id.tvSongCount)
        etSearch = findViewById(R.id.etSearch)

        miniPlayer = findViewById(R.id.miniPlayer)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniArtist = findViewById(R.id.tvMiniArtist)
        tvMiniTime = findViewById(R.id.tvMiniTime)
        seekBar = findViewById(R.id.seekBar)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnShuffle = findViewById(R.id.btnShuffle)

        setupMiniPlayerControls()

        // ✅ FITUR LIRIK MELAYANG — tombol toggle
        val btnFloating = findViewById<ImageButton>(R.id.btnFloatingLyrics)
        btnFloating.setOnClickListener { toggleFloatingLyrics() }       // tap: nyala / mati
        btnFloating.setOnLongClickListener {                            // tahan: pengaturan
            showLyricsSettingsDialog()
            true
        }

        // Adapter
        adapter = SongAdapter(
            songs = mutableListOf(),
            onMoveUp = { pos -> adapter.moveToTop(pos) },
            onDownload = { pos ->
                val song = adapter.currentList().getOrNull(pos) ?: return@SongAdapter
                song.isDownloaded = !song.isDownloaded
                Toast.makeText(
                    this,
                    if (song.isDownloaded) "⬇ Mengunduh ${song.title}"
                    else "Batal unduh ${song.title}",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onQueue = { pos ->
                val song = adapter.currentList().getOrNull(pos) ?: return@SongAdapter
                val added = QueueManager.add(song)
                Toast.makeText(
                    this,
                    if (added) "➕ ${song.title} masuk queue"
                    else "⚠ ${song.title} sudah ada di queue",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDownloadLyrics = { pos -> downloadLyrics(pos) }
        )

        rvSongs.layoutManager = LinearLayoutManager(this)
        rvSongs.adapter = adapter
        updateSongCount(0)

        // Klik item → putar dari main list
        adapter.setOnItemClick { pos ->
            val song = adapter.currentList().getOrNull(pos) ?: return@setOnItemClick
            PlayerManager.playFromMainList(this, song, allSongs)
        }

        // Search
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                val q = s?.toString()?.trim()?.lowercase().orEmpty()
                val filtered = if (q.isEmpty()) allSongs
                else allSongs.filter {
                    it.title.lowercase().contains(q) ||
                            it.artist.lowercase().contains(q)
                }
                adapter.submitList(filtered)
                updateSongCount(filtered.size)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        QueueManager.addListener(queueListener)
        PlayerManager.addListener(this)

        // Kalau sudah ada lagu aktif, pastikan notifikasi media hidup
        if (PlayerManager.currentSong() != null) ensureMusicService()

        // Auto load folder terakhir
        val lastUri = getSharedPreferences("freefify", MODE_PRIVATE)
            .getString("last_folder_uri", null)
        if (lastUri != null) scanFolder(Uri.parse(lastUri))
    }

    override fun onDestroy() {
        super.onDestroy()
        QueueManager.removeListener(queueListener)
        PlayerManager.removeListener(this)
    }

    // ✅ FITUR LIRIK MELAYANG — cek ulang izin saat kembali dari Settings
    override fun onResume() {
        super.onResume()
        if (pendingOverlayStart && Settings.canDrawOverlays(this)) {
            pendingOverlayStart = false
            startFloatingLyricsService()
        }
    }

    // =====================================================================
    //  MINI PLAYER SETUP
    // =====================================================================
    private fun setupMiniPlayerControls() {
        btnPlayPause.setOnClickListener { PlayerManager.togglePlayPause(this) }
        findViewById<ImageButton>(R.id.btnNext).setOnClickListener { PlayerManager.next(this) }
        findViewById<ImageButton>(R.id.btnPrev).setOnClickListener { PlayerManager.previous(this) }
        btnShuffle.setOnClickListener { PlayerManager.cycleMode() }

        findViewById<ImageButton>(R.id.btnMiniLyrics).setOnClickListener {
            openLyricsForCurrentSong()
        }

        // Set ikon awal tanpa Toast
        updateModeIcon(PlayerManager.mode, showToast = false)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = PlayerManager.durationMs()
                    val target = (dur * progress) / 100
                    tvMiniTime.text = "${formatTime(target)} / ${formatTime(dur)}"
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { isUserSeeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserSeeking = false
                val dur = PlayerManager.durationMs()
                val target = (dur * (sb?.progress ?: 0)) / 100
                PlayerManager.seekTo(target)
            }
        })
    }

    // =====================================================================
    //  ✅ FITUR LIRIK MELAYANG
    // =====================================================================

    /** Tap: nyalakan / matikan lirik melayang. Tahan tombol: buka pengaturan. */
    private fun toggleFloatingLyrics() {
        val enabled = getSharedPreferences(FloatingLyricsService.PREFS, MODE_PRIVATE)
            .getBoolean(FloatingLyricsService.KEY_OVERLAY_ENABLED, false)
        if (enabled) {
            setOverlayEnabled(false)
            Toast.makeText(this, "⏹️ Lirik melayang dimatikan", Toast.LENGTH_SHORT).show()
        } else {
            checkOverlayPermissionAndStart()
        }
    }

    /** Cek izin overlay, minta kalau belum ada, lalu nyalakan overlay */
    private fun checkOverlayPermissionAndStart() {
        if (Settings.canDrawOverlays(this)) {
            startFloatingLyricsService()
        } else {
            pendingOverlayStart = true
            Toast.makeText(
                this,
                "Aktifkan izin 'Tampil di atas aplikasi lain' untuk Freefify",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    /** Nyalakan overlay lirik (service notifikasi media tetap berjalan terpisah) */
    private fun startFloatingLyricsService() {
        setOverlayEnabled(true)
        Toast.makeText(
            this,
            "🎤 Lirik melayang aktif (tahan tombol untuk pengaturan)",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun setOverlayEnabled(enabled: Boolean) {
        getSharedPreferences(FloatingLyricsService.PREFS, MODE_PRIVATE)
            .edit().putBoolean(FloatingLyricsService.KEY_OVERLAY_ENABLED, enabled).apply()
        if (enabled) ensureMusicService()
        FloatingLyricsService.instance?.refreshOverlay()
    }

    /**
     * Pastikan FloatingLyricsService (notifikasi media) hidup.
     * Dipanggil saat lagu mulai diputar, tidak tergantung tombol lirik.
     */
    private fun ensureMusicService() {
        if (FloatingLyricsService.instance != null) return
        try {
            ContextCompat.startForegroundService(
                this, Intent(this, FloatingLyricsService::class.java)
            )
        } catch (e: Exception) {
            Log.e("MainActivity", "Gagal menjalankan service", e)
        }
    }

    /**
     * Pengaturan lirik melayang:
     *  1. Posisi lirik (atas / kiri / kanan / bawah)
     *  2. Unduh lirik otomatis (hidup / mati)
     *  3. Romanisasi lirik non-Latin (hidup / mati)
     * Setiap perubahan langsung berlaku dan tersimpan.
     */
    private fun showLyricsSettingsDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_lyrics_settings, null)
        val prefs = getSharedPreferences(FloatingLyricsService.PREFS, MODE_PRIVATE)

        val rgPosition = view.findViewById<RadioGroup>(R.id.rgPosition)
        val rgAuto = view.findViewById<RadioGroup>(R.id.rgAutoDownload)

        val positions = mapOf(
            R.id.rbPosTop to "top",
            R.id.rbPosLeft to "left",
            R.id.rbPosRight to "right",
            R.id.rbPosBottom to "bottom"
        )

        // Nilai awal
        val currentPos = prefs.getString(FloatingLyricsService.KEY_LYRICS_POSITION, "bottom")
        rgPosition.check(
            positions.entries.firstOrNull { it.value == currentPos }?.key ?: R.id.rbPosBottom
        )
        rgAuto.check(
            if (prefs.getBoolean(FloatingLyricsService.KEY_AUTO_DOWNLOAD, true)) R.id.rbAutoOn
            else R.id.rbAutoOff
        )

        // Simpan & terapkan saat berubah
        rgPosition.setOnCheckedChangeListener { _, checkedId ->
            val pos = positions[checkedId] ?: return@setOnCheckedChangeListener
            prefs.edit().putString(FloatingLyricsService.KEY_LYRICS_POSITION, pos).apply()
            FloatingLyricsService.instance?.refreshOverlay()
        }
        rgAuto.setOnCheckedChangeListener { _, checkedId ->
            prefs.edit()
                .putBoolean(FloatingLyricsService.KEY_AUTO_DOWNLOAD, checkedId == R.id.rbAutoOn)
                .apply()
        }

        // Romanisasi lirik (default: mati)
        val rgRomanize = view.findViewById<RadioGroup>(R.id.rgRomanize)
        rgRomanize.check(
            if (prefs.getBoolean(FloatingLyricsService.KEY_ROMANIZE, false)) R.id.rbRomanOn
            else R.id.rbRomanOff
        )
        rgRomanize.setOnCheckedChangeListener { _, checkedId ->
            prefs.edit()
                .putBoolean(FloatingLyricsService.KEY_ROMANIZE, checkedId == R.id.rbRomanOn)
                .apply()
            FloatingLyricsService.instance?.redrawLyrics() // baris yang tampil langsung ikut berubah
        }

        AlertDialog.Builder(this)
            .setView(view)
            .setPositiveButton("Tutup", null)
            .show()
    }

    // =====================================================================
    //  LIRIK — Dialog terpadu (cari / edit / hapus / paste manual)
    // =====================================================================

    private fun downloadLyrics(pos: Int) {
        val song = adapter.currentList().getOrNull(pos) ?: return
        showLyricsManagerDialog(song, pos)
    }

    private fun showLyricsManagerDialog(song: Song, pos: Int) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_download_lyrics, null)
        val etQuery = dialogView.findViewById<EditText>(R.id.etSearchQuery)
        val btnSearch = dialogView.findViewById<ImageButton>(R.id.btnSearch)
        val progress = dialogView.findViewById<ProgressBar>(R.id.progressSearch)
        val llResults = dialogView.findViewById<LinearLayout>(R.id.llResults)
        val svResults = dialogView.findViewById<ScrollView>(R.id.svResults)
        val tvNoResults = dialogView.findViewById<TextView>(R.id.tvNoResults)
        val btnPasteManual = dialogView.findViewById<android.widget.Button>(R.id.btnPasteManual)
        val tvTargetSong = dialogView.findViewById<TextView>(R.id.tvTargetSong)
        val llManageButtons = dialogView.findViewById<LinearLayout>(R.id.llManageButtons)
        val btnEditLyrics = dialogView.findViewById<android.widget.Button>(R.id.btnEditLyrics)
        val btnDeleteLyrics = dialogView.findViewById<android.widget.Button>(R.id.btnDeleteLyrics)
        val tvLyricsStatus = dialogView.findViewById<TextView>(R.id.tvLyricsStatus)

        val hasLyrics = LyricsManager.hasLyrics(this, song)

        val initialQuery = "${song.title} ${song.artist}".trim()
        etQuery.setText(initialQuery)
        etQuery.setSelection(initialQuery.length)
        tvTargetSong.text = "Untuk: ${song.title} — ${song.artist}"

        if (hasLyrics) {
            llManageButtons.visibility = View.VISIBLE
            tvLyricsStatus.visibility = View.VISIBLE
            tvLyricsStatus.text = "✅ Lirik sudah tersimpan"
            btnPasteManual.text = "📋 Ganti dengan Lirik Manual Baru"
        } else {
            llManageButtons.visibility = View.GONE
            tvLyricsStatus.visibility = View.GONE
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setNegativeButton("Batal", null)
            .create()

        fun performSearch() {
            val query = etQuery.text.toString().trim()
            if (query.isBlank()) return

            progress.visibility = View.VISIBLE
            llResults.removeAllViews()
            tvNoResults.visibility = View.GONE
            svResults.visibility = View.GONE

            lifecycleScope.launch {
                val results = withContext(Dispatchers.IO) {
                    LyricsManager.search(this@MainActivity, query)
                }
                progress.visibility = View.GONE

                if (results.isEmpty()) {
                    tvNoResults.visibility = View.VISIBLE
                    return@launch
                }

                svResults.visibility = View.VISIBLE
                // Batasi jumlah hasil yang ditampilkan supaya daftar tidak terlalu panjang
                results.take(MAX_LYRIC_RESULTS).forEach { item ->
                    val row = layoutInflater.inflate(R.layout.item_search_result, llResults, false)
                    row.findViewById<TextView>(R.id.tvResultTitle).text =
                        item.trackName ?: "(tanpa judul)"
                    row.findViewById<TextView>(R.id.tvResultArtist).text =
                        "${item.artistName ?: "?"}${if (item.albumName != null) " • ${item.albumName}" else ""}"

                    val tvSync = row.findViewById<TextView>(R.id.tvSyncBadge)
                    if (item.syncedLyrics != null) {
                        tvSync.text = "SYNC"
                        tvSync.visibility = View.VISIBLE
                    } else if (item.plainLyrics != null) {
                        tvSync.text = "PLAIN"
                        tvSync.visibility = View.VISIBLE
                    } else {
                        tvSync.visibility = View.GONE
                    }

                    row.setOnClickListener {
                        val lrcText = item.syncedLyrics ?: item.plainLyrics
                        if (lrcText != null) {
                            LyricsManager.saveManual(this@MainActivity, song, lrcText)
                            Toast.makeText(this@MainActivity, "✅ Lirik disimpan", Toast.LENGTH_SHORT).show()
                            adapter.notifyItemChanged(pos)
                            dialog.dismiss()
                        }
                    }
                    llResults.addView(row)
                }

                // Batasi tinggi daftar: kalau lebih tinggi dari batas, daftar di-scroll
                // di dalam kotaknya sendiri, jadi tombol di bawah tidak terdorong keluar layar.
                val maxHeightPx = (260 * resources.displayMetrics.density).toInt()
                svResults.post {
                    val lp = svResults.layoutParams
                    lp.height = if (llResults.height > maxHeightPx) maxHeightPx
                    else ViewGroup.LayoutParams.WRAP_CONTENT
                    svResults.layoutParams = lp
                }
            }
        }

        btnSearch.setOnClickListener { performSearch() }
        etQuery.setOnEditorActionListener { _, _, _ ->
            performSearch()
            true
        }

        btnPasteManual.setOnClickListener {
            dialog.dismiss()
            showPasteManualDialog(song, pos, isEdit = false)
        }

        btnEditLyrics.setOnClickListener {
            dialog.dismiss()
            showPasteManualDialog(song, pos, isEdit = true)
        }

        btnDeleteLyrics.setOnClickListener {
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Hapus Lirik?")
                .setMessage("Lirik untuk \"${song.title}\" akan dihapus.")
                .setPositiveButton("Hapus") { _, _ ->
                    LyricsManager.deleteLyrics(this@MainActivity, song)
                    adapter.notifyItemChanged(pos)
                    Toast.makeText(this@MainActivity, "🗑️ Lirik dihapus", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        performSearch()
        dialog.show()
    }

    private fun showPasteManualDialog(song: Song, pos: Int, isEdit: Boolean = false) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_paste_lyrics, null)
        val etInput = dialogView.findViewById<EditText>(R.id.etLyricsInput)
        val btnPaste = dialogView.findViewById<android.widget.Button>(R.id.btnPasteFromClipboard)
        val btnSave = dialogView.findViewById<android.widget.Button>(R.id.btnSaveManual)

        if (isEdit) {
            val existing = LyricsManager.getLyricsSync(this, song)
            if (existing != null) {
                etInput.setText(existing)
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setNegativeButton("Batal", null)
            .create()

        btnPaste.setOnClickListener {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            if (clip != null && clip.itemCount > 0) {
                etInput.setText(clip.getItemAt(0).text)
            } else {
                Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show()
            }
        }

        btnSave.setOnClickListener {
            val text = etInput.text.toString()
            if (text.isBlank()) {
                Toast.makeText(this, "Lirik kosong", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val lyrics = LyricsManager.saveManual(this, song, text)
            if (lyrics != null) {
                Toast.makeText(this, "✅ Lirik disimpan", Toast.LENGTH_SHORT).show()
                adapter.notifyItemChanged(pos)
                dialog.dismiss()
            } else {
                Toast.makeText(this, "❌ Gagal menyimpan", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.show()
    }

    private fun openLyricsForCurrentSong() {
        val song = PlayerManager.currentSong()
        if (song == null) {
            Toast.makeText(this, "Belum ada lagu diputar", Toast.LENGTH_SHORT).show()
            return
        }

        if (!LyricsManager.hasLyrics(this, song)) {
            AlertDialog.Builder(this)
                .setTitle("Lirik belum ada")
                .setMessage("Unduh lirik untuk \"${song.title}\" dari LRCLIB?")
                .setPositiveButton("Unduh") { _, _ ->
                    lifecycleScope.launch {
                        Toast.makeText(this@MainActivity, "Mengunduh lirik…", Toast.LENGTH_SHORT).show()
                        val lyrics = withContext(Dispatchers.IO) {
                            LyricsManager.downloadLyrics(this@MainActivity, song)
                        }
                        if (lyrics != null) {
                            Toast.makeText(this@MainActivity, "✅ Lirik tersedia", Toast.LENGTH_SHORT).show()
                            val visiblePos = adapter.currentList().indexOfFirst { it.id == song.id }
                            if (visiblePos >= 0) adapter.notifyItemChanged(visiblePos)
                            LyricsBottomSheet.newInstance(song)
                                .show(supportFragmentManager, "lyrics")
                        } else {
                            val visiblePos = adapter.currentList().indexOfFirst { it.id == song.id }
                            showLyricsManagerDialog(song, visiblePos)
                        }
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
            return
        }

        LyricsBottomSheet.newInstance(song).show(supportFragmentManager, "lyrics")
    }

    // =====================================================================
    //  PlayerManager.Listener
    // =====================================================================
    override fun onSongChanged(song: Song?) {
        runOnUiThread {
            if (song == null) {
                miniPlayer.visibility = View.GONE
            } else {
                miniPlayer.visibility = View.VISIBLE
                tvMiniTitle.text = song.title
                tvMiniArtist.text = song.artist
                ensureMusicService() // notifikasi media muncul begitu lagu diputar
            }
        }
    }

    override fun onPlayStateChanged(isPlaying: Boolean) {
        runOnUiThread {
            btnPlayPause.setImageResource(
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            )
        }
    }

    override fun onProgress(positionMs: Int, durationMs: Int) {
        runOnUiThread {
            if (!isUserSeeking && durationMs > 0) {
                seekBar.progress = (positionMs * 100) / durationMs
                tvMiniTime.text = "${formatTime(positionMs)} / ${formatTime(durationMs)}"
            }
        }
    }

    override fun onModeChanged(mode: PlayerManager.PlayMode) {
        runOnUiThread { updateModeIcon(mode, showToast = true) }
    }

    private fun updateModeIcon(mode: PlayerManager.PlayMode, showToast: Boolean = true) {
        val (icon, hint) = when (mode) {
            PlayerManager.PlayMode.LINEAR   -> R.drawable.ic_play       to "Linear"
            PlayerManager.PlayMode.LOOP_ALL -> R.drawable.ic_repeat     to "Loop All"
            PlayerManager.PlayMode.LOOP_ONE -> R.drawable.ic_repeat_one to "Loop One"
            PlayerManager.PlayMode.SHUFFLE  -> R.drawable.ic_shuffle    to "Shuffle"
        }
        btnShuffle.setImageResource(icon)
        if (showToast) {
            Toast.makeText(this, "Mode: $hint", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatTime(ms: Int): String {
        val totalSec = ms / 1000
        return "%02d:%02d".format(totalSec / 60, totalSec % 60)
    }

    // =====================================================================
    //  FOLDER SCAN
    // =====================================================================
    private fun persistUriPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {}
        getSharedPreferences("freefify", MODE_PRIVATE)
            .edit().putString("last_folder_uri", uri.toString()).apply()
    }

    private fun scanFolder(treeUri: Uri) {
        val root = DocumentFile.fromTreeUri(this, treeUri) ?: run {
            Toast.makeText(this, "Folder tidak bisa dibaca", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Memindai folder…", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { walk(root) }
            allSongs.clear()
            allSongs.addAll(found)
            adapter.submitList(allSongs.toList())
            updateSongCount(found.size)

            PlayerManager.setMainList(allSongs.toList())

            Toast.makeText(
                this@MainActivity,
                if (found.isEmpty()) "Tidak ada file audio ditemukan"
                else "✅ ${found.size} lagu ditemukan",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun walk(dir: DocumentFile): List<Song> {
        val result = mutableListOf<Song>()
        for (f in dir.listFiles()) {
            if (f.isDirectory) result.addAll(walk(f))
            else if (f.isFile) {
                val name = f.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in audioExtensions) {
                    val raw = name.substringBeforeLast('.').ifBlank { name }
                    val (t, a) = splitArtistTitle(raw)
                    result.add(Song(
                        id = idGen.getAndIncrement(),
                        title = t,
                        artist = a,
                        uri = f.uri.toString()
                    ))
                }
            }
        }
        return result
    }

    private fun splitArtistTitle(raw: String): Pair<String, String> {
        val dash = raw.indexOf(" - ")
        return if (dash > 0) {
            val artist = raw.substring(0, dash).trim()
            val title = raw.substring(dash + 3).trim()
            if (title.isNotEmpty() && artist.isNotEmpty()) title to artist
            else raw to "Unknown Artist"
        } else raw to "Unknown Artist"
    }

    // =====================================================================
    //  TOOLBAR MENU (queue + badge)
    // =====================================================================
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        val queueItem = menu.findItem(R.id.action_queue)
        val actionView = queueItem.actionView
        if (actionView != null) {
            tvQueueBadge = actionView.findViewById(R.id.tvQueueBadge)
            actionView.findViewById<View>(R.id.btnQueueTop).setOnClickListener {
                showQueueDialog()
            }
            updateQueueBadge(QueueManager.count())
        }
        return true
    }

    private fun updateQueueBadge(count: Int) {
        val badge = tvQueueBadge ?: return
        if (count <= 0) badge.visibility = View.GONE
        else {
            badge.visibility = View.VISIBLE
            badge.text = if (count > 99) "99+" else count.toString()
        }
    }

    // =====================================================================
    //  DIALOG QUEUE
    // =====================================================================
    private fun showQueueDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_queue, null)
        val container = dialogView.findViewById<LinearLayout>(R.id.llQueueContainer)
        val tvEmpty = dialogView.findViewById<TextView>(R.id.tvQueueEmpty)

        fun renderQueue() {
            container.removeAllViews()
            val songs = QueueManager.list()
            if (songs.isEmpty()) {
                tvEmpty.visibility = View.VISIBLE
                return
            }
            tvEmpty.visibility = View.GONE

            songs.forEachIndexed { index, song ->
                val row = layoutInflater.inflate(R.layout.item_queue, container, false)
                row.findViewById<TextView>(R.id.tvQueueNumber).text = (index + 1).toString()
                row.findViewById<TextView>(R.id.tvTitle).text = song.title
                row.findViewById<TextView>(R.id.tvArtist).text = song.artist

                val btnUp = row.findViewById<View>(R.id.btnUp)
                btnUp.isEnabled = index > 0
                btnUp.alpha = if (index > 0) 1f else 0.3f
                btnUp.setOnClickListener {
                    if (QueueManager.moveUp(index)) renderQueue()
                }

                val btnDown = row.findViewById<View>(R.id.btnDown)
                btnDown.isEnabled = index < songs.size - 1
                btnDown.alpha = if (index < songs.size - 1) 1f else 0.3f
                btnDown.setOnClickListener {
                    if (QueueManager.moveDown(index)) renderQueue()
                }

                row.findViewById<View>(R.id.btnRemove).setOnClickListener {
                    QueueManager.remove(song)
                    Toast.makeText(this, "➖ ${song.title} dihapus dari queue", Toast.LENGTH_SHORT).show()
                    renderQueue()
                }
                container.addView(row)
            }
        }

        renderQueue()

        AlertDialog.Builder(this)
            .setView(dialogView)
            .setPositiveButton("Tutup", null)
            .setNegativeButton("Kosongkan") { _, _ ->
                QueueManager.clear()
                Toast.makeText(this, "Queue dikosongkan", Toast.LENGTH_SHORT).show()
            }
            .create()
            .apply {
                window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                show()
            }
    }

    private fun updateSongCount(count: Int) {
        tvSongCount.text = "Cari $count lagumu"
    }
}