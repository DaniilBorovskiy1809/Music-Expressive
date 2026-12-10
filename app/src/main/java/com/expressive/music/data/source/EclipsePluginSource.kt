package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.BuildConfig
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.data.repo.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Динамический источник музыки для одного установленного плагина Eclipse.
 * Каждый плагин регистрируется как отдельный источник в категории «Eclipse».
 */
class EclipsePluginSource(
    private val configProvider: () -> EclipsePluginConfig,
) : MusicSource {

    private val initialConfig = configProvider()
    override val id: String = initialConfig.sourceId
    override val title: String get() = configProvider().name

    private val lastSearchLock = Any()

    @Volatile
    private var lastSearch: Pair<String, EclipseSearchBundle>? = null

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        if (query.isBlank() || !plugin.hasResource("search")) return@withContext emptyList()
        val url = EclipsePluginProtocol.buildEndpointUrl(plugin, "search", mapOf("q" to query.trim()))
        val body = Http.bodyString(url, EclipsePluginManager.headersFor(plugin))
        val bundle = EclipsePluginProtocol.parseSearchResponse(body, plugin, limit)
        bundle.notice?.let { note ->
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "notice",
                status = "ok",
                message = note,
            )
        }
        synchronized(lastSearchLock) {
            lastSearch = query.trim().lowercase() to bundle
        }
        bundle.tracks
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        if (query.isBlank()) return@withContext emptyList()
        val qNorm = query.trim().lowercase()
        val cached = synchronized(lastSearchLock) {
            lastSearch?.takeIf { it.first == qNorm }?.second?.albums
        }
        if (!cached.isNullOrEmpty()) return@withContext cached.take(limit)

        if (!plugin.hasResource("search")) return@withContext emptyList()
        val url = EclipsePluginProtocol.buildEndpointUrl(
            plugin,
            "search",
            mapOf("q" to query.trim(), "type" to "album"),
        )
        val body = Http.bodyString(url, EclipsePluginManager.headersFor(plugin))
        EclipsePluginProtocol.parseSearchResponse(body, plugin, limit).albums
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        if (query.isBlank()) return@withContext emptyList()
        val qNorm = query.trim().lowercase()
        val cached = synchronized(lastSearchLock) {
            lastSearch?.takeIf { it.first == qNorm }?.second?.artists
        }
        if (!cached.isNullOrEmpty()) return@withContext cached.take(limit)

        if (!plugin.hasResource("search")) return@withContext emptyList()
        val url = EclipsePluginProtocol.buildEndpointUrl(
            plugin,
            "search",
            mapOf("q" to query.trim(), "type" to "artist"),
        )
        val body = Http.bodyString(url, EclipsePluginManager.headersFor(plugin))
        EclipsePluginProtocol.parseSearchResponse(body, plugin, limit).artists
    }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        val albumId = albumKey.substringAfter('|', "").trim()
        if (albumId.isBlank()) return@withContext emptyList()
        val endpoint = if (plugin.hasResource("playlist") && !plugin.hasResource("album")) {
            "playlist/${Uri.encode(albumId)}"
        } else {
            "album/${Uri.encode(albumId)}"
        }
        val url = EclipsePluginProtocol.buildEndpointUrl(plugin, endpoint)
        val body = Http.bodyString(url, EclipsePluginManager.headersFor(plugin))
        EclipsePluginProtocol.parseAlbumTracksResponse(body, albumKey, plugin)
    }

    override suspend fun resolveUrl(url: String): List<Track> = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        val target = url.trim().toHttpUrlOrNull() ?: return@withContext emptyList()
        val base = plugin.baseUrl.toHttpUrlOrNull() ?: return@withContext emptyList()
        if (!target.host.equals(base.host, ignoreCase = true)) return@withContext emptyList()

        val segs = target.pathSegments.filter { it.isNotBlank() }
        if (segs.size < 2) return@withContext emptyList()
        val kind = segs[segs.size - 2].lowercase()
        val entityId = segs.last()
        return@withContext when (kind) {
            "album" -> albumTracks("${plugin.sourceId}|$entityId")
            "playlist" -> {
                val ep = EclipsePluginProtocol.buildEndpointUrl(plugin, "playlist/${Uri.encode(entityId)}")
                val body = Http.bodyString(ep, EclipsePluginManager.headersFor(plugin))
                EclipsePluginProtocol.parsePlaylistResponse(body, plugin)
            }
            "artist" -> {
                val ep = EclipsePluginProtocol.buildEndpointUrl(plugin, "artist/${Uri.encode(entityId)}")
                val body = Http.bodyString(ep, EclipsePluginManager.headersFor(plugin))
                EclipsePluginProtocol.parseArtistResponse(body, plugin).first
            }
            "track" -> listOf(
                Track(
                    id = "eclipse:${plugin.id}:$entityId",
                    title = entityId,
                    playbackUri = EclipsePluginProtocol.buildLazyTrackUri(plugin.id, entityId),
                    sourceId = plugin.sourceId,
                    sourceName = plugin.name,
                ),
            )
            else -> emptyList()
        }
    }

    companion object {
        const val SOURCE_PREFIX = "eclipse:"
        const val PREFIX = "eclipse://"
    }
}

/**
 * Управляет установленными плагинами Eclipse, создаёт для каждого отдельный
 * [EclipsePluginSource], разрешает аудиопотоки и сохраняет кастомные заголовки.
 */
class EclipsePluginManager(
    private val preferences: PreferencesRepository,
) {
    private val _plugins = MutableStateFlow<List<EclipsePluginConfig>>(emptyList())
    val plugins: StateFlow<List<EclipsePluginConfig>> = _plugins.asStateFlow()

    @Volatile
    private var sourceList: List<EclipsePluginSource> = emptyList()

    val sources: List<EclipsePluginSource> get() = sourceList

    init {
        activeInstance = this
    }

    suspend fun loadInitial() {
        applyPlugins(preferences.eclipsePluginsOnce())
    }

    fun applyPlugins(list: List<EclipsePluginConfig>) {
        _plugins.value = list
        sourceList = list.map { plugin ->
            EclipsePluginSource {
                _plugins.value.firstOrNull { it.id == plugin.id } ?: plugin
            }
        }
    }

    suspend fun installOrUpdate(rawUrl: String): EclipsePluginConfig = withContext(Dispatchers.IO) {
        val candidates = EclipsePluginProtocol.candidateManifestUrls(rawUrl)
        if (candidates.isEmpty()) throw IllegalArgumentException("Введите URL manifest.json плагина")

        var lastError: Throwable? = null
        var parsed: EclipsePluginConfig? = null
        for (candidate in candidates) {
            val attempt = runCatching {
                val body = Http.bodyString(candidate, baseHeaders())
                val existing = _plugins.value.firstOrNull {
                    it.manifestUrl == candidate || it.baseUrl == EclipsePluginProtocol.deriveBaseUrl(candidate)
                }
                EclipsePluginProtocol.parseManifest(
                    rawJson = body,
                    manifestUrl = candidate,
                    existingSettings = existing?.userSettings.orEmpty(),
                )
            }
            if (attempt.isSuccess) {
                parsed = attempt.getOrNull()
                break
            }
            lastError = attempt.exceptionOrNull()
        }

        val config = parsed ?: throw IllegalStateException(
            lastError?.message ?: "Не удалось загрузить manifest.json плагина Eclipse",
        )

        val next = _plugins.value.filterNot { it.id == config.id } + config
        applyPlugins(next)
        preferences.setEclipsePlugins(next)
        invalidateStreams(config.id)
        config
    }

    suspend fun refreshManifest(pluginId: String): EclipsePluginConfig {
        val existing = _plugins.value.firstOrNull { it.id == pluginId }
            ?: throw IllegalStateException("Плагин не найден")
        return installOrUpdate(existing.manifestUrl)
    }

    suspend fun remove(pluginId: String) {
        val next = _plugins.value.filterNot { it.id == pluginId }
        applyPlugins(next)
        preferences.setEclipsePlugins(next)
        invalidateStreams(pluginId)
    }

    suspend fun updateUserSettings(pluginId: String, values: Map<String, String>) {
        val next = _plugins.value.map { plugin ->
            if (plugin.id == pluginId) plugin.copy(userSettings = values) else plugin
        }
        applyPlugins(next)
        preferences.setEclipsePlugins(next)
        invalidateStreams(pluginId)
    }

    fun pluginById(pluginId: String): EclipsePluginConfig? =
        _plugins.value.firstOrNull { it.id == pluginId }

    companion object {
        private const val CACHE_TTL_MS = 20 * 60 * 1000L

        @Volatile
        private var activeInstance: EclipsePluginManager? = null

        private val streamCache = ConcurrentHashMap<String, Pair<EclipseResolvedStream, Long>>()
        private val urlHeaders = ConcurrentHashMap<String, Map<String, String>>()

        fun invalidateStreams(pluginId: String? = null) {
            if (pluginId == null) {
                streamCache.clear()
                return
            }
            val prefix = "${EclipsePluginSource.PREFIX}$pluginId/"
            streamCache.keys.filter { it.startsWith(prefix) }.forEach { streamCache.remove(it) }
        }

        fun headersFor(plugin: EclipsePluginConfig): Map<String, String> = buildMap {
            putAll(baseHeaders())
            if (plugin.userSettings.isNotEmpty()) {
                plugin.userSettings.forEach { (k, v) ->
                    if (v.isNotBlank() && (k.contains("token", true) || k.contains("key", true))) {
                        put("X-Addon-${k}", v)
                    }
                }
            }
        }

        fun headersForResolvedUrl(url: String): Map<String, String> =
            urlHeaders[url].orEmpty()

        private fun baseHeaders(): Map<String, String> = mapOf(
            "User-Agent" to "ExpressiveMusic/${BuildConfig.VERSION_NAME} (EclipseAddon)",
            "Accept" to "application/json",
        )

        suspend fun resolvePlayableUrl(
            lazyUri: String,
            forceRefresh: Boolean = false,
            quality: StreamQuality? = null,
        ): String? = resolveStream(lazyUri, forceRefresh, quality)?.url

        suspend fun inspect(lazyUri: String): StreamProbe? = withContext(Dispatchers.IO) {
            val (pluginId, _, _) = EclipsePluginProtocol.parseLazyTrackUri(lazyUri) ?: return@withContext null
            val plugin = activeInstance?.pluginById(pluginId)
            val stream = resolveStream(lazyUri, forceRefresh = false, quality = null)
                ?: return@withContext null
            StreamProbe(
                provider = plugin?.name ?: "Eclipse",
                codec = stream.codec,
                bitrateKbps = stream.bitrateKbps,
                sampleRateHz = stream.sampleRateHz,
                bitDepth = stream.bitDepth,
                note = stream.note ?: if (stream.encrypted) "Зашифрованный поток" else null,
                resolvedUrl = stream.url,
            )
        }

        private suspend fun resolveStream(
            lazyUri: String,
            forceRefresh: Boolean,
            quality: StreamQuality?,
        ): EclipseResolvedStream? = withContext(Dispatchers.IO) {
            val (pluginId, trackId, isrc) = EclipsePluginProtocol.parseLazyTrackUri(lazyUri)
                ?: return@withContext null
            val requestedQuality = quality ?: StreamQualityHolder.cached
            val cacheKey = "$lazyUri|${requestedQuality.id}"
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                streamCache[cacheKey]?.let { (cached, ts) ->
                    if (now - ts < CACHE_TTL_MS) return@withContext cached
                }
            } else {
                streamCache.remove(cacheKey)
            }

            val plugin = activeInstance?.pluginById(pluginId)
                ?: throw IllegalStateException("Плагин Eclipse «$pluginId» не установлен")

            val headers = headersFor(plugin)
            val queryParams = plugin.userSettings.filterValues { it.isNotBlank() }

            val candidates = buildList {
                add(EclipsePluginProtocol.buildEndpointUrl(plugin, "stream/${Uri.encode(trackId)}", queryParams))
                add(EclipsePluginProtocol.buildEndpointUrl(plugin, "stream/track/${Uri.encode(trackId)}.json", queryParams))
                if (!isrc.isNullOrBlank() && plugin.hasResource("resolve-isrc")) {
                    add(
                        EclipsePluginProtocol.buildEndpointUrl(
                            plugin,
                            "resolve-isrc",
                            queryParams + ("isrc" to isrc),
                        ),
                    )
                }
            }

            var lastError: Throwable? = null
            for (endpoint in candidates) {
                val resolved = runCatching {
                    val body = Http.bodyString(endpoint, headers)
                    EclipsePluginProtocol.parseStreamResponse(body, requestedQuality)
                }.onFailure { lastError = it }.getOrNull()

                if (resolved != null && resolved.url.isNotBlank()) {
                    if (resolved.headers.isNotEmpty()) {
                        urlHeaders[resolved.url] = resolved.headers
                    }
                    streamCache[cacheKey] = resolved to now
                    return@withContext resolved
                }
            }
            if (lastError != null) throw lastError!!
            null
        }
    }
}
