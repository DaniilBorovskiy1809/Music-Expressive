package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.util.int
import com.expressive.music.util.str
import com.expressive.music.util.strList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Internet Archive — миллионы отданной музыки в открытом доступе
 * (концерты, CC-релизы, исторические записи).
 */
class ArchiveSource : MusicSource {

    override val id: String = "archive"
    override val title: String = "Архив"

    private val playableFormats = setOf(
        "vbr mp3", "mp3", "mpeg audio", "ogg", "ogg vorbis", "vorbis", "flac", "128kbps", "64kbps",
    )

    private val audioExtensions = setOf("mp3", "m4a", "ogg", "oga", "opus", "flac", "wav")

    @Serializable
    private data class SearchResponse(val response: ResponseBody? = null)

    @Serializable
    private data class ResponseBody(val docs: List<JsonObject> = emptyList())

    @Serializable
    private data class MetadataResponse(
        val metadata: JsonObject? = null,
        val files: List<JsonObject> = emptyList(),
    )

    override suspend fun search(query: String, limit: Int): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val searchUrl = "https://archive.org/advancedsearch.php".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q", "mediatype:(audio) AND ($q)")
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("fl[]", "year")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", "8")
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()
            .toString()

        val docs = runCatching {
            Http.json.decodeFromString<SearchResponse>(Http.bodyString(searchUrl)).response?.docs
        }.getOrNull().orEmpty()
        if (docs.isEmpty()) return emptyList()

        return coroutineScope {
            docs.take(6).map { doc ->
                async {
                    val identifier = doc.str("identifier") ?: return@async emptyList()
                    tracksForItem(
                        identifier = identifier,
                        fallbackTitle = doc.strList("title").firstOrNull(),
                        fallbackArtist = doc.strList("creator").joinToString(", ").ifBlank { null },
                        fallbackYear = doc.str("year"),
                        maxTracks = 6,
                    )
                }
            }.awaitAll().flatten().take(limit)
        }
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = "https://archive.org/advancedsearch.php".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q", "mediatype:(audio) AND ($q)")
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("fl[]", "year")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", limit.coerceIn(1, 30).toString())
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()
            .toString()

        val docs = runCatching {
            Http.json.decodeFromString<SearchResponse>(Http.bodyString(url)).response?.docs
        }.getOrNull().orEmpty()

        return docs.mapNotNull { doc ->
            val identifier = doc.str("identifier") ?: return@mapNotNull null
            val title = doc.strList("title").firstOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: identifier
            Album(
                key = "archive|$identifier",
                title = title,
                artist = doc.strList("creator").joinToString(", ")
                    .ifBlank { "Internet Archive" },
                artworkUri = "https://archive.org/services/img/$identifier",
                year = doc.str("year")?.toIntOrNull(),
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val identifier = albumKey.substringAfter('|', albumKey).trim()
        if (identifier.isBlank()) return emptyList()
        return tracksForItem(
            identifier = identifier,
            fallbackTitle = null,
            fallbackArtist = null,
            fallbackYear = null,
            maxTracks = 200,
            forceAlbum = true,
        )
    }

    private suspend fun tracksForItem(
        identifier: String,
        fallbackTitle: String?,
        fallbackArtist: String?,
        fallbackYear: String?,
        maxTracks: Int,
        forceAlbum: Boolean = false,
    ): List<Track> {
        val metadataUrl = "https://archive.org/metadata/$identifier"
        val meta = runCatching {
            Http.json.decodeFromString<MetadataResponse>(Http.bodyString(metadataUrl))
        }.getOrNull() ?: return emptyList()

        val info: JsonObject = meta.metadata ?: JsonObject(emptyMap())
        val title = info.strList("title").firstOrNull() ?: fallbackTitle ?: identifier
        val artist = info.strList("creator").joinToString(", ").ifBlank { fallbackArtist ?: "Internet Archive" }
        val year = info.strList("year").firstOrNull() ?: fallbackYear
        val artwork = "https://archive.org/services/img/$identifier"
        val isSingle = meta.files.size <= 1 && !forceAlbum

        return meta.files.asSequence()
            .filter { file ->
                val format = file.str("format").orEmpty().lowercase()
                val name = file.str("name").orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase()
                (playableFormats.any { format.contains(it) } || ext in audioExtensions) &&
                    ext !in setOf("jpg", "png", "gif", "zip", "gz", "xml", "json", "txt", "pdf")
            }
            .mapNotNull { file ->
                val name = file.str("name") ?: return@mapNotNull null
                val streamUrl = "https://archive.org/download".toHttpUrlOrNull()!!
                    .newBuilder().addPathSegment(identifier).addPathSegment(name).build().toString()
                val trackTitle = file.str("title")
                    ?: title
                val durationMs = file.str("length")?.let { raw ->
                    val seconds = raw.substringBefore('.').toDoubleOrNull()
                    seconds?.let { (it * 1000).toLong() }
                }
                Track(
                    id = "archive:$identifier/$name",
                    title = trackTitle,
                    artist = artist,
                    album = if (isSingle) null else title,
                    albumKey = if (isSingle) null else "archive|$identifier",
                    durationMs = durationMs,
                    artworkUri = artwork,
                    playbackUri = streamUrl,
                    sourceId = id,
                    sourceName = this.title,
                    trackNumber = file.str("track")?.takeWhile { it.isDigit() }?.toIntOrNull(),
                    year = year,
                )
            }
            .take(maxTracks)
            .toList()
    }
}
