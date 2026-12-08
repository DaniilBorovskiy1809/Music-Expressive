package com.expressive.music.data.source

import android.util.Base64
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Monochrome (TIDAL Hi-Fi / Lossless) источник:
 * автоматически подтягивает актуальный список инстансов Monochrome,
 * ищет треки с обложками TIDAL и лениво получает прямой поток по клику.
 */
class MonochromeTidalSource : MusicSource {

    override val id: String = "monochrome"
    override val title: String = "Monochrome (TIDAL)"

    companion object {
        const val PREFIX = "monochrome://"
        private const val INSTANCES_JSON_URL =
            "https://raw.githubusercontent.com/monochrome-music/monochrome/main/public/instances.json"

        private val defaultApiInstances = listOf(
            "https://eu-central.monochrome.tf",
            "https://us-west.monochrome.tf",
            "https://arran.monochrome.tf",
            "https://api.monochrome.tf",
            "https://triton.squid.wtf",
            "https://wolf.qqdl.site",
            "https://maus.qqdl.site",
            "https://vogel.qqdl.site",
            "https://hund.qqdl.site",
            "https://tidal.kinoplus.online",
        )

        private val defaultStreamInstances = listOf(
            "https://arran.monochrome.tf",
            "https://triton.squid.wtf",
            "https://hifi.p1nkhamster.xyz",
            "https://wolf.qqdl.site",
            "https://maus.qqdl.site",
            "https://vogel.qqdl.site",
            "https://katze.qqdl.site",
            "https://hund.qqdl.site",
        )

        @Volatile
        private var cachedApi: List<String> = defaultApiInstances

        @Volatile
        private var cachedStream: List<String> = defaultStreamInstances

        @Volatile
        private var lastInstancesFetchMs: Long = 0L

        private val streamCache = ConcurrentHashMap<String, Pair<TidalStream, Long>>()
        private const val CACHE_TTL_MS = 30 * 60 * 1000L

        private data class TidalStream(
            val url: String,
            val codec: String? = null,
            val bitrateKbps: Int? = null,
            val sampleRateHz: Int? = null,
            val bitDepth: Int? = null,
            val manifestQuality: String? = null,
        ) {
            val isLossless: Boolean
                get() = manifestQuality.equals("LOSSLESS", ignoreCase = true) ||
                    codec?.contains("flac", ignoreCase = true) == true
        }

        fun invalidateStreams() {
            streamCache.clear()
        }

        private suspend fun refreshInstancesIfNeeded() {
            val now = System.currentTimeMillis()
            if (now - lastInstancesFetchMs < 15 * 60 * 1000L) return
            lastInstancesFetchMs = now
            runCatching {
                val body = Http.bodyString(INSTANCES_JSON_URL)
                val obj = Http.json.parseToJsonElement(body) as? JsonObject
                    ?: throw IllegalStateException("instances.json: не JSON-объект")
                val api = (obj["api"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trimEnd('/') }
                    ?.filter { it.startsWith("http") }
                val stream = (obj["streaming"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trimEnd('/') }
                    ?.filter { it.startsWith("http") }
                if (!api.isNullOrEmpty()) cachedApi = api
                if (!stream.isNullOrEmpty()) cachedStream = stream
                SearchDiagnostics.record(
                    sourceId = "monochrome",
                    sourceTitle = "Monochrome (TIDAL)",
                    stage = "instances",
                    status = "ok",
                    resultCount = cachedApi.size,
                    message = "api=${cachedApi.size}, stream=${cachedStream.size}",
                )
            }.onFailure { error ->
                SearchDiagnostics.record(
                    sourceId = "monochrome",
                    sourceTitle = "Monochrome (TIDAL)",
                    stage = "instances",
                    status = "error",
                    message = SearchDiagnostics.errorText(error),
                )
            }
        }

        suspend fun resolvePlayableUrl(
            lazyUri: String,
            forceRefresh: Boolean = false,
            requestedQuality: StreamQuality? = null,
        ): String? = resolveStream(lazyUri, forceRefresh, requestedQuality)?.url

        private suspend fun resolveStream(
            lazyUri: String,
            forceRefresh: Boolean = false,
            requestedQuality: StreamQuality? = null,
        ): TidalStream? =
            withContext(Dispatchers.IO) {
                if (!lazyUri.startsWith(PREFIX)) return@withContext null
                val trackId = lazyUri.removePrefix(PREFIX).trim()
                if (trackId.isBlank()) return@withContext null

                val quality = requestedQuality ?: StreamQualityHolder.cached
                val cacheKey = "$trackId|${quality.id}"
                val now = System.currentTimeMillis()
                if (!forceRefresh) {
                    streamCache[cacheKey]?.let { (stream, ts) ->
                        if (now - ts < CACHE_TTL_MS) return@withContext stream
                    }
                } else {
                    streamCache.remove(cacheKey)
                }

                // При LOSSLESS сначала просим FLAC, потом откатываемся на HIGH.
                val qualities = when (quality) {
                    StreamQuality.LOSSLESS -> listOf("LOSSLESS", "HIGH")
                    StreamQuality.HIGH -> listOf("HIGH")
                }

                refreshInstancesIfNeeded()
                for (mirror in cachedStream) {
                    for (manifestQuality in qualities) {
                        val reqUrl = "$mirror/track/".toHttpUrlOrNull()
                            ?.newBuilder()
                            ?.addQueryParameter("id", trackId)
                            ?.addQueryParameter("quality", manifestQuality)
                            ?.build()
                            ?.toString()
                            ?: continue

                        val resolved = runCatching {
                            val body = Http.bodyString(reqUrl)
                            extractStream(body, manifestQuality)
                        }.getOrNull()

                        if (resolved != null && resolved.url.isNotBlank()) {
                            streamCache[cacheKey] = resolved to now
                            return@withContext resolved
                        }
                    }
                }
                null
            }

        suspend fun inspect(lazyUri: String): StreamProbe? = withContext(Dispatchers.IO) {
            val stream = resolveStream(lazyUri) ?: return@withContext null
            StreamProbe(
                provider = "TIDAL · Monochrome",
                codec = stream.codec,
                bitrateKbps = stream.bitrateKbps,
                sampleRateHz = stream.sampleRateHz,
                bitDepth = stream.bitDepth,
                note = if (stream.isLossless) "Lossless (FLAC)" else "Высокое качество",
                resolvedUrl = stream.url,
            )
        }

        private fun extractStream(body: String, requestedQuality: String): TidalStream? {
            val el = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() ?: return null
            val obj = when (el) {
                is JsonObject -> (el["data"] as? JsonObject) ?: el
                is JsonArray -> el.filterIsInstance<JsonObject>().firstOrNull {
                    it.containsKey("OriginalTrackUrl") || it.containsKey("manifest")
                }
                else -> null
            } ?: return null

            // 1) Прямая ссылка OriginalTrackUrl
            (obj["OriginalTrackUrl"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.startsWith("http") }
                ?.let { url ->
                    return TidalStream(
                        url = url,
                        codec = codecFromUrl(url),
                        manifestQuality = requestedQuality,
                    )
                }

            // 2) Base64-манифест TIDAL (JSON с полем urls[])
            val manifestB64 = (obj["manifest"] as? JsonPrimitive)?.contentOrNull ?: return null
            val decoded = runCatching {
                String(Base64.decode(manifestB64, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrNull() ?: return null
            val manifestObj = runCatching { Http.json.parseToJsonElement(decoded) }.getOrNull() as? JsonObject
                ?: return null
            val urls = manifestObj["urls"] as? JsonArray ?: return null
            val url = urls.firstNotNullOfOrNull {
                (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("http") }
            } ?: return null

            val mime = manifestObj.jsonStr("mimeType") ?: manifestObj.jsonStr("codecs")
            val codec = manifestObj.jsonStr("codecs")?.substringBefore(',')
                ?: manifestObj.jsonStr("codec")
                ?: mime?.substringAfter('/', "")
                ?: codecFromUrl(url)
            val rawBitrate = manifestObj.jsonLong("bitrate")?.toInt()
                ?: manifestObj.jsonLong("audioBitrate")?.toInt()
            val bitrateKbps = rawBitrate?.let { if (it > 10_000) it / 1000 else it }
            val sampleRate = manifestObj.jsonLong("sampleRate")?.toInt()
            val bitDepth = manifestObj.jsonLong("bitDepth")?.toInt()

            return TidalStream(
                url = url,
                codec = codec,
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRate,
                bitDepth = bitDepth,
                manifestQuality = requestedQuality,
            )
        }

        private fun codecFromUrl(url: String): String? {
            val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
            return when (ext) {
                "flac" -> "FLAC"
                "mp3" -> "MP3"
                "m4a", "mp4", "aac" -> "AAC"
                "opus", "ogg" -> "Opus"
                else -> null
            }
        }

        private fun JsonObject.jsonStr(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.jsonLong(key: String): Long? =
            (this[key] as? JsonPrimitive)?.longOrNull
    }

    private val tidalTrackUrlRegex = Regex("""tidal\.com/(?:browse/)?track/(\d+)""", RegexOption.IGNORE_CASE)

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        refreshInstancesIfNeeded()

        // Зеркала опрашиваем параллельно с коротким лимитом: раньше мёртвое
        // первое зеркало съедало весь таймаут поиска, а рабочие вообще не
        // успевали ответить.
        val attempts = coroutineScope {
            cachedApi.map { mirror ->
                async {
                    val started = System.currentTimeMillis()
                    var failure: Throwable? = null
                    val found = withTimeoutOrNull(4_000L) {
                        try {
                            val url = "$mirror/search/".toHttpUrlOrNull()
                                ?.newBuilder()
                                ?.addQueryParameter("s", query)
                                ?.build()
                                ?.toString()
                                ?: return@withTimeoutOrNull emptyList()
                            parseSearchResponse(Http.bodyString(url, apiHeaders(mirror)), limit)
                        } catch (error: Throwable) {
                            failure = error
                            emptyList()
                        }
                    }
                    SearchDiagnostics.record(
                        sourceId = "monochrome",
                        sourceTitle = "Monochrome (TIDAL)",
                        stage = "tracks",
                        status = when {
                            found == null -> "timeout"
                            failure != null -> "error"
                            found.isEmpty() -> "empty"
                            else -> "ok"
                        },
                        elapsedMs = System.currentTimeMillis() - started,
                        resultCount = found?.size ?: 0,
                        message = failure?.let(SearchDiagnostics::errorText)
                            ?: mirror,
                    )
                    found.orEmpty()
                }
            }.awaitAll()
        }
        attempts.firstOrNull { it.isNotEmpty() } ?: emptyList()
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            refreshInstancesIfNeeded()

            val attempts = coroutineScope {
                cachedApi.map { mirror ->
                    async {
                        val started = System.currentTimeMillis()
                        var failure: Throwable? = null
                        val found = withTimeoutOrNull(4_000L) {
                            try {
                                val url = "$mirror/search/".toHttpUrlOrNull()
                                    ?.newBuilder()
                                    ?.addQueryParameter("a", query)
                                    ?.build()
                                    ?.toString()
                                    ?: return@withTimeoutOrNull emptyList()
                                parseArtistSearchResponse(Http.bodyString(url, apiHeaders(mirror)), limit)
                            } catch (error: Throwable) {
                                failure = error
                                emptyList()
                            }
                        }
                        SearchDiagnostics.record(
                            sourceId = "monochrome",
                            sourceTitle = "Monochrome (TIDAL)",
                            stage = "artists",
                            status = when {
                                found == null -> "timeout"
                                failure != null -> "error"
                                found.isEmpty() -> "empty"
                                else -> "ok"
                            },
                            elapsedMs = System.currentTimeMillis() - started,
                            resultCount = found?.size ?: 0,
                            message = failure?.let(SearchDiagnostics::errorText)
                                ?: mirror,
                        )
                        found.orEmpty()
                    }
                }.awaitAll()
            }
            attempts.firstOrNull { it.isNotEmpty() } ?: emptyList()
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            refreshInstancesIfNeeded()

            val attempts = coroutineScope {
                cachedApi.map { mirror ->
                    async {
                        val started = System.currentTimeMillis()
                        var failure: Throwable? = null
                        val found = withTimeoutOrNull(4_000L) {
                            try {
                                val url = "$mirror/search/".toHttpUrlOrNull()
                                    ?.newBuilder()
                                    ?.addQueryParameter("al", query)
                                    ?.build()
                                    ?.toString()
                                    ?: return@withTimeoutOrNull emptyList()
                                parseAlbumSearchResponse(Http.bodyString(url, apiHeaders(mirror)), limit)
                            } catch (error: Throwable) {
                                failure = error
                                emptyList()
                            }
                        }
                        SearchDiagnostics.record(
                            sourceId = "monochrome",
                            sourceTitle = "Monochrome (TIDAL)",
                            stage = "albums",
                            status = when {
                                found == null -> "timeout"
                                failure != null -> "error"
                                found.isEmpty() -> "empty"
                                else -> "ok"
                            },
                            elapsedMs = System.currentTimeMillis() - started,
                            resultCount = found?.size ?: 0,
                            message = failure?.let(SearchDiagnostics::errorText)
                                ?: mirror,
                        )
                        found.orEmpty()
                    }
                }.awaitAll()
            }
            attempts.firstOrNull { it.isNotEmpty() } ?: emptyList()
        }

    override suspend fun albumTracks(albumKey: String): List<Track> =
        withContext(Dispatchers.IO) {
            val albumId = albumKey.substringAfter('|', albumKey).trim()
            if (albumId.isBlank()) return@withContext emptyList()
            refreshInstancesIfNeeded()

            val attempts = coroutineScope {
                cachedApi.map { mirror ->
                    async {
                        val started = System.currentTimeMillis()
                        var failure: Throwable? = null
                        val found = withTimeoutOrNull(6_000L) {
                            try {
                                val url = "$mirror/album/".toHttpUrlOrNull()
                                    ?.newBuilder()
                                    ?.addQueryParameter("id", albumId)
                                    ?.build()
                                    ?.toString()
                                    ?: return@withTimeoutOrNull emptyList()
                                parseAlbumTracks(Http.bodyString(url, apiHeaders(mirror)), albumId)
                            } catch (error: Throwable) {
                                failure = error
                                emptyList()
                            }
                        }
                        SearchDiagnostics.record(
                            sourceId = "monochrome",
                            sourceTitle = "Monochrome (TIDAL)",
                            stage = "album-tracks",
                            status = when {
                                found == null -> "timeout"
                                failure != null -> "error"
                                found.isEmpty() -> "empty"
                                else -> "ok"
                            },
                            elapsedMs = System.currentTimeMillis() - started,
                            resultCount = found?.size ?: 0,
                            message = failure?.let(SearchDiagnostics::errorText)
                                ?: mirror,
                        )
                        found.orEmpty()
                    }
                }.awaitAll()
            }
            attempts.firstOrNull { it.isNotEmpty() } ?: emptyList()
        }

    override suspend fun resolveUrl(url: String): List<Track> {
        val trackId = tidalTrackUrlRegex.find(url)?.groupValues?.getOrNull(1) ?: return emptyList()
        return listOf(
            Track(
                id = "monochrome:$trackId",
                title = "TIDAL Track #$trackId",
                artist = "Monochrome (TIDAL)",
                playbackUri = PREFIX + trackId,
                sourceId = id,
                sourceName = title,
            ),
        )
    }

    private fun apiHeaders(mirror: String): Map<String, String> = mapOf(
        "User-Agent" to Http.BROWSER_USER_AGENT,
        "Accept" to "application/json, text/plain, */*",
        "Referer" to "$mirror/",
        "Origin" to mirror,
    )

    private fun parseSearchResponse(body: String, limit: Int): List<Track> {
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val data = (root["data"] as? JsonObject) ?: root
        val items = (data["items"] as? JsonArray)
            ?: ((data["tracks"] as? JsonObject)?.get("items") as? JsonArray)
            ?: return emptyList()

        return items.filterIsInstance<JsonObject>().take(limit).mapNotNull(::parseTidalTrack)
    }

    private fun parseAlbumSearchResponse(body: String, limit: Int): List<Album> {
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val data = (root["data"] as? JsonObject) ?: root
        val albumsNode = data["albums"] ?: data["items"]
        val items = when (albumsNode) {
            is JsonObject -> (albumsNode["items"] as? JsonArray) ?: (albumsNode["albums"] as? JsonArray)
            is JsonArray -> albumsNode
            else -> null
        } ?: return emptyList()

        return items.filterIsInstance<JsonObject>().take(limit).mapNotNull { item ->
            val albumId = item.longVal("id")?.toString() ?: item.str("id") ?: return@mapNotNull null
            val albumTitle = item.str("title") ?: item.str("name") ?: return@mapNotNull null
            val artist = (item["artist"] as? JsonObject)?.str("name")
                ?: (item["artists"] as? JsonArray)
                    ?.filterIsInstance<JsonObject>()
                    ?.joinToString(", ") { it.str("name").orEmpty() }
                    ?.trim(',', ' ')
                    ?.takeIf { it.isNotBlank() }
                ?: "TIDAL"
            val cover = item.str("cover")
                ?: (item["album"] as? JsonObject)?.str("cover")
            Album(
                key = "monochrome|$albumId",
                title = albumTitle,
                artist = artist,
                artworkUri = cover?.let(::coverUrl),
                trackCount = item.longVal("numberOfTracks")?.toInt()
                    ?: item.longVal("trackCount")?.toInt()
                    ?: 0,
                year = item.str("releaseDate")?.take(4)?.toIntOrNull(),
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    private fun parseAlbumTracks(body: String, albumId: String): List<Track> {
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val data = (root["data"] as? JsonObject) ?: root
        val album = (data["album"] as? JsonObject)
            ?: (root["album"] as? JsonObject)
            ?: (data["items"] as? JsonArray)?.firstOrNull { it is JsonObject } as? JsonObject
        val tracksNode = data["tracks"] ?: data["items"] ?: root["tracks"]
        val items = when (tracksNode) {
            is JsonObject -> tracksNode["items"] as? JsonArray
            is JsonArray -> tracksNode
            else -> null
        } ?: return emptyList()

        val fallbackAlbum = album?.str("title")
        val fallbackCover = album?.str("cover")?.let(::coverUrl)
        val albumYear = album?.str("releaseDate")?.take(4)
        return items.filterIsInstance<JsonObject>().mapNotNull { item ->
            parseTidalTrack(item, fallbackAlbum, fallbackCover, "monochrome|$albumId", albumYear)
        }
    }

    private fun parseArtistSearchResponse(body: String, limit: Int): List<Artist> {
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val data = (root["data"] as? JsonObject) ?: root
        val artistsNode = data["artists"] ?: data["items"]
        val items = when (artistsNode) {
            is JsonObject -> (artistsNode["items"] as? JsonArray) ?: (artistsNode["artists"] as? JsonArray)
            is JsonArray -> artistsNode
            else -> null
        } ?: return emptyList()

        return items.filterIsInstance<JsonObject>()
            .mapNotNull { item ->
                val name = item.str("name") ?: item.str("title") ?: return@mapNotNull null
                val picture = item.str("picture")
                    ?: (item["artist"] as? JsonObject)?.str("picture")
                Artist(
                    name = name,
                    trackCount = item.longVal("trackCount")?.toInt()
                        ?: item.longVal("numberOfTracks")?.toInt()
                        ?: 0,
                    artworkUri = picture?.let(::coverUrl),
                    sourceId = id,
                    sourceName = title,
                )
            }
            .distinctBy { it.name.lowercase() }
            .take(limit)
    }

    private fun parseTidalTrack(
        item: JsonObject,
        fallbackAlbum: String? = null,
        fallbackArtwork: String? = null,
        fallbackAlbumKey: String? = null,
        fallbackYear: String? = null,
    ): Track? {
        val trackId = item.longVal("id")?.toString()
            ?: item.str("id")
            ?: return null
        val trackTitle = item.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val artistObj = item["artist"] as? JsonObject
        val artistsArr = item["artists"] as? JsonArray
        val artistName = artistObj?.str("name")
            ?: artistsArr?.filterIsInstance<JsonObject>()?.firstOrNull()?.str("name")
            ?: "Неизвестный"
        val albumObj = item["album"] as? JsonObject
        val albumTitle = albumObj?.str("title") ?: fallbackAlbum
        val cover = albumObj?.str("cover") ?: item.str("cover")
        val artworkUrl = cover?.let(::coverUrl) ?: fallbackArtwork
        val durationMs = item.longVal("duration")?.times(1000L)
        val albumId = albumObj?.longVal("id")?.toString() ?: albumObj?.str("id")
        val albumKey = albumId?.let { "monochrome|$it" } ?: fallbackAlbumKey

        return Track(
            id = "monochrome:$trackId",
            title = trackTitle,
            artist = artistName,
            album = albumTitle,
            albumKey = albumKey,
            durationMs = durationMs,
            artworkUri = artworkUrl,
            playbackUri = PREFIX + trackId,
            sourceId = id,
            sourceName = title,
            trackNumber = item.longVal("trackNumber")?.toInt(),
            year = albumObj?.str("releaseDate")?.take(4) ?: fallbackYear,
        )
    }

    private fun coverUrl(uuid: String): String =
        "https://resources.tidal.com/images/${uuid.replace('-', '/')}/640x640.jpg"

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
