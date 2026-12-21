package com.example.freefify

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class LrclibResponse(
    val id: Int?,
    val trackName: String?,
    val artistName: String?,
    val albumName: String?,
    val duration: Double?,
    val syncedLyrics: String?,
    val plainLyrics: String?
)

interface LrclibApi {
    @GET("api/get")
    suspend fun getLyrics(
        @Query("artist_name") artist: String,
        @Query("track_name") track: String
    ): LrclibResponse

    @GET("api/search")
    suspend fun searchLyrics(
        @Query("q") query: String
    ): List<LrclibResponse>
}

/** Hasil unduh otomatis. NETWORK_ERROR tidak dihitung sebagai "sudah dicoba". */
enum class DownloadResult { SAVED, NOT_FOUND, NETWORK_ERROR }

object LyricsManager {

    private const val TAG = "LyricsManager"

    private val api: LrclibApi by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                // LRCLIB meminta klien menyebut identitas aplikasinya
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "Freefify/1.0")
                        .build()
                )
            }
            .build()

        Retrofit.Builder()
            .baseUrl("https://lrclib.net/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(LrclibApi::class.java)
    }

    private fun cacheDir(context: Context): File =
        File(context.filesDir, "lyrics").apply { mkdirs() }

    private fun cacheFile(context: Context, song: Song): File =
        File(cacheDir(context), "${song.id}.lrc")

    fun hasLyrics(context: Context, song: Song): Boolean =
        cacheFile(context, song).exists()

    /** Ambil lirik dari cache atau download otomatis */
    suspend fun getLyrics(context: Context, song: Song): Lyrics? {
        val file = cacheFile(context, song)
        if (file.exists()) {
            return LrcParser.parse(file.readText())
        }
        return downloadLyrics(context, song)
    }

    // =====================================================================
    //  UNDUH OTOMATIS
    // =====================================================================

    /** Dipakai tombol "Unduh" di MainActivity (tanda tangan tidak berubah). */
    suspend fun downloadLyrics(context: Context, song: Song): Lyrics? {
        return if (autoDownload(context, song) == DownloadResult.SAVED)
            getLyricsSyncParse(context, song)
        else null
    }

    /**
     * Cari lirik yang paling cocok dan simpan.
     * 1. Coba pencarian persis (/api/get) kalau artis diketahui.
     * 2. Kalau tidak ada lirik bersinkron, cari lewat /api/search lalu pilih yang paling cocok
     *    (judul + artis cocok, lirik bersinkron diutamakan).
     */
    suspend fun autoDownload(context: Context, song: Song): DownloadResult {
        val title = cleanTitle(song.title)
        val artist = cleanArtist(song.artist)
        Log.d(TAG, "autoDownload: artis='$artist' judul='$title' (asli: '${song.artist}' - '${song.title}')")
        if (title.isBlank()) return DownloadResult.NOT_FOUND

        return try {
            var best: LrclibResponse? = null

            // 1. Pencarian persis
            if (artist.isNotBlank()) {
                best = try {
                    api.getLyrics(artist, title)
                } catch (e: HttpException) {
                    if (e.code() == 404) null else throw e
                }
            }

            // 2. Pencarian longgar, kalau belum ada lirik bersinkron
            if (best?.syncedLyrics.isNullOrBlank()) {
                val query = if (artist.isNotBlank()) "$artist $title" else title
                val candidates = api.searchLyrics(query)
                val pick = pickBest(candidates, title, artist)
                Log.d(TAG, "search '$query': ${candidates.size} hasil, terpilih: ${pick?.artistName} - ${pick?.trackName}")
                if (pick != null) best = pick
            }

            val text = best?.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: best?.plainLyrics?.takeIf { it.isNotBlank() }

            if (text == null) {
                DownloadResult.NOT_FOUND
            } else {
                saveLyrics(context, song, text)
                DownloadResult.SAVED
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "autoDownload: masalah jaringan: ${e.message}")
            DownloadResult.NETWORK_ERROR
        } catch (e: HttpException) {
            Log.w(TAG, "autoDownload: HTTP ${e.code()}")
            if (e.code() == 429 || e.code() in 500..599) DownloadResult.NETWORK_ERROR
            else DownloadResult.NOT_FOUND
        } catch (e: Exception) {
            Log.e(TAG, "autoDownload gagal", e)
            DownloadResult.NOT_FOUND
        }
    }

    // ---------- Pembersihan nama file & pencocokan ----------
    private val bracketRegex = Regex("""\s*[\(\[\{][^\)\]\}]*[\)\]\}]""")
    private val featRegex = Regex("""(?i)\s*[\(\[]?\s*(feat\.?|ft\.?|featuring)\s.*$""")
    private val junkRegex =
        Regex("""(?i)\b(official\s*(music\s*)?(video|audio)|lyric\s*video|lyrics?|video\s*clip|hd|hq|mv)\b""")
    private val trackNumRegex = Regex("""^\s*\d{1,3}\s*[.\-_)]\s*""")
    private val spaceRegex = Regex("""\s+""")
    private val nonWordRegex = Regex("""[^\p{L}\p{N}]+""")

    private fun cleanTitle(raw: String): String {
        var s = raw.replace('_', ' ')
        s = trackNumRegex.replace(s, "")
        s = bracketRegex.replace(s, "")
        s = featRegex.replace(s, "")
        s = junkRegex.replace(s, "")
        return spaceRegex.replace(s, " ").trim(' ', '-')
    }

    private fun cleanArtist(raw: String): String {
        if (raw.isBlank() || raw.equals("Unknown Artist", ignoreCase = true)) return ""
        var s = raw.replace('_', ' ')
        s = bracketRegex.replace(s, "")
        s = featRegex.replace(s, "")
        s = s.substringBefore(",").substringBefore(" & ")
        return spaceRegex.replace(s, " ").trim(' ', '-')
    }

    private fun norm(s: String): String =
        spaceRegex.replace(nonWordRegex.replace(s.lowercase(), " "), " ").trim()

    private fun pickBest(list: List<LrclibResponse>, title: String, artist: String): LrclibResponse? {
        val t = norm(title)
        val a = norm(artist)
        return list
            .map { it to score(it, t, a) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    /** Skor 0 = tidak cocok. Makin tinggi makin cocok; lirik bersinkron diberi bonus. */
    private fun score(r: LrclibResponse, t: String, a: String): Int {
        val rt = norm(r.trackName.orEmpty())
        val ra = norm(r.artistName.orEmpty())
        if (rt.isEmpty()) return 0

        val hasSynced = !r.syncedLyrics.isNullOrBlank()
        val hasPlain = !r.plainLyrics.isNullOrBlank()
        if (!hasSynced && !hasPlain) return 0

        var sc = when {
            rt == t -> 4
            a.isNotEmpty() && rt.length >= 3 && (rt.contains(t) || t.contains(rt)) -> 2
            // Artis tidak diketahui (nama file tanpa " - "): judul hasil harus ada di nama file
            // dan artis hasil juga harus ada di nama file, supaya tidak salah lagu.
            a.isEmpty() && rt.length >= 4 && ra.isNotEmpty() && t.contains(rt) && t.contains(ra) -> 3
            else -> return 0
        }

        if (a.isNotEmpty()) {
            sc += when {
                ra == a -> 3
                ra.isNotEmpty() && (ra.contains(a) || a.contains(ra)) -> 2
                else -> return 0
            }
        }
        if (hasSynced) sc += 3
        return sc
    }

    // =====================================================================
    //  PENCARIAN & PENYIMPANAN MANUAL
    // =====================================================================

    /** Cari lagu di LRCLIB berdasarkan query */
    suspend fun search(context: Context, query: String): List<LrclibResponse> {
        return try {
            if (query.isBlank()) return emptyList()
            api.searchLyrics(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /** Simpan lirik manual (dari user) */
    fun saveManual(context: Context, song: Song, lrcText: String): Lyrics? {
        return try {
            if (lrcText.isBlank()) return null
            saveLyrics(context, song, lrcText)
            LrcParser.parse(lrcText)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** Baca lirik mentah (string LRC) dari cache — untuk edit/pre-fill */
    fun getLyricsSync(context: Context, song: Song): String? {
        val file = cacheFile(context, song)
        return if (file.exists()) file.readText() else null
    }

    private fun saveLyrics(context: Context, song: Song, lrcText: String) {
        val file = cacheFile(context, song)
        file.parentFile?.mkdirs()
        file.writeText(lrcText)
    }

    /** Baca lirik dari cache dan langsung parse (untuk service background) */
    fun getLyricsSyncParse(context: Context, song: Song): Lyrics? {
        val file = cacheFile(context, song)
        return if (file.exists()) {
            try {
                LrcParser.parse(file.readText())
            } catch (e: Exception) {
                null
            }
        } else null
    }

    fun deleteLyrics(context: Context, song: Song) {
        cacheFile(context, song).delete()
    }
}