package com.example.freefify

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class Lyrics(
    val title: String?,
    val artist: String?,
    val lines: List<LyricLine>,
    val isSynced: Boolean = true   // BARU: penanda sync atau tidak
) {
    fun activeIndexAt(positionMs: Int): Int {
        if (lines.isEmpty() || !isSynced) return -1
        for (i in lines.indices.reversed()) {
            if (lines[i].timeMs <= positionMs) return i
        }
        return -1
    }
}

object LrcParser {
    private val lineRegex = Regex("""^\[(\d{2}):(\d{2})[.:](\d{2,3})](.*)$""")
    private val tagRegex = Regex("""^\[(ti|ar|al|by):(.*)]$""")

    fun parse(content: String): Lyrics {
        val lines = mutableListOf<LyricLine>()
        var title: String? = null
        var artist: String? = null
        var hasTimestamp = false

        content.lines().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach

            tagRegex.find(line)?.let { m ->
                when (m.groupValues[1]) {
                    "ti" -> title = m.groupValues[2].trim()
                    "ar" -> artist = m.groupValues[2].trim()
                }
                return@forEach
            }

            lineRegex.find(line)?.let { m ->
                val min = m.groupValues[1].toIntOrNull() ?: return@forEach
                val sec = m.groupValues[2].toIntOrNull() ?: return@forEach
                val msStr = m.groupValues[3]
                val ms = msStr.padEnd(3, '0').take(3).toIntOrNull() ?: 0
                val text = m.groupValues[4].trim()
                if (text.isNotEmpty()) {
                    lines.add(LyricLine((min * 60 + sec) * 1000L + ms, text))
                    hasTimestamp = true
                }
            }
        }

        // Kalau TIDAK ada timestamp sama sekali → anggap plain text
        if (!hasTimestamp) {
            // Parse ulang sebagai plain text: setiap baris = satu LyricLine tanpa sync
            lines.clear()
            content.lines().forEach { raw ->
                val line = raw.trim()
                if (line.isNotEmpty() && !tagRegex.matches(line)) {
                    lines.add(LyricLine(0L, line))
                }
            }
            return Lyrics(title, artist, lines, isSynced = false)
        }

        return Lyrics(title, artist, lines.sortedBy { it.timeMs }, isSynced = true)
    }
}