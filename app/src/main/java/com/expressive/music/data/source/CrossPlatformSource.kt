package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Кросс-платформенный каталог (Яндекс Музыка · Spotify · SoundCloud · Deezer):
 * 1) Поиск точных метаданных и обложек через открытый каталог Deezer + подбор полных аудиопотоков
 * 2) Разбор ссылок Spotify (oEmbed), SoundCloud (oEmbed) и Яндекс Музыки (OpenGraph)
 *    с автоматическим поиском полной воспроизводимой версии трека.
 */
class CrossPlatformSource(
    private val ytMusic: YouTubeMusicSource,
) : MusicSource {

    override val id: String = "catalog"
    override val title: String = "Spotify · Яндекс · SoundCloud"

    private val ogTitleRegex = Regex(
        """<meta[^>]+(?:property|name)=["']og:title["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val ogDescRegex = Regex(
        """<meta[^>]+(?:property|name)=["']og:description["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )

    override suspend fun search(query: String, limit: Int): List<Track> {
        if (query.isBlank()) return emptyList()
        val url = "https://api.deezer.com/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("limit", limit.coerceAtMost(8).toString())
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()

        val metaItems = data.filterIsInstance<JsonObject>().mapNotNull { item ->
            val trackTitle = item.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artistObj = item["artist"] as? JsonObject
            val artistName = artistObj?.str("name").orEmpty()
            val albumObj = item["album"] as? JsonObject
            val albumName = albumObj?.str("title")
            val artwork = albumObj?.str("cover_big")
                ?: albumObj?.str("cover_medium")
                ?: artistObj?.str("picture_big")
            val durationMs = item.longVal("duration")?.times(1000L)
            val preview = item.str("preview")
            val itemId = item.longVal("id")?.toString() ?: "${artistName}_$trackTitle".hashCode().toString()
            CatalogMeta(itemId, trackTitle, artistName, albumName, artwork, durationMs, preview)
        }.take(6)

        if (metaItems.isEmpty()) return emptyList()

        // Подбираем полный аудиопоток к каждому найденному треку параллельно
        return coroutineScope {
            metaItems.map { meta ->
                async {
                    val matched = withTimeoutOrNull(8_000L) {
                        ytMusic.search("${meta.artist} ${meta.title}", limit = 2).firstOrNull()
                    }
                    val stream = matched?.playbackUri ?: meta.preview ?: return@async null
                    Track(
                        id = matched?.id ?: "catalog:${meta.id}",
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        durationMs = matched?.durationMs ?: meta.durationMs,
                        artworkUri = meta.artwork ?: matched?.artworkUri,
                        playbackUri = stream,
                        sourceId = if (matched != null) "ytmusic" else id,
                        sourceName = if (matched != null) "Каталог (полный)" else "Каталог (превью)",
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        val lower = url.lowercase()
        val query = when {
            lower.contains("open.spotify.com/") -> resolveOEmbed("https://open.spotify.com/oembed", url)
            lower.contains("soundcloud.com/") -> resolveOEmbed("https://soundcloud.com/oembed", url)
            lower.contains("music.yandex.") -> resolveYandexMeta(url)
            else -> null
        } ?: return emptyList()

        return ytMusic.search(query, limit = 5)
    }

    private suspend fun resolveOEmbed(endpoint: String, targetUrl: String): String? {
        val reqUrl = endpoint.toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("format", "json")
            ?.addQueryParameter("url", targetUrl)
            ?.build()
            ?.toString()
            ?: return null
        val body = runCatching { Http.bodyString(reqUrl) }.getOrNull() ?: return null
        val obj = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        val title = obj.str("title")?.trim().orEmpty()
        val author = obj.str("author_name")?.trim().orEmpty()
        return listOf(author, title).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
    }

    private suspend fun resolveYandexMeta(url: String): String? {
        val html = runCatching { Http.bodyLimited(url, maxBytes = 512_000L) }.getOrNull() ?: return null
        val title = ogTitleRegex.find(html)?.groupValues?.getOrNull(1)
            ?.replace("— Яндекс Музыка", "", ignoreCase = true)
            ?.replace("— Яндекс.Музыка", "", ignoreCase = true)
            ?.trim()
            .orEmpty()
        val desc = ogDescRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return when {
            title.isNotBlank() -> title
            desc.isNotBlank() -> desc
            else -> null
        }
    }

    private data class CatalogMeta(
        val id: String,
        val title: String,
        val artist: String,
        val album: String?,
        val artwork: String?,
        val durationMs: Long?,
        val preview: String?,
    )

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
