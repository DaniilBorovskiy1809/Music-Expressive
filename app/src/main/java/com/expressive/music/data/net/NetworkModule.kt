package com.expressive.music.data.net

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * Единая сетевая конфигурация приложения.
 *
 * Все REST-запросы идут через Retrofit, а потоковые/скачиваемые ответы
 * (Media3 DataSource, докачка APK) остаются на OkHttp — это транспорт,
 * а не API-слой.
 */
object NetworkModule {

    val gson: Gson = GsonBuilder()
        .setLenient()
        .create()

    /** Низкоуровневый Retrofit-сервис для динамических URL без DTO. */
    interface RawApi {
        @GET
        suspend fun get(
            @Url url: String,
            @HeaderMap headers: Map<String, String> = emptyMap(),
        ): Response<ResponseBody>

        @POST
        suspend fun post(
            @Url url: String,
            @Body body: RequestBody,
            @HeaderMap headers: Map<String, String> = emptyMap(),
        ): Response<ResponseBody>
    }

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl("https://localhost/")
            .client(Http.client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    val raw: RawApi by lazy { retrofit.create(RawApi::class.java) }

    /** Отдельный Retrofit для API с фиксированным базовым URL. */
    fun create(baseUrl: String): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl.trimEnd('/') + "/")
        .client(Http.client)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()

    internal suspend fun rawString(url: String, headers: Map<String, String> = emptyMap()): String {
        val response = raw.get(url, headers)
        if (!response.isSuccessful) {
            throw java.io.IOException("HTTP ${response.code()} для $url")
        }
        return response.body()?.string() ?: throw java.io.IOException("Пустой ответ от $url")
    }
}