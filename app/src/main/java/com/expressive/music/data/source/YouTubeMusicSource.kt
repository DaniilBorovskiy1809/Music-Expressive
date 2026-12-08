package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Надёжный поиск и воспроизведение ПОЛНЫХ треков:
 * 1) Прямой YouTube InnerTube API (youtubei/v1/search + youtubei/v1/player) — без сторонних зеркал, полные треки
 * 2) Резервные открытые зеркала Piped / Invidious
 * 3) Поддержка прямых ссылок YouTube / YouTube Music и поиска официальных клипов.
 */
class YouTubeMusicSource : MusicSource {

    override val id: String = "ytmusic"
    override val title: String = "YouTube Music"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val videoIdRegex = Regex("""(?:v=|youtu\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})""")

    private val pipedMirrors = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.yt",
    )

    override suspend fun search(query: String, limit: Int): List<Track> {
        if (query.isBlank()) return emptyList()

        // 1) Мгновенный поиск через NewPipeExtractor (YouTube Music — все песни мира, без зеркал)
        val npTracks = runCatching { NewPipeBridge.searchYouTubeMusic(query, limit) }.getOrNull()
        if (!npTracks.isNullOrEmpty()) return npTracks

        // 2) Резерв: прямой InnerTube search (с ленивым URI ytmusic://)
        val candidates = runCatching { searchInnerTubeCandidates(query, limit.coerceAtMost(20)) }.getOrNull()
        if (!candidates.isNullOrEmpty()) {
            return candidates.map { c ->
                Track(
                    id = "ytmusic:${c.videoId}",
                    title = c.title,
                    artist = c.artist,
                    album = null,
                    durationMs = c.durationMs,
                    artworkUri = c.artwork,
                    playbackUri = NewPipeBridge.PREFIX_YTMUSIC + c.videoId,
                    sourceId = id,
                    sourceName = this.title,
                )
            }
        }

        return emptyList()
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        NewPipeBridge.searchAlbums(id, query, limit)

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val url = albumKey.substringAfter('|', "").trim()
        if (url.isBlank()) return emptyList()
        return NewPipeBridge.playlistTracks(id, url)
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        val videoId = videoIdRegex.find(url)?.groupValues?.getOrNull(1) ?: return emptyList()
        val direct = runCatching { resolveInnerTubeStream(videoId) }.getOrNull()
        if (direct != null) return listOf(direct)

        for (mirror in pipedMirrors) {
            val track = runCatching { resolvePipedStream(mirror, videoId) }.getOrNull()
            if (track != null) return listOf(track)
        }
        return emptyList()
    }

    /** Ищет официальный видеоклип на YouTube для вкладки «Клип» в плеере. */
    suspend fun findVideoClipId(artist: String, title: String): String? {
        val query = "$artist $title official music video".trim()
        if (query.isBlank()) return null

        val direct = runCatching { searchInnerTubeCandidates(query, limit = 3).firstOrNull()?.videoId }.getOrNull()
        if (direct != null) return direct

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
        return null
    }

    // ------------------------------------------------------------- InnerTube (direct)

    private suspend fun searchInnerTube(query: String, limit: Int): List<Track> {
        val candidates = searchInnerTubeCandidates(query, limit.coerceAtMost(8))
        if (candidates.isEmpty()) return emptyList()

        return coroutineScope {
            candidates.map { c ->
                async {
                    withTimeoutOrNull(8_000L) {
                        resolveInnerTubeStream(c.videoId, fallback = c)
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun searchInnerTubeCandidates(query: String, limit: Int): List<Candidate> {
        val payload = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "2.20241120.01.00",
                  "hl": "ru",
                  "gl": "RU"
                }
              },
              "query": ${JsonPrimitive(query)}
            }
        """.trimIndent()

        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(payload.toRequestBody(jsonMediaType))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
            .header("Origin", "https://www.youtube.com")
            .build()

        val body = Http.newCall(request).use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }
        if (body.isBlank()) return emptyList()

        val root = Http.json.parseToJsonElement(body)
        val out = ArrayList<Candidate>()
        collectVideoRenderers(root, out, limit)
        return out.distinctBy { it.videoId }.take(limit)
    }

    private fun collectVideoRenderers(node: JsonElement, out: MutableList<Candidate>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is JsonObject -> {
                val renderer = node["videoRenderer"] as? JsonObject
                if (renderer != null) {
                    val videoId = renderer.str("videoId")
                    if (!videoId.isNullOrBlank() && videoId.length == 11) {
                        val title = extractRunsText(renderer["title"]) ?: ""
                        val artist = cleanArtist(
                            extractRunsText(renderer["ownerText"])
                                ?: extractRunsText(renderer["longBylineText"])
                                ?: "Неизвестный",
                        )
                        val durationText = extractSimpleText(renderer["lengthText"])
                        val durationMs = parseDurationMs(durationText)
                        val thumb = NewPipeBridge.ytThumbnail(videoId)
                        if (title.isNotBlank()) {
                            out += Candidate(videoId, title, artist, thumb, durationMs)
                        }
                    }
                    return
                }
                for (value in node.values) {
                    if (out.size >= limit) break
                    collectVideoRenderers(value, out, limit)
                }
            }
            is JsonArray -> {
                for (item in node) {
                    if (out.size >= limit) break
                    collectVideoRenderers(item, out, limit)
                }
            }
            else -> Unit
        }
    }

    private suspend fun resolveInnerTubeStream(
        videoId: String,
        fallback: Candidate? = null,
    ): Track? {
        // Актуальные WEB-клиенты. Устаревшие ANDROID_VR/IOS больше не отдают
        // прямые ссылки без PoToken и провоцируют ошибку 153/403.
        val clients = listOf(
            Triple("WEB", "2.20241120.01.00", Http.BROWSER_USER_AGENT),
            Triple("WEB_REMIX", "1.20241120.01.00", Http.BROWSER_USER_AGENT),
        )

        for ((clientName, clientVersion, ua) in clients) {
            val payload = """
                {
                  "videoId": "$videoId",
                  "context": {
                    "client": {
                      "clientName": "$clientName",
                      "clientVersion": "$clientVersion",
                      "hl": "ru",
                      "gl": "RU"
                    }
                  },
                  "contentCheckOk": true,
                  "racyCheckOk": true
                }
            """.trimIndent()

            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(payload.toRequestBody(jsonMediaType))
                .header("User-Agent", ua)
                .header("X-YouTube-Client-Name", if (clientName == "WEB") "1" else "67")
                .header("X-YouTube-Client-Version", clientVersion)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .build()

            val track = runCatching {
                Http.newCall(request).use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return@use null
                    val streamingData = root["streamingData"] as? JsonObject ?: return@use null
                    val formats = streamingData["adaptiveFormats"] as? JsonArray ?: return@use null

                    val bestAudio = formats.filterIsInstance<JsonObject>()
                        .filter {
                            it.str("mimeType").orEmpty().startsWith("audio/") &&
                                !it.str("url").isNullOrBlank()
                        }
                        .sortedWith(
                            compareByDescending<JsonObject> {
                                it.str("mimeType").orEmpty().contains("mp4", ignoreCase = true)
                            }.thenByDescending { it.intVal("bitrate") ?: 0 },
                        )
                        .firstOrNull()
                        ?: return@use null

                    val streamUrl = bestAudio.str("url") ?: return@use null
                    val details = root["videoDetails"] as? JsonObject
                    val title = fallback?.title ?: details?.str("title") ?: "Трек"
                    val artist = fallback?.artist ?: cleanArtist(details?.str("author") ?: "Неизвестный")
                    val durationMs = fallback?.durationMs
                        ?: details?.str("lengthSeconds")?.toLongOrNull()?.times(1000L)
                    val artwork = fallback?.artwork ?: NewPipeBridge.ytThumbnail(videoId)

                    Track(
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
            }.getOrNull()

            if (track != null) return track
        }
        return null
    }

    // ------------------------------------------------------------- Piped fallback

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
            .take(limit.coerceAtMost(8))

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

    // ------------------------------------------------------------- helpers

    private fun extractRunsText(element: JsonElement?): String? {
        val obj = element as? JsonObject ?: return null
        obj.str("simpleText")?.takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        return runs.filterIsInstance<JsonObject>()
            .mapNotNull { it.str("text") }
            .joinToString("")
            .takeIf { it.isNotBlank() }
    }

    private fun extractSimpleText(element: JsonElement?): String? =
        (element as? JsonObject)?.str("simpleText")

    private fun parseDurationMs(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> null
        }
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
