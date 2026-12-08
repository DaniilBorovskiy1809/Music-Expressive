package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * SoundCloud: сначала NewPipe, затем прямой api-v2.soundcloud.com.
 * Прямой резерв нужен, потому что после изменений SoundCloud NewPipe иногда
 * возвращает пустую выдачу, хотя сам сайт продолжает работать.
 */
class SoundCloudSource : MusicSource {

    override val id: String = "soundcloud"
    override val title: String = "SoundCloud"

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        val newPipe = try {
            NewPipeBridge.searchSoundCloud(query, limit)
        } catch (error: Throwable) {
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "newpipe-tracks",
                status = "error",
                message = SearchDiagnostics.errorText(error),
            )
            emptyList()
        }
        if (newPipe.isNotEmpty()) return@withContext newPipe

        try {
            directSearchTracks(query, limit)
        } catch (error: Throwable) {
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "api-v2",
                status = "error",
                message = SearchDiagnostics.errorText(error),
            )
            emptyList()
        }
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()

            val newPipe = try {
                NewPipeBridge.searchSoundCloudArtists(query, limit)
            } catch (error: Throwable) {
                SearchDiagnostics.record(
                    sourceId = id,
                    sourceTitle = title,
                    stage = "newpipe-artists",
                    status = "error",
                    message = SearchDiagnostics.errorText(error),
                )
                emptyList()
            }

            val direct = try {
                directSearchArtists(query, limit)
            } catch (error: Throwable) {
                SearchDiagnostics.record(
                    sourceId = id,
                    sourceTitle = title,
                    stage = "api-v2-artists",
                    status = "error",
                    message = SearchDiagnostics.errorText(error),
                )
                emptyList()
            }

            (newPipe + direct)
                .distinctBy { it.name.lowercase().trim() }
                .take(limit)
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        NewPipeBridge.searchAlbums(id, query, limit)

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val url = albumKey.substringAfter('|', "").trim()
        if (url.isBlank()) return emptyList()
        return NewPipeBridge.playlistTracks(id, url)
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        if (!url.contains("soundcloud.com/", ignoreCase = true)) return emptyList()
        val resolved = NewPipeBridge.resolvePlayableUrl(NewPipeBridge.PREFIX_SOUNDCLOUD + url) ?: return emptyList()
        return listOf(
            Track(
                id = "sc:${url.hashCode().toUInt()}",
                title = url.substringAfterLast('/').replace('-', ' ').ifBlank { "SoundCloud трек" },
                artist = "SoundCloud",
                playbackUri = resolved,
                sourceId = id,
                sourceName = title,
            ),
        )
    }

    // ------------------------------------------------------------- direct API

    private suspend fun directSearchTracks(query: String, limit: Int): List<Track> {
        val clientId = soundCloudClientId() ?: return emptyList()
        val url = "https://api-v2.soundcloud.com/search/tracks".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("client_id", clientId)
            ?.addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            ?.addQueryParameter("linked_partitioning", "true")
            ?.addQueryParameter("app_locale", "ru")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = Http.bodyString(
            url,
            mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept" to "application/json",
            ),
        )
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val items = root["collection"] as? JsonArray ?: return emptyList()
        val tracks = items.filterIsInstance<JsonObject>().mapNotNull(::parseDirectTrack)
        SearchDiagnostics.record(
            sourceId = id,
            sourceTitle = title,
            stage = "api-v2",
            status = if (tracks.isEmpty()) "empty" else "ok",
            resultCount = tracks.size,
        )
        return tracks
    }

    private suspend fun directSearchArtists(query: String, limit: Int): List<Artist> {
        val clientId = soundCloudClientId() ?: return emptyList()
        val url = "https://api-v2.soundcloud.com/search/users".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("client_id", clientId)
            ?.addQueryParameter("limit", limit.coerceIn(1, 30).toString())
            ?.addQueryParameter("linked_partitioning", "true")
            ?.addQueryParameter("app_locale", "ru")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = Http.bodyString(
            url,
            mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept" to "application/json",
            ),
        )
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val items = root["collection"] as? JsonArray ?: return emptyList()
        val artists = items.filterIsInstance<JsonObject>().mapNotNull { item ->
            val name = item.str("username")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val avatar = item.str("avatar_url")
                ?.replace("-large.", "-t500x500.")
            Artist(
                name = name,
                trackCount = item.long("track_count")?.toInt() ?: 0,
                artworkUri = avatar,
                sourceId = id,
                sourceName = title,
            )
        }
        SearchDiagnostics.record(
            sourceId = id,
            sourceTitle = title,
            stage = "api-v2-artists",
            status = if (artists.isEmpty()) "empty" else "ok",
            resultCount = artists.size,
        )
        return artists
    }

    private fun parseDirectTrack(item: JsonObject): Track? {
        val numericId = item.long("id") ?: return null
        val trackTitle = item.str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (item.bool("streamable") == false) return null
        val permalink = item.str("permalink_url")?.takeIf { it.isNotBlank() } ?: return null
        val user = item["user"] as? JsonObject
        val artist = user?.str("username")?.trim()?.takeIf { it.isNotBlank() } ?: "SoundCloud"
        val artwork = item.str("artwork_url")?.replace("-large.", "-t500x500.")
            ?: user?.str("avatar_url")?.replace("-large.", "-t500x500.")
        return Track(
            id = "sc:$numericId",
            title = trackTitle,
            artist = artist,
            durationMs = item.long("duration"),
            artworkUri = artwork,
            playbackUri = NewPipeBridge.PREFIX_SOUNDCLOUD + permalink,
            sourceId = id,
            sourceName = title,
        )
    }

    private suspend fun soundCloudClientId(): String? {
        val now = System.currentTimeMillis()
        cachedClientId?.let { (id, savedAt) ->
            if (now - savedAt < CLIENT_ID_TTL_MS) return id
        }

        val html = Http.bodyString(
            "https://soundcloud.com/",
            mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept-Language" to "ru,en;q=0.8",
            ),
        )
        val patterns = listOf(
            Regex("client_id=([a-zA-Z0-9]{32})"),
            Regex("\"client_id\"\\s*:\\s*\"([a-zA-Z0-9]{32})\""),
            Regex("clientId\\s*:\\s*\"([a-zA-Z0-9]{32})\""),
        )
        val found = patterns.firstNotNullOfOrNull { regex ->
            regex.find(html)?.groupValues?.getOrNull(1)
        }
        if (found != null) {
            cachedClientId = found to now
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "client_id",
                status = "ok",
                message = "получен из soundcloud.com",
            )
        } else {
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "client_id",
                status = "error",
                message = "client_id не найден на soundcloud.com (${html.length} символов)",
            )
        }
        return found
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private companion object {
        const val CLIENT_ID_TTL_MS = 30 * 60 * 1000L

        @Volatile
        var cachedClientId: Pair<String, Long>? = null
    }
}
