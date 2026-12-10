package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Нативный мост к NewPipeExtractor (YouTube Music + SoundCloud):
 * мгновенный поиск сотен треков без зеркал + ленивое получение полного аудиопотока по клику.
 */
object NewPipeBridge {

    const val PREFIX_YTMUSIC = "ytmusic://"
    const val PREFIX_YTVIDEO = "ytvideo://"
    const val PREFIX_SOUNDCLOUD = "sc://"

    @Volatile
    private var initialized = false

    private val streamUrlCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val probeCache = ConcurrentHashMap<String, AudioProbe>()
    private val ytMusicFallbackSource = YouTubeMusicSource()
    private val newPipeHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }
    private val newPipeExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "newpipe-call").apply { isDaemon = true }
    }

    /** Жёсткий дедлайн для синхронных вызовов NewPipe, которые не умеют отменяться. */
    private fun <T> callNewPipe(timeoutMs: Long, block: () -> T): T? {
        val future = newPipeExecutor.submit(Callable { block() })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            future.cancel(true)
            null
        }
    }
    private const val CACHE_TTL_MS = 45 * 60 * 1000L

    data class AudioProbe(
        val url: String,
        val codec: String?,
        val bitrateKbps: Int?,
    )

    fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(
                    OkHttpDownloader(),
                    Localization("ru", "RU"),
                    ContentCountry("RU"),
                )
                initialized = true
            }
        }
    }

    fun isLazyUri(uri: String): Boolean =
        uri.startsWith(PREFIX_YTMUSIC) ||
            uri.startsWith(PREFIX_YTVIDEO) ||
            uri.startsWith(PREFIX_SOUNDCLOUD) ||
            uri.startsWith(MonochromeTidalSource.PREFIX) ||
            uri.startsWith(YandexMusicSource.PREFIX) ||
            uri.startsWith(DeezerSource.PREFIX) ||
            uri.startsWith(EclipsePluginSource.PREFIX)

    suspend fun searchYouTubeMusic(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (query.isBlank()) return@withContext emptyList()

        // 1) Сначала ищем именно в разделе песен YouTube Music (music_songs)
        val musicSongs = runCatching {
            searchService(ServiceList.YouTube, query, listOf("music_songs"), limit)
        }.getOrDefault(emptyList())

        if (musicSongs.isNotEmpty()) return@withContext musicSongs

        // 2) Если пусто — общий поиск по YouTube
        runCatching {
            searchService(ServiceList.YouTube, query, emptyList(), limit)
        }.getOrDefault(emptyList())
    }

    /** Отдельный поиск по YouTube-видео (клипы, live, видеозаписи). */
    suspend fun searchYouTubeVideos(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (query.isBlank()) return@withContext emptyList()
        runCatching {
            val tracks = callNewPipe(12_000L) {
                val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query, listOf("videos"), "")
                val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
                info.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .take(limit)
                    .mapNotNull { item ->
                    val url = item.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val videoId = extractVideoId(url) ?: return@mapNotNull null
                    val title = item.name?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val durationMs = item.duration.takeIf { it > 0 }?.times(1000L)
                    Track(
                        id = "ytvideo:$videoId",
                        title = title,
                        artist = cleanArtist(item.uploaderName.orEmpty()),
                        durationMs = durationMs,
                        artworkUri = hiResThumbnail(item.thumbnails.maxByOrNull { it.width }?.url)
                            ?: ytThumbnail(videoId),
                        playbackUri = PREFIX_YTVIDEO + videoId,
                        sourceId = "ytmusic",
                        sourceName = "YouTube Видео",
                        isVideo = true,
                    )
                    }
            }.orEmpty()
            tracks
        }.getOrDefault(emptyList())
    }

    suspend fun searchSoundCloud(query: String, limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (query.isBlank()) return@withContext emptyList()

        var lastError: Throwable? = null
        // Фильтр tracks иногда ломается после изменений SoundCloud; пустой
        // фильтр — второй шанс получить обычную выдачу.
        for (filters in listOf(listOf("tracks"), emptyList())) {
            val found = try {
                searchService(ServiceList.SoundCloud, query, filters, limit)
            } catch (error: Throwable) {
                lastError = error
                SearchDiagnostics.record(
                    sourceId = "soundcloud",
                    sourceTitle = "SoundCloud",
                    stage = "newpipe" + if (filters.isEmpty()) "-all" else "-tracks",
                    status = "error",
                    message = SearchDiagnostics.errorText(error),
                )
                emptyList()
            }
            if (found.isNotEmpty()) return@withContext found
        }

        if (lastError != null) {
            throw IOException("SoundCloud NewPipe: ${lastError.message}", lastError)
        }
        emptyList()
    }

    suspend fun searchSoundCloudArtists(query: String, limit: Int = 10): List<Artist> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (query.isBlank()) return@withContext emptyList()

        for (filters in listOf(listOf("users"), emptyList())) {
            val artists = try {
                val handler = ServiceList.SoundCloud.searchQHFactory.fromQuery(query, filters, "")
                val info = SearchInfo.getInfo(ServiceList.SoundCloud, handler)
                info.relatedItems
                    .filterIsInstance<ChannelInfoItem>()
                    .take(limit)
                    .mapNotNull { item ->
                        val name = item.name?.trim()?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        Artist(
                            name = cleanArtist(name),
                            artworkUri = hiResThumbnail(
                                item.thumbnails.maxByOrNull { it.width }?.url,
                            ),
                            sourceId = "soundcloud",
                            sourceName = "SoundCloud",
                        )
                    }
            } catch (error: Throwable) {
                SearchDiagnostics.record(
                    sourceId = "soundcloud",
                    sourceTitle = "SoundCloud",
                    stage = "newpipe-artists",
                    status = "error",
                    message = SearchDiagnostics.errorText(error),
                )
                emptyList()
            }
            if (artists.isNotEmpty()) return@withContext artists
        }
        emptyList()
    }

    /**
     * Альбомы/релизы через NewPipe:
     *  - YouTube Music: фильтр `music_albums` (альбом = плейлист);
     *  - SoundCloud: фильтр `playlists` (сет = релиз).
     */
    suspend fun searchAlbums(
        sourceId: String,
        query: String,
        limit: Int = 12,
    ): List<Album> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (query.isBlank()) return@withContext emptyList()
        val isYoutube = sourceId == "ytmusic"
        val service = if (isYoutube) ServiceList.YouTube else ServiceList.SoundCloud
        val filter = if (isYoutube) listOf("music_albums") else listOf("playlists")
        val sourceTitle = if (isYoutube) "YouTube Music" else "SoundCloud"

        runCatching {
            val handler = service.searchQHFactory.fromQuery(query, filter, "")
            val info = SearchInfo.getInfo(service, handler)
            info.relatedItems
                .filterIsInstance<PlaylistInfoItem>()
                .take(limit)
                .mapNotNull { item ->
                    val url = item.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val title = item.name?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    Album(
                        key = "$sourceId|$url",
                        title = title,
                        artist = cleanArtist(item.uploaderName.orEmpty())
                            .ifBlank { sourceTitle },
                        artworkUri = hiResThumbnail(
                            item.thumbnails.maxByOrNull { it.width }?.url,
                        ),
                        trackCount = item.streamCount.coerceAtLeast(0).toInt(),
                        sourceId = sourceId,
                        sourceName = sourceTitle,
                    )
                }
        }.getOrDefault(emptyList())
    }

    suspend fun playlistTracks(
        sourceId: String,
        playlistUrl: String,
    ): List<Track> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (playlistUrl.isBlank()) return@withContext emptyList()
        val isYoutube = sourceId == "ytmusic"
        val service = if (isYoutube) ServiceList.YouTube else ServiceList.SoundCloud
        runCatching {
            val targetUrl = if (isYoutube) {
                playlistUrl.replace("music.youtube.com", "www.youtube.com")
            } else {
                playlistUrl
            }
            val info = PlaylistInfo.getInfo(service, targetUrl)
            info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { mapStreamItem(it, isYoutube) }
        }.getOrDefault(emptyList())
    }

    data class VideoClipStream(
        val videoId: String,
        val streamUrl: String,
        val title: String,
    )

    /**
     * Находит официальный клип на YouTube через NewPipe и извлекает прямой прогрессивный
     * видеопоток (MP4 со звуком) для нативного воспроизведения в ExoPlayer без ошибок WebView.
     */
    suspend fun resolveVideoClip(
        artist: String,
        title: String,
        fallbackVideoId: String? = null,
    ): VideoClipStream? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val queries = buildList {
            val clean = "$artist $title".trim()
            if (clean.isNotBlank()) {
                add("$clean official music video")
                add(clean)
            }
        }

        val candidateIds = LinkedHashSet<String>()
        if (!fallbackVideoId.isNullOrBlank()) candidateIds.add(fallbackVideoId)
        // NewPipe-поиск иногда упирается в reCaptcha. InnerTube/Piped дают
        // хотя бы один id, а поток затем пытаемся достать любым способом.
        val directId = withTimeoutOrNull(8_000L) {
            runCatching { ytMusicFallbackSource.findVideoClipId(artist, title) }.getOrNull()
        }
        if (!directId.isNullOrBlank()) candidateIds.add(directId)
        for (q in queries) {
            val found = callNewPipe(5_000L) {
                val handler = ServiceList.YouTube.searchQHFactory.fromQuery(q, listOf("videos"), "")
                val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
                info.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .take(4)
                    .mapNotNull { item -> item.url?.let(::extractVideoId) }
            }.orEmpty()
            candidateIds.addAll(found)
            if (candidateIds.size >= 5) break
        }

        for (vid in candidateIds.take(4)) {
            val clip = resolveMuxedVideo(vid, title) ?: continue
            return@withContext clip
        }
        null
    }

    /**
     * Ищет muxed MP4 (видео + звук) или резервный Piped-поток.
     * Ограничение по высоте 720p экономит трафик и не перегружает декодер.
     */
    private suspend fun resolveMuxedVideo(
        videoId: String,
        fallbackTitle: String = "Видео",
    ): VideoClipStream? {
        if (videoId.isBlank()) return null
        val info = callNewPipe(8_000L) {
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        }
        val best = info?.videoStreams
            ?.filter { !it.content.isNullOrBlank() }
            ?.sortedWith(
                compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> {
                    it.format?.suffix.equals("mp4", ignoreCase = true)
                }.thenByDescending {
                    if (it.height in 1..720) it.height else 0
                }.thenByDescending { it.height },
            )
            ?.firstOrNull()
        val streamUrl = best?.content
        if (!streamUrl.isNullOrBlank()) {
            return VideoClipStream(
                videoId = videoId,
                streamUrl = streamUrl,
                title = info?.name ?: fallbackTitle,
            )
        }

        for (mirror in PIPED_VIDEO_MIRRORS) {
            val piped = withTimeoutOrNull(6_000L) {
                runCatching {
                    val body = Http.bodyString("$mirror/streams/$videoId")
                    val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return@runCatching null
                    val videos = root["videoStreams"] as? JsonArray ?: return@runCatching null
                    val stream = videos.filterIsInstance<JsonObject>()
                        .filter { obj ->
                            obj.boolOf("videoOnly") != true &&
                                !obj.str("url").isNullOrBlank()
                        }
                        .sortedByDescending { obj ->
                            Regex("""(\d{3,4})p""").find(obj.str("quality").orEmpty())
                                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                        }
                        .firstOrNull()
                    val url = stream?.str("url")
                    if (url.isNullOrBlank()) null else VideoClipStream(
                        videoId = videoId,
                        streamUrl = url,
                        title = root.str("title") ?: fallbackTitle,
                    )
                }.getOrNull()
            }
            if (piped != null) return piped
        }
        return null
    }

    suspend fun resolveTrack(track: Track, quality: StreamQuality? = null): Track {
        if (!isLazyUri(track.playbackUri)) return track
        val resolved = runCatching {
            resolvePlayableUrl(track.playbackUri, quality = quality)
        }.getOrNull() ?: return track
        return track.copy(playbackUri = resolved)
    }

    suspend fun resolvePlayableUrl(
        lazyUri: String,
        forceRefresh: Boolean = false,
        quality: StreamQuality? = null,
    ): String? = withContext(Dispatchers.IO) {
        if (!isLazyUri(lazyUri)) return@withContext lazyUri
        if (lazyUri.startsWith(MonochromeTidalSource.PREFIX)) {
            return@withContext MonochromeTidalSource.resolvePlayableUrl(lazyUri, forceRefresh, quality)
        }
        if (lazyUri.startsWith(YandexMusicSource.PREFIX)) {
            return@withContext YandexMusicSource.resolvePlayableUrl(lazyUri, forceRefresh, quality)
        }
        if (lazyUri.startsWith(DeezerSource.PREFIX)) {
            return@withContext DeezerSource.resolvePlayableUrl(lazyUri, forceRefresh, quality)
        }
        if (lazyUri.startsWith(EclipsePluginSource.PREFIX)) {
            return@withContext EclipsePluginManager.resolvePlayableUrl(lazyUri, forceRefresh, quality)
        }
        if (lazyUri.startsWith(PREFIX_YTVIDEO)) {
            val videoId = lazyUri.removePrefix(PREFIX_YTVIDEO).trim()
            return@withContext resolveMuxedVideo(videoId)?.streamUrl
        }

        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            streamUrlCache[lazyUri]?.let { (cachedUrl, ts) ->
                if (now - ts < CACHE_TTL_MS) return@withContext cachedUrl
            }
        } else {
            streamUrlCache.remove(lazyUri)
            probeCache.remove(lazyUri)
        }

        // SoundCloud после смены плеера часто не отдаёт поток через NewPipe.
        // Сначала пробуем официальный api-v2, затем оставляем NewPipe как резерв.
        if (lazyUri.startsWith(PREFIX_SOUNDCLOUD)) {
            val direct = runCatching {
                SoundCloudSource.resolveDirectStream(lazyUri)
            }.getOrNull()
            if (direct != null && direct.url.isNotBlank()) {
                streamUrlCache[lazyUri] = direct.url to now
                probeCache[lazyUri] = AudioProbe(
                    url = direct.url,
                    codec = direct.codec,
                    bitrateKbps = direct.bitrateKbps,
                )
                return@withContext direct.url
            }
        }

        ensureInitialized()
        val (service, targetUrl) = when {
            lazyUri.startsWith(PREFIX_YTMUSIC) -> {
                val idOrUrl = lazyUri.removePrefix(PREFIX_YTMUSIC)
                val url = if (idOrUrl.startsWith("http")) idOrUrl else "https://www.youtube.com/watch?v=$idOrUrl"
                ServiceList.YouTube to url
            }
            lazyUri.startsWith(PREFIX_SOUNDCLOUD) -> {
                ServiceList.SoundCloud to lazyUri.removePrefix(PREFIX_SOUNDCLOUD)
            }
            else -> return@withContext lazyUri
        }

        val probe = runCatching {
            val info = StreamInfo.getInfo(service, targetUrl)
            info.audioStreams
                .filter { !it.content.isNullOrBlank() }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                        it.format?.suffix.equals("m4a", ignoreCase = true) ||
                            it.format?.suffix.equals("mp3", ignoreCase = true)
                    }.thenByDescending { it.averageBitrate },
                )
                .firstOrNull()
                ?.let { best ->
                    val content = best.content?.takeIf { it.isNotBlank() } ?: return@let null
                    AudioProbe(
                        url = content,
                        codec = best.format?.suffix?.uppercase(),
                        bitrateKbps = best.averageBitrate.takeIf { it > 0 },
                    )
                }
        }.getOrNull()

        if (probe != null) {
            streamUrlCache[lazyUri] = probe.url to now
            probeCache[lazyUri] = probe
        }
        probe?.url
    }

    suspend fun inspect(lazyUri: String): StreamProbe? = withContext(Dispatchers.IO) {
        if (!isLazyUri(lazyUri)) return@withContext null
        if (lazyUri.startsWith(YandexMusicSource.PREFIX)) {
            return@withContext YandexMusicSource.inspect(lazyUri)
        }
        if (lazyUri.startsWith(DeezerSource.PREFIX)) {
            return@withContext DeezerSource.inspect(lazyUri)
        }
        if (lazyUri.startsWith(MonochromeTidalSource.PREFIX)) {
            return@withContext MonochromeTidalSource.inspect(lazyUri)
        }
        if (lazyUri.startsWith(EclipsePluginSource.PREFIX)) {
            return@withContext EclipsePluginManager.inspect(lazyUri)
        }

        val provider = when {
            lazyUri.startsWith(PREFIX_YTVIDEO) -> "YouTube Видео"
            lazyUri.startsWith(PREFIX_YTMUSIC) -> "YouTube Music"
            lazyUri.startsWith(PREFIX_SOUNDCLOUD) -> "SoundCloud"
            else -> "Онлайн"
        }

        val now = System.currentTimeMillis()
        probeCache[lazyUri]?.let { probe ->
            val cachedAt = streamUrlCache[lazyUri]?.second ?: 0L
            if (now - cachedAt < CACHE_TTL_MS) {
                return@withContext StreamProbe(
                    provider = provider,
                    codec = probe.codec,
                    bitrateKbps = probe.bitrateKbps,
                    resolvedUrl = probe.url,
                )
            }
        }

        resolvePlayableUrl(lazyUri)
        probeCache[lazyUri]?.let { probe ->
            StreamProbe(
                provider = provider,
                codec = probe.codec,
                bitrateKbps = probe.bitrateKbps,
                resolvedUrl = probe.url,
            )
        }
    }

    private fun searchService(
        service: StreamingService,
        query: String,
        contentFilters: List<String>,
        limit: Int,
    ): List<Track> {
        val handler = service.searchQHFactory.fromQuery(query, contentFilters, "")
        val info = SearchInfo.getInfo(service, handler)
        val isYoutube = service.serviceId == ServiceList.YouTube.serviceId

        return info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .take(limit)
            .mapNotNull { item -> mapStreamItem(item, isYoutube) }
    }

    private fun mapStreamItem(item: StreamInfoItem, isYoutube: Boolean): Track? {
        val url = item.url?.takeIf { it.isNotBlank() } ?: return null
        val title = item.name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val artist = cleanArtist(item.uploaderName.orEmpty())
        val durationMs = item.duration.takeIf { it > 0 }?.times(1000L)
        val artwork = hiResThumbnail(item.thumbnails.maxByOrNull { it.width }?.url)

        return if (isYoutube) {
            val vid = extractVideoId(url) ?: url
            Track(
                id = "ytmusic:$vid",
                title = title,
                artist = artist,
                album = null,
                durationMs = durationMs,
                artworkUri = artwork ?: ytThumbnail(vid),
                playbackUri = PREFIX_YTMUSIC + vid,
                sourceId = "ytmusic",
                sourceName = "YouTube Music",
            )
        } else {
            Track(
                id = "sc:${url.hashCode().toUInt()}",
                title = title,
                artist = artist,
                album = null,
                durationMs = durationMs,
                artworkUri = artwork,
                playbackUri = PREFIX_SOUNDCLOUD + url,
                sourceId = "soundcloud",
                sourceName = "SoundCloud",
            )
        }
    }

    /** YouTube отдаёт квадратные обложки в hi-res по этому шаблону. */
    fun ytThumbnail(videoId: String): String =
        "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"

    /** Апгрейд стандартных превью YouTube/SoundCloud до максимального размера. */
    fun hiResThumbnail(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url
            .replace("/hqdefault.", "/maxresdefault.")
            .replace("/sddefault.", "/maxresdefault.")
            .replace("/mqdefault.", "/maxresdefault.")
            .replace("/default.", "/maxresdefault.")
    }

    private val ytIdRegex = Regex("""(?:v=|youtu\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})""")

    private fun extractVideoId(url: String): String? =
        ytIdRegex.find(url)?.groupValues?.getOrNull(1)

    private fun cleanArtist(raw: String): String = raw
        .removeSuffix(" - Topic")
        .removeSuffix("VEVO")
        .trim()

    private class OkHttpDownloader : Downloader() {
        override fun execute(request: NpRequest): NpResponse {
            val builder = Request.Builder().url(request.url())
            request.headers().forEach { (name, values) ->
                values.forEach { v -> builder.addHeader(name, v) }
            }
            if (request.headers()["User-Agent"].isNullOrEmpty()) {
                builder.header("User-Agent", Http.BROWSER_USER_AGENT)
            }
            if (request.url().contains("youtube.com") || request.url().contains("googlevideo.com")) {
                if (request.headers()["Referer"].isNullOrEmpty()) {
                    builder.header("Referer", "https://www.youtube.com/")
                }
                if (request.headers()["Origin"].isNullOrEmpty()) {
                    builder.header("Origin", "https://www.youtube.com")
                }
            }
            val data = request.dataToSend()
            when (request.httpMethod().uppercase()) {
                "POST" -> builder.post((data ?: ByteArray(0)).toRequestBody(null))
                "HEAD" -> builder.head()
                else -> builder.get()
            }

            newPipeHttpClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                val body = resp.body?.string()
                return NpResponse(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    body,
                    resp.request.url.toString(),
                )
            }
        }
    }
    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.boolOf(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private val PIPED_VIDEO_MIRRORS = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.yt",
    )

}
