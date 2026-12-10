package com.expressive.music.data.source

import com.expressive.music.data.net.Http
import com.expressive.music.data.net.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class EclipseAddonAccessResponse(
    val token: String? = null,
    val expiresIn: Long? = null,
    val expiresAt: Long? = null,
)

/**
 * Клиент режима **Eclipse-Only Addon Access**.
 *
 * Защищённый аддон принимает только запросы с заголовком `X-Eclipse-Access`.
 * Токен выпускает сервер Eclipse и подписывает его ключом Ed25519, которого у
 * клиента нет. Нам нужно лишь обменять токен аккаунта Eclipse на короткоживущий
 * токен конкретного аддона:
 *
 * ```
 * POST https://api.eclipsemusic.app/api/addon-access/token?addon=<id>
 * Authorization: Bearer <eclipse account token>
 * ```
 *
 * Ответ: `{ "token": "ea1...", "expiresIn": 300, "expiresAt": <unix sec> }`.
 */
object EclipseAddonAccess {

    const val TOKEN_ENDPOINT = "https://api.eclipsemusic.app/api/addon-access/token"

    /** Обновляем заранее, чтобы не отправить аддону токен, истекающий в полёте. */
    private const val REFRESH_MARGIN_SECONDS = 30L
    private const val FALLBACK_TTL_SECONDS = 240L

    private data class CachedToken(val token: String, val expiresAtSeconds: Long)

    private val cache = ConcurrentHashMap<String, CachedToken>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(addonId: String): Mutex =
        locks.computeIfAbsent(addonId) { Mutex() }

    /** Возвращает валидный токен доступа для аддона или `null`, если аккаунт не задан. */
    suspend fun tokenFor(addonId: String, accountToken: String?, forceRefresh: Boolean = false): String? {
        val account = accountToken?.trim()?.removePrefix("Bearer ")?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null
        val id = addonId.trim()
        if (id.isBlank()) return null

        val now = nowSeconds()
        if (!forceRefresh) {
            cache[id]?.let { cached ->
                if (cached.expiresAtSeconds - now > REFRESH_MARGIN_SECONDS) return cached.token
            }
        }

        return lockFor(id).withLock {
            // Пока ждали мьютекс, токен мог обновиться другим запросом.
            if (!forceRefresh) {
                val freshNow = nowSeconds()
                cache[id]?.let { cached ->
                    if (cached.expiresAtSeconds - freshNow > REFRESH_MARGIN_SECONDS) return@withLock cached.token
                }
            }
            val fetched = fetchToken(id, account) ?: return@withLock null
            cache[id] = fetched
            fetched.token
        }
    }

    fun cachedToken(addonId: String): String? {
        val cached = cache[addonId] ?: return null
        return cached.token.takeIf { cached.expiresAtSeconds - nowSeconds() > 0 }
    }

    fun invalidate(addonId: String) {
        cache.remove(addonId)
    }

    fun clearAll() {
        cache.clear()
    }

    private suspend fun fetchToken(
        addonId: String,
        accountToken: String,
    ): CachedToken? = withContext(Dispatchers.IO) {
        val url = "$TOKEN_ENDPOINT?addon=${java.net.URLEncoder.encode(addonId, "UTF-8")}"
        val body = ByteArray(0).toRequestBody(null)
        val headers = mapOf(
            "Authorization" to if (accountToken.startsWith("Bearer ", ignoreCase = true)) {
                accountToken
            } else {
                "Bearer $accountToken"
            },
            "Accept" to "*/*",
            "Origin" to "https://eclipsemusic.app",
            "Referer" to "https://eclipsemusic.app/",
        )
        val response = NetworkModule.raw.post(url, body, headers)
        val raw = response.body()?.string().orEmpty()
        if (!response.isSuccessful) {
            val code = response.code()
            val detail = raw.trim().take(200).takeIf { it.isNotEmpty() }
            val message = when (code) {
                401, 403 -> "Токен аккаунта Eclipse недействителен или истёк. Обновите его в настройках"
                else -> "Eclipse не выдал токен доступа для «$addonId» (HTTP $code)"
            }
            throw java.io.IOException(if (detail == null) message else "$message: $detail")
        }
        val parsed = runCatching {
            Http.json.decodeFromString<EclipseAddonAccessResponse>(raw)
        }.getOrNull() ?: throw java.io.IOException("Eclipse вернул некорректный ответ при выдаче токена доступа")

        val token = parsed.token?.trim()?.takeIf { it.isNotBlank() }
            ?: throw java.io.IOException("Eclipse не вернул X-Eclipse-Access для «$addonId»")

        val now = nowSeconds()
        val expiresAt = parsed.expiresAt
        val expiresIn = parsed.expiresIn
        val expires = when {
            // На всякий случай принимаем и миллисекунды.
            expiresAt != null && expiresAt > 0 ->
                if (expiresAt > 10_000_000_000L) expiresAt / 1000 else expiresAt
            expiresIn != null && expiresIn > 0 -> now + expiresIn
            else -> now + FALLBACK_TTL_SECONDS
        }
        if (expires <= now) {
            throw java.io.IOException("Срок действия токена Eclipse уже истёк")
        }
        CachedToken(token = token, expiresAtSeconds = expires)
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000L
}
