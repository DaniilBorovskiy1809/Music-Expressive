package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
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
import java.util.concurrent.ConcurrentHashMap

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

        // 1) Настоящий поиск YouTube Music: песни из каталога, а не видеоклипы.
        val ytmTracks = runCatching { ytmSearch(query).tracks }.getOrDefault(emptyList())
        if (ytmTracks.isNotEmpty()) return ytmTracks.take(limit)

        // 2) Резерв: NewPipe (на случай изменения ответа InnerTube).
        val npTracks = runCatching { NewPipeBridge.searchYouTubeMusic(query, limit) }.getOrNull()
        if (!npTracks.isNullOrEmpty()) return npTracks

        // 3) Последний резерв: обычный InnerTube search.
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

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        if (query.isBlank()) return emptyList()
        val ytmAlbums = runCatching { ytmSearch(query).albums }.getOrDefault(emptyList())
        if (ytmAlbums.isNotEmpty()) return ytmAlbums.take(limit)
        return NewPipeBridge.searchAlbums(id, query, limit)
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> {
        if (query.isBlank()) return emptyList()
        return runCatching { ytmSearch(query).artists.take(limit) }.getOrDefault(emptyList())
    }

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? {
        val idValue = artistId.trim().takeIf { it.isNotBlank() } ?: return null
        return browseYtmArtist(idValue)
    }

    private suspend fun browseYtmArtist(artistId: String): ArtistCatalog? {
        val payload = """{ $ytmContext, "browseId": ${JsonPrimitive(artistId)} }"""
        val root = ytmPost("browse", payload) ?: return null
        var name: String? = null
        var artwork: String? = null
        walkYtm(root) { obj ->
            val header = (obj["musicImmersiveHeaderRenderer"] as? JsonObject)
                ?: (obj["musicVisualHeaderRenderer"] as? JsonObject)
                ?: (obj["musicResponsiveHeaderRenderer"] as? JsonObject)
            if (header != null) {
                name = name ?: extractRunsText(header["title"])
                artwork = artwork ?: findYtmArtwork(header)
            }
        }
        val tracks = LinkedHashMap<String, Track>()
        walkYtm(root) { obj ->
            (obj["musicResponsiveListItemRenderer"] as? JsonObject)?.let { renderer ->
                parseYtmTrack(renderer, artistFallback = name)?.let {
                    tracks.putIfAbsent(it.id, it)
                }
            }
        }
        val albums = LinkedHashMap<String, Album>()
        walkYtm(root) { obj ->
            (obj["musicTwoRowItemRenderer"] as? JsonObject)?.let { renderer ->
                parseYtmAlbum(renderer)?.let { albums.putIfAbsent(it.key, it) }
            }
        }
        if (tracks.isEmpty() && albums.isEmpty()) return null
        return ArtistCatalog(
            name = name,
            artworkUri = artwork
                ?: tracks.values.firstNotNullOfOrNull { it.artworkUri }
                ?: albums.values.firstNotNullOfOrNull { it.artworkUri },
            tracks = tracks.values.toList(),
            albums = albums.values.toList(),
        )
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val opaque = albumKey.substringAfter('|', "").trim()
        if (opaque.isBlank()) return emptyList()
        if (isYtmAlbumId(opaque)) {
            val tracks = runCatching { browseYtmAlbum(opaque) }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) return tracks
        }
        return NewPipeBridge.playlistTracks(id, opaque)
    }

    override suspend fun downloadOptions(
        playbackUri: String,
        includeVideo: Boolean,
    ): DownloadOptions = NewPipeBridge.downloadOptions(
        lazyUri = playbackUri,
        includeVideo = includeVideo,
    )

    override suspend fun resolveDownload(
        playbackUri: String,
        option: DownloadOption?,
        forceRefresh: Boolean,
        quality: StreamQuality?,
    ): String? = when {
        option == null -> NewPipeBridge.resolvePlayableUrl(
            lazyUri = playbackUri,
            forceRefresh = forceRefresh,
            quality = quality,
        )

        option.isVideo -> NewPipeBridge.resolveVideoDownload(
            lazyUri = playbackUri,
            height = option.height,
            forceRefresh = forceRefresh,
        )

        else -> NewPipeBridge.resolveAudioDownload(
            lazyUri = playbackUri,
            option = option,
            forceRefresh = forceRefresh,
        )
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

    // ---------------------------------------------------------- YouTube Music

    private data class YtmSearchResult(
        val tracks: List<Track>,
        val albums: List<Album>,
        val artists: List<Artist>,
    )

    private val ytmSearchCache = ConcurrentHashMap<String, Pair<YtmSearchResult, Long>>()
    private val ytmSearchTtlMs = 2 * 60 * 1000L

    private val ytmContext = """
        "context": {
          "client": {
            "clientName": "WEB_REMIX",
            "clientVersion": "1.20241120.01.00",
            "hl": "ru",
            "gl": "RU"
          }
        }
    """.trimIndent()

    private suspend fun ytmSearch(query: String): YtmSearchResult {
        val cacheKey = query.trim().lowercase()
        val now = System.currentTimeMillis()
        ytmSearchCache[cacheKey]?.let { (result, savedAt) ->
            if (now - savedAt < ytmSearchTtlMs) return result
        }

        val payload = """{ $ytmContext, "query": ${JsonPrimitive(query)} }"""
        val root = ytmPost("search", payload)
            ?: return YtmSearchResult(emptyList(), emptyList(), emptyList())

        val tracks = LinkedHashMap<String, Track>()
        val albums = LinkedHashMap<String, Album>()
        val artists = LinkedHashMap<String, Artist>()
        walkYtm(root) { obj ->
            (obj["musicResponsiveListItemRenderer"] as? JsonObject)?.let { renderer ->
                parseYtmTrack(renderer)?.let { tracks.putIfAbsent(it.id, it) }
            }
            (obj["musicTwoRowItemRenderer"] as? JsonObject)?.let { renderer ->
                val album = parseYtmAlbum(renderer)
                if (album != null) {
                    albums.putIfAbsent(album.key, album)
                } else {
                    parseYtmArtist(renderer)?.let { artist ->
                        artists.putIfAbsent(artist.name.lowercase(), artist)
                    }
                }
            }
        }
        val result = YtmSearchResult(
            tracks = tracks.values.toList(),
            albums = albums.values.toList(),
            artists = artists.values.toList(),
        )
        ytmSearchCache[cacheKey] = result to now
        return result
    }

    private suspend fun browseYtmAlbum(albumId: String): List<Track> {
        val payload = """{ $ytmContext, "browseId": ${JsonPrimitive(albumId)} }"""
        val root = ytmPost("browse", payload) ?: return emptyList()

        var albumTitle: String? = null
        var albumArtist: String? = null
        var albumArt: String? = null
        var albumYear: String? = null

        walkYtm(root) { obj ->
            val header = (obj["musicAlbumReleaseDetailRenderer"] as? JsonObject)
                ?: (obj["musicResponsiveHeaderRenderer"] as? JsonObject)
            if (header != null) {
                albumTitle = albumTitle ?: extractRunsText(header["title"])
                albumArtist = albumArtist ?: extractRunsText(header["subtitle"])
                    ?.substringBefore("•")?.trim()?.takeIf { it.isNotBlank() }
                albumArt = albumArt ?: findYtmArtwork(header)
                albumYear = albumYear ?: extractRunsText(header["subtitle"])
                    ?.let { yearRegex.find(it)?.value }
            }
        }

        val albumKey = "ytmusic|$albumId"
        val tracks = LinkedHashMap<String, Track>()
        walkYtm(root) { obj ->
            (obj["musicResponsiveListItemRenderer"] as? JsonObject)?.let { renderer ->
                val track = parseYtmTrack(
                    renderer = renderer,
                    albumFallback = albumTitle,
                    albumKeyFallback = albumKey,
                    artworkFallback = albumArt,
                    yearFallback = albumYear,
                    artistFallback = albumArtist,
                )
                if (track != null) tracks.putIfAbsent(track.id, track)
            }
        }
        return tracks.values.toList()
    }

    private suspend fun ytmPost(path: String, payload: String): JsonObject? {
        val hosts = listOf("https://www.youtube.com", "https://music.youtube.com")
        for (host in hosts) {
            val request = Request.Builder()
                .url("$host/youtubei/v1/$path?prettyPrint=false")
                .post(payload.toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", Http.BROWSER_USER_AGENT)
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", "1.20241120.01.00")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .build()
            val body = runCatching {
                Http.newCall(request).use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                }
            }.getOrNull()
            if (!body.isNullOrBlank()) {
                return runCatching {
                    Http.json.parseToJsonElement(body) as? JsonObject
                }.getOrNull()
            }
        }
        return null
    }

    private fun parseYtmTrack(
        renderer: JsonObject,
        albumFallback: String? = null,
        albumKeyFallback: String? = null,
        artworkFallback: String? = null,
        yearFallback: String? = null,
        artistFallback: String? = null,
    ): Track? {
        val videoId = (renderer["playlistItemData"] as? JsonObject)?.str("videoId")
            ?.takeIf { it.length == 11 }
            ?: return null
        val columns = renderer["flexColumns"] as? JsonArray
        val title = ytmColumnText(columns, 0)?.takeIf { it.isNotBlank() } ?: return null
        val subtitle = ytmColumnText(columns, 1).orEmpty()
        val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotBlank() }
        val artist = artistFallback?.takeIf { it.isNotBlank() }
            ?: parts.firstOrNull()?.let(::cleanArtist)
            ?: "Неизвестный"
        val albumFromSubtitle = parts.drop(1).firstOrNull { part ->
            part.length > 1 && !yearRegex.matches(part) &&
                parseDurationMs(part) == null &&
                !part.contains("трек", true) && !part.contains("song", true) &&
                !part.contains("single", true) && !part.contains("просмотр", true) &&
                !part.contains("view", true) && !part.contains("слушател", true) &&
                !part.contains("listener", true) && !part.contains("подписчик", true)
        }
        val albumKey = albumKeyFallback ?: ytmAlbumId(renderer)?.let { "ytmusic|$it" }
        val artwork = findYtmArtwork(renderer)
            ?: artworkFallback
            ?: NewPipeBridge.ytThumbnail(videoId)
        val duration = (renderer["fixedColumns"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.firstNotNullOfOrNull { col ->
                val fixed = col["musicResponsiveListItemFixedColumnRenderer"] as? JsonObject
                val text = fixed?.get("text")
                parseDurationMs(extractSimpleText(text) ?: extractRunsText(text))
            }
            // В новом WEB_REMIX длительность часто лежит последним элементом
            // подзаголовка: "Исполнитель • 55 млн просмотров • 3:53".
            ?: parts.asReversed().firstNotNullOfOrNull(::parseDurationMs)
        val trackNumber = renderer["index"]?.let { extractRunsText(it) }?.trim()?.toIntOrNull()
            ?: ((renderer["fixedColumns"] as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.let { extractSimpleText(it) }?.toIntOrNull()

        return Track(
            id = "ytmusic:$videoId",
            title = title,
            artist = artist,
            album = albumFallback ?: albumFromSubtitle,
            albumKey = albumKey,
            durationMs = duration,
            artworkUri = hiResYtmArtwork(artwork),
            playbackUri = NewPipeBridge.PREFIX_YTMUSIC + videoId,
            sourceId = id,
            sourceName = this.title,
            trackNumber = trackNumber,
            year = yearFallback ?: parts.firstOrNull { yearRegex.matches(it) },
        )
    }

    private fun parseYtmAlbum(renderer: JsonObject): Album? {
        val browseId = ((renderer["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject)?.str("browseId")
            ?: return null
        if (!isYtmAlbumId(browseId)) return null
        val title = extractRunsText(renderer["title"])?.takeIf { it.isNotBlank() } ?: return null
        val subtitle = extractRunsText(renderer["subtitle"]).orEmpty()
        val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotBlank() }
        val artist = parts.firstOrNull()?.let(::cleanArtist)?.takeIf { it.isNotBlank() }
            ?: "YouTube Music"
        val year = parts.firstOrNull { yearRegex.matches(it) }?.toIntOrNull()
        val artwork = findYtmArtwork(renderer)

        return Album(
            key = "ytmusic|$browseId",
            title = title,
            artist = artist,
            artworkUri = hiResYtmArtwork(artwork),
            trackCount = parts.firstNotNullOfOrNull { part ->
                Regex("""(\d+)\s*(трек|song|пес)""", RegexOption.IGNORE_CASE)
                    .find(part)?.groupValues?.getOrNull(1)?.toIntOrNull()
            } ?: 0,
            year = year,
            sourceId = id,
            sourceName = this.title,
        )
    }

    private fun ytmColumnText(columns: JsonArray?, index: Int): String? {
        val column = (columns?.getOrNull(index) as? JsonObject) ?: return null
        val renderer = column["musicResponsiveListItemFlexColumnRenderer"] as? JsonObject
            ?: return null
        val text = renderer["text"] ?: return null
        return extractRunsText(text) ?: extractSimpleText(text)
    }

    private fun ytmAlbumId(renderer: JsonObject): String? {
        var found: String? = null
        walkYtm(renderer) { obj ->
            if (found == null) {
                val id = ((obj["browseEndpoint"] as? JsonObject)?.str("browseId"))
                if (id != null && isYtmAlbumId(id)) found = id
            }
        }
        return found
    }

    private fun parseYtmArtist(renderer: JsonObject): Artist? {
        val browseId = ((renderer["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject)?.str("browseId")
            ?: return null
        if (!isYtmArtistId(browseId)) return null
        val name = extractRunsText(renderer["title"])?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val subtitle = extractRunsText(renderer["subtitle"]).orEmpty()
        val trackCount = Regex("""(\d[\d\s]*)\s*(трек|song|пес|track)""", RegexOption.IGNORE_CASE)
            .find(subtitle)
            ?.groupValues?.getOrNull(1)
            ?.replace(" ", "")
            ?.toIntOrNull()
            ?: 0
        return Artist(
            name = name,
            trackCount = trackCount,
            artworkUri = hiResYtmArtwork(findYtmArtwork(renderer)),
            sourceId = id,
            sourceName = title,
            id = browseId,
        )
    }

    private fun isYtmArtistId(value: String): Boolean =
        value.startsWith("UC", ignoreCase = true) ||
            value.startsWith("MPTR", ignoreCase = true)

    private fun isYtmAlbumId(value: String): Boolean =
        value.startsWith("MPRE", ignoreCase = true) ||
            value.startsWith("OLAK5", ignoreCase = true)

    private fun walkYtm(node: JsonElement, visit: (JsonObject) -> Unit) {
        when (node) {
            is JsonObject -> {
                visit(node)
                node.values.forEach { walkYtm(it, visit) }
            }
            is JsonArray -> node.forEach { walkYtm(it, visit) }
            else -> Unit
        }
    }

    private fun findYtmArtwork(root: JsonObject): String? {
        var best: String? = null
        var bestWidth = -1
        walkYtm(root) { obj ->
            val thumb = ((obj["musicThumbnailRenderer"] as? JsonObject)
                ?.get("thumbnail") as? JsonObject)
                ?: ((obj["croppedSquareThumbnailRenderer"] as? JsonObject)
                    ?.get("thumbnail") as? JsonObject)
            val thumbs = thumb?.get("thumbnails") as? JsonArray ?: return@walkYtm
            thumbs.filterIsInstance<JsonObject>().forEach { item ->
                val url = item.str("url") ?: return@forEach
                val width = item.intVal("width") ?: 0
                if (width >= bestWidth) {
                    bestWidth = width
                    best = url
                }
            }
        }
        return best
    }

    private fun hiResYtmArtwork(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (url.contains("googleusercontent.com")) {
            return Regex("""=w\d+-h\d+""").replace(url, "=w1200-h1200")
        }
        return NewPipeBridge.hiResThumbnail(url)
    }

    private val yearRegex = Regex("""^(19|20)\d{2}$""")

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
