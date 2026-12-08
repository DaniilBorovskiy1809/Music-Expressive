package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.expressive.music.data.net.gstrings
import com.google.gson.JsonObject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Internet Archive — миллионы отданной музыки в открытом доступе
 * (концерты, CC-релизы, исторические записи). REST — Retrofit2 + Gson.
 */
class ArchiveSource : MusicSource {

    override val id: String = "archive"
    override val title: String = "Архив"

    private val playableFormats = setOf(
        "vbr mp3", "mp3", "mpeg audio", "ogg", "ogg vorbis", "vorbis", "flac", "128kbps", "64kbps",
    )

    private val audioExtensions = setOf("mp3", "m4a", "ogg", "oga", "opus", "flac", "wav")

    override suspend fun search(query: String, limit: Int): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val docs = searchDocs(q, rows = 8)
        if (docs.isEmpty()) return emptyList()

        return coroutineScope {
            docs.take(6).map { doc ->
                async {
                    val identifier = doc.gstr("identifier") ?: return@async emptyList()
                    tracksForItem(
                        identifier = identifier,
                        fallbackTitle = doc.gstrings("title").firstOrNull(),
                        fallbackArtist = doc.gstrings("creator").joinToString(", ").ifBlank { null },
                        fallbackYear = doc.gstr("year"),
                        maxTracks = 6,
                    )
                }
            }.awaitAll().flatten().take(limit)
        }
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return searchDocs(q, limit.coerceIn(1, 30)).mapNotNull { doc ->
            val identifier = doc.gstr("identifier") ?: return@mapNotNull null
            val title = doc.gstrings("title").firstOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: identifier
            Album(
                key = "archive|$identifier",
                title = title,
                artist = doc.gstrings("creator").joinToString(", ")
                    .ifBlank { "Internet Archive" },
                artworkUri = "https://archive.org/services/img/$identifier",
                year = doc.gstr("year")?.toIntOrNull(),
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

    private suspend fun searchDocs(query: String, rows: Int): List<JsonObject> {
        val root = runCatching {
            ApiServices.archive.search(
                query = "mediatype:(audio) AND ($query)",
                fields = listOf("identifier", "title", "creator", "year"),
                sort = listOf("downloads desc"),
                rows = rows,
            )
        }.getOrNull() ?: return emptyList()
        return root.gobj("response")?.garr("docs")?.gobjects().orEmpty()
    }

    private suspend fun tracksForItem(
        identifier: String,
        fallbackTitle: String?,
        fallbackArtist: String?,
        fallbackYear: String?,
        maxTracks: Int,
        forceAlbum: Boolean = false,
    ): List<Track> {
        val root = runCatching { ApiServices.archive.metadata(identifier) }.getOrNull()
            ?: return emptyList()
        val info = root.gobj("metadata") ?: JsonObject()
        val files = root.garr("files")?.gobjects().orEmpty()
        val title = info.gstrings("title").firstOrNull() ?: fallbackTitle ?: identifier
        val artist = info.gstrings("creator").joinToString(", ")
            .ifBlank { fallbackArtist ?: "Internet Archive" }
        val year = info.gstrings("year").firstOrNull() ?: fallbackYear
        val artwork = "https://archive.org/services/img/$identifier"
        val isSingle = files.size <= 1 && !forceAlbum

        return files.asSequence()
            .filter { file ->
                val format = file.gstr("format").orEmpty().lowercase()
                val name = file.gstr("name").orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase()
                (playableFormats.any { format.contains(it) } || ext in audioExtensions) &&
                    ext !in setOf("jpg", "png", "gif", "zip", "gz", "xml", "json", "txt", "pdf")
            }
            .mapNotNull { file ->
                val name = file.gstr("name") ?: return@mapNotNull null
                val streamUrl = "https://archive.org/download/$identifier/" +
                    java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                val trackTitle = file.gstr("title") ?: title
                val durationMs = file.gstr("length")?.let { raw ->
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
                    trackNumber = file.gstr("track")?.takeWhile { it.isDigit() }?.toIntOrNull(),
                    year = year,
                )
            }
            .take(maxTracks)
            .toList()
    }
}