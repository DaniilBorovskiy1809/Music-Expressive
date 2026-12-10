package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Данные аккаунта Яндекс Музыки, полученные из /account/status. */
data class YandexAccountStatus(
    val authenticated: Boolean,
    val login: String? = null,
    val hasPlus: Boolean? = null,
    val uid: Long? = null,
    val error: String? = null,
)

/** Плейлист Яндекс Музыки, который хранится на сервере и не смешивается с локальными. */
data class YandexRemotePlaylist(
    val uid: Long,
    val kind: Int,
    val title: String,
    val trackCount: Int,
    val artworkUri: String? = null,
    val visibility: String? = null,
    val revision: Int = 1,
    val ownerName: String? = null,
) {
    val key: String get() = "$uid:$kind"
}

data class YandexDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresIn: Int,
    val interval: Int,
)

sealed interface YandexPollResult {
    data class Token(val accessToken: String) : YandexPollResult
    data object Pending : YandexPollResult
    data class Error(val message: String) : YandexPollResult
}

/**
 * Глобальная сессия Яндекс Музыки: токен и статус подписки.
 * Источнику нельзя передать Context, поэтому настройки кладут сюда значения.
 */
object YandexSession {
    @Volatile
    var token: String? = null

    @Volatile
    var login: String? = null

    @Volatile
    var hasPlus: Boolean? = null

    @Volatile
    var uid: Long? = null
}

/**
 * Нативная реализация неофициального API Яндекс Музыки по логике
 * MarshalX/yandex-music-api (Python):
 *
 *  - базовые заголовки: X-Yandex-Music-Client, Accept-Language, User-Agent;
 *  - OAuth-токен передаётся как `Authorization: OAuth <token>`;
 *  - обычный поток: /tracks/{id}/download-info -> XML -> MD5-подпись прямой ссылки;
 *  - lossless: /get-file-info с HMAC-SHA256-подписью и заголовком десктоп-клиента;
 *  - OAuth Device Flow: oauth.yandex.ru/device/code + /token.
 *
 * Источник работает и без токена; токен нужен для аккаунта и расширенных
 * возможностей, но не обязателен для обычного прослушивания.
 */
class YandexMusicSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        searchBundle(query).tracks.take(limit)

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        searchBundle(query).albums.take(limit)

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> =
        searchBundle(query).artists.take(limit)

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? =
        withContext(Dispatchers.IO) {
            val idValue = artistId.trim().takeIf { it.isNotBlank() } ?: return@withContext null
            fun endpoint(path: String, pageSize: Int): String =
                "$BASE/$path".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("page", "0")
                    ?.addQueryParameter("page-size", pageSize.toString())
                    ?.build()
                    ?.toString()
                    ?: "$BASE/$path"

            val tracksBody = runCatching {
                Http.bodyString(endpoint("artists/$idValue/tracks", 60), baseHeaders())
            }.getOrNull()
            val albumsBody = runCatching {
                Http.bodyString(endpoint("artists/$idValue/direct-albums", 30), baseHeaders())
            }.getOrNull()
            val tracks = ((resultOf(tracksBody.orEmpty()) as? JsonObject)?.get("tracks") as? JsonArray)
                ?.filterIsInstance<JsonObject>()
                ?.mapNotNull(::parseTrack)
                .orEmpty()
            val albums = ((resultOf(albumsBody.orEmpty()) as? JsonObject)?.get("albums") as? JsonArray)
                ?.filterIsInstance<JsonObject>()
                ?.mapNotNull(::parseAlbum)
                .orEmpty()
            if (tracks.isEmpty() && albums.isEmpty()) return@withContext null
            ArtistCatalog(
                name = tracks.firstOrNull()?.artist ?: albums.firstOrNull()?.artist,
                artworkUri = tracks.firstNotNullOfOrNull { it.artworkUri }
                    ?: albums.firstNotNullOfOrNull { it.artworkUri },
                tracks = tracks,
                albums = albums,
            )
        }

    private data class YandexSearchBundle(
        val tracks: List<Track>,
        val albums: List<Album>,
        val artists: List<Artist>,
    )

    private val searchCache = ConcurrentHashMap<String, Pair<YandexSearchBundle, Long>>()
    private val searchCacheTtlMs = 2 * 60 * 1000L

    /**
     * Один запрос `type=all` отдаёт и треки, и альбомы, и исполнителей.
     * Раньше мы читали только `tracks.results`, поэтому «полный» поиск
     * Яндекса на самом деле был поиском одних треков.
     */
    private suspend fun searchBundle(query: String): YandexSearchBundle =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext YandexSearchBundle(emptyList(), emptyList(), emptyList())

            val cacheKey = query.trim().lowercase()
            val now = System.currentTimeMillis()
            searchCache[cacheKey]?.let { (bundle, savedAt) ->
                if (now - savedAt < searchCacheTtlMs) return@withContext bundle
            }

            val url = "$BASE/search".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("text", query)
                ?.addQueryParameter("nocorrect", "false")
                ?.addQueryParameter("type", "all")
                ?.addQueryParameter("page", "0")
                ?.addQueryParameter("playlist-in-best", "true")
                ?.build()
                ?.toString()
                ?: return@withContext YandexSearchBundle(emptyList(), emptyList(), emptyList())

            val body = Http.bodyString(url, baseHeaders(token = null))
            val result = resultOf(body) as? JsonObject
                ?: return@withContext YandexSearchBundle(emptyList(), emptyList(), emptyList())

            fun results(node: String): List<JsonObject> {
                val container = result[node] as? JsonObject ?: return emptyList()
                val array = container["results"] as? JsonArray ?: return emptyList()
                return array.filterIsInstance<JsonObject>()
            }

            val tracks = results("tracks").mapNotNull(::parseTrack)
            val albums = results("albums").mapNotNull(::parseAlbum)
            val artists = results("artists").mapNotNull(::parseArtist)
            val bundle = YandexSearchBundle(tracks, albums, artists)
            searchCache[cacheKey] = bundle to now
            bundle
        }

    private fun parseArtist(item: JsonObject): Artist? {
        val name = item.str("name")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val coverUri = (item["cover"] as? JsonObject)?.str("uri")
            ?: (item["ogImage"] as? JsonPrimitive)?.contentOrNull
        val artwork = coverUri
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
        val trackCount = ((item["counts"] as? JsonObject)?.longVal("tracks") ?: 0L).toInt()
        return Artist(
            name = name,
            trackCount = trackCount,
            artworkUri = artwork,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            id = item.str("id") ?: item.longVal("id")?.toString(),
        )
    }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val albumId = albumKey.substringAfter('|', albumKey).substringBefore('|').trim()
        if (albumId.isBlank()) return@withContext emptyList()
        val url = "$BASE/albums/$albumId/with-tracks"
        val body = runCatching { Http.bodyString(url, baseHeaders(token = null)) }.getOrNull()
            ?: return@withContext emptyList()
        val result = resultOf(body) as? JsonObject ?: return@withContext emptyList()
        val volumes = result["volumes"] as? JsonArray
        val items = buildList {
            volumes?.forEach { volume ->
                (volume as? JsonArray)?.filterIsInstance<JsonObject>()?.let { addAll(it) }
            }
            if (isEmpty()) {
                (result["tracks"] as? JsonArray)?.filterIsInstance<JsonObject>()?.let { addAll(it) }
            }
        }
        val albumTitle = result.str("title")
        val albumYear = result.str("year")
        val albumCover = result.str("coverUri")
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
        items.mapNotNull { item ->
            parseTrack(item)?.copy(
                album = itemAlbumTitle(item) ?: albumTitle,
                albumKey = itemAlbumKey(item) ?: "yandex|$albumId",
                artworkUri = itemCover(item) ?: albumCover,
                year = itemYear(item) ?: albumYear,
            )
        }
    }

    override suspend fun resolveUrl(url: String): List<Track> = withContext(Dispatchers.IO) {
        val withAlbum = trackUrlRegex.find(url)
        val trackId = withAlbum?.groupValues?.getOrNull(2)
            ?: bareTrackRegex.find(url)?.groupValues?.getOrNull(1)
            ?: return@withContext emptyList()
        val albumId = withAlbum?.groupValues?.getOrNull(1)
        val key = if (albumId != null) "$trackId:$albumId" else trackId

        val requestUrl = "$BASE/tracks/$key".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("with-positions", "false")
            ?.build()
            ?.toString()
            ?: return@withContext emptyList()

        val body = runCatching { Http.bodyString(requestUrl, baseHeaders(token = null)) }.getOrNull()
        val result = body?.let(::resultOf) as? JsonArray
        val parsed = result?.filterIsInstance<JsonObject>()?.firstOrNull()?.let(::parseTrack)
        if (parsed != null) listOf(parsed) else listOf(fallbackTrack(key, trackId))
    }

    // --------------------------------------------------------------- playback

    suspend fun resolvePlayableUrlInternal(
        lazyUri: String,
        forceRefresh: Boolean = false,
        requestedQuality: StreamQuality? = null,
    ): String? = resolveStream(lazyUri, forceRefresh, requestedQuality)?.url

    private suspend fun resolveStream(
        lazyUri: String,
        forceRefresh: Boolean = false,
        requestedQuality: StreamQuality? = null,
    ): YandexStream? =
        withContext(Dispatchers.IO) {
            if (!lazyUri.startsWith(PREFIX)) return@withContext null
            val key = lazyUri.removePrefix(PREFIX).trim()
            if (key.isBlank()) return@withContext null

            val quality = requestedQuality ?: StreamQualityHolder.cached
            val cacheKey = "$key|${quality.id}"
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                streamCache[cacheKey]?.let { (stream, savedAt) ->
                    if (now - savedAt < CACHE_TTL_MS) return@withContext stream
                }
            } else {
                streamCache.remove(cacheKey)
            }

            // 1) Настоящий lossless (FLAC) — только с токеном и подпиской.
            if (quality == StreamQuality.LOSSLESS && !YandexSession.token.isNullOrBlank()) {
                tryLossless(key)?.let { stream ->
                    streamCache[cacheKey] = stream to now
                    return@withContext stream
                }
            }

            // 2) Обычный поток (mp3/aac).
            val options = fetchDownloadInfo(key)
            if (options.isEmpty()) return@withContext null
            val chosen = options.sortedWith(
                compareBy<YandexDownloadOption> { it.preview }
                    .thenByDescending { it.codec.equals("mp3", ignoreCase = true) }
                    .thenByDescending { it.bitrateKbps },
            ).first()

            val directUrl = buildDirectLink(chosen.downloadInfoUrl) ?: return@withContext null
            val stream = YandexStream(
                url = directUrl,
                codec = chosen.codec,
                bitrateKbps = chosen.bitrateKbps,
                preview = false,
                qualityTag = "HQ",
            )
            streamCache[cacheKey] = stream to now
            stream
        }

    suspend fun downloadOptionsInternal(lazyUri: String): DownloadOptions =
        withContext(Dispatchers.IO) {
            val key = lazyUri.removePrefix(PREFIX).trim().substringBefore('#')
            if (key.isBlank()) return@withContext DownloadOptions.EMPTY
            val options = fetchDownloadInfo(key)
            val audio = options.map { option ->
                val codec = option.codec.uppercase()
                DownloadOption(
                    id = "audio:yandex:${codec.lowercase()}:${option.bitrateKbps}:${option.preview}",
                    kind = DownloadKind.AUDIO,
                    label = buildString {
                        append(codec)
                        if (option.bitrateKbps > 0) append(" · ${option.bitrateKbps} kbps")
                        if (option.preview) append(" · 30 сек")
                    },
                    hint = if (option.preview) {
                        "Превью без подписки Яндекс Плюс"
                    } else {
                        "Полная аудиодорожка Яндекс Музыки"
                    },
                    codec = codec,
                    bitrateKbps = option.bitrateKbps.takeIf { it > 0 },
                )
            }.distinctBy { "${it.codec}:${it.bitrateKbps}:${it.hint}" }
                .sortedWith(
                    compareBy<DownloadOption> { it.hint.contains("30 сек") }
                        .thenByDescending { it.bitrateKbps ?: 0 },
                )

            val lossless = if (!YandexSession.token.isNullOrBlank()) {
                runCatching { tryLossless(key) }.getOrNull()
            } else {
                null
            }
            val withLossless = if (lossless != null) {
                listOf(
                    DownloadOption(
                        id = "audio:yandex:flac:${lossless.bitrateKbps ?: 0}:false",
                        kind = DownloadKind.AUDIO,
                        label = "FLAC · Lossless",
                        hint = "Без потерь · ${lossless.bitrateKbps ?: 0} kbps",
                        codec = "FLAC",
                        bitrateKbps = lossless.bitrateKbps,
                    ),
                ) + audio
            } else {
                audio
            }
            DownloadOptions(audio = withLossless)
        }

    suspend fun resolveDownloadInternal(
        lazyUri: String,
        codec: String?,
        bitrateKbps: Int?,
        forceRefresh: Boolean = false,
    ): String? = withContext(Dispatchers.IO) {
        val key = lazyUri.removePrefix(PREFIX).trim().substringBefore('#')
        if (key.isBlank()) return@withContext null
        if (codec?.contains("flac", ignoreCase = true) == true) {
            return@withContext tryLossless(key)?.url
        }
        val options = fetchDownloadInfo(key)
        val chosen = options.sortedWith(
            compareBy<YandexDownloadOption> { it.preview }
                .thenByDescending { option ->
                    codec == null || option.codec.equals(codec, ignoreCase = true)
                }
                .thenByDescending { option ->
                    bitrateKbps == null || option.bitrateKbps == bitrateKbps
                }
                .thenByDescending { it.bitrateKbps },
        ).firstOrNull()
        chosen?.let { buildDirectLink(it.downloadInfoUrl) }
    }

    suspend fun inspectInternal(lazyUri: String): StreamProbe? = withContext(Dispatchers.IO) {
        val stream = resolveStream(lazyUri) ?: return@withContext null
        val note = buildString {
            if (YandexSession.hasPlus == false) {
                append("Полная версия без подписки")
            }
            if (stream.qualityTag.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(stream.qualityTag)
            }
        }.ifBlank { null }

        StreamProbe(
            provider = SOURCE_TITLE,
            codec = stream.codec,
            bitrateKbps = stream.bitrateKbps,
            note = note,
            resolvedUrl = stream.url,
            preview = false,
        )
    }

    private suspend fun tryLossless(key: String): YandexStream? {
        val timestamp = System.currentTimeMillis() / 1000L
        val quality = "lossless"
        val codecs = FILE_INFO_CODECS
        val transport = "raw"
        // Порядок полей в сообщении важен: ts + trackId + quality + codecs + transport.
        val message = "$timestamp$key$quality${codecs.joinToString("")}$transport"
        val sign = hmacSha256Base64(DESKTOP_SIGN_KEY, message).trimEnd('=')

        val url = "$BASE/get-file-info".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("ts", timestamp.toString())
            ?.addQueryParameter("trackId", key)
            ?.addQueryParameter("quality", quality)
            ?.addQueryParameter("codecs", codecs.joinToString(","))
            ?.addQueryParameter("transports", transport)
            ?.addQueryParameter("sign", sign)
            ?.build()
            ?.toString()
            ?: return null

        // Подпись проверяется вместе с заголовком десктопного клиента.
        val body = runCatching {
            Http.bodyString(url, baseHeaders(desktop = true))
        }.getOrNull() ?: return null

        val downloadInfo = ((resultOf(body) as? JsonObject)?.get("downloadInfo") as? JsonObject)
            ?: return null
        // encraw нельзя отдать ExoPlayer без отдельного расшифровывающего DataSource.
        if (!downloadInfo.str("transport").equals("raw", ignoreCase = true)) return null

        val directUrl = downloadInfo.str("url")
            ?: (downloadInfo["urls"] as? JsonArray)
                ?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            ?: return null

        return YandexStream(
            url = directUrl,
            codec = downloadInfo.str("codec"),
            bitrateKbps = downloadInfo.intVal("bitrate")?.takeIf { it > 0 },
            preview = false,
            qualityTag = "Lossless",
        )
    }

    private suspend fun fetchDownloadInfo(key: String): List<YandexDownloadOption> {
        // Если OAuth-токен просрочен/невалиден, Яндекс отвечает 401.
        // Для обычного потока пробуем и анонимный запрос, чтобы плеер не
        // перелистывал треки из-за состояния аккаунта.
        val headerVariants = buildList {
            if (!YandexSession.token.isNullOrBlank()) add(baseHeaders())
            add(baseHeaders(token = null))
        }.distinct()

        var body: String? = null
        for (headers in headerVariants) {
            body = runCatching {
                Http.bodyString("$BASE/tracks/$key/download-info", headers)
            }.getOrNull()
            if (!body.isNullOrBlank()) break
        }
        if (body.isNullOrBlank()) return emptyList()

        val items = resultOf(body) as? JsonArray ?: return emptyList()
        return items.filterIsInstance<JsonObject>().mapNotNull { item ->
            val infoUrl = item.str("downloadInfoUrl") ?: return@mapNotNull null
            YandexDownloadOption(
                codec = item.str("codec") ?: "mp3",
                bitrateKbps = item.intVal("bitrateInKbps") ?: 0,
                preview = item.bool("preview") ?: false,
                downloadInfoUrl = infoUrl,
            )
        }
    }

    /**
     * Прямая ссылка строится из XML по алгоритму библиотеки:
     * md5(SIGN_SALT + path без первого символа + s),
     * затем https://{host}/get-mp3/{sign}/{ts}{path}.
     */
    private suspend fun buildDirectLink(downloadInfoUrl: String): String? {
        val xml = runCatching {
            Http.bodyString(downloadInfoUrl, mapOf("User-Agent" to USER_AGENT))
        }.getOrNull() ?: return null

        val host = xmlTag(xml, "host") ?: return null
        val path = xmlTag(xml, "path") ?: return null
        val ts = xmlTag(xml, "ts") ?: return null
        val s = xmlTag(xml, "s") ?: return null
        if (path.length < 2) return null

        val sign = md5(SIGN_SALT + path.substring(1) + s)
        return "https://$host/get-mp3/$sign/$ts$path"
    }

    // ---------------------------------------------------------------- account

    suspend fun accountStatusInternal(token: String?): YandexAccountStatus = withContext(Dispatchers.IO) {
        val effective = token?.trim()?.takeIf { it.isNotBlank() }
        if (effective == null) {
            YandexSession.hasPlus = null
            YandexSession.login = null
            return@withContext YandexAccountStatus(authenticated = false)
        }

        val result = runCatching {
            Http.bodyString("$BASE/account/status", baseHeaders(token = effective))
        }

        result.fold(
            onSuccess = { body ->
                val status = resultOf(body) as? JsonObject
                val account = status?.get("account") as? JsonObject
                val plus = status?.get("plus") as? JsonObject
                val hasPlus = plus?.bool("hasPlus")
                YandexSession.login = account?.str("login")
                YandexSession.hasPlus = hasPlus
                YandexSession.uid = account?.longVal("uid")
                YandexAccountStatus(
                    authenticated = true,
                    login = account?.str("login"),
                    hasPlus = hasPlus,
                    uid = account?.longVal("uid"),
                )
            },
            onFailure = { error ->
                YandexSession.hasPlus = null
                val message = when {
                    error.message?.contains("401") == true -> "Токен недействителен или истёк"
                    error.message?.contains("403") == true -> "Доступ запрещён"
                    else -> error.message ?: "Не удалось проверить аккаунт"
                }
                YandexAccountStatus(
                    authenticated = true,
                    login = YandexSession.login,
                    hasPlus = null,
                    error = message,
                )
            },
        )
    }

    // ------------------------------------------------------- плейлисты Яндекс

    private suspend fun requireUid(token: String): Long {
        YandexSession.uid?.let { return it }
        val status = accountStatusInternal(token)
        return status.uid ?: YandexSession.uid
            ?: throw IllegalStateException("Не удалось определить профиль Яндекс Музыки")
    }

    private fun parseRemotePlaylist(item: JsonObject, fallbackOwner: Long?): YandexRemotePlaylist? {
        val kind = item.intVal("kind") ?: item.str("kind")?.toIntOrNull() ?: return null
        val owner = item["owner"] as? JsonObject
        val uid = owner?.longVal("uid") ?: fallbackOwner ?: YandexSession.uid ?: return null
        val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val cover = (item["cover"] as? JsonObject)?.str("uri")
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
        val tracksCount = item.intVal("trackCount")
            ?: (item["tracks"] as? JsonArray)?.size
            ?: 0
        return YandexRemotePlaylist(
            uid = uid,
            kind = kind,
            title = title,
            trackCount = tracksCount,
            artworkUri = cover,
            visibility = item.str("visibility"),
            revision = item.intVal("revision") ?: 1,
            ownerName = owner?.str("name"),
        )
    }

    suspend fun remotePlaylistsInternal(): List<YandexRemotePlaylist> =
        withContext(Dispatchers.IO) {
            val token = YandexSession.token?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Войдите в Яндекс Музыку")
            val uid = requireUid(token)
            val body = Http.bodyString("$BASE/users/$uid/playlists/list", baseHeaders(token))
            val result = resultOf(body) as? JsonArray ?: return@withContext emptyList()
            result.filterIsInstance<JsonObject>()
                .mapNotNull { parseRemotePlaylist(it, uid) }
                .filter { it.ownerName != null || it.revision >= 0 }
        }

    private suspend fun fetchRemotePlaylist(
        uid: Long,
        kind: Int,
        token: String,
    ): Pair<YandexRemotePlaylist, JsonArray>? = withContext(Dispatchers.IO) {
        val body = Http.bodyString("$BASE/users/$uid/playlists/$kind", baseHeaders(token))
        val result = resultOf(body) as? JsonObject ?: return@withContext null
        val playlist = parseRemotePlaylist(result, uid) ?: return@withContext null
        val tracks = result["tracks"] as? JsonArray ?: JsonArray(emptyList())
        playlist to tracks
    }

    suspend fun remotePlaylistTracksInternal(
        uid: Long,
        kind: Int,
    ): List<Track> = withContext(Dispatchers.IO) {
        val token = YandexSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Яндекс Музыку")
        val (_, shortTracks) = fetchRemotePlaylist(uid, kind, token)
            ?: throw IllegalStateException("Не удалось загрузить плейлист Яндекса")
        resolveShortTracks(shortTracks, token)
    }

    suspend fun remoteLikedTracksInternal(): List<Track> = withContext(Dispatchers.IO) {
        val token = YandexSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Яндекс Музыку")
        val uid = requireUid(token)
        val body = Http.bodyString("$BASE/users/$uid/likes/tracks", baseHeaders(token))
        val result = resultOf(body) as? JsonObject
            ?: return@withContext emptyList()
        val library = result["library"] as? JsonObject
            ?: return@withContext emptyList()
        val shortTracks = library["tracks"] as? JsonArray
            ?: return@withContext emptyList()
        resolveShortTracks(shortTracks, token)
    }

    /** Превращает TrackShort-список (плейлист/лайки) в полноценные треки. */
    private suspend fun resolveShortTracks(
        shortTracks: JsonArray,
        token: String,
    ): List<Track> {
        val shorts = shortTracks.filterIsInstance<JsonObject>()
        val inlineTracks = LinkedHashMap<String, Track>()
        val pending = ArrayList<String>()
        for (item in shorts) {
            val id = item.str("id") ?: continue
            val album = item.str("album_id") ?: item.str("albumId")
            val key = if (album.isNullOrBlank()) id else "$id:$album"
            val fullTrack = item["track"] as? JsonObject
            val parsed = when {
                fullTrack != null -> parseTrack(fullTrack)
                item.str("title") != null -> parseTrack(item)
                else -> null
            }
            if (parsed != null) inlineTracks[key] = parsed else pending += key
        }
        val fetched = fetchTracksBatch(pending, token)
        return shorts.mapNotNull { item ->
            val id = item.str("id") ?: return@mapNotNull null
            val album = item.str("album_id") ?: item.str("albumId")
            val key = if (album.isNullOrBlank()) id else "$id:$album"
            inlineTracks[key] ?: fetched[key] ?: fetched[id] ?: Track(
                id = "yandex:$key",
                title = "Яндекс Музыка · трек $id",
                artist = "",
                playbackUri = PREFIX + key,
                sourceId = SOURCE_ID,
                sourceName = SOURCE_TITLE,
            )
        }
    }

    /** Загружает полные треки пачками через POST /tracks (track-ids). */
    private suspend fun fetchTracksBatch(
        ids: List<String>,
        token: String,
    ): Map<String, Track> {
        if (ids.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Track>()
        for (chunk in ids.distinct().chunked(50)) {
            val fields = listOf(
                "track-ids" to chunk.joinToString(","),
                "with-positions" to "false",
            )
            val (code, body) = runCatching {
                Http.postForm("$BASE/tracks", fields, baseHeaders(token))
            }.getOrNull() ?: continue
            if (code !in 200..299) continue
            val array = resultOf(body) as? JsonArray ?: continue
            for (item in array.filterIsInstance<JsonObject>()) {
                val parsed = parseTrack(item) ?: continue
                result[parsed.id.removePrefix("yandex:")] = parsed
            }
        }
        if (result.isNotEmpty()) return result
        // Резерв: поштучно, но не больше 150 треков, чтобы не завалить сеть.
        for (id in ids.distinct().take(150)) {
            val body = runCatching { Http.bodyString("$BASE/tracks/$id", baseHeaders(token)) }
                .getOrNull() ?: continue
            val array = resultOf(body) as? JsonArray ?: continue
            val item = array.filterIsInstance<JsonObject>().firstOrNull() ?: continue
            parseTrack(item)?.let { result[id] = it }
        }
        return result
    }

    private suspend fun resolveRemoteTrackId(track: Track, token: String): Pair<String, String>? {
        if (track.id.startsWith("yandex:")) {
            val key = track.id.removePrefix("yandex:")
            val trackId = key.substringBefore(':').trim()
            val albumFromKey = key.substringAfter(':', "").trim()
            val albumId = albumFromKey.ifBlank {
                track.albumKey?.removePrefix("yandex|")?.takeIf { it.isNotBlank() }.orEmpty()
            }
            if (trackId.isNotBlank() && albumId.isNotBlank()) return trackId to albumId
        }
        val query = listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        val found = searchBundle(query).tracks
            .firstOrNull { candidate ->
                TrackKeys.normalize(candidate.title) == TrackKeys.normalize(track.title) &&
                    (track.artist.isBlank() ||
                        TrackKeys.normalize(candidate.artist).contains(TrackKeys.normalize(track.artist)))
            }
            ?: searchBundle(query).tracks.firstOrNull()
            ?: return null
        val key = found.id.removePrefix("yandex:")
        val trackId = key.substringBefore(':').trim()
        val albumId = key.substringAfter(':', "").trim().ifBlank {
            found.albumKey?.removePrefix("yandex|").orEmpty()
        }
        if (trackId.isBlank() || albumId.isBlank()) return null
        return trackId to albumId
    }

    suspend fun addTrackToRemoteInternal(
        playlist: YandexRemotePlaylist,
        track: Track,
    ): Boolean = withContext(Dispatchers.IO) {
        val token = YandexSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Яндекс Музыку")
        val resolved = resolveRemoteTrackId(track, token)
            ?: throw IllegalStateException("Не удалось сопоставить трек с Яндекс Музыкой")
        val (trackId, albumId) = resolved
        val current = fetchRemotePlaylist(playlist.uid, playlist.kind, token)
        val revision = current?.first?.revision ?: playlist.revision
        val at = current?.second?.size ?: playlist.trackCount
        val diff = """[{"op":"insert","at":$at,"tracks":[{"id":"$trackId","albumId":"$albumId"}]}]"""
        val (code, body) = Http.postForm(
            "$BASE/users/${playlist.uid}/playlists/${playlist.kind}/change",
            listOf(
                "kind" to playlist.kind.toString(),
                "revision" to revision.toString(),
                "diff" to diff,
            ),
            baseHeaders(token),
        )
        if (code !in 200..299) throw IllegalStateException(parseOAuthError(body) ?: "Яндекс HTTP $code")
        true
    }

    suspend fun removeTrackFromRemoteInternal(
        playlist: YandexRemotePlaylist,
        track: Track,
    ): Boolean = withContext(Dispatchers.IO) {
        val token = YandexSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Яндекс Музыку")
        val (meta, shorts) = fetchRemotePlaylist(playlist.uid, playlist.kind, token)
            ?: throw IllegalStateException("Не удалось загрузить плейлист Яндекса")
        val items = shorts.filterIsInstance<JsonObject>()
        val trackId = resolveRemoteTrackId(track, token)?.first
            ?: throw IllegalStateException("Не удалось сопоставить трек с Яндекс Музыкой")
        val index = items.indexOfFirst { item -> item.str("id") == trackId }
        if (index < 0) throw IllegalStateException("Трек не найден в плейлисте Яндекса")
        val diff = """[{"op":"delete","from":$index,"to":$index}]"""
        val (code, body) = Http.postForm(
            "$BASE/users/${playlist.uid}/playlists/${playlist.kind}/change",
            listOf(
                "kind" to playlist.kind.toString(),
                "revision" to meta.revision.toString(),
                "diff" to diff,
            ),
            baseHeaders(token),
        )
        if (code !in 200..299) throw IllegalStateException(parseOAuthError(body) ?: "Яндекс HTTP $code")
        true
    }

    suspend fun createRemotePlaylistInternal(title: String): YandexRemotePlaylist =
        withContext(Dispatchers.IO) {
            val token = YandexSession.token?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Войдите в Яндекс Музыку")
            val uid = requireUid(token)
            val (code, body) = Http.postForm(
                "$BASE/users/$uid/playlists/create",
                listOf("title" to title.trim().ifBlank { "Новый плейлист" }, "visibility" to "private"),
                baseHeaders(token),
            )
            if (code !in 200..299) throw IllegalStateException(parseOAuthError(body) ?: "Яндекс HTTP $code")
            val result = resultOf(body) as? JsonObject
                ?: throw IllegalStateException("Яндекс не вернул плейлист")
            parseRemotePlaylist(result, uid)
                ?: throw IllegalStateException("Не удалось разобрать плейлист Яндекса")
        }

    suspend fun renameRemotePlaylistInternal(
        playlist: YandexRemotePlaylist,
        name: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val token = YandexSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Яндекс Музыку")
        val (code, body) = Http.postForm(
            "$BASE/users/${playlist.uid}/playlists/${playlist.kind}/name",
            listOf("value" to name.trim()),
            baseHeaders(token),
        )
        if (code !in 200..299) throw IllegalStateException(parseOAuthError(body) ?: "Яндекс HTTP $code")
        true
    }

    suspend fun deleteRemotePlaylistInternal(playlist: YandexRemotePlaylist): Boolean =
        withContext(Dispatchers.IO) {
            val token = YandexSession.token?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Войдите в Яндекс Музыку")
            val (code, body) = Http.postForm(
                "$BASE/users/${playlist.uid}/playlists/${playlist.kind}/delete",
                emptyList(),
                baseHeaders(token),
            )
            if (code !in 200..299) throw IllegalStateException(parseOAuthError(body) ?: "Яндекс HTTP $code")
            true
        }

    // ----------------------------------------------------------- device flow

    suspend fun requestDeviceCodeInternal(): YandexDeviceCode? = withContext(Dispatchers.IO) {
        val (code, body) = postForm(
            url = "$OAUTH_BASE/device/code",
            form = mapOf(
                "client_id" to OAUTH_CLIENT_ID,
                "device_id" to UUID.randomUUID().toString().replace("-", "").take(10),
                "device_name" to "Expressive Music",
            ),
            headers = mapOf("User-Agent" to USER_AGENT, "Accept-Language" to "ru"),
        )
        if (code !in 200..299) return@withContext null

        val obj = runCatching { Http.json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return@withContext null
        val deviceCode = obj.str("device_code") ?: return@withContext null
        val userCode = obj.str("user_code") ?: return@withContext null

        YandexDeviceCode(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUrl = obj.str("verification_url") ?: "https://ya.ru/device",
            expiresIn = obj.intVal("expires_in") ?: 300,
            interval = obj.intVal("interval") ?: 5,
        )
    }

    suspend fun pollDeviceTokenInternal(deviceCode: String): YandexPollResult = withContext(Dispatchers.IO) {
        val (code, body) = postForm(
            url = "$OAUTH_BASE/token",
            form = mapOf(
                "grant_type" to "device_code",
                "code" to deviceCode,
                "client_id" to OAUTH_CLIENT_ID,
                "client_secret" to OAUTH_CLIENT_SECRET,
            ),
            headers = mapOf("User-Agent" to USER_AGENT),
        )

        if (code in 200..299) {
            val obj = runCatching { Http.json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val accessToken = obj?.str("access_token")
            if (accessToken.isNullOrBlank()) {
                YandexPollResult.Error("OAuth не вернул access_token")
            } else {
                YandexSession.token = accessToken
                YandexPollResult.Token(accessToken)
            }
        } else if (body.contains("authorization_pending", ignoreCase = true)) {
            YandexPollResult.Pending
        } else {
            YandexPollResult.Error(parseOAuthError(body) ?: "OAuth HTTP $code")
        }
    }

    private suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String>,
    ): Pair<Int, String> {
        val body = FormBody.Builder().apply {
            form.forEach { (key, value) -> add(key, value) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .post(body)
            .apply { headers.forEach { (key, value) -> header(key, value) } }
            .build()

        Http.newCall(request).use { response ->
            return response.code to response.body?.string().orEmpty()
        }
    }

    // ---------------------------------------------------------------- mapping

    private fun itemAlbumTitle(item: JsonObject): String? =
        ((item["albums"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("title")

    private fun itemAlbumKey(item: JsonObject): String? =
        ((item["albums"] as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.longVal("id")
            ?.let { "yandex|$it" }

    private fun itemCover(item: JsonObject): String? {
        val album = (item["albums"] as? JsonArray)?.firstOrNull() as? JsonObject
        return (item.str("coverUri") ?: album?.str("coverUri"))
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
    }

    private fun itemYear(item: JsonObject): String? =
        ((item["albums"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("year")

    private fun parseTrack(item: JsonObject): Track? {
        val numericId = item.longVal("id") ?: return null
        if (item.bool("available") == false) return null
        val trackTitle = item.str("title")?.takeIf { it.isNotBlank() } ?: return null

        val albums = (item["albums"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        val album = albums.firstOrNull()
        val albumId = album?.longVal("id")
        val key = if (albumId != null) "$numericId:$albumId" else numericId.toString()

        val artist = (item["artists"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.mapNotNull { it.str("name")?.takeIf(String::isNotBlank) }
            ?.joinToString(", ")
            .orEmpty()
        val firstArtist = (item["artists"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.firstOrNull()
        val artistId = firstArtist?.let { it.str("id") ?: it.longVal("id")?.toString() }

        val cover = (item.str("coverUri") ?: album?.str("coverUri"))
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
        val position = item["trackPosition"] as? JsonObject
        val trackNumber = position?.longVal("index")?.toInt()

        return Track(
            id = "yandex:$key",
            title = trackTitle,
            artist = artist,
            album = album?.str("title"),
            albumKey = albumId?.let { "yandex|$it" },
            durationMs = item.longVal("durationMs"),
            artworkUri = cover,
            playbackUri = PREFIX + key,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            artistId = artistId,
            trackNumber = trackNumber,
            year = album?.str("year") ?: item.str("year"),
        )
    }

    private fun parseAlbum(item: JsonObject): Album? {
        val id = item.longVal("id") ?: return null
        val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val artist = (item["artists"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.mapNotNull { it.str("name")?.takeIf(String::isNotBlank) }
            ?.joinToString(", ")
            .orEmpty()
            .ifBlank { "Яндекс Музыка" }
        val cover = item.str("coverUri")
            ?.replace("%%", "600x600")
            ?.let { if (it.startsWith("http")) it else "https://$it" }
        return Album(
            key = "yandex|$id",
            title = title,
            artist = artist,
            artworkUri = cover,
            trackCount = item.longVal("trackCount")?.toInt() ?: 0,
            year = item.str("year")?.toIntOrNull(),
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
        )
    }

    private fun fallbackTrack(key: String, numericId: String): Track = Track(
        id = "yandex:$key",
        title = "Яндекс Музыка · трек $numericId",
        artist = "",
        playbackUri = PREFIX + key,
        sourceId = SOURCE_ID,
        sourceName = SOURCE_TITLE,
    )

    // ---------------------------------------------------------------- helpers

    private fun baseHeaders(
        token: String? = YandexSession.token,
        desktop: Boolean = false,
    ): Map<String, String> = buildMap {
        put("X-Yandex-Music-Client", if (desktop) DESKTOP_CLIENT else ANDROID_CLIENT)
        put("Accept-Language", "ru")
        put("User-Agent", USER_AGENT)
        token?.trim()?.takeIf { it.isNotBlank() }?.let { put("Authorization", "OAuth $it") }
    }

    private fun resultOf(body: String): JsonElement? =
        (runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject)?.get("result")

    private fun xmlTag(xml: String, tag: String): String? =
        Regex("<$tag>([^<]*)</$tag>").find(xml)?.groupValues?.getOrNull(1)?.trim()

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun hmacSha256Base64(key: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
    }

    private fun parseOAuthError(body: String): String? {
        val obj = runCatching { Http.json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        return obj.str("error_description") ?: obj.str("error")
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    override suspend fun downloadOptions(
        playbackUri: String,
        includeVideo: Boolean,
    ): DownloadOptions = downloadOptionsInternal(playbackUri)

    override suspend fun resolveDownload(
        playbackUri: String,
        option: DownloadOption?,
        forceRefresh: Boolean,
        quality: StreamQuality?,
    ): String? = if (option == null) {
        resolvePlayableUrlInternal(playbackUri, forceRefresh, quality)
    } else {
        resolveDownloadInternal(
            lazyUri = playbackUri,
            codec = option.codec,
            bitrateKbps = option.bitrateKbps,
            forceRefresh = forceRefresh,
        )
    }

    private data class YandexDownloadOption(
        val codec: String,
        val bitrateKbps: Int,
        val preview: Boolean,
        val downloadInfoUrl: String,
    )

    private data class YandexStream(
        val url: String,
        val codec: String?,
        val bitrateKbps: Int?,
        val preview: Boolean,
        val qualityTag: String,
    )

    companion object {
        const val PREFIX = "yandex://"
        const val SOURCE_ID = "yandex"
        const val SOURCE_TITLE = "Яндекс Музыка"

        /** Общий экземпляр для вызовов из NewPipeBridge/Settings без доступа к AppContainer. */
        private val shared: YandexMusicSource by lazy { YandexMusicSource() }

        suspend fun resolvePlayableUrl(
            lazyUri: String,
            forceRefresh: Boolean = false,
            requestedQuality: StreamQuality? = null,
        ): String? = shared.resolvePlayableUrlInternal(lazyUri, forceRefresh, requestedQuality)

        suspend fun inspect(lazyUri: String): StreamProbe? = shared.inspectInternal(lazyUri)

        suspend fun downloadOptions(lazyUri: String): DownloadOptions =
            shared.downloadOptionsInternal(lazyUri)

        suspend fun resolveDownload(
            lazyUri: String,
            codec: String?,
            bitrateKbps: Int?,
            forceRefresh: Boolean = false,
        ): String? = shared.resolveDownloadInternal(
            lazyUri,
            codec,
            bitrateKbps,
            forceRefresh,
        )

        suspend fun accountStatus(token: String?): YandexAccountStatus =
            shared.accountStatusInternal(token)

        suspend fun requestDeviceCode(): YandexDeviceCode? =
            shared.requestDeviceCodeInternal()

        suspend fun pollDeviceToken(deviceCode: String): YandexPollResult =
            shared.pollDeviceTokenInternal(deviceCode)

        suspend fun remotePlaylists(): List<YandexRemotePlaylist> =
            shared.remotePlaylistsInternal()

        suspend fun remotePlaylistTracks(uid: Long, kind: Int): List<Track> =
            shared.remotePlaylistTracksInternal(uid, kind)

        suspend fun remoteLikedTracks(): List<Track> =
            shared.remoteLikedTracksInternal()

        suspend fun addTrackToRemote(playlist: YandexRemotePlaylist, track: Track): Boolean =
            shared.addTrackToRemoteInternal(playlist, track)

        suspend fun removeTrackFromRemote(playlist: YandexRemotePlaylist, track: Track): Boolean =
            shared.removeTrackFromRemoteInternal(playlist, track)

        suspend fun createRemotePlaylist(title: String): YandexRemotePlaylist =
            shared.createRemotePlaylistInternal(title)

        suspend fun renameRemotePlaylist(playlist: YandexRemotePlaylist, name: String): Boolean =
            shared.renameRemotePlaylistInternal(playlist, name)

        suspend fun deleteRemotePlaylist(playlist: YandexRemotePlaylist): Boolean =
            shared.deleteRemotePlaylistInternal(playlist)

        private const val BASE = "https://api.music.yandex.net"
        private const val OAUTH_BASE = "https://oauth.yandex.ru"
        private const val USER_AGENT = "Yandex-Music-API"
        private const val ANDROID_CLIENT = "YandexMusicAndroid/24023621"
        private const val DESKTOP_CLIENT = "YandexMusicDesktopAppWindows/5.95.0"

        // Публичные OAuth-креды официального Android-приложения (как в yandex-music-api).
        private const val OAUTH_CLIENT_ID = "23cabbbdc6cd418abb4b39c32c41195d"
        private const val OAUTH_CLIENT_SECRET = "53bc75238f0c4d08a118e51fe9203300"

        // Ключ подписи из Android-приложения и десктопного клиента.
        private const val DESKTOP_SIGN_KEY = "kzqU4XhfCaY6B6JTHODeq5"
        private const val SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA"

        private val FILE_INFO_CODECS = listOf(
            "flac", "flac-mp4", "aac-mp4", "he-aac-mp4", "aac", "he-aac", "mp3",
        )

        private const val CACHE_TTL_MS = 20 * 60 * 1000L

        private val streamCache = ConcurrentHashMap<String, Pair<YandexStream, Long>>()

        private val trackUrlRegex = Regex(
            """music\.yandex\.[a-z.]+/album/(\d+)/track/(\d+)""",
            RegexOption.IGNORE_CASE,
        )
        private val bareTrackRegex = Regex(
            """music\.yandex\.[a-z.]+/track/(\d+)""",
            RegexOption.IGNORE_CASE,
        )

        fun invalidateStreams() {
            streamCache.clear()
        }
    }
}
