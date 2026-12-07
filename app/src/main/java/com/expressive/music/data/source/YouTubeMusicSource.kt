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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Полноценный поиск и парсинг полных треков через открытые инстансы Piped API (YouTube Music)
 * с автоматическим переключением зеркал и резервным Invidious API.
 */
class YouTubeMusicSource : MusicSource {

    override val id: String = "ytmusic"
    override val title: String = "YouTube Music"

    private val pipedMirrors = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.yt",
        "https://pipedapi.in.projectsegfau.lt",
    )

    private val invidiousMirrors = listOf(
        "https://inv.nadeko.net",
        "https://yewtu.be",
        "https://iv.ggtyler.dev",
    )

    private val videoIdRegex = Regex("""(?:v=|youtu\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})""")

    override suspend fun search(query: String, limit: Int): List<Track> {
        if (query.isBlank()) return emptyList()

        // 1) Пробуем Piped API (music_songs — именно музыкальные треки)
        for (mirror in pipedMirrors) {
            val found = runCatching { searchPiped(mirror, query, limit) }.getOrNull()
            if (!found.isNullOrEmpty()) return found
        }

        // 2) Резерв: Invidious API
        for (mirror in invidiousMirrors) {
            val found = runCatching { searchInvidious(mirror, query, limit) }.getOrNull()
            if (!found.isNullOrEmpty()) return found
        }

        return emptyList()
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        val videoId = videoIdRegex.find(url)?.groupValues?.getOrNull(1) ?: return emptyList()
        for (mirror in pipedMirrors) {
            val track = runCatching { resolvePipedStream(mirror, videoId) }.getOrNull()
            if (track != null) return listOf(track)
        }
        for (mirror in invidiousMirrors) {
            val track = runCatching { resolveInvidiousStream(mirror, videoId) }.getOrNull()
            if (track != null) return listOf(track)
        }
        return emptyList()
    }

    private suspend fun searchPiped(mirror: String, query: String, limit: Int): List<Track> {
        val url = "$mirror/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("filter", "music_songs")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = Http.bodyString(url)
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val items = root["items"] as? JsonArray ?: return emptyList()

        val candidates = items.filterIsInstance<JsonObject>()
            .mapNotNull { item ->
                val itemUrl = item.str("url") ?: return@mapNotNull null
                val videoId = videoIdRegex.find(itemUrl)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
                val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artist = cleanArtist(item.str("uploaderName") ?: "Неизвестный")
                val thumb = item.str("thumbnail")
                val durationSec = item.longVal("duration")
                Candidate(videoId, title, artist, thumb, durationSec?.times(1000L))
            }
            .take(limit.coerceAtMost(10))

        if (candidates.isEmpty()) return emptyList()

        return coroutineScope {
            candidates.map { c ->
                async {
                    withTimeoutOrNull(7_000L) {
                        resolvePipedStream(mirror, c.videoId, fallback = c)
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun resolvePipedStream(
        mirror: String,
        videoId: String,
        fallback: Candidate? = null,
    ): Track? {
        val body = Http.bodyString("$mirror/streams/$videoId")
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return null
        val audioStreams = root["audioStreams"] as? JsonArray ?: return null

        val bestAudio = audioStreams.filterIsInstance<JsonObject>()
            .filter { !it.str("url").isNullOrBlank() }
            .sortedWith(
                compareByDescending<JsonObject> {
                    val mime = it.str("mimeType").orEmpty()
                    mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true)
                }.thenByDescending { it.intVal("bitrate") ?: 0 },
            )
            .firstOrNull()
            ?: return null

        val streamUrl = bestAudio.str("url") ?: return null
        val mime = bestAudio.str("mimeType")?.substringBefore(';')?.trim()
        val title = fallback?.title ?: root.str("title") ?: "Трек"
        val artist = fallback?.artist ?: cleanArtist(root.str("uploader") ?: "Неизвестный")
        val artwork = fallback?.artwork ?: root.str("thumbnailUrl")
        val durationMs = fallback?.durationMs ?: root.longVal("duration")?.times(1000L)

        return Track(
            id = "ytmusic:$videoId",
            title = title,
            artist = artist,
            album = null,
            durationMs = durationMs,
            artworkUri = artwork,
            playbackUri = streamUrl,
            sourceId = id,
            sourceName = this.title,
        )
    }

    private suspend fun searchInvidious(mirror: String, query: String, limit: Int): List<Track> {
        val url = "$mirror/api/v1/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("type", "video")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = Http.bodyString(url)
        val items = Http.json.parseToJsonElement(body) as? JsonArray ?: return emptyList()

        val candidates = items.filterIsInstance<JsonObject>()
            .mapNotNull { item ->
                val videoId = item.str("videoId")?.takeIf { it.length == 11 } ?: return@mapNotNull null
                val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artist = cleanArtist(item.str("author") ?: "Неизвестный")
                val durationSec = item.longVal("lengthSeconds")
                val thumb = (item["videoThumbnails"] as? JsonArray)
                    ?.filterIsInstance<JsonObject>()
                    ?.firstOrNull()
                    ?.str("url")
                Candidate(videoId, title, artist, thumb, durationSec?.times(1000L))
            }
            .take(limit.coerceAtMost(8))

        if (candidates.isEmpty()) return emptyList()

        return coroutineScope {
            candidates.map { c ->
                async {
                    withTimeoutOrNull(7_000L) {
                        resolveInvidiousStream(mirror, c.videoId, fallback = c)
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun resolveInvidiousStream(
        mirror: String,
        videoId: String,
        fallback: Candidate? = null,
    ): Track? {
        val body = Http.bodyString("$mirror/api/v1/videos/$videoId")
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return null
        val formats = root["adaptiveFormats"] as? JsonArray ?: return null

        val bestAudio = formats.filterIsInstance<JsonObject>()
            .filter { it.str("type").orEmpty().startsWith("audio/") && !it.str("url").isNullOrBlank() }
            .sortedWith(
                compareByDescending<JsonObject> { it.str("type").orEmpty().contains("mp4", ignoreCase = true) }
                    .thenByDescending { it.str("bitrate")?.toIntOrNull() ?: 0 },
            )
            .firstOrNull()
            ?: return null

        val streamUrl = bestAudio.str("url") ?: return null
        val mime = bestAudio.str("type")?.substringBefore(';')?.trim()
        val title = fallback?.title ?: root.str("title") ?: "Трек"
        val artist = fallback?.artist ?: cleanArtist(root.str("author") ?: "Неизвестный")
        val artwork = fallback?.artwork
        val durationMs = fallback?.durationMs ?: root.longVal("lengthSeconds")?.times(1000L)

        return Track(
            id = "ytmusic:$videoId",
            title = title,
            artist = artist,
            album = null,
            durationMs = durationMs,
            artworkUri = artwork,
            playbackUri = streamUrl,
            sourceId = id,
            sourceName = this.title,
        )
    }

    /** Ищет официальный видеоклип на YouTube для вкладки «Клип» в плеере. */
    suspend fun findVideoClipId(artist: String, title: String): String? {
        val query = "$artist $title official music video".trim()
        if (query.isBlank()) return null

        for (mirror in pipedMirrors) {
            val url = "$mirror/search".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", query)
                ?.addQueryParameter("filter", "videos")
                ?.build()
                ?.toString()
                ?: continue
            val videoId = runCatching {
                val body = Http.bodyString(url)
                val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return@runCatching null
                val items = root["items"] as? JsonArray ?: return@runCatching null
                items.filterIsInstance<JsonObject>()
                    .firstNotNullOfOrNull { item ->
                        item.str("url")?.let { videoIdRegex.find(it)?.groupValues?.getOrNull(1) }
                    }
            }.getOrNull()
            if (videoId != null) return videoId
        }

        for (mirror in invidiousMirrors) {
            val url = "$mirror/api/v1/search".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", query)
                ?.addQueryParameter("type", "video")
                ?.build()
                ?.toString()
                ?: continue
            val videoId = runCatching {
                val body = Http.bodyString(url)
                val items = Http.json.parseToJsonElement(body) as? JsonArray ?: return@runCatching null
                items.filterIsInstance<JsonObject>()
                    .firstNotNullOfOrNull { it.str("videoId")?.takeIf { id -> id.length == 11 } }
            }.getOrNull()
            if (videoId != null) return videoId
        }

        return null
    }

    private fun cleanArtist(raw: String): String = raw
        .removeSuffix(" - Topic")
        .removeSuffix("VEVO")
        .trim()
        .ifBlank { raw.trim() }

    private data class Candidate(
        val videoId: String,
        val title: String,
        val artist: String,
        val artwork: String?,
        val durationMs: Long?,
    )

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
