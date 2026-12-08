package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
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
 * для аккаунта с ARL-cookie. Зашифрованные BF_CBC_STRIPE потоки
 * расшифровываются в [com.expressive.music.playback.DeezerDataSource].
 */
class DeezerSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val url = "https://api.deezer.com/search/track" +
                "?q=${Uri.encode(query)}&limit=${limit.coerceIn(1, 50)}"
            val body = runCatching { Http.bodyString(url, browserHeaders()) }.getOrNull()
                ?: return@withContext emptyList()
            val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
                ?: return@withContext emptyList()
            (0 until data.length()).mapNotNull { index ->
                data.optJSONObject(index)?.let(::parseTrack)
            }
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val url = "https://api.deezer.com/search/album" +
                "?q=${Uri.encode(query)}&limit=${limit.coerceIn(1, 50)}"
            val body = runCatching { Http.bodyString(url, browserHeaders()) }.getOrNull()
                ?: return@withContext emptyList()
            val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
                ?: return@withContext emptyList()
            (0 until data.length()).mapNotNull { index ->
                val album = data.optJSONObject(index) ?: return@mapNotNull null
                val albumId = album.optString("id").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val title = album.optString("title").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                Album(
                    key = "$SOURCE_ID|$albumId",
                    title = title,
                    artist = album.optJSONObject("artist")?.optString("name")
                        ?.takeIf { it.isNotBlank() } ?: "Deezer",
                    artworkUri = album.optString("cover_xl")
                        .ifBlank { album.optString("cover_big") }
                        .ifBlank { album.optString("cover_medium") }
                        .takeIf { it.isNotBlank() },
                    trackCount = album.optInt("nb_tracks", 0),
                    sourceId = SOURCE_ID,
                    sourceName = SOURCE_TITLE,
                )
            }
        }

    override suspend fun albumTracks(albumKey: String): List<Track> =
        withContext(Dispatchers.IO) {
            val albumId = albumKey.substringAfter('|', "").takeIf { it.isNotBlank() }
                ?: return@withContext emptyList()
            val albumBody = runCatching {
                Http.bodyString("https://api.deezer.com/album/$albumId", browserHeaders())
            }.getOrNull()
            val album = albumBody?.let { runCatching { JSONObject(it) }.getOrNull() }
            val albumTitle = album?.optString("title")?.takeIf { it.isNotBlank() }
            val albumArtist = album?.optJSONObject("artist")?.optString("name")
                ?.takeIf { it.isNotBlank() }
            val albumCover = album?.optString("cover_xl")
                ?.ifBlank { album?.optString("cover_big").orEmpty() }
                ?.ifBlank { album?.optString("cover_medium").orEmpty() }
                ?.takeIf { it.isNotBlank() }
            val body = runCatching {
                Http.bodyString(
                    "https://api.deezer.com/album/$albumId/tracks?limit=200",
                    browserHeaders(),
                )
            }.getOrNull() ?: return@withContext emptyList()
            val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
                ?: return@withContext emptyList()
            (0 until data.length()).mapNotNull { index ->
                val parsed = data.optJSONObject(index)?.let(::parseTrack)
                    ?: return@mapNotNull null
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
        val body = runCatching {
            Http.bodyString("https://api.deezer.com/track/$trackId", browserHeaders())
        }.getOrNull() ?: return@withContext emptyList()
        runCatching { JSONObject(body) }.getOrNull()?.let(::parseTrack)?.let(::listOf)
            .orEmpty()
    }

    private fun parseTrack(track: JSONObject): Track? {
        val id = track.optString("id").takeIf { it.isNotBlank() } ?: return null
        if (track.has("readable") && !track.optBoolean("readable", true)) return null
        val album = track.optJSONObject("album")
        val artist = track.optJSONObject("artist")?.optString("name")
            ?.takeIf { it.isNotBlank() }
            ?: track.optString("artist").takeIf { it.isNotBlank() }
            ?: ""
        return Track(
            id = "$SOURCE_ID:$id",
            title = track.optString("title").ifBlank { "Без названия" },
            artist = artist,
            album = album?.optString("title")?.takeIf { it.isNotBlank() },
            albumKey = album?.optString("id")?.takeIf { it.isNotBlank() }
                ?.let { "$SOURCE_ID|$it" },
            durationMs = track.optLong("duration", 0L)
                .takeIf { it > 0 }?.times(1_000L),
            artworkUri = album?.optString("cover_xl")
                ?.ifBlank { album?.optString("cover_big").orEmpty() }
                ?.ifBlank { album?.optString("cover_medium").orEmpty() }
                ?.takeIf { it.isNotBlank() },
            playbackUri = PREFIX + id,
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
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
        val text = gw(
            method = "deezer.getUserData",
            args = JSONObject(),
            apiToken = null,
            arl = arl,
        )
        val results = JSONObject(text).optJSONObject("results")
            ?: throw IllegalStateException("Deezer отклонил ARL-cookie")
        val apiToken = results.optString("checkForm")
        val license = results.optJSONObject("USER")
            ?.optJSONObject("OPTIONS")
            ?.optString("license_token")
            .orEmpty()
        if (apiToken.isBlank() || license.isBlank()) {
            throw IllegalStateException("ARL недействителен или у аккаунта нет лицензии на стриминг")
        }
        return Session(apiToken, license, arlHash).also { session = it }
    }

    private suspend fun loadTrackToken(session: Session, id: String, arl: String): TrackToken {
        tokenCache[id]?.takeIf { it.id == id }?.let { return it }
        val text = gw(
            method = "song.getData",
            args = JSONObject().put("SNG_ID", id),
            apiToken = session.apiToken,
            arl = arl,
        )
        val json = JSONObject(text)
        val results = json.optJSONObject("results")
            ?: json.optJSONObject("payload")
            ?: throw IllegalStateException("Deezer не вернул данные трека")
        val token = results.optString("TRACK_TOKEN")
        if (token.isBlank()) throw IllegalStateException("Deezer не вернул track token")
        return TrackToken(id, token).also { tokenCache[id] = it }
    }

    private suspend fun resolveUrl(session: Session, track: TrackToken, format: String): String {
        val body = JSONObject()
            .put("license_token", session.licenseToken)
            .put(
                "media",
                JSONArray().put(
                    JSONObject()
                        .put("type", "FULL")
                        .put(
                            "formats",
                            JSONArray().put(
                                JSONObject()
                                    .put("cipher", "BF_CBC_STRIPE")
                                    .put("format", format),
                            ),
                        ),
                ),
            )
            .put("track_tokens", JSONArray().put(track.token))
        val (code, text) = Http.postJson(
            "https://media.deezer.com/v1/get_url",
            body.toString(),
            browserHeaders(),
        )
        if (code !in 200..299) {
            throw IllegalStateException("Deezer media ответил HTTP $code: $text")
        }
        val json = JSONObject(text)
        val media = json.optJSONArray("data")
            ?.optJSONObject(0)
            ?.optJSONArray("media")
            ?.optJSONObject(0)
        val sources = media?.optJSONArray("sources")
        for (index in 0 until (sources?.length() ?: 0)) {
            val value = sources?.optJSONObject(index)?.optString("url").orEmpty()
            if (value.startsWith("http")) return value
        }
        throw IllegalStateException("Deezer не вернул поток $format")
    }

    private suspend fun gw(
        method: String,
        args: JSONObject,
        apiToken: String?,
        arl: String,
    ): String {
        val url = "https://www.deezer.com/ajax/gw-light.php" +
            "?api_version=1.0" +
            "&api_token=${Uri.encode(apiToken ?: "null")}" +
            "&input=3" +
            "&method=${Uri.encode(method)}"
        val (code, text) = Http.postJson(
            url,
            args.toString(),
            browserHeaders() + mapOf("Cookie" to "arl=$arl"),
        )
        if (code !in 200..299) throw IllegalStateException("Deezer gateway HTTP $code")
        val json = JSONObject(text)
        val error = json.opt("error")
        if (error != null && error.toString() != "[]" && error.toString() != "{}") {
            throw IllegalStateException("Deezer gateway: $error")
        }
        return text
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
            val stream = runCatching { resolveUrl(session, token, format) }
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

    private fun browserHeaders(): Map<String, String> = mapOf(
        "User-Agent" to BROWSER_USER_AGENT,
        "Accept" to "application/json",
        "Accept-Language" to "ru,en;q=0.8",
    )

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
    }
}
