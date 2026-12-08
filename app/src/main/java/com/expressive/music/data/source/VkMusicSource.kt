package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** access_token VK, который настройки кладут из защищённого хранилища. */
object VkSession {
    @Volatile
    var token: String? = null

    @Volatile
    var userId: Long? = null

    internal fun invalidate() {
        VkMusicSource.invalidateConnection()
    }
}

/**
 * VK Музыка через официальный audio API.
 *
 * VK не отдаёт аудио без access_token (проверено на api.vk.com/method/audio.search),
 * поэтому поиск и прослушивание включаются после входа. Токен можно получить
 * через WebView в настройках или вставить вручную.
 */
class VkMusicSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val token = VkSession.token?.takeIf { it.isNotBlank() }
                ?: return@withContext emptyList()
            val url = "https://api.vk.com/method/audio.search" +
                "?q=${Uri.encode(query)}" +
                "&search_own=1&performer_only=0&count=${limit.coerceIn(1, 100)}" +
                "&access_token=${Uri.encode(token)}&v=$API_VERSION"
            val body = runCatching { Http.bodyString(url, apiHeaders()) }.getOrNull()
                ?: return@withContext emptyList()
            parseItems(body)
        }

    override suspend fun resolveUrl(url: String): List<Track> = withContext(Dispatchers.IO) {
        val match = Regex("""(?:audio\.)?vk\.com/audio(-?\d+)_(\d+)""").find(url)
            ?: return@withContext emptyList()
        val ownerId = match.groupValues[1]
        val trackId = match.groupValues[2]
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: return@withContext emptyList()
        val api = "https://api.vk.com/method/audio.getById" +
            "?audios=${Uri.encode("${ownerId}_$trackId")}" +
            "&access_token=${Uri.encode(token)}&v=$API_VERSION"
        val body = runCatching { Http.bodyString(api, apiHeaders()) }.getOrNull()
            ?: return@withContext emptyList()
        val items = runCatching {
            JSONObject(body).optJSONObject("response")?.let { response ->
                response.optJSONArray("items") ?: JSONArray().put(response)
            } ?: JSONObject(body).optJSONArray("response")
        }.getOrNull() ?: return@withContext emptyList()
        (0 until items.length()).mapNotNull { index ->
            items.optJSONObject(index)?.let(::parseTrack)
        }
    }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val raw = albumKey.removePrefix("$SOURCE_ID|")
        val ownerId = raw.substringBefore('_').toLongOrNull() ?: return@withContext emptyList()
        val albumId = raw.substringAfter('_', "").toLongOrNull() ?: return@withContext emptyList()
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: return@withContext emptyList()
        val api = "https://api.vk.com/method/audio.get" +
            "?owner_id=$ownerId&album_id=$albumId&count=200" +
            "&access_token=${Uri.encode(token)}&v=$API_VERSION"
        val body = runCatching { Http.bodyString(api, apiHeaders()) }.getOrNull()
            ?: return@withContext emptyList()
        parseItems(body)
    }

    private suspend fun resolveStreamInternal(
        lazyUri: String,
        forceRefresh: Boolean,
    ): ResolvedVkStream? = withContext(Dispatchers.IO) {
        if (!lazyUri.startsWith(PREFIX)) return@withContext null
        val parts = lazyUri.removePrefix(PREFIX).substringBefore('#').split('/')
        val ownerId = parts.getOrNull(0)?.toLongOrNull() ?: return@withContext null
        val trackId = parts.getOrNull(1)?.toLongOrNull() ?: return@withContext null
        val accessKey = parts.getOrNull(2).orEmpty()
        if (forceRefresh) streamCache.remove(lazyUri)
        streamCache[lazyUri]?.let { return@withContext it }
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в VK Музыку, чтобы слушать треки")
        val audioId = buildString {
            append(ownerId).append('_').append(trackId)
            if (accessKey.isNotBlank()) append('_').append(accessKey)
        }
        val url = "https://api.vk.com/method/audio.getById" +
            "?audios=${Uri.encode(audioId)}" +
            "&access_token=${Uri.encode(token)}&v=$API_VERSION"
        val body = Http.bodyString(url, apiHeaders())
        val root = JSONObject(body)
        if (root.has("error")) {
            throw IllegalStateException(
                root.optJSONObject("error")?.optString("error_msg")
                    ?.takeIf { it.isNotBlank() } ?: "VK отклонил запрос",
            )
        }
        val response = root.optJSONObject("response")
        val items = response?.optJSONArray("items")
            ?: root.optJSONArray("response")
            ?: response?.let { JSONArray().put(it) }
            ?: throw IllegalStateException("VK не вернул трек")
        val track = (0 until items.length())
            .mapNotNull { items.optJSONObject(it) }
            .firstOrNull()
            ?: throw IllegalStateException("VK не вернул трек")
        val direct = track.optString("url").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("У трека нет доступного аудиопотока")
        val stream = ResolvedVkStream(
            url = direct,
            codec = "MP3",
            bitrateKbps = track.optInt("bitrate", 0).takeIf { it > 0 } ?: if (track.optInt("is_hq") == 1) 320 else 128,
        )
        streamCache[lazyUri] = stream
        stream
    }

    private fun apiHeaders(): Map<String, String> = mapOf(
        "User-Agent" to Http.BROWSER_USER_AGENT,
        "Accept" to "application/json",
    )

    private fun parseItems(body: String): List<Track> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        root.optJSONObject("error")?.optString("error_msg")
            ?.takeIf { it.isNotBlank() }
            ?.let { throw IllegalStateException(it) }
        val response = root.optJSONObject("response") ?: return emptyList()
        val items = response.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            items.optJSONObject(index)?.let(::parseTrack)
        }
    }

    private fun parseTrack(item: JSONObject): Track? {
        val trackId = item.optLong("id", 0L).takeIf { it > 0 } ?: return null
        val ownerId = item.optLong("owner_id", 0L)
        val accessKey = item.optString("access_key").takeIf { it.isNotBlank() }.orEmpty()
        val album = item.optJSONObject("album")
        val artwork = album?.optJSONObject("thumb")
            ?.optString("photo_600")
            ?.ifBlank { album?.optJSONObject("thumb")?.optString("photo_300").orEmpty() }
            ?.takeIf { it.isNotBlank() }
        return Track(
            id = "$SOURCE_ID:${ownerId}_$trackId",
            title = item.optString("title").ifBlank { "Без названия" },
            artist = item.optString("artist").takeIf { it.isNotBlank() } ?: "",
            album = album?.optString("title")?.takeIf { it.isNotBlank() },
            albumKey = album?.optLong("id", 0L)?.takeIf { it > 0 }
                ?.let { "$SOURCE_ID|${ownerId}_$it" },
            durationMs = item.optLong("duration", 0L).takeIf { it > 0 }?.times(1_000L),
            artworkUri = artwork,
            playbackUri = PREFIX + buildString {
                append(ownerId).append('/').append(trackId)
                if (accessKey.isNotBlank()) append('/').append(accessKey)
            },
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            isPreview = item.optInt("is_restricted", 0) == 1,
        )
    }

    private data class ResolvedVkStream(
        val url: String,
        val codec: String,
        val bitrateKbps: Int,
    )

    companion object {
        const val SOURCE_ID = "vk"
        const val SOURCE_TITLE = "VK Музыка"
        const val PREFIX = "vk://"
        const val REDIRECT_SCHEME = "vk51778446"

        /**
         * OAuth-страница VK с redirect_uri из официального Android-клиента
         * (`vk51778446://authorize`). Такой redirect разрешён и позволяет
         * поймать access_token через собственный intent-filter.
         */
        const val AUTH_URL =
            "https://oauth.vk.com/authorize" +
                "?client_id=51778446" +
                "&scope=audio%2Coffline" +
                "&redirect_uri=vk51778446%3A%2F%2Fauthorize" +
                "&display=mobile&response_type=token&v=5.199"

        private const val API_VERSION = "5.199"

        /** Вытаскивает access_token из query или fragment redirect-ссылки VK. */
        fun parseAuthRedirect(url: String): String? {
            val fragment = url.substringAfter('#', "")
            val query = url.substringAfter('?', "").substringBefore('#')
            val raw = Regex("""(?:^|&)access_token=([^&]+)""")
                .find(fragment)
                ?.groupValues?.getOrNull(1)
                ?: Regex("""(?:^|&)access_token=([^&]+)""")
                    .find(query)
                    ?.groupValues?.getOrNull(1)
            return raw?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) }
        }

        private val streamCache = ConcurrentHashMap<String, ResolvedVkStream>()
        private val shared by lazy { VkMusicSource() }

        internal fun invalidateConnection() {
            streamCache.clear()
            VkSession.userId = null
        }

        suspend fun resolvePlayableUrl(
            lazyUri: String,
            forceRefresh: Boolean = false,
        ): String? = shared.resolveStreamInternal(lazyUri, forceRefresh)?.url

        suspend fun inspect(lazyUri: String): StreamProbe? {
            val stream = shared.resolveStreamInternal(lazyUri, false) ?: return null
            return StreamProbe(
                provider = SOURCE_TITLE,
                codec = stream.codec,
                bitrateKbps = stream.bitrateKbps,
                resolvedUrl = stream.url,
            )
        }
    }
}
