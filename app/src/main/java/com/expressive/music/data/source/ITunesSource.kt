package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonObject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Открытый поисковый индекс iTunes: метаданные всего каталога, обложки
 * и официальные 30-секундные превью для прослушивания.
 */
class ITunesSource : MusicSource {

    override val id: String = "itunes"
    override val title: String = "iTunes"

    override suspend fun search(query: String, limit: Int): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val root = runCatching {
            ApiServices.itunes.search(
                term = q,
                entity = "song",
                limit = limit.coerceIn(1, 50),
            )
        }.getOrNull() ?: return emptyList()
        return root.garr("results")?.gobjects().orEmpty().mapNotNull(::parseTrack)
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val root = runCatching {
            ApiServices.itunes.search(
                term = q,
                entity = "album",
                limit = limit.coerceIn(1, 50),
            )
        }.getOrNull() ?: return emptyList()
        return root.garr("results")?.gobjects().orEmpty().mapNotNull { item ->
            parseAlbum(item)
        }
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val root = runCatching {
            ApiServices.itunes.search(
                term = q,
                entity = "musicArtist",
                limit = limit.coerceIn(1, 50),
            )
        }.getOrNull() ?: return emptyList()
        return root.garr("results")?.gobjects().orEmpty().mapNotNull { item ->
            val artistId = item.glong("artistId") ?: return@mapNotNull null
            val name = item.gstr("artistName")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            Artist(
                name = name,
                sourceId = id,
                sourceName = title,
                id = artistId.toString(),
            )
        }
    }

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? {
        val idValue = artistId.trim().takeIf { it.isNotBlank() } ?: return null
        return coroutineScope {
            val songsTask = async {
                runCatching {
                    ApiServices.itunes.lookup(id = idValue, entity = "song", limit = 200)
                }.getOrNull()
            }
            val albumsTask = async {
                runCatching {
                    ApiServices.itunes.lookup(id = idValue, entity = "album", limit = 100)
                }.getOrNull()
            }
            val songsRoot = songsTask.await()
            val albumsRoot = albumsTask.await()
            val tracks = songsRoot?.garr("results")?.gobjects().orEmpty()
                .filter { it.gstr("wrapperType") == "track" || it.gstr("kind") == "song" }
                .mapNotNull(::parseTrack)
            val albums = albumsRoot?.garr("results")?.gobjects().orEmpty()
                .filter { it.gstr("wrapperType") == "collection" || it.gstr("collectionType") == "Album" }
                .mapNotNull(::parseAlbum)
            if (tracks.isEmpty() && albums.isEmpty()) return@coroutineScope null
            ArtistCatalog(
                name = tracks.firstOrNull()?.artist ?: albums.firstOrNull()?.artist,
                artworkUri = tracks.firstNotNullOfOrNull { it.artworkUri }
                    ?: albums.firstNotNullOfOrNull { it.artworkUri },
                tracks = tracks,
                albums = albums,
            )
        }
    }

    private fun parseAlbum(item: JsonObject): Album? {
        val collectionId = item.glong("collectionId") ?: return null
        val title = item.gstr("collectionName")?.takeIf { it.isNotBlank() }
            ?: return null
        return Album(
            key = "itunes|$collectionId",
            title = title,
            artist = item.gstr("artistName").orEmpty(),
            artworkUri = item.gstr("artworkUrl100")?.replace("100x100bb", "600x600bb"),
            trackCount = item.glong("trackCount")?.toInt() ?: 0,
            year = item.gstr("releaseDate")?.take(4)?.toIntOrNull(),
            sourceId = id,
            sourceName = this.title,
        )
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val collectionId = albumKey.substringAfter('|', albumKey).trim()
        if (collectionId.isBlank()) return emptyList()
        val root = runCatching {
            ApiServices.itunes.lookup(id = collectionId, entity = "song", limit = 200)
        }.getOrNull() ?: return emptyList()
        return root.garr("results")?.gobjects().orEmpty()
            .filter { it.gstr("wrapperType") == "track" || it.gstr("kind") == "song" }
            .mapNotNull(::parseTrack)
            .sortedBy { it.trackNumber ?: Int.MAX_VALUE }
    }

    private fun parseTrack(item: JsonObject): Track? {
        val preview = item.gstr("previewUrl") ?: return null
        val artwork = item.gstr("artworkUrl100")?.replace("100x100bb", "600x600bb")
        val collectionId = item.glong("collectionId")
        return Track(
            id = "itunes:${item.glong("trackId") ?: preview.hashCode()}",
            title = item.gstr("trackName") ?: return null,
            artist = item.gstr("artistName").orEmpty(),
            album = item.gstr("collectionName"),
            albumKey = collectionId?.let { "itunes|$it" },
            durationMs = item.glong("trackTimeMillis")?.coerceAtMost(30_000) ?: 30_000,
            artworkUri = artwork,
            playbackUri = preview,
            sourceId = id,
            sourceName = this@ITunesSource.title,
            trackNumber = item.gstr("trackNumber")?.toIntOrNull(),
            year = item.gstr("releaseDate")?.take(4),
            artistId = item.glong("artistId")?.toString(),
        )
    }
}