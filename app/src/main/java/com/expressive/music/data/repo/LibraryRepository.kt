package com.expressive.music.data.repo

import android.content.Context
import android.net.Uri
import com.expressive.music.data.db.FavoriteEntity
import com.expressive.music.data.db.MusicDatabase
import com.expressive.music.data.db.PlaylistTrackCrossRef
import com.expressive.music.data.db.PlaylistEntity
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Playlist
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.Mappers.toDomain
import com.expressive.music.data.repo.Mappers.toEntity
import com.expressive.music.data.source.DeezerSource
import com.expressive.music.data.source.EclipsePluginProtocol
import com.expressive.music.data.source.EclipsePluginSource
import com.expressive.music.data.source.LocalSource
import com.expressive.music.data.source.MonochromeTidalSource
import com.expressive.music.data.source.NewPipeBridge
import com.expressive.music.data.source.YandexMusicSource
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Медиатека: локальные файлы (MediaStore) + треки, сохранённые из интернета,
 * плейлисты, избранное, альбомы и артисты.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepository(
    private val db: MusicDatabase,
    private val local: LocalSource,
    private val covers: CoverStore,
    private val context: Context,
) {

    /** Проверяет, что офлайн-файл ещё существует и доступен для чтения. */
    fun isLocalUriPlayable(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return false
        return runCatching {
            when {
                uri.startsWith("file:") -> {
                    val path = Uri.parse(uri).path ?: return false
                    File(path).exists()
                }
                uri.startsWith("content:") -> {
                    val parsed = Uri.parse(uri)
                    runCatching {
                        context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true }
                            ?: context.contentResolver.openFileDescriptor(parsed, "r")?.use { true }
                            ?: context.contentResolver.openInputStream(parsed)?.use { true }
                            ?: false
                    }.getOrDefault(false)
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    /** Всё, что слушаем: файлы устройства + сохранённые и скачанные треки. */
    suspend fun allTracks(): List<Track> {
        val localTracks = local.all()
        val localIds = localTracks.map { it.id }.toSet()
        val allDownloads = db.downloads().completed()
        val downloadedById = allDownloads.associateBy { it.trackId }

        val saved = db.savedTracks().getAll()
            .filterNot { it.id in localIds }
            .map { entity ->
                val domain = entity.toDomain()
                val dl = downloadedById[domain.id]
                if (dl != null && isLocalUriPlayable(dl.localUri)) {
                    domain.copy(playbackUri = dl.localUri.orEmpty(), isLocal = true)
                } else {
                    domain.withRecoveredPlayback()
                }
            }
        val savedIds = saved.map { it.id }.toSet()

        val downloadOnly = allDownloads
            .filterNot { it.trackId in localIds || it.trackId in savedIds }
            .mapNotNull { dl ->
                val localPlayable = isLocalUriPlayable(dl.localUri)
                val track = Track(
                    id = dl.trackId,
                    title = dl.title,
                    artist = dl.artist,
                    album = dl.album,
                    artworkUri = dl.artworkUri,
                    playbackUri = dl.localUri.orEmpty(),
                    sourceId = "downloads",
                    sourceName = "Загрузки",
                    isLocal = localPlayable,
                ).withRecoveredPlayback()
                track.takeIf { localPlayable || it.playbackUri.isNotBlank() }
            }

        return enrich(localTracks + saved + downloadOnly)
    }

    private fun Track.withRecoveredPlayback(): Track {
        val isLocalScheme = playbackUri.startsWith("file:") || playbackUri.startsWith("content:")
        if (!isLocalScheme || isLocalUriPlayable(playbackUri)) return this
        val recovered = fallbackPlaybackUri(this) ?: return this
        return copy(playbackUri = recovered, isLocal = false)
    }

    /** Восстанавливает ленивую ссылку источника, если локальный файл пропал. */
    private fun fallbackPlaybackUri(track: Track): String? = when {
        track.playbackUri.startsWith(DeezerSource.PREFIX) ||
            track.playbackUri.startsWith(EclipsePluginSource.PREFIX) -> track.playbackUri
        track.id.startsWith("ytmusic:") ->
            NewPipeBridge.PREFIX_YTMUSIC + track.id.removePrefix("ytmusic:")
        track.id.startsWith("monochrome:") ->
            MonochromeTidalSource.PREFIX + track.id.removePrefix("monochrome:")
        track.id.startsWith("yandex:") ->
            YandexMusicSource.PREFIX + track.id.removePrefix("yandex:")
        track.id.startsWith("deezer:") ->
            DeezerSource.PREFIX + track.id.removePrefix("deezer:")
        track.id.startsWith("eclipse:") -> {
            val rest = track.id.removePrefix("eclipse:")
            val pluginId = rest.substringBefore(':')
            val trackId = rest.substringAfter(':', "")
            if (pluginId.isNotBlank() && trackId.isNotBlank()) {
                EclipsePluginProtocol.buildLazyTrackUri(pluginId, trackId)
            } else null
        }
        track.id.startsWith("sc:") ->
            NewPipeBridge.PREFIX_SOUNDCLOUD + "id:" + track.id.removePrefix("sc:")
        else -> null
    }

    /**
     * Аварийное восстановление воспроизведения: если локальный файл не открылся
     * плеером, возвращаем сетевой поток из сохранённой карточки источника.
     */
    suspend fun recoverForPlayback(track: Track): Track? {
        val saved = db.savedTracks().byId(track.id)?.toDomain()
        val base = saved ?: track
        val fallback = fallbackPlaybackUri(base)
            ?: base.playbackUri.takeIf {
                !it.startsWith("file:") && !it.startsWith("content:")
            }
            ?: return null
        if (fallback == track.playbackUri && !track.isLocal) return null
        return base.copy(playbackUri = fallback, isLocal = false)
    }

    suspend fun recent(limit: Int = 20): List<Track> = enrich(local.recent(limit))

    suspend fun albums(): List<Album> = local.albumsOf(allTracks())

    suspend fun artists(): List<Artist> = local.artistsOf(allTracks())

    suspend fun tracksOfAlbum(albumKey: String): List<Track> {
        if (albumKey.startsWith("local:")) {
            val albumId = albumKey.substringAfter("local:", "").toLongOrNull()
            if (albumId != null) {
                val localItems = local.tracksOfAlbum(albumId)
                if (localItems.isNotEmpty()) return enrich(localItems)
            }
        }
        return enrich(
            allTracks().filter { track ->
                track.albumKey == albumKey ||
                    (!track.album.isNullOrBlank() &&
                        LocalSource.syntheticAlbumKey(track.album, track.artist) == albumKey)
            }
        )
    }

    suspend fun searchLocal(query: String, limit: Int = 200): List<Track> = enrich(local.search(query, limit))

    // ------------------------------------------------------------ плейлисты

    fun playlists(): Flow<List<Playlist>> = db.playlists().observeAll().flatMapLatest { items ->
        flow {
            emit(
                items.map { entity ->
                    entity.toDomain(
                        trackCount = db.playlists().count(entity.id),
                        artworkUri = db.playlists().coverOf(entity.id),
                    )
                }
            )
        }
    }

    suspend fun createPlaylist(name: String): Long =
        db.playlists().create(PlaylistEntity(name = name.trim().ifBlank { "Новый плейлист" }))

    suspend fun renamePlaylist(id: Long, name: String) {
        val current = db.playlists().byId(id) ?: return
        db.playlists().create(current.copy(name = name.trim().ifBlank { current.name }))
    }

    suspend fun deletePlaylist(id: Long) = db.playlists().delete(id)

    suspend fun addToPlaylist(playlistId: Long, track: Track) {
        db.savedTracks().upsert(track.toEntity())
        val position = db.playlists().lastPosition(playlistId) ?: -1
        db.playlists().addTracks(listOf(PlaylistTrackCrossRef(playlistId, track.id, position + 1)))
    }

    suspend fun addAllToPlaylist(playlistId: Long, tracks: List<Track>) {
        db.savedTracks().upsertAll(tracks.map { it.toEntity() })
        var position = db.playlists().lastPosition(playlistId) ?: -1
        val refs = tracks.map { track ->
            PlaylistTrackCrossRef(playlistId, track.id, ++position)
        }
        db.playlists().addTracks(refs)
    }

    fun playlistTracks(playlistId: Long): Flow<List<Track>> =
        db.playlists().observeTracks(playlistId).map { list ->
            list.map { it.toDomain().withRecoveredPlayback() }
        }

    suspend fun playlistTracksOnce(playlistId: Long): List<Track> =
        db.playlists().tracks(playlistId).map { it.toDomain().withRecoveredPlayback() }

    suspend fun clearPlaylist(playlistId: Long) = db.playlists().clearPlaylist(playlistId)

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) =
        db.playlists().removeTrack(playlistId, trackId)

    /**
     * Явное удаление трека из медиатеки по просьбе пользователя.
     * Убирает сохранённую карточку, избранное и ссылки во всех плейлистах.
     */
    suspend fun removeFromLibrary(trackId: String) {
        db.favorites().remove(trackId)
        db.playlists().removeAllRefsForTrack(trackId)
        db.savedTracks().delete(trackId)
    }

    suspend fun playlistOnce(id: Long): Playlist? {
        val entity = db.playlists().byId(id) ?: return null
        return entity.toDomain(
            trackCount = db.playlists().count(id),
            artworkUri = db.playlists().coverOf(id),
        )
    }

    // ------------------------------------------------------------ избранное

    fun favoriteIds(): Flow<Set<String>> = db.favorites().observeIds().map { it.toSet() }

    fun favorites(): Flow<List<Track>> =
        combine(db.favorites().observeIds(), db.savedTracks().observeAll()) { ids, saved ->
            saved.filter { it.id in ids }.map { it.toDomain().withRecoveredPlayback() }
        }

    suspend fun isFavorite(trackId: String): Boolean = db.favorites().isFavorite(trackId)

    /** true, если после вызова трек остался в избранном. */
    suspend fun toggleFavorite(track: Track): Boolean {
        return if (db.favorites().isFavorite(track.id)) {
            db.favorites().remove(track.id)
            false
        } else {
            db.savedTracks().upsert(track.toEntity())
            db.favorites().add(FavoriteEntity(trackId = track.id))
            true
        }
    }

    suspend fun savedTracks(): List<Track> =
        db.savedTracks().getAll().map { it.toDomain().withRecoveredPlayback() }

    suspend fun savedTrack(trackId: String): Track? =
        db.savedTracks().byId(trackId)?.toDomain()?.withRecoveredPlayback()

    // ------------------------------------------------------------- загрузки

    suspend fun downloadedTrackIds(): Set<String> = db.downloads().completedIds().toSet()

    /** Подмешивает локальные копии обложек, чтобы всё работало офлайн. */
    suspend fun enrich(tracks: List<Track>): List<Track> {
        if (tracks.isEmpty()) return tracks
        val cache = covers.all()
        if (cache.isEmpty()) return tracks
        return tracks.map { track ->
            // Сначала общая обложка альбома, затем персональный кэш трека.
            val localCover = track.albumKey?.let(cache::get) ?: cache[track.lyricsKey]
            if (localCover != null && track.artworkUri != localCover) {
                track.copy(artworkUri = localCover)
            } else {
                track
            }
        }
    }
}
