package com.expressive.music.data.source

import com.expressive.music.util.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

data class ParsedAudio(
    val url: String,
    val title: String? = null,
    val artist: String? = null,
    val artwork: String? = null,
    val mimeType: String? = null,
)

/**
 * Универсальный парсер веб-страниц: достаёт аудио из всего, что страница отдаёт —
 * `<audio>`, `<source>`, OpenGraph, JSON-LD (AudioObject / MusicRecording),
 * прямые ссылки на файлы и потоки (mp3, m4a, ogg, flac, HLS/DASH).
 *
 * Чистая Kotlin без Android-зависимостей → покрывается unit-тестами.
 */
object HtmlAudioParser {

    private const val MAX_RESULTS = 24

    private val audioExtensions =
        setOf("mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav", "webm", "wma", "m3u8", "mpd", "aacx")

    private val tagRegex = Regex("""(?is)<(audio|source|a|link|embed|object|track)\b[^>]*>""")
    private val attrRegex = Regex("""(?is)\b([a-zA-Z][a-zA-Z0-9:_-]*)\s*=\s*("([^"]*)"|'([^']*)')""")
    private val iframeRegex = Regex("""(?is)<(?:iframe|embed|object)\b[^>]*>""")
    private val absoluteUrlRegex =
        Regex("""(?i)(?:https?:)?//[^\s"'<>\\]+?\.(?:mp3|m4a|aac|ogg|oga|opus|flac|wav|webm|m3u8|mpd)(?:\?[^\s"'<>"]*)?""")
    private val ldJsonRegex =
        Regex("""(?is)<script[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""")

    fun parse(html: String, baseUrl: String): List<ParsedAudio> {
        if (html.isBlank()) return emptyList()
        val found = LinkedHashMap<String, ParsedAudio>()
        val page = pageMeta(html, baseUrl)

        // 1. OpenGraph / meta
        for (meta in metaTags(html)) {
            val name = (meta["property"] ?: meta["name"] ?: meta["itemprop"])?.lowercase() ?: continue
            val content = meta["content"] ?: continue
            when (name) {
                "og:audio", "og:audio:url", "og:audio:secure_url", "og:audio:type" -> {
                    if (name != "og:audio:type") {
                        add(found, resolve(baseUrl, content), page.title, page.artist, page.artwork, meta["og:audio:type"])
                    }
                }
            }
        }

        // 2. Теги <audio>, <source>, ссылки и ассеты с аудио-расширением
        for (tag in tagRegex.findAll(html)) {
            val attrs = attributes(tag.value)
            val candidate = attrs["src"] ?: attrs["data-src"] ?: attrs["data-original"] ?: attrs["href"] ?: attrs["data-href"]
            if (candidate.isNullOrBlank()) continue
            if (!isAudioLike(candidate)) continue
            val label = attrs["title"] ?: attrs["aria-label"]
            add(found, resolve(baseUrl, candidate), label ?: page.title, page.artist, page.artwork, attrs["type"])
        }

        // 3. Прямые упоминания URL в разметке и скриптах
        for (match in absoluteUrlRegex.findAll(html)) {
            val url = resolve(baseUrl, match.value)
            if (isAudioLike(url)) add(found, url, page.title, page.artist, page.artwork, null)
        }

        // 4. JSON-LD: AudioObject / MusicRecording / PodcastEpisode
        for (block in ldJsonRegex.findAll(html)) {
            val json = runCatching { Json.parseToJsonElement(block.groupValues[1]) }.getOrNull() ?: continue
            collectFromJsonLd(json, baseUrl, found, page)
        }

        return found.values.take(MAX_RESULTS)
    }

    /** Ссылки на встроенные плееры — их тоже имеет смысл разобрать (второй уровень). */
    fun iframeUrls(html: String, baseUrl: String): List<String> =
        iframeRegex.findAll(html)
            .map { attributes(it.value)["src"] ?: attributes(it.value)["data-src"] }
            .filterNotNull()
            .filter { it.isNotBlank() && !it.startsWith("javascript:", ignoreCase = true) }
            .map { resolve(baseUrl, it) }
            .filter { HttpLike.isHttp(it) }
            .distinct()
            .take(3)
            .toList()

    // ---------------------------------------------------------------- helpers

    private data class PageMeta(val title: String?, val artist: String?, val artwork: String?)

    private fun pageMeta(html: String, baseUrl: String): PageMeta {
        var title: String? = null
        var artist: String? = null
        var artwork: String? = null
        for (meta in metaTags(html)) {
            val name = (meta["property"] ?: meta["name"] ?: meta["itemprop"])?.lowercase() ?: continue
            val content = meta["content"] ?: continue
            when (name) {
                "og:title", "twitter:title" -> if (title == null) title = decodeEntities(content)
                "author", "article:author", "music:musician_byline" -> if (artist == null) artist = decodeEntities(content)
                "og:image", "twitter:image", "image" -> if (artwork == null) artwork = resolve(baseUrl, content)
                "og:site_name" -> if (title == null) title = decodeEntities(content)
            }
        }
        if (title == null) {
            title = Regex("""(?is)<title[^>]*>(.*?)</title>""").find(html)
                ?.groupValues?.get(1)?.let { decodeEntities(it).trim() }
                ?.takeIf { it.isNotBlank() }
        }
        return PageMeta(title, artist, artwork)
    }

    private fun metaTags(html: String): List<Map<String, String>> =
        Regex("""(?is)<meta\b[^>]*>""").findAll(html).map { attributes(it.value) }.toList()

    private fun attributes(tag: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (match in attrRegex.findAll(tag)) {
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
            result[key] = value
        }
        return result
    }

    private fun collectFromJsonLd(
        element: JsonElement,
        baseUrl: String,
        out: MutableMap<String, ParsedAudio>,
        page: PageMeta,
        depth: Int = 0,
    ) {
        if (depth > 6) return
        when (element) {
            is JsonObject -> {
                val type = element.str("@type").orEmpty()
                val name = element.str("name")?.let(::decodeEntities)
                val artist = sequenceOf("byArtist", "author", "artist", "creator")
                    .mapNotNull { key ->
                        when (val v = element[key]) {
                            is JsonPrimitive -> v.contentOrNull
                            is JsonObject -> v.str("name")
                            else -> null
                        }
                    }
                    .firstOrNull()
                val artwork = sequenceOf("image", "thumbnailUrl", "logo")
                    .mapNotNull { key ->
                        when (val v = element[key]) {
                            is JsonPrimitive -> v.contentOrNull
                            is JsonArray -> (v.firstOrNull() as? JsonPrimitive)?.contentOrNull
                            else -> null
                        }
                    }
                    .firstOrNull()
                    ?.let { resolve(baseUrl, it) }

                val audioType = type.contains("Audio", ignoreCase = true) ||
                    type.contains("MusicRecording", ignoreCase = true) ||
                    type.contains("Podcast", ignoreCase = true)

                for (key in listOf("contentUrl", "audio", "url", "embedUrl")) {
                    val value = element[key] ?: continue
                    val url = when (value) {
                        is JsonPrimitive -> value.contentOrNull
                        is JsonObject -> value.str("contentUrl") ?: value.str("url")
                        else -> null
                    } ?: continue
                    if (!isAudioLike(url)) continue
                    add(
                        out,
                        resolve(baseUrl, url),
                        name ?: page.title,
                        artist ?: page.artist,
                        artwork ?: page.artwork,
                        element.str("encodingFormat"),
                    )
                }
                if (audioType && out.isEmpty()) {
                    // на случай, если ссылка спрятана в другом поле
                    element.str("contentUrl")?.let { url ->
                        add(out, resolve(baseUrl, url), name ?: page.title, artist ?: page.artist, artwork ?: page.artwork, null)
                    }
                }
                element.values.forEach { collectFromJsonLd(it, baseUrl, out, page, depth + 1) }
            }

            is JsonArray -> element.forEach { collectFromJsonLd(it, baseUrl, out, page, depth + 1) }
            else -> Unit
        }
    }

    private fun add(
        out: MutableMap<String, ParsedAudio>,
        url: String?,
        title: String?,
        artist: String?,
        artwork: String?,
        mime: String?,
    ) {
        if (url.isNullOrBlank() || out.containsKey(url)) return
        if (!HttpLike.isHttp(url)) return
        out[url] = ParsedAudio(
            url = url,
            title = title?.trim()?.takeIf { it.isNotBlank() },
            artist = artist?.trim()?.takeIf { it.isNotBlank() },
            artwork = artwork,
            mimeType = mime,
        )
    }

    fun isAudioLike(value: String): Boolean {
        val clean = value.substringBefore('#').substringBefore('?').trim()
        val ext = clean.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
        if (ext in audioExtensions) return true
        return clean.contains(".m3u8") || clean.contains(".mpd")
    }

    fun resolve(baseUrl: String, candidate: String): String {
        val value = decodeEntities(candidate.trim()).removeSuffix("\"").removeSuffix("'")
        if (value.isEmpty()) return value
        return try {
            when {
                value.startsWith("//") -> {
                    val scheme = baseUrl.substringBefore("://", "https")
                    "$scheme:$value"
                }
                else -> URI(baseUrl).resolve(value).toString()
            }
        } catch (e: Exception) {
            value
        }
    }

    private val namedEntities = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to "\u00A0",
        "mdash" to "—",
        "ndash" to "–",
        "hellip" to "…",
        "laquo" to "«",
        "raquo" to "»",
        "copy" to "©",
    )

    private val namedEntityRegex = Regex("""&([a-zA-Z][a-zA-Z0-9]*);""")
    private val decimalEntityRegex = Regex("""&#(\d+);""")
    private val hexEntityRegex = Regex("""&#x([0-9a-fA-F]+);""")

    private fun decodeEntities(value: String): String {
        var out = namedEntityRegex.replace(value) { m ->
            namedEntities[m.groupValues[1].lowercase()] ?: m.value
        }
        out = decimalEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        out = hexEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return out.trim()
    }
}

/** Мини-помощник, чтобы не тянуть okhttp в чистые парсеры. */
object HttpLike {
    fun isHttp(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
}
