package com.example.freefify

import android.icu.text.Transliterator as ICU4JTransliterator
import com.atilika.kuromoji.ipadic.Tokenizer

object TextTransliterator {

    private val cache = mutableMapOf<String, String?>()

    /** Kuromoji tokenizer — lazy load (butuh ~1–2 detik saat pertama) */
    private val kuromoji: Tokenizer by lazy { Tokenizer() }

    fun transliterate(text: String): String? {
        if (text.isBlank()) return null
        cache[text]?.let { return it }

        val script = detectScript(text)
        val result = when (script) {
            Script.JAPANESE -> transliterateJapanese(text)
            Script.KOREAN   -> transliterateKorean(text)
            Script.CHINESE  -> transliterateChinese(text)
            Script.ARABIC   -> transliterateArabic(text)
            Script.THAI     -> transliterateThai(text)
            else            -> null
        }
        cache[text] = result
        return result
    }

    enum class Script { JAPANESE, KOREAN, CHINESE, ARABIC, THAI, LATIN, UNKNOWN }

    private fun detectScript(text: String): Script {
        var hasHiragana = false
        var hasKatakana = false
        var hasHangul = false
        var hasHan = false
        var hasArabic = false
        var hasThai = false
        var hasLatin = false

        for (c in text) {
            when {
                c in '\u3040'..'\u309F' -> hasHiragana = true
                c in '\u30A0'..'\u30FF' -> hasKatakana = true
                c in '\uAC00'..'\uD7AF' -> hasHangul = true
                c in '\u4E00'..'\u9FFF' -> hasHan = true
                c in '\u0600'..'\u06FF' -> hasArabic = true
                c in '\u0E00'..'\u0E7F' -> hasThai = true
                c.isLetter() && c.code < 0x0250 -> hasLatin = true
            }
        }

        return when {
            hasHiragana || hasKatakana -> Script.JAPANESE
            hasHangul -> Script.KOREAN
            hasHan -> Script.CHINESE
            hasArabic -> Script.ARABIC
            hasThai -> Script.THAI
            hasLatin -> Script.LATIN
            else -> Script.UNKNOWN
        }
    }

    // ============ JEPANG (pakai Kuromoji) ============

    private fun transliterateJapanese(text: String): String? = try {
        val result = japaneseToRomaji(text)
        result.takeIf { it != text }
    } catch (e: Exception) { null }

    /**
     * Konversi teks Jepang ke romaji menggunakan Kuromoji.
     * Setiap token (kata) dianalisis, lalu reading (katakana) dikonversi ke romaji.
     */
    private fun japaneseToRomaji(text: String): String {
        val tokens = kuromoji.tokenize(text)
        val result = StringBuilder()

        tokens.forEach { token ->
            val reading = token.reading
            if (reading != null && reading != "*") {
                val romaji = katakanaToRomaji(reading)
                val surface = token.surface
                if (surface.isBlank() || surface.all { it.isWhitespace() || it.isJapanesePunctuation() }) {
                    result.append(surface)
                } else {
                    result.append(romaji)
                }
            } else {
                result.append(token.surface)
            }
        }
        return result.toString()
    }

    private fun katakanaToRomaji(katakana: String): String = try {
        ICU4JTransliterator.getInstance("Katakana-Latin").transliterate(katakana)
    } catch (e: Exception) { katakana }

    private fun Char.isJapanesePunctuation(): Boolean =
        this in "、。！？「」『』（）・…ー〜"

    // ============ KOREA ============

    private fun transliterateKorean(text: String): String? = try {
        ICU4JTransliterator.getInstance("Hangul-Latin").transliterate(text).takeIf { it != text }
    } catch (e: Exception) { null }

    // ============ CINA ============

    private fun transliterateChinese(text: String): String? = try {
        ICU4JTransliterator.getInstance("Han-Latin").transliterate(text).takeIf { it != text }
    } catch (e: Exception) { null }

    // ============ ARAB ============

    private fun transliterateArabic(text: String): String? = try {
        ICU4JTransliterator.getInstance("Arabic-Latin").transliterate(text).takeIf { it != text }
    } catch (e: Exception) { null }

    // ============ THAI ============

    private fun transliterateThai(text: String): String? = try {
        ICU4JTransliterator.getInstance("Thai-Latin").transliterate(text).takeIf { it != text }
    } catch (e: Exception) { null }
}