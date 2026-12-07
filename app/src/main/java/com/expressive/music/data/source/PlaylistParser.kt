package com.expressive.music.data.source

/**
 * Разбор текстовых плейлистов M3U / M3U8 (в том числе HLS-манифестов).
 * Чистая Kotlin → unit-тесты.
 */
object PlaylistParser {

    data class Entry(
        val url: String,
        val title: String? = null,
        val durationMs: Long? = null,
    )

    private const val MAX_ENTRIES = 500

    fun parse(text: String, baseUrl: String): List<Entry> {
        val result = ArrayList<Entry>()
        var pendingTitle: String? = null
        var pendingDuration: Long? = null

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTM3U", ignoreCase = true) || line.startsWith("#EXT-X-", ignoreCase = true)) {
                // манифест HLS: воспроизводится целиком
                continue
            }

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val payload = line.substringAfter(':')
                val duration = payload.substringBefore(',').trim().toLongOrNull()
                val title = payload.substringAfter(',', "").trim().ifBlank { null }
                pendingDuration = duration?.takeIf { it > 0 }?.let { it * 1000 }
                pendingTitle = title
                continue
            }

            if (line.startsWith("#")) continue

            val url = HtmlAudioParser.resolve(baseUrl, line)
            if (!HttpLike.isHttp(url) && !line.startsWith("/") && !line.startsWith("./")) continue

            result += Entry(url = url, title = pendingTitle, durationMs = pendingDuration)
            pendingTitle = null
            pendingDuration = null

            if (result.size >= MAX_ENTRIES) break
        }

        return result
    }

    /** True, если текст похож на плейлист, а не на HTML. */
    fun looksLikePlaylist(text: String): Boolean {
        val head = text.take(512).trimStart()
        return head.startsWith("#EXTM3U", ignoreCase = true) ||
            head.startsWith("#EXT-X-", ignoreCase = true) ||
            (head.contains('\n') && !head.contains('<'))
    }
}
