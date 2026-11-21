package com.example.freefify

import android.content.Context
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.File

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

object LyricsManager {

    private val api: LrclibApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://lrclib.net/")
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

    /** Download otomatis dengan artist + title dari Song */
    suspend fun downloadLyrics(context: Context, song: Song): Lyrics? {
        return try {
            if (song.artist.isBlank() || song.title.isBlank()) return null

            val response = api.getLyrics(song.artist, song.title)
            val lrcText = response.syncedLyrics ?: response.plainLyrics
            if (lrcText.isNullOrBlank()) return null

            saveLyrics(context, song, lrcText)
            LrcParser.parse(lrcText)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** Cari lagu di LRCLIB berdasarkan query */
    suspend fun search(context: Context, query: String): List<LrclibResponse> {
        return try {
            if (query.isBlank()) return emptyList()
            api.searchLyrics(query)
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
    /** Baca lirik mentah (string LRC) dari cache — untuk edit */
//    fun getLyricsSync(context: Context, song: Song): String? {
//        val file = cacheFile(context, song)
//        return if (file.exists()) file.readText() else null
//    }
//    /** Baca lirik mentah (string LRC) dari cache — untuk edit/pre-fill */
    fun getLyricsSync(context: Context, song: Song): String? {
        val file = cacheFile(context, song)
        return if (file.exists()) file.readText() else null
    }
    private fun saveLyrics(context: Context, song: Song, lrcText: String) {
        val file = cacheFile(context, song)
        file.parentFile?.mkdirs()
        file.writeText(lrcText)
    }

    fun deleteLyrics(context: Context, song: Song) {
        cacheFile(context, song).delete()
    }
}