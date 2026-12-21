package com.example.freefify

import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.annotation.RequiresApi

/**
 * Mengubah lirik non-Latin (Korea, Jepang, China, dll.) menjadi huruf Latin.
 *
 *  - Korea   : Revised Romanization, ditulis sendiri (dengan perpindahan konsonan akhir, mis. 한국어 -> hangugeo)
 *  - Jepang  : kana -> romaji lewat ICU bawaan Android (API 24+). Kanji TIDAK diubah (lihat catatan).
 *  - China   : hanzi -> pinyin tanpa tanda nada, lewat ICU bawaan Android (API 24+)
 *  - Lainnya : Cyrillic, Arab, Thai, Yunani, dll. lewat ICU "Any-Latin"
 *
 * Catatan: ICU hanya tahu bacaan Mandarin untuk hanzi. Kanji di lirik Jepang bisa punya banyak
 * bacaan, jadi dibiarkan apa adanya daripada ditulis dengan bacaan Mandarin yang salah.
 */
object LyricsRomanizer {

    private const val TAG = "LyricsRomanizer"

    private const val ID_ANY = "Any-Latin; Latin-ASCII"
    private const val ID_KANA = "[^[:Han:]] Any-Latin; Latin-ASCII" // semua kecuali hanzi/kanji

    private val cache = LruCache<String, String>(300)
    private val transliterators = HashMap<String, Any>()
    private val spaces = Regex("\\s+")

    /** Siapkan ICU lebih awal (di thread latar) supaya lirik pertama tidak tersendat. */
    fun warmUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        try {
            icu(ID_ANY)
            icu(ID_KANA)
        } catch (e: Exception) {
            Log.w(TAG, "warmUp gagal", e)
        }
    }

    /** True kalau ada huruf selain Latin (Korea, Jepang, China, Cyrillic, Arab, dst.). */
    fun needsRomanization(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) {
                val s = Character.UnicodeScript.of(cp)
                if (s != Character.UnicodeScript.LATIN &&
                    s != Character.UnicodeScript.COMMON &&
                    s != Character.UnicodeScript.INHERITED
                ) return true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    fun romanize(text: String): String {
        if (text.isBlank() || !needsRomanization(text)) return text
        cache.get(text)?.let { return it }

        var out = romanizeHangul(text)
        if (needsRomanization(out)) out = romanizeWithIcu(out)
        out = spaces.replace(out, " ").trim()

        cache.put(text, out)
        return out
    }

    // =====================================================================
    //  JEPANG / CHINA / LAINNYA (ICU)
    // =====================================================================
    private fun hasKana(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val s = Character.UnicodeScript.of(cp)
            if (s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun romanizeWithIcu(text: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return text // ICU butuh Android 7.0+
        return try {
            val t = icu(if (hasKana(text)) ID_KANA else ID_ANY)
            synchronized(t) { t.transliterate(text) }
        } catch (e: Exception) {
            Log.w(TAG, "romanisasi ICU gagal", e)
            text
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private fun icu(id: String): android.icu.text.Transliterator =
        synchronized(transliterators) {
            (transliterators[id] as? android.icu.text.Transliterator)
                ?: android.icu.text.Transliterator.getInstance(id).also { transliterators[id] = it }
        }

    // =====================================================================
    //  KOREA (Revised Romanization)
    // =====================================================================
    private val INITIALS = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h"
    )
    private val MEDIALS = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi",
        "yu", "eu", "ui", "i"
    )

    /** Bunyi konsonan akhir kalau tidak diikuti vokal (akhir kata / sebelum konsonan). */
    private val FINAL_END = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l",
        "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t"
    )

    /** Konsonan akhir + suku kata berikutnya diawali vokal: (tetap di suku ini, pindah ke suku berikutnya). */
    private val FINAL_LIAISON = arrayOf(
        "" to "", "" to "g", "" to "kk", "k" to "s", "" to "n", "n" to "j", "" to "n", "" to "d",
        "" to "r", "l" to "g", "l" to "m", "l" to "b", "l" to "s", "l" to "t", "l" to "p", "" to "r",
        "" to "m", "" to "b", "p" to "s", "" to "s", "" to "ss", "ng" to "", "" to "j", "" to "ch",
        "" to "k", "" to "t", "" to "p", "" to ""
    )

    private fun isSyllable(c: Char) = c in '\uAC00'..'\uD7A3'

    private fun romanizeHangul(text: String): String {
        if (text.none { isSyllable(it) }) return text

        val sb = StringBuilder()
        var carry = ""               // konsonan yang pindah dari suku kata sebelumnya
        var prevEndsWithL = false

        for (i in text.indices) {
            val ch = text[i]
            if (!isSyllable(ch)) {
                sb.append(ch)
                carry = ""
                prevEndsWithL = false
                continue
            }

            val code = ch - '\uAC00'
            val ini = code / 588
            val med = (code % 588) / 28
            val fin = code % 28

            val initial = when {
                ini == 11 -> carry                       // ㅇ diam: ambil konsonan yang pindah
                ini == 5 && prevEndsWithL -> "l"         // ㄹ setelah ㄹ -> "ll"
                else -> INITIALS[ini]
            }
            sb.append(initial).append(MEDIALS[med])
            carry = ""
            prevEndsWithL = false

            if (fin != 0) {
                val next = text.getOrNull(i + 1)
                val nextStartsWithVowel =
                    next != null && isSyllable(next) && (next - '\uAC00') / 588 == 11
                if (nextStartsWithVowel && fin != 21) {
                    val (stay, move) = FINAL_LIAISON[fin]
                    sb.append(stay)
                    carry = move
                } else {
                    val end = FINAL_END[fin]
                    sb.append(end)
                    prevEndsWithL = end == "l"
                }
            }
        }
        return sb.toString()
    }
}
