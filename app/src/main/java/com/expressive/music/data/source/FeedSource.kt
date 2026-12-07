package com.expressive.music.data.source

import android.util.Xml
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.util.parseDurationToMs
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/**
 * Любой RSS/Atom-фид с аудио-вложениями: подкасты,.radio-фиды, каталоги треков.
 * Разбор выполняется штатным XML-парсером Android.
 */
class FeedSource : MusicSource {

    override val id: String = "feed"
    override val title: String = "Подкасты / RSS"

    override suspend fun search(query: String, limit: Int): List<Track> = emptyList()

    override suspend fun resolveUrl(url: String): List<Track> {
        val body = runCatching { Http.bodyLimited(url, 4L * 1024 * 1024) }.getOrNull() ?: return emptyList()
        val trimmed = body.trimStart()
        if (trimmed.startsWith("{") || trimmed.startsWith("<")) {
            if (PlaylistParser.looksLikePlaylist(trimmed)) {
                return PlaylistParser.parse(trimmed, url).mapIndexed { index, entry ->
                    Track(
                        id = "feed:$url#$index",
                        title = entry.title ?: fileNameOf(entry.url),
                        artist = hostOf(url),
                        album = null,
                        durationMs = entry.durationMs,
                        artworkUri = null,
                        playbackUri = entry.url,
                        sourceId = id,
                        sourceName = title,
                    )
                }
            }
        }
        if (!trimmed.startsWith("<")) return emptyList()

        val items = runCatching { parseFeed(trimmed) }.getOrDefault(emptyList())
        return items.take(40).mapIndexed { index, item ->
            val mediaUrl = item.url ?: return@mapIndexed null
            Track(
                id = "feed:${item.guid ?: "$url#$index"}",
                title = item.title?.ifBlank { null } ?: fileNameOf(mediaUrl),
                artist = item.channelTitle ?: hostOf(url),
                album = item.channelTitle,
                albumKey = item.channelTitle?.let { "feed|${it}|${hostOf(url)}" },
                durationMs = parseDurationToMs(item.duration),
                artworkUri = item.image ?: item.channelImage,
                playbackUri = mediaUrl,
                sourceId = id,
                sourceName = item.channelTitle ?: title,
                year = item.pubDate?.take(4),
            )
        }.filterNotNull()
    }

    private data class FeedItem(
        val url: String? = null,
        val title: String? = null,
        val guid: String? = null,
        val image: String? = null,
        val duration: String? = null,
        val pubDate: String? = null,
        val channelTitle: String? = null,
        val channelImage: String? = null,
    )

    private fun parseFeed(xml: String): List<FeedItem> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        val items = ArrayList<FeedItem>()
        var current: MutableMap<String, String>? = null
        var channelTitle: String? = null
        var channelImage: String? = null
        var insideItem = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val rawName = parser.name.lowercase()
                    val name = rawName.substringAfterLast(':')
                    val isItem = name == "item" || name == "entry"
                    if (isItem) {
                        current = LinkedHashMap()
                        insideItem = true
                    }
                    val target = if (insideItem) current else null
                    when {
                        name == "enclosure" || name == "content" || name == "audio" -> {
                            val href = attr(parser, "url") ?: attr(parser, "href")
                            if (href != null && href.startsWith("http")) target?.putIfAbsent("url", href)
                        }
                        name == "link" -> {
                            val href = attr(parser, "href")
                            val rel = attr(parser, "rel")
                            if (href != null && (rel == null || rel == "enclosure" || rel == "alternate")) {
                                target?.putIfAbsent("url", href)
                            }
                        }
                        name == "image" || name == "thumbnail" || name == "logo" -> {
                            val href = attr(parser, "href") ?: attr(parser, "url")
                            if (href != null) {
                                if (insideItem) target?.putIfAbsent("image", href) else channelImage = channelImage ?: href
                            }
                        }
                        name == "title" -> {
                            val text = readText(parser)
                            if (insideItem) target?.put("title", text) else channelTitle = channelTitle ?: text
                        }
                        name == "guid" -> if (insideItem) target?.put("guid", readText(parser))
                        name == "duration" -> if (insideItem) target?.put("duration", readText(parser))
                        name == "pubdate" || name == "published" || name == "updated" ->
                            if (insideItem) target?.putIfAbsent("pubdate", readText(parser))
                    }
                }

                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    if ((name == "item" || name == "entry") && current != null) {
                        items += feedItemOf(current, channelTitle, channelImage)
                        current = null
                        insideItem = false
                    }
                }
            }
            event = parser.next()
        }
        if (current != null) items += feedItemOf(current, channelTitle, channelImage)
        return items.filter { it.url != null }
    }

    private fun feedItemOf(map: Map<String, String>, channelTitle: String?, channelImage: String?) = FeedItem(
        url = map["url"],
        title = map["title"],
        guid = map["guid"],
        image = map["image"],
        duration = map["duration"],
        pubDate = map["pubdate"],
        channelTitle = channelTitle,
        channelImage = channelImage,
    )

    private fun attr(parser: XmlPullParser, key: String): String? =
        (0 until parser.attributeCount).firstOrNull { parser.getAttributeName(it).equals(key, ignoreCase = true) }
            ?.let { parser.getAttributeValue(it) }

    private fun readText(parser: XmlPullParser): String = runCatching {
        if (parser.next() == XmlPullParser.TEXT) {
            val text = parser.text.orEmpty()
            parser.next()
            text
        } else ""
    }.getOrDefault("")
}

internal fun fileNameOf(url: String): String =
    url.substringBefore('?').substringAfterLast('/').replace(Regex("[%_]+"), " ")
        .substringBeforeLast('.').ifBlank { "Аудио" }

internal fun hostOf(url: String): String = try {
    java.net.URI(url).host?.removePrefix("www.") ?: "—"
} catch (e: Exception) {
    "—"
}
