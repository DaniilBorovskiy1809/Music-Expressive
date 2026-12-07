package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.util.looksLikeUrl
import okhttp3.Request

/**
 * Универсальный «парсер интернета»: пользователь вставляет любую ссылку —
 * страница с плеером, прямой файл, m3u/m3u8-плейлист, JSON-каталог или встроенный
 * iframe-плеер — и приложение достаёт аудио-потоки.
 */
class WebPageSource : MusicSource {

    override val id: String = "web"
    override val title: String = "Веб-парсер"

    private val audioExt =
        Regex("""(?i)\.(mp3|m4a|aac|ogg|oga|opus|flac|wav|webm)(\?[^?]*)?$""")

    override suspend fun search(query: String, limit: Int): List<Track> =
        if (looksLikeUrl(query)) resolveUrl(query) else emptyList()

    override suspend fun resolveUrl(url: String): List<Track> {
        if (!Http.isHttpUrl(url)) return emptyList()
        val target = url.trim()
        val found = LinkedHashMap<String, ParsedAudio>()

        val (contentType, body) = probe(target)

        when {
            // прямой аудио-файл или поток
            contentType.startsWith("audio/") ||
                audioExt.containsMatchIn(target) ||
                target.contains(".m3u8") -> {
                found[target] = ParsedAudio(url = target, title = fileNameOf(target), artist = hostOf(target))
            }

            contentType.contains("mpegurl", ignoreCase = true) ||
                (body != null && PlaylistParser.looksLikePlaylist(body)) -> {
                body?.let { text ->
                    PlaylistParser.parse(text, target).forEach { entry ->
                        val resolved = entry.url
                        found[resolved] = ParsedAudio(
                            url = resolved,
                            title = entry.title ?: fileNameOf(resolved),
                            artist = hostOf(target),
                        )
                    }
                }
            }

            body != null -> {
                val looksJson = body.trimStart().startsWith("{") || body.trimStart().startsWith("[")
                val document = if (looksJson) ldJsonWrapper(body) else body

                HtmlAudioParser.parse(document, target).forEach { found[it.url] = it }

                // второй уровень: встроенные плееры на других доменах
                if (found.isEmpty()) {
                    for (iframe in HtmlAudioParser.iframeUrls(document, target)) {
                        runCatching {
                            val (_, iframeBody) = probe(iframe)
                            if (iframeBody != null) {
                                HtmlAudioParser.parse(iframeBody, iframe).forEach { found[it.url] = it }
                            }
                        }
                        if (found.isNotEmpty()) break
                    }
                }
            }
        }

        return found.values.take(24).mapIndexed { index, parsed ->
            toTrack(parsed, index)
        }
    }

    private fun toTrack(parsed: ParsedAudio, index: Int): Track {
        val key = Integer.toHexString(parsed.url.hashCode())
        return Track(
            id = "web:$key",
            title = parsed.title ?: fileNameOf(parsed.url),
            artist = parsed.artist ?: hostOf(parsed.url),
            album = null,
            durationMs = null,
            artworkUri = parsed.artwork,
            playbackUri = parsed.url,
            sourceId = id,
            sourceName = title,
        )
    }

    /** Оборачивает голый JSON в JSON-LD, чтобы работал общий разборчик. */
    private fun ldJsonWrapper(body: String): String =
        """<script type="application/ld+json">$body</script>"""

    /** GET без чтения тела: сначала смотрим Content-Type, дальше читаем ограниченно. */
    private suspend fun probe(url: String): Pair<String, String?> {
        val request = Request.Builder().url(url).header("Accept", "*/*").build()
        val response = runCatching { Http.newCall(request) }.getOrNull() ?: return "" to null
        response.use { resp ->
            val type = resp.body?.contentType()?.toString().orEmpty().lowercase()
            val textual = type.isEmpty() ||
                type.startsWith("text/") ||
                type.contains("html") ||
                type.contains("xml") ||
                type.contains("json") ||
                type.contains("mpegurl") ||
                type.contains("urlencoded")
            if (!textual || !resp.isSuccessful) {
                return type to null
            }
            val source = resp.body?.source() ?: return type to null
            val limit = 3L * 1024 * 1024
            source.request(limit + 1)
            val buffer = okio.Buffer()
            val toRead = minOf(limit, source.buffer.size)
            buffer.write(source.buffer, 0, toRead)
            return type to buffer.readUtf8()
        }
    }
}
