package com.expressive.music.data.lyrics

import com.expressive.music.data.model.LyricLine

/**
 * Парсер LRC-таймкодов: `[mm:ss.xx]строка`, несколько меток на строку,
 * метаданные `[ti:]`, `[offset:…]`. Чистая Kotlin → unit-тесты.
 */
object LrcParser {

    private val tagRegex = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val metaRegex = Regex("""(?i)^\[(ti|ar|al|by|re|ve|la|au|us|st|offset|length):""")

    fun isLrc(text: String): Boolean = tagRegex.containsMatchIn(text)

    fun parse(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()
        var offsetMs = 0L
        val lines = ArrayList<LyricLine>()

        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (metaRegex.containsMatchIn(line)) {
                if (line.startsWith("[offset:", ignoreCase = true)) {
                    offsetMs = line.substringAfter(':').removeSuffix("]").trim().toLongOrNull() ?: 0L
                }
                continue
            }

            val matches = tagRegex.findAll(line).toList()
            if (matches.isEmpty()) continue

            val text = line.substring(matches.last().range.last + 1).trim()
            if (text.isBlank()) continue

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fraction = match.groupValues[3]
                val fractionMs = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLongOrNull()?.times(100) ?: 0L
                    2 -> fraction.toLongOrNull()?.times(10) ?: 0L
                    else -> fraction.take(3).toLongOrNull() ?: 0L
                }
                val time = minutes * 60_000 + seconds * 1000 + fractionMs - offsetMs
                if (time >= 0) lines += LyricLine(time, text)
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    fun toLrc(lines: List<LyricLine>): String {
        if (lines.isEmpty()) return ""
        return lines.joinToString("\n") { line ->
            val totalSeconds = line.timeMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            val centis = (line.timeMs % 1000) / 10
            "[%02d:%02d.%02d]%s".format(minutes, seconds, centis, line.text)
        }
    }
}
