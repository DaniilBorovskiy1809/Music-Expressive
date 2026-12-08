package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.Http
import com.expressive.music.data.net.NetworkModule
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.gint
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** access_token и cookie-сессия VK, которые настройки кладут из защищённого хранилища. */
object VkSession {
    @Volatile
    var token: String? = null

    /** Сырые cookie (remixsid/remixdsid) — нужны для обновления web-токена. */
    @Volatile
    var cookies: String? = null

    @Volatile
    var userId: Long? = null

    internal fun invalidate() {
        VkMusicSource.invalidateConnection()
    }
}

/**
 * VK Музыка через веб-сессию, как это делает сам сайт vk.com/audio.
 *
 * Схема (повторяет фронтенд VK):
 *  1. Пользователь входит в VK в WebView, мы забираем cookie (remixsid).
 *  2. `POST https://login.vk.com/?act=web_token` с этими cookie и
 *     `Origin: https://vk.com` возвращает access_token для API.
 *  3. Дальше обычный API: `https://api.vk.com/method/audio.*`.
 *
 * Транспорт и JSON — Retrofit2 + Gson (`ApiServices.vk`, `NetworkModule.raw`).
 */
class VkMusicSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val token = requireToken("искать треки")
            val root = ApiServices.vk.search(
                query = query,
                count = limit.coerceIn(1, 100),
                token = token,
            )
            parseItems(root)
        }

    override suspend fun resolveUrl(url: String): List<Track> = withContext(Dispatchers.IO) {
        val match = Regex("""(?:audio\.)?vk\.com/audio(-?\d+)_(\d+)""").find(url)
            ?: return@withContext emptyList()
        val ownerId = match.groupValues[1]
        val trackId = match.groupValues[2]
        val token = requireToken("открывать треки")
        val root = ApiServices.vk.byId("${ownerId}_$trackId", token)
        parseItems(root)
    }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val raw = albumKey.removePrefix("$SOURCE_ID|")
        val ownerId = raw.substringBefore('_').toLongOrNull() ?: return@withContext emptyList()
        val albumId = raw.substringAfter('_', "").toLongOrNull() ?: return@withContext emptyList()
        val token = requireToken("открывать альбомы")
        val root = ApiServices.vk.audios(
            ownerId = ownerId,
            albumId = albumId,
            token = token,
        )
        parseItems(root)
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
        val token = requireToken("слушать треки")
        val audioId = buildString {
            append(ownerId).append('_').append(trackId)
            if (accessKey.isNotBlank()) append('_').append(accessKey)
        }
        val root = ApiServices.vk.byId(audioId, token)
        val track = itemsOf(root).firstOrNull()
            ?: throw IllegalStateException("VK не вернул трек")
        val direct = track.gstr("url")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("У трека нет доступного аудиопотока")
        val hls = direct.contains(".m3u8") || track.gstr("hls")?.isNotBlank() == true
        val stream = ResolvedVkStream(
            url = direct,
            codec = if (hls) "HLS" else "MP3",
            bitrateKbps = track.gint("bitrate")?.takeIf { it > 0 }
                ?: if (track.gint("is_hq") == 1) 320 else 128,
        )
        streamCache[lazyUri] = stream
        stream
    }

    /** Возвращает access_token: из памяти или добывает новый по cookie-сессии. */
    private suspend fun requireToken(action: String): String {
        VkSession.token?.takeIf { it.isNotBlank() }?.let { return it }
        val cookies = VkSession.cookies?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в VK Музыку, чтобы $action")
        val token = fetchAccessToken(cookies)
        VkSession.token = token
        return token
    }

    private fun parseItems(root: JsonObject): List<Track> =
        itemsOf(root).mapNotNull(::parseTrack)

    private fun itemsOf(root: JsonObject): List<JsonObject> {
        root.gobj("error")?.gstr("error_msg")
            ?.takeIf { it.isNotBlank() }
            ?.let { throw IllegalStateException(it) }
        val response = root.gobj("response")
        val items: JsonArray = response?.garr("items")
            ?: root.garr("response")
            ?: response?.let { JsonArray().apply { add(it) } }
            ?: return emptyList()
        return items.gobjects()
    }

    private fun parseTrack(item: JsonObject): Track? {
        val trackId = item.glong("id")?.takeIf { it > 0 } ?: return null
        val ownerId = item.glong("owner_id") ?: 0L
        val accessKey = item.gstr("access_key").orEmpty()
        val album = item.gobj("album")
        val thumb = album?.gobj("thumb")
        val artwork = thumb?.gstr("photo_600")?.takeIf { it.isNotBlank() }
            ?: thumb?.gstr("photo_300")?.takeIf { it.isNotBlank() }
        return Track(
            id = "$SOURCE_ID:${ownerId}_$trackId",
            title = item.gstr("title")?.takeIf { it.isNotBlank() } ?: "Без названия",
            artist = item.gstr("artist").orEmpty(),
            album = album?.gstr("title")?.takeIf { it.isNotBlank() },
            albumKey = album?.glong("id")?.takeIf { it > 0 }
                ?.let { "$SOURCE_ID|${ownerId}_$it" },
            durationMs = item.glong("duration")?.takeIf { it > 0 }?.times(1_000L),
            artworkUri = artwork,
            playbackUri = PREFIX + buildString {
                append(ownerId).append('/').append(trackId)
                if (accessKey.isNotBlank()) append('/').append(accessKey)
            },
            sourceId = SOURCE_ID,
            sourceName = SOURCE_TITLE,
            isPreview = item.gint("is_restricted") == 1,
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

        /**
         * ID веб-приложения VK (vk.com). Именно его передаёт сайт в `act=web_token`
         * (см. фронтенд: VK_WEB_APP_ID = 6287487).
         */
        const val WEB_APP_ID = "6287487"

        /** Домен входа VK, с которого сайт берёт web-токен. */
        const val LOGIN_ORIGIN = "https://vk.com"
        private const val LOGIN_DOMAIN = "https://login.vk.com"
        private const val AUTH_VERSION = "1"

        /** True, если среди cookie есть признак авторизованной сессии VK. */
        fun isLoggedIn(cookies: String): Boolean =
            cookieValue(cookies, "remixsid")?.isNotBlank() == true

        private fun cookieValue(cookies: String, name: String): String? =
            Regex("""(?:^|;\s*)${Regex.escape(name)}=([^;]*)""")
                .find(cookies)
                ?.groupValues?.getOrNull(1)

        /**
         * Меняет cookie-сессию VK на access_token через внутренний эндпоинт
         * сайта `login.vk.com/?act=web_token` (так делает сам vk.com/audio).
         */
        suspend fun fetchAccessToken(cookies: String): String {
            val (code, body) = Http.postForm(
                url = "$LOGIN_DOMAIN/?act=web_token",
                fields = listOf(
                    "version" to AUTH_VERSION,
                    "app_id" to WEB_APP_ID,
                ),
                headers = mapOf(
                    // Нужны и origin, и referer: без них VK отвечает "wrong origin".
                    "Origin" to LOGIN_ORIGIN,
                    "Referer" to "$LOGIN_ORIGIN/",
                    "X-Requested-With" to "XMLHttpRequest",
                    "User-Agent" to Http.BROWSER_USER_AGENT,
                    "Cookie" to cookies,
                ),
            )
            val root = runCatching {
                NetworkModule.gson.fromJson(body, JsonElement::class.java)
            }.getOrNull()
            val token = firstAccessToken(root)
            if (!token.isNullOrBlank()) return token
            throw IllegalStateException(errorMessage(root, body) ?: "VK не вернул токен (HTTP $code)")
        }

        /** Токен лежит либо в объекте, либо в массиве (по одному на аккаунт). */
        private fun firstAccessToken(root: JsonElement?): String? {
            val obj = firstObject(root) ?: return null
            return obj.gstr("access_token")?.takeIf { it.isNotBlank() }
                ?: obj.gstr("token")?.takeIf { it.isNotBlank() }
        }

        private fun firstObject(root: JsonElement?): JsonObject? = when {
            root == null || root.isJsonNull -> null
            root.isJsonObject -> {
                val obj = root.asJsonObject
                val response = obj.get("response")
                when {
                    response != null && response.isJsonArray ->
                        response.asJsonArray.firstObject()
                    response != null && response.isJsonObject -> response.asJsonObject
                    else -> obj
                }
            }
            root.isJsonArray -> root.asJsonArray.firstObject()
            else -> null
        }

        private fun JsonArray.firstObject(): JsonObject? =
            firstOrNull { it.isJsonObject }?.asJsonObject

        private fun errorMessage(root: JsonElement?, raw: String): String? {
            val obj = (root as? JsonObject)
            obj?.gstr("error_info")?.takeIf { it.isNotBlank() }?.let { return "VK: $it" }
            obj?.gstr("error")?.takeIf { it.isNotBlank() }?.let { return "VK: $it" }
            obj?.gstr("error_description")?.takeIf { it.isNotBlank() }?.let { return "VK: $it" }
            obj?.gobj("error")?.gstr("error_msg")?.takeIf { it.isNotBlank() }
                ?.let { return "VK: $it" }
            return raw.takeIf { it.isNotBlank() }
                ?.take(160)
                ?.let { "VK вернул неожиданный ответ: $it" }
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
