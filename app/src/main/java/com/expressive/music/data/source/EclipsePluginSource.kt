package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.BuildConfig
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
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
        val body = EclipsePluginManager.fetchBody(plugin, url)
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
        val body = EclipsePluginManager.fetchBody(plugin, url)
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
        val body = EclipsePluginManager.fetchBody(plugin, url)
        EclipsePluginProtocol.parseSearchResponse(body, plugin, limit).artists
    }

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? = withContext(Dispatchers.IO) {
        val plugin = configProvider()
        val idValue = artistId.trim().takeIf { it.isNotBlank() } ?: return@withContext null
        if (!plugin.hasResource("artist")) return@withContext null
        val url = EclipsePluginProtocol.buildEndpointUrl(plugin, "artist/${Uri.encode(idValue)}")
        val body = EclipsePluginManager.fetchBody(plugin, url)
        val (tracks, albums) = EclipsePluginProtocol.parseArtistResponse(body, plugin)
        if (tracks.isEmpty() && albums.isEmpty()) return@withContext null
        ArtistCatalog(
            artworkUri = tracks.firstNotNullOfOrNull { it.artworkUri }
                ?: albums.firstNotNullOfOrNull { it.artworkUri },
            tracks = tracks,
            albums = albums,
        )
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
        val body = EclipsePluginManager.fetchBody(plugin, url)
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
                val body = EclipsePluginManager.fetchBody(plugin, ep)
                EclipsePluginProtocol.parsePlaylistResponse(body, plugin)
            }
            "artist" -> {
                val ep = EclipsePluginProtocol.buildEndpointUrl(plugin, "artist/${Uri.encode(entityId)}")
                val body = EclipsePluginManager.fetchBody(plugin, ep)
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

    override suspend fun downloadOptions(
        playbackUri: String,
        includeVideo: Boolean,
    ): DownloadOptions = EclipsePluginManager.downloadOptions(playbackUri)

    override suspend fun resolveDownload(
        playbackUri: String,
        option: DownloadOption?,
        forceRefresh: Boolean,
        quality: StreamQuality?,
    ): String? = if (option == null) {
        EclipsePluginManager.resolvePlayableUrl(playbackUri, forceRefresh, quality)
    } else {
        EclipsePluginManager.resolveDownload(playbackUri, option, forceRefresh)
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
        EclipseAddonAccess.invalidate(config.id)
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
        EclipseAddonAccess.invalidate(pluginId)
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

        fun headersFor(
            plugin: EclipsePluginConfig,
            accessToken: String? = null,
        ): Map<String, String> = buildMap {
            putAll(baseHeaders())
            if (!accessToken.isNullOrBlank()) put("X-Eclipse-Access", accessToken)
            if (plugin.userSettings.isNotEmpty()) {
                plugin.userSettings.forEach { (k, v) ->
                    if (v.isNotBlank() && (k.contains("token", true) || k.contains("key", true))) {
                        put("X-Addon-${k}", v)
                    }
                }
            }
        }

        private data class AccessResult(val token: String?, val error: String? = null)

        private fun httpStatus(error: Throwable): Int? =
            Regex("""HTTP (\d{3})""").find(error.message.orEmpty())
                ?.groupValues?.getOrNull(1)?.toIntOrNull()

        private suspend fun accountToken(): String? =
            activeInstance?.let { manager ->
                val prefs = manager.preferences
                if (prefs.eclipseAccountTokenLoaded) {
                    prefs.eclipseAccountTokenCached
                } else {
                    prefs.eclipseAccountTokenOnce()
                }
            }

        private suspend fun accessFor(
            plugin: EclipsePluginConfig,
            account: String?,
            forceRefresh: Boolean,
        ): AccessResult {
            if (account.isNullOrBlank()) return AccessResult(null)
            return runCatching { EclipseAddonAccess.tokenFor(plugin.id, account, forceRefresh) }
                .fold(
                    onSuccess = { AccessResult(it) },
                    onFailure = { AccessResult(EclipseAddonAccess.cachedToken(plugin.id), it.message) },
                )
        }

        /** Заголовки запроса к аддону, включая `X-Eclipse-Access` для защищённых плагинов. */
        suspend fun requestHeaders(plugin: EclipsePluginConfig): Map<String, String> {
            val account = accountToken()
            val access = accessFor(plugin, account, forceRefresh = false)
            return headersFor(plugin, access.token)
        }

        /**
         * GET к аддону с прозрачной поддержкой Eclipse-Only: при `401/403`
         * получает новый `X-Eclipse-Access` и повторяет запрос один раз.
         */
        suspend fun fetchBody(plugin: EclipsePluginConfig, url: String): String {
            val account = accountToken()
            val access = accessFor(plugin, account, forceRefresh = false)
            val headers = headersFor(plugin, access.token)
            return try {
                Http.bodyString(url, headers)
            } catch (error: java.io.IOException) {
                val status = httpStatus(error)
                if (status != 401 && status != 403) throw error
                if (account.isNullOrBlank()) {
                    throw java.io.IOException(
                        "Аддон «${plugin.name}» требует Eclipse-Only доступ. " +
                            "Укажите токен аккаунта Eclipse в настройках",
                    )
                }
                EclipseAddonAccess.invalidate(plugin.id)
                val retry = accessFor(plugin, account, forceRefresh = true)
                retry.error?.let { throw java.io.IOException(it) }
                val retryHeaders = headersFor(plugin, retry.token)
                try {
                    Http.bodyString(url, retryHeaders)
                } catch (retryError: java.io.IOException) {
                    val retryStatus = httpStatus(retryError)
                    if (retryStatus == 401 || retryStatus == 403) {
                        throw java.io.IOException(
                            "Аддон «${plugin.name}» отклонил Eclipse-Only доступ. " +
                                "Проверьте токен аккаунта и подписку Eclipse",
                        )
                    }
                    throw retryError
                }
            }
        }

        fun headersForResolvedUrl(url: String): Map<String, String> =
            urlHeaders[url].orEmpty()

        /**
         * Заголовки для Coil: если обложка лежит на хосте установленного
         * Eclipse-плагина, добавляем закэшированный `X-Eclipse-Access`.
         * Это чинит защищённые Eclipse-Only обложки без отдельного прокси.
         */
        fun cachedImageHeaders(url: String): Map<String, String> {
            val targetHost = url.toHttpUrlOrNull()?.host ?: return emptyMap()
            val plugin = activeInstance?._plugins?.value?.firstOrNull { candidate ->
                candidate.baseUrl.toHttpUrlOrNull()?.host == targetHost ||
                    candidate.manifestUrl.toHttpUrlOrNull()?.host == targetHost
            } ?: return emptyMap()
            val headers = headersFor(plugin, EclipseAddonAccess.cachedToken(plugin.id))
                .toMutableMap()
            headers["Accept"] = "image/*,*/*;q=0.8"
            return headers
        }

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

        private suspend fun streamEndpoints(lazyUri: String): Pair<EclipsePluginConfig, List<String>> {
            val (pluginId, trackId, isrc) = EclipsePluginProtocol.parseLazyTrackUri(lazyUri)
                ?: throw IllegalStateException("Некорректная ссылка Eclipse")
            val plugin = activeInstance?.pluginById(pluginId)
                ?: throw IllegalStateException("Плагин Eclipse «$pluginId» не установлен")
            val queryParams = plugin.userSettings.filterValues { it.isNotBlank() }
            val endpoints = buildList {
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
            return plugin to endpoints
        }

        private suspend fun fetchStreamOptions(lazyUri: String): List<EclipseResolvedStream> {
            val (plugin, endpoints) = streamEndpoints(lazyUri)
            for (endpoint in endpoints) {
                val options = runCatching {
                    EclipsePluginProtocol.parseStreamOptions(fetchBody(plugin, endpoint))
                }.getOrNull().orEmpty()
                if (options.isNotEmpty()) return options
            }
            return emptyList()
        }

        suspend fun downloadOptions(lazyUri: String): DownloadOptions = withContext(Dispatchers.IO) {
            val streams = fetchStreamOptions(lazyUri)
            val options = streams.mapIndexedNotNull { index, stream ->
                val codec = stream.codec?.takeIf { it.isNotBlank() }
                val bitrate = stream.bitrateKbps?.takeIf { it > 0 }
                DownloadOption(
                    id = "audio:eclipse:$index",
                    kind = DownloadKind.AUDIO,
                    label = buildString {
                        append(codec ?: "Поток ${index + 1}")
                        if (bitrate != null) append(" · $bitrate kbps")
                        stream.sampleRateHz?.takeIf { it > 0 }?.let { append(" · ${it / 1000} kHz") }
                    },
                    hint = stream.note ?: "Вариант, который отдаёт плагин Eclipse",
                    codec = codec,
                    bitrateKbps = bitrate,
                )
            }.distinctBy { "${it.codec}:${it.bitrateKbps}:${it.label}" }
            DownloadOptions(
                audio = options,
                // Если плагин явно помечает видеопоток, его можно предложить
                // отдельно; сейчас протокол Eclipse отдаёт аудио-стримы.
                video = emptyList(),
            )
        }

        suspend fun resolveDownload(
            lazyUri: String,
            option: DownloadOption,
            forceRefresh: Boolean = false,
        ): String? {
            val index = option.id.substringAfterLast(':').toIntOrNull()
                ?: return resolvePlayableUrl(lazyUri, forceRefresh, null)
            val streams = fetchStreamOptions(lazyUri)
            val chosen = streams.getOrNull(index) ?: streams.firstOrNull { stream ->
                stream.codec?.equals(option.codec, ignoreCase = true) == true &&
                    stream.bitrateKbps == option.bitrateKbps
            } ?: streams.firstOrNull()
            if (chosen != null && chosen.headers.isNotEmpty()) {
                urlHeaders[chosen.url] = chosen.headers
            }
            return chosen?.url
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
                    val body = fetchBody(plugin, endpoint)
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
