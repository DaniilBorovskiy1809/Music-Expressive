package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.IOException

@Serializable
data class EclipseMobileUser(
    val id: String = "",
    val email: String = "",
    val name: String? = null,
    val image: String? = null,
)

@Serializable
private data class EclipseLoginRequest(
    val email: String,
    val password: String,
)

@Serializable
private data class EclipseRegisterRequest(
    val email: String,
    val password: String,
    val name: String,
)

@Serializable
private data class EclipseAuthResponse(
    val success: Boolean = false,
    val token: String? = null,
    val user: EclipseMobileUser? = null,
    val error: String? = null,
)

data class EclipseAuthSession(
    val token: String,
    val user: EclipseMobileUser,
)

/** Данные из `debridmusic://auth/callback` после входа через Discord/Google. */
data class EclipseOAuthCallback(
    val token: String,
    val userId: String,
    val email: String,
    val name: String? = null,
    val image: String? = null,
)

enum class EclipseOAuthProvider(val path: String) {
    DISCORD("discord"),
    GOOGLE("google"),
}

/**
 * Нативная авторизация в аккаунт Eclipse.
 *
 * Повторяет контракт официального приложения Eclipse:
 * - `POST /api/auth/mobile/login` (`{ email, password }`) → `{ success, token, user, error }`
 * - `POST /api/auth/mobile/signup` (`{ email, password, name }`)
 * - `GET  /api/auth/mobile/verify` с `Authorization: Bearer <token>`
 * - OAuth Discord/Google открывается в браузере, возврат — на
 *   `debridmusic://auth/callback?token=…&userId=…&email=…`.
 *
 * Благодаря этому пользователю не нужно вручную вытаскивать `eclipse_token`
 * из localStorage: приложение само получает и проверяет токен аккаунта.
 */
object EclipseAuth {

    const val API_BASE = "https://api.eclipsemusic.app/api"
    private const val USER_AGENT = "EclipseAndroid/1.0"

    private val jsonHeaders = mapOf(
        "Accept" to "application/json",
        "User-Agent" to USER_AGENT,
    )

    fun oauthUrl(provider: EclipseOAuthProvider): String =
        "$API_BASE/auth/mobile/${provider.path}"

    suspend fun login(email: String, password: String): EclipseAuthSession {
        val body = Http.json.encodeToString(
            EclipseLoginRequest(email = email.trim(), password = password),
        )
        return authenticate("auth/mobile/login", body)
    }

    suspend fun register(name: String, email: String, password: String): EclipseAuthSession {
        val body = Http.json.encodeToString(
            EclipseRegisterRequest(
                email = email.trim(),
                password = password,
                name = name.trim(),
            ),
        )
        return authenticate("auth/mobile/signup", body)
    }

    private suspend fun authenticate(path: String, jsonBody: String): EclipseAuthSession =
        withContext(Dispatchers.IO) {
            val (code, text) = Http.postJson("$API_BASE/$path", jsonBody, jsonHeaders)
            val parsed = runCatching {
                Http.json.decodeFromString<EclipseAuthResponse>(text)
            }.getOrNull()

            if (parsed?.success == true) {
                val token = parsed.token?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IOException("Eclipse не вернул токен входа")
                return@withContext EclipseAuthSession(
                    token = token,
                    user = parsed.user ?: EclipseMobileUser(),
                )
            }

            val message = parsed?.error?.takeIf { it.isNotBlank() }
                ?: if (code in 200..299) {
                    "Eclipse отклонил вход"
                } else {
                    "Не удалось войти в Eclipse (HTTP $code)"
                }
            throw IOException(message)
        }

    /** Проверяет токен аккаунта Eclipse и при необходимости возвращает обновлённый. */
    suspend fun verify(token: String): EclipseAuthSession = withContext(Dispatchers.IO) {
        val cleanToken = token.trim().removePrefix("Bearer ").trim()
        if (cleanToken.isBlank()) throw IOException("Пустой токен аккаунта Eclipse")

        val text = try {
            Http.bodyString(
                "$API_BASE/auth/mobile/verify",
                jsonHeaders + mapOf("Authorization" to "Bearer $cleanToken"),
            )
        } catch (error: IOException) {
            throw IOException("Сессия Eclipse недействительна или истекла", error)
        }

        val parsed = runCatching {
            Http.json.decodeFromString<EclipseAuthResponse>(text)
        }.getOrNull() ?: throw IOException("Eclipse вернул некорректный ответ при проверке входа")

        if (!parsed.success) {
            throw IOException(parsed.error?.takeIf { it.isNotBlank() } ?: "Сессия Eclipse недействительна")
        }

        EclipseAuthSession(
            token = parsed.token?.trim()?.takeIf { it.isNotEmpty() } ?: cleanToken,
            user = parsed.user ?: EclipseMobileUser(),
        )
    }

    fun isOAuthCallback(uri: Uri): Boolean =
        uri.scheme.equals("debridmusic", ignoreCase = true) &&
            uri.host.equals("auth", ignoreCase = true) &&
            uri.path.orEmpty().startsWith("/callback")

    fun parseCallback(uri: Uri): EclipseOAuthCallback? {
        if (!isOAuthCallback(uri)) return null
        val token = uri.getQueryParameter("token")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val userId = uri.getQueryParameter("userId")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val email = uri.getQueryParameter("email")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return EclipseOAuthCallback(
            token = token,
            userId = userId,
            email = email,
            name = uri.getQueryParameter("name")?.trim()?.takeIf { it.isNotEmpty() },
            image = uri.getQueryParameter("image")?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}
