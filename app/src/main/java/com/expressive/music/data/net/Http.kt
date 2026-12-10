package com.expressive.music.data.net

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Единый HTTP-клиент и JSON-конфиг приложения. */
object Http {
    const val USER_AGENT =
        "ExpressiveMusic/1.0 (Android; open music client; +https://github.com/)"

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", USER_AGENT)
                }
                if (original.header("Accept") == null) {
                    builder.header("Accept", "*/*")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    /** Клиент для скачивания аудиофайлов: без 90-секундного callTimeout и с браузерным User-Agent. */
    val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", BROWSER_USER_AGENT)
                }
                if (original.header("Accept") == null) {
                    builder.header("Accept", "*/*")
                }
                if (original.header("Accept-Encoding") == null) {
                    builder.header("Accept-Encoding", "identity")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    suspend fun newCall(request: Request): Response = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }
        })
    }

    suspend fun bodyString(url: String, headers: Map<String, String> = emptyMap()): String {
        val response = NetworkModule.raw.get(url, headers)
        if (!response.isSuccessful) throw IOException("HTTP ${response.code()} для $url")
        val body = response.body() ?: throw IOException("Пустой ответ от $url")
        return body.use { it.string() }
    }

    /** POST с повторяющимися полями формы (например, `track-ids` у Яндекс Музыки). */
    suspend fun postForm(
        url: String,
        fields: List<Pair<String, String>>,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val form = FormBody.Builder().apply {
            fields.forEach { (key, value) -> add(key, value) }
        }.build()
        val response = NetworkModule.raw.post(url, form, headers)
        return response.code() to (response.body()?.use { it.string() }.orEmpty())
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val body = jsonBody.toRequestBody("application/json".toMediaType())
        val response = NetworkModule.raw.post(url, body, headers)
        return response.code() to (response.body()?.use { it.string() }.orEmpty())
    }

    /** Читает максимум [maxBytes] — важно для больших HTML-страниц. */
    suspend fun bodyLimited(url: String, maxBytes: Long = 2L * 1024 * 1024): String {
        val response = NetworkModule.raw.get(url)
        if (!response.isSuccessful) throw IOException("HTTP ${response.code()} для $url")
        val body = response.body() ?: throw IOException("Пустой ответ от $url")
        return body.use {
            val source = it.source()
            val buffer = okio.Buffer()
            source.request(maxBytes + 1)
            buffer.write(source.buffer, minOf(maxBytes, source.buffer.size))
            buffer.readUtf8()
        }
    }

    suspend fun bytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val response = NetworkModule.raw.get(url, headers)
        if (!response.isSuccessful) throw IOException("HTTP ${response.code()} для $url")
        return response.body()?.use { it.bytes() } ?: throw IOException("Пустой ответ от $url")
    }

    fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
}
