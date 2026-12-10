package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.gbool
import com.expressive.music.data.net.gint
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Сессионные данные Deezer, которые настройки обновляют из DataStore. */
object DeezerSession {
    @Volatile
    var arl: String? = null

    internal fun invalidate() {
        DeezerSource.invalidateSession()
    }
}

/**
 * Deezer: публичный каталог для поиска и полноценное воспроизведение
 * для аккаунта с ARL-cookie. REST-слой — Retrofit2 + Gson, а зашифрованные
 * BF_CBC_STRIPE потоки расшифровываются в [com.expressive.music.playback.DeezerDataSource].
 */
class DeezerSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val root = runCatching {
                ApiServices.deezer.searchTracks(query, limit.coerceIn(1, 50))
            }.getOrNull() ?: return@withContext emptyList()
            root.garr("data")?.gobjects().orEmpty().mapNotNull(::parseTrack)
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val root = runCatching {
                ApiServices.deezer.searchAlbums(query, limit.coerceIn(1, 50))
            }.getOrNull() ?: return@withContext emptyList()
            root.garr("data")?.gobjects().orEmpty().mapNotNull(::parseAlbum)
        }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val root = runCatching {
                ApiServices.deezer.searchArtists(query, limit.coerceIn(1, 50))
            }.getOrNull() ?: return@withContext emptyList()
            root.garr("data")?.gobjects().orEmpty().mapNotNull(::parseArtist)
        }

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? =
        withContext(Dispatchers.IO) {
            val id = artistId.trim().takeIf { it.isNotBlank() } ?: return@withContext null
            coroutineScope {
                val artistTask = async {
                    runCatching { ApiServices.deezer.artist(id) }.getOrNull()
                }
                val topTask = async {
                    runCatching { ApiServices.deezer.artistTop(id, 50) }.getOrNull()
                }
                val albumsTask = async {
                    runCatching { ApiServices.deezer.artistAlbums(id, 50) }.getOrNull()
                }
                val artist = artistTask.await()
                val name = artist?.gstr("name")?.takeIf { it.isNotBlank() }
                val artwork = artist?.gstr("picture_xl")
                    ?.ifBlank { artist.gstr("picture_big").orEmpty() }
                    ?.ifBlank { artist.gstr("picture_medium").orEmpty() }
                    ?.takeIf { it.isNotBlank() }
                val tracks = topTask.await()
                    ?.garr("data")
                    ?.gobjects()
                    .orEmpty()
                    .mapNotNull(::parseTrack)
                    .map { track ->
                        track.copy(
                            artist = track.artist.ifBlank { name.orEmpty() },
                            artworkUri = track.artworkUri ?: artwork,
                        )
                    }
                val albums = albumsTask.await()
                    ?.garr("data")
                    ?.gobjects()
                    .orEmpty()
                    .mapNotNull(::parseAlbum)
                if (tracks.isEmpty() && albums.isEmpty()) return@coroutineScope null
                ArtistCatalog(
                    name = name,
                    artworkUri = artwork,
                    tracks = tracks,
                    albums = albums,
                )
            }
        }

    override suspend fun albumTracks(albumKey: String): List<Track> =
        withContext(Dispatchers.IO) {
            val albumId = albumKey.substringAfter('|', "").takeIf { it.isNotBlank() }
                ?: return@withContext emptyList()
            val album = runCatching { ApiServices.deezer.album(albumId) }.getOrNull()
            val albumTitle = album?.gstr("title")?.takeIf { it.isNotBlank() }
            val albumArtist = album?.gobj("artist")?.gstr("name")?.takeIf { it.isNotBlank() }
            val albumCover = album?.gstr("cover_xl")
                ?.ifBlank { album?.gstr("cover_big").orEmpty() }
                ?.ifBlank { album?.gstr("cover_medium").orEmpty() }
                ?.takeIf { it.isNotBlank() }
            val root = runCatching { ApiServices.deezer.albumTracks(albumId, 200) }.getOrNull()
                ?: return@withContext emptyList()
            root.garr("data")?.gobjects().orEmpty().mapNotNull { item ->
                val parsed = parseTrack(item) ?: return@mapNotNull null
                parsed.copy(
                    album = parsed.album ?: albumTitle,
                    artist = parsed.artist.ifBlank { albumArtist.orEmpty() },
                    albumKey = "deezer|$albumId",
                    artworkUri = parsed.artworkUri ?: albumCover,
                )
            }
        }

    override suspend fun resolveUrl(url: String): List<Track> = withContext(Dispatchers.IO) {
        val trackId = Regex("""deezer\.com/(?:[a-z]{2}/)?track/(\d+)""")
            .find(url)?.groupValues?.getOrNull(1)
            ?: return@withContext emptyList()
        val item = runCatching { ApiServices.deezer.track(trackId) }.getOrNull()
            ?: return@withContext emptyList()
        parseTrack(item)?.let(::listOf).orEmpty()
    }

    private fun parseArtist(item: JsonObject): Artist? {
        val id = item.gstr("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = item.gstr("name")?.takeIf { it.isNotBlank() } ?: return null
        val artwork = item.gstr("picture_xl")
            ?.ifBlank { item.gstr("picture_big").orEmpty() }
            ?.ifBlank { item.gstr("picture_medium").orEmpty() }
            ?.takeIf { it.isNotBlank() }
        return Artist(
            name = name,
            trackCount = item.gint("nb_album") ?: 0,
            artworkUri = artwork,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            id = id,
        )
    }

    private fun parseAlbum(album: JsonObject): Album? {
        val albumId = album.gstr("id")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = album.gstr("title")?.takeIf { it.isNotBlank() }
            ?: return null
        return Album(
            key = "$SOURCE_ID|$albumId",
            title = title,
            artist = album.gobj("artist")?.gstr("name")
                ?.takeIf { it.isNotBlank() } ?: SOURCE_TITLE,
            artworkUri = album.gstr("cover_xl")
                ?.ifBlank { album.gstr("cover_big").orEmpty() }
                ?.ifBlank { album.gstr("cover_medium").orEmpty() }
                ?.takeIf { it.isNotBlank() },
            trackCount = album.gint("nb_tracks") ?: 0,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
        )
    }

    private fun parseTrack(track: JsonObject): Track? {
        val id = track.gstr("id")?.takeIf { it.isNotBlank() } ?: return null
        if (track.keySet().contains("readable") && track.gbool("readable") == false) return null
        val album = track.gobj("album")
        val artist = album?.gobj("artist")?.gstr("name")?.takeIf { it.isNotBlank() }
            ?: track.gstr("artist")?.takeIf { it.isNotBlank() }
            ?: ""
        return Track(
            id = "$SOURCE_ID:$id",
            title = track.gstr("title")?.takeIf { it.isNotBlank() } ?: "Без названия",
            artist = artist,
            album = album?.gstr("title")?.takeIf { it.isNotBlank() },
            albumKey = album?.gstr("id")?.takeIf { it.isNotBlank() }
                ?.let { "$SOURCE_ID|$it" },
            durationMs = track.glong("duration")?.takeIf { it > 0 }?.times(1_000L),
            artworkUri = album?.gstr("cover_xl")
                ?.ifBlank { album?.gstr("cover_big").orEmpty() }
                ?.ifBlank { album?.gstr("cover_medium").orEmpty() }
                ?.takeIf { it.isNotBlank() },
            playbackUri = PREFIX + id,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            artistId = album?.gobj("artist")?.gstr("id")
                ?: track.gobj("artist")?.gstr("id"),
        )
    }

    // --------------------------------------------------------------- playback

    private data class Session(val apiToken: String, val licenseToken: String, val arlHash: Int)

    private data class TrackToken(val id: String, val token: String)

    private data class ResolvedStream(
        val url: String,
        val codec: String,
        val bitrateKbps: Int,
        val encrypted: Boolean,
    )

    private suspend fun login(arl: String): Session {
        val arlHash = arl.hashCode()
        session?.takeIf { it.arlHash == arlHash }?.let { return it }
        val results = gw("deezer.getUserData", JsonObject(), null, arl).gobj("results")
            ?: throw IllegalStateException("Deezer отклонил ARL-cookie")
        val apiToken = results.gstr("checkForm").orEmpty()
        val license = results.gobj("USER")?.gobj("OPTIONS")?.gstr("license_token").orEmpty()
        if (apiToken.isBlank() || license.isBlank()) {
            throw IllegalStateException("ARL недействителен или у аккаунта нет лицензии на стриминг")
        }
        return Session(apiToken, license, arlHash).also { session = it }
    }

    private suspend fun loadTrackToken(session: Session, id: String, arl: String): TrackToken {
        tokenCache[id]?.takeIf { it.id == id }?.let { return it }
        val root = gw(
            "song.getData",
            JsonObject().apply { addProperty("SNG_ID", id) },
            session.apiToken,
            arl,
        )
        val results = root.gobj("results") ?: root.gobj("payload")
            ?: throw IllegalStateException("Deezer не вернул данные трека")
        val token = results.gstr("TRACK_TOKEN").orEmpty()
        if (token.isBlank()) throw IllegalStateException("Deezer не вернул track token")
        return TrackToken(id, token).also { tokenCache[id] = it }
    }

    private suspend fun resolveMediaUrl(session: Session, track: TrackToken, format: String): String {
        val body = JsonObject().apply {
            addProperty("license_token", session.licenseToken)
            add(
                "media",
                JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("type", "FULL")
                        add(
                            "formats",
                            JsonArray().apply {
                                add(JsonObject().apply {
                                    addProperty("cipher", "BF_CBC_STRIPE")
                                    addProperty("format", format)
                                })
                            },
                        )
                    })
                },
            )
            add(
                "track_tokens",
                JsonArray().apply { add(track.token) },
            )
        }
        val response = ApiServices.deezer.post(
            "https://media.deezer.com/v1/get_url",
            body,
            browserHeaders(),
        )
        val text = response.body()?.toString().orEmpty()
        if (!response.isSuccessful) {
            throw IllegalStateException("Deezer media ответил HTTP ${response.code()}: $text")
        }
        val media = response.body()
            ?.garr("data")?.gobjects()?.firstOrNull()
            ?.garr("media")?.gobjects()?.firstOrNull()
        val sources = media?.garr("sources")?.gobjects().orEmpty()
        return sources.firstNotNullOfOrNull { source ->
            source.gstr("url")?.takeIf { it.startsWith("http") }
        } ?: throw IllegalStateException("Deezer не вернул поток $format")
    }

    private suspend fun gw(
        method: String,
        args: JsonObject,
        apiToken: String?,
        arl: String,
    ): JsonObject {
        val url = Uri.parse("https://www.deezer.com/ajax/gw-light.php").buildUpon()
            .appendQueryParameter("api_version", "1.0")
            .appendQueryParameter("api_token", apiToken ?: "null")
            .appendQueryParameter("input", "3")
            .appendQueryParameter("method", method)
            .build()
            .toString()
        val response = ApiServices.deezer.post(
            url,
            args,
            browserHeaders() + mapOf("Cookie" to "arl=$arl"),
        )
        if (!response.isSuccessful) {
            throw IllegalStateException("Deezer gateway HTTP ${response.code()}")
        }
        val body = response.body() ?: throw IllegalStateException("Deezer пустой ответ")
        if (body.keySet().contains("error")) {
            val error = body.get("error")?.toString().orEmpty()
            if (error.isNotBlank() && error != "[]" && error != "{}") {
                throw IllegalStateException("Deezer gateway: $error")
            }
        }
        return body
    }

    private suspend fun resolveStreamInternal(
        lazyUri: String,
        forceRefresh: Boolean,
        requestedQuality: StreamQuality?,
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        if (!lazyUri.startsWith(PREFIX)) return@withContext null
        val trackId = lazyUri.removePrefix(PREFIX).substringBefore('#').trim()
        if (trackId.isBlank()) return@withContext null
        if (forceRefresh) tokenCache.remove(trackId)
        val arl = DeezerSession.arl?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Deezer, чтобы слушать полные треки")
        val session = login(arl)
        val token = loadTrackToken(session, trackId, arl)
        val quality = requestedQuality ?: StreamQualityHolder.cached
        val formats = if (quality == StreamQuality.LOSSLESS) {
            listOf("FLAC", "MP3_320", "MP3_128")
        } else {
            listOf("MP3_320", "MP3_128")
        }
        var lastError: Throwable? = null
        for (format in formats) {
            val stream = runCatching { resolveMediaUrl(session, token, format) }
                .onFailure { lastError = it }
                .getOrNull() ?: continue
            val encrypted = stream.contains("/mobile/") || stream.contains("/media/")
            return@withContext ResolvedStream(
                url = if (encrypted) "$stream#deezer=$trackId" else stream,
                codec = if (format == "FLAC") "FLAC" else "MP3",
                bitrateKbps = when (format) {
                    "FLAC" -> 1_411
                    "MP3_320" -> 320
                    else -> 128
                },
                encrypted = encrypted,
            )
        }
        if (lastError != null) throw lastError!!
        null
    }

    private suspend fun resolveFormatInternal(
        lazyUri: String,
        format: String,
        forceRefresh: Boolean,
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        if (!lazyUri.startsWith(PREFIX)) return@withContext null
        val trackId = lazyUri.removePrefix(PREFIX).substringBefore('#').trim()
        if (trackId.isBlank()) return@withContext null
        if (forceRefresh) tokenCache.remove(trackId)
        val arl = DeezerSession.arl?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в Deezer, чтобы скачивать полные треки")
        val session = login(arl)
        val token = loadTrackToken(session, trackId, arl)
        val stream = resolveMediaUrl(session, token, format)
        val encrypted = stream.contains("/mobile/") || stream.contains("/media/")
        ResolvedStream(
            url = if (encrypted) "$stream#deezer=$trackId" else stream,
            codec = if (format == "FLAC") "FLAC" else "MP3",
            bitrateKbps = when (format) {
                "FLAC" -> 1_411
                "MP3_320" -> 320
                else -> 128
            },
            encrypted = encrypted,
        )
    }

    private fun browserHeaders(): Map<String, String> = mapOf(
        "User-Agent" to BROWSER_USER_AGENT,
        "Accept" to "application/json",
        "Accept-Language" to "ru,en;q=0.8",
    )

    override suspend fun downloadOptions(
        playbackUri: String,
        includeVideo: Boolean,
    ): DownloadOptions = DeezerSource.downloadOptions()

    override suspend fun resolveDownload(
        playbackUri: String,
        option: DownloadOption?,
        forceRefresh: Boolean,
        quality: StreamQuality?,
    ): String? {
        if (option == null) {
            return resolveStreamInternal(playbackUri, forceRefresh, quality)?.url
        }
        val format = when {
            option.codec?.contains("flac", ignoreCase = true) == true -> "FLAC"
            option.bitrateKbps != null && option.bitrateKbps <= 128 -> "MP3_128"
            else -> "MP3_320"
        }
        return resolveFormatInternal(playbackUri, format, forceRefresh)?.url
    }

    companion object {
        const val SOURCE_ID = "deezer"
        const val SOURCE_TITLE = "Deezer"
        const val PREFIX = "deezer://"

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        @Volatile
        private var session: Session? = null

        private val tokenCache = ConcurrentHashMap<String, TrackToken>()
        private val shared by lazy { DeezerSource() }

        internal fun invalidateSession() {
            session = null
            tokenCache.clear()
        }

        suspend fun resolvePlayableUrl(
            lazyUri: String,
            forceRefresh: Boolean = false,
            requestedQuality: StreamQuality? = null,
        ): String? = shared.resolveStreamInternal(
            lazyUri,
            forceRefresh,
            requestedQuality,
        )?.url

        suspend fun inspect(lazyUri: String): StreamProbe? {
            val stream = shared.resolveStreamInternal(lazyUri, false, null) ?: return null
            return StreamProbe(
                provider = SOURCE_TITLE,
                codec = stream.codec,
                bitrateKbps = stream.bitrateKbps,
                note = if (stream.encrypted) "Зашифрованный BF_CBC_STRIPE поток" else null,
                resolvedUrl = stream.url,
            )
        }

        suspend fun downloadOptions(): DownloadOptions = DownloadOptions(
            audio = listOf(
                DownloadOption(
                    id = "audio:deezer:flac",
                    kind = DownloadKind.AUDIO,
                    label = "FLAC · Lossless",
                    hint = "Без потерь · доступно при наличии FLAC в аккаунте Deezer",
                    codec = "FLAC",
                ),
                DownloadOption(
                    id = "audio:deezer:mp3:320",
                    kind = DownloadKind.AUDIO,
                    label = "MP3 · 320 kbps",
                    hint = "Максимальное качество MP3",
                    codec = "MP3",
                    bitrateKbps = 320,
                ),
                DownloadOption(
                    id = "audio:deezer:mp3:128",
                    kind = DownloadKind.AUDIO,
                    label = "MP3 · 128 kbps",
                    hint = "Компактный файл, экономит место",
                    codec = "MP3",
                    bitrateKbps = 128,
                ),
            ),
        )

        suspend fun resolveDownload(
            lazyUri: String,
            codec: String?,
            bitrateKbps: Int?,
            forceRefresh: Boolean = false,
        ): String? {
            val format = when {
                codec?.contains("flac", ignoreCase = true) == true -> "FLAC"
                bitrateKbps != null && bitrateKbps <= 128 -> "MP3_128"
                else -> "MP3_320"
            }
            return shared.resolveFormatInternal(lazyUri, format, forceRefresh)?.url
        }
    }
}