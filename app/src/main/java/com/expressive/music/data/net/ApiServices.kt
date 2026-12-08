package com.expressive.music.data.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

/** Типизированные Retrofit-сервисы. */

interface ITunesApi {
    @GET("search")
    suspend fun search(
        @Query("term") term: String,
        @Query("media") media: String = "music",
        @Query("entity") entity: String = "song",
        @Query("limit") limit: Int = 25,
    ): JsonObject

    @GET("lookup")
    suspend fun lookup(
        @Query("id") id: String,
        @Query("entity") entity: String = "song",
        @Query("limit") limit: Int = 200,
    ): JsonObject
}

interface DeezerApi {
    @GET("search/track")
    suspend fun searchTracks(
        @Query("q") query: String,
        @Query("limit") limit: Int = 25,
    ): JsonObject

    @GET("search/album")
    suspend fun searchAlbums(
        @Query("q") query: String,
        @Query("limit") limit: Int = 25,
    ): JsonObject

    @GET("album/{id}")
    suspend fun album(@Path("id") id: String): JsonObject

    @GET("album/{id}/tracks")
    suspend fun albumTracks(
        @Path("id") id: String,
        @Query("limit") limit: Int = 200,
    ): JsonObject

    @GET("track/{id}")
    suspend fun track(@Path("id") id: String): JsonObject

    @POST
    suspend fun post(
        @Url url: String,
        @Body body: JsonObject,
        @HeaderMap headers: Map<String, String>,
    ): Response<JsonObject>
}

interface VkApi {
    @GET("method/audio.search")
    suspend fun search(
        @Query("q") query: String,
        @Query("search_own") searchOwn: Int = 1,
        @Query("performer_only") performerOnly: Int = 0,
        @Query("count") count: Int,
        @Query("access_token") token: String,
        @Query("v") version: String = "5.199",
    ): JsonObject

    @GET("method/audio.getById")
    suspend fun byId(
        @Query("audios") audios: String,
        @Query("access_token") token: String,
        @Query("v") version: String = "5.199",
    ): JsonObject

    @GET("method/audio.get")
    suspend fun audios(
        @Query("owner_id") ownerId: Long,
        @Query("album_id") albumId: Long,
        @Query("count") count: Int = 200,
        @Query("access_token") token: String,
        @Query("v") version: String = "5.199",
    ): JsonObject

    @GET("method/auth.getAnonymToken")
    suspend fun anonymToken(
        @Query("client_id") clientId: String,
        @Query("client_secret") clientSecret: String,
        @Query("device_id") deviceId: String,
        @Query("v") version: String = "5.199",
    ): JsonObject

    @FormUrlEncoded
    @POST("method/auth.getAutologinCredentials")
    suspend fun autologinCredentials(
        @Field("silent_tokens") silentToken: String,
        @Field("uuid") uuid: String? = null,
        @Field("access_token") accessToken: String,
        @Field("v") version: String = "5.199",
    ): Response<JsonObject>
}

interface VkOAuthApi {
    @FormUrlEncoded
    @POST("access_token")
    suspend fun exchangeCode(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("redirect_uri") redirectUri: String,
        @Field("code") code: String,
    ): Response<JsonObject>
}

interface LrclibApiService {
    @GET("api/get")
    suspend fun get(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("album_name") albumName: String? = null,
        @Query("duration") durationSeconds: Long? = null,
    ): JsonObject

    @GET("api/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("limit") limit: Int = 8,
    ): JsonArray
}

interface LyricsOvhApi {
    @GET("v1/{artist}/{title}")
    suspend fun get(
        @Path("artist") artist: String,
        @Path("title") title: String,
    ): JsonObject
}

interface AudiusApi {
    @GET("v1/tracks/search")
    suspend fun searchTracks(
        @Query("query") query: String,
        @Query("app_name") appName: String = "ExpressiveMusic",
    ): JsonObject

    @GET("v1/playlists/search")
    suspend fun searchPlaylists(
        @Query("query") query: String,
        @Query("app_name") appName: String = "ExpressiveMusic",
    ): JsonObject

    @GET("v1/playlists/{id}/tracks")
    suspend fun playlistTracks(
        @Path("id") id: String,
        @Query("app_name") appName: String = "ExpressiveMusic",
    ): JsonObject
}

interface ArchiveApi {
    @GET("advancedsearch.php")
    suspend fun search(
        @Query("q") query: String,
        @Query("fl[]") fields: List<String>,
        @Query("sort[]") sort: List<String>,
        @Query("rows") rows: Int,
        @Query("page") page: Int = 1,
        @Query("output") output: String = "json",
    ): JsonObject

    @GET("metadata/{identifier}")
    suspend fun metadata(@Path("identifier") identifier: String): JsonObject
}

interface YandexLyricsApiService {
    @GET("tracks/{trackId}/lyrics")
    suspend fun lyrics(
        @Path("trackId") trackId: String,
        @HeaderMap headers: Map<String, String>,
    ): JsonObject
}

object ApiServices {
    val itunes: ITunesApi by lazy { NetworkModule.create("https://itunes.apple.com/").create(ITunesApi::class.java) }
    val deezer: DeezerApi by lazy { NetworkModule.create("https://api.deezer.com/").create(DeezerApi::class.java) }
    val vk: VkApi by lazy { NetworkModule.create("https://api.vk.com/").create(VkApi::class.java) }
    val vkOAuth: VkOAuthApi by lazy { NetworkModule.create("https://oauth.vk.com/").create(VkOAuthApi::class.java) }
    val audius: AudiusApi by lazy {
        NetworkModule.create("https://discoveryprovider.audius.co/").create(AudiusApi::class.java)
    }
    val archive: ArchiveApi by lazy { NetworkModule.create("https://archive.org/").create(ArchiveApi::class.java) }
    val lrclib: LrclibApiService by lazy { NetworkModule.create("https://lrclib.net/").create(LrclibApiService::class.java) }
    val lyricsOvh: LyricsOvhApi by lazy { NetworkModule.create("https://api.lyrics.ovh/").create(LyricsOvhApi::class.java) }
    val yandexLyrics: YandexLyricsApiService by lazy {
        NetworkModule.create("https://api.music.yandex.net/").create(YandexLyricsApiService::class.java)
    }
}