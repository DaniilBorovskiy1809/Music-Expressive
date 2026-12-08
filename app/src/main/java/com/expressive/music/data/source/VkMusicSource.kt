package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.NetworkModule
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.gint
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Данные из redirect-ссылки VK после входа. */
data class VkAuthRedirect(
    val token: String?,
    val code: String?,
    val silentToken: String?,
    val uuid: String?,
    val error: String?,
)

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
 * Транспорт и JSON — Retrofit2 + Gson (`ApiServices.vk`). VK не отдаёт
 * поиск без access_token, поэтому источник просит войти.
 */
class VkMusicSource : MusicSource {

    override val id: String = SOURCE_ID
    override val title: String = SOURCE_TITLE

    override suspend fun search(query: String, limit: Int): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val token = VkSession.token?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Войдите в VK Музыку, чтобы искать треки")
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
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: return@withContext emptyList()
        val root = ApiServices.vk.byId("${ownerId}_$trackId", token)
        parseItems(root)
    }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val raw = albumKey.removePrefix("$SOURCE_ID|")
        val ownerId = raw.substringBefore('_').toLongOrNull() ?: return@withContext emptyList()
        val albumId = raw.substringAfter('_', "").toLongOrNull() ?: return@withContext emptyList()
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: return@withContext emptyList()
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
        val token = VkSession.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Войдите в VK Музыку, чтобы слушать треки")
        val audioId = buildString {
            append(ownerId).append('_').append(trackId)
            if (accessKey.isNotBlank()) append('_').append(accessKey)
        }
        val root = ApiServices.vk.byId(audioId, token)
        val track = itemsOf(root).firstOrNull()
            ?: throw IllegalStateException("VK не вернул трек")
        val direct = track.gstr("url")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("У трека нет доступного аудиопотока")
        val stream = ResolvedVkStream(
            url = direct,
            codec = "MP3",
            bitrateKbps = track.gint("bitrate")?.takeIf { it > 0 }
                ?: if (track.gint("is_hq") == 1) 320 else 128,
        )
        streamCache[lazyUri] = stream
        stream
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

        /** Официальный client_id Android-клиента VK Music. */
        const val APP_ID = "51778446"

        /** client_secret из meta-data com.vk.sdk.CLIENT_SECRET официального клиента. */
        private const val CLIENT_SECRET = "0MXTzxxS9D8rsEhBulsq"

        /** Схема возврата после OAuth. */
        const val REDIRECT_SCHEME = "vk51778446"

        const val REDIRECT_URI = "vk51778446://authorize"

        private const val AUTH_ENDPOINT = "https://api.vk.com/oauth/authorize"
        private const val API_VERSION = "5.199"

        /** URL авторизации: code-flow, чтобы браузер не терял fragment при возврате. */
        fun authUrl(): String = Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", APP_ID)
            .appendQueryParameter("scope", "audio,offline")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("display", "mobile")
            .appendQueryParameter("v", API_VERSION)
            .appendQueryParameter("revoke", "1")
            .build()
            .toString()

        /** access_token/code (или ошибка) из redirect-ссылки VK. */
        fun parseRedirect(url: String): VkAuthRedirect {
            val fragment = url.substringAfter('#', "")
            val query = url.substringAfter('?', "").substringBefore('#')
            fun param(name: String): String? =
                Regex("""(?:^|&)$name=([^&]+)""")
                    .find(fragment)
                    ?.groupValues?.getOrNull(1)
                    ?: Regex("""(?:^|&)$name=([^&]+)""")
                        .find(query)
                        ?.groupValues?.getOrNull(1)

            val payload = param("payload")
                ?.let(Uri::decode)
                ?.let { raw ->
                    runCatching {
                        NetworkModule.gson.fromJson(raw, JsonObject::class.java)
                    }.getOrNull()
                }

            return VkAuthRedirect(
                token = param("access_token")?.let(Uri::decode)?.takeIf { it.isNotBlank() },
                code = param("code")?.let(Uri::decode)?.takeIf { it.isNotBlank() },
                silentToken = payload?.gstr("token")?.takeIf { it.isNotBlank() },
                uuid = payload?.gstr("uuid")?.takeIf { it.isNotBlank() },
                error = (param("error_description") ?: param("error"))
                    ?.let(Uri::decode)
                    ?.takeIf { it.isNotBlank() },
            )
        }

        /** Обмен silent_token (payload из VK ID) на обычный access_token. */
        suspend fun exchangeSilentToken(
            silentToken: String,
            uuid: String?,
            deviceId: String,
        ): String {
            val anonRoot = ApiServices.vk.anonymToken(
                clientId = APP_ID,
                clientSecret = CLIENT_SECRET,
                deviceId = deviceId,
            )
            val anonymous = anonRoot.gobj("response")?.gstr("token")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("VK не выдал анонимный токен для входа")
            val response = ApiServices.vk.autologinCredentials(
                silentToken = silentToken,
                uuid = uuid,
                accessToken = anonymous,
            )
            val body = response.body()
            val tokenInfo = body?.gobj("response")?.gobj("token_info")
                ?: throw IllegalStateException(
                    body?.gobj("error")?.gstr("error_msg")
                        ?: "VK не вернул access_token по silent_token",
                )
            return tokenInfo.gstr("token")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("VK вернул пустой access_token")
        }

        /** Обмен code на access_token через официальный legacy OAuth endpoint VK. */
        suspend fun exchangeCode(code: String): String {
            val response = ApiServices.vkOAuth.exchangeCode(
                clientId = APP_ID,
                clientSecret = CLIENT_SECRET,
                redirectUri = REDIRECT_URI,
                code = code,
            )
            val body = response.body()
            val token = body?.gstr("access_token")?.takeIf { it.isNotBlank() }
            if (token != null) return token
            val error = body?.gstr("error_description")?.takeIf { it.isNotBlank() }
                ?: body?.gstr("error")?.takeIf { it.isNotBlank() }
                ?: "VK HTTP ${response.code()}"
            throw IllegalStateException(error)
        }

        /** True, если URL — возврат OAuth на нашу схему или уже содержит token/error. */
        fun isRedirectUrl(url: String?): Boolean {
            val value = url.orEmpty()
            return value.startsWith(REDIRECT_URI, ignoreCase = true) ||
                value.startsWith(REDIRECT_SCHEME, ignoreCase = true) ||
                value.contains("access_token=") ||
                value.contains("error=") ||
                value.contains("cancel=")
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