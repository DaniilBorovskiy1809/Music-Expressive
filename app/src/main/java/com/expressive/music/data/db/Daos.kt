package com.expressive.music.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedTrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: SavedTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<SavedTrackEntity>)

    @Query("SELECT * FROM saved_tracks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<SavedTrackEntity>>

    @Query("SELECT * FROM saved_tracks ORDER BY addedAt DESC")
    suspend fun getAll(): List<SavedTrackEntity>

    @Query("SELECT * FROM saved_tracks WHERE id = :id")
    suspend fun byId(id: String): SavedTrackEntity?

    @Query("DELETE FROM saved_tracks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM saved_tracks")
    suspend fun clear()
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun remove(trackId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE trackId = :trackId)")
    suspend fun isFavorite(trackId: String): Boolean

    @Query("SELECT trackId FROM favorites")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT trackId FROM favorites")
    suspend fun ids(): List<String>

    @Query("SELECT * FROM favorites")
    suspend fun getAll(): List<FavoriteEntity>

    @Query("DELETE FROM favorites")
    suspend fun clear()
}

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun byId(id: Long): PlaylistEntity?

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTracks(refs: List<PlaylistTrackCrossRef>)

    @Query("SELECT MAX(position) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun lastPosition(playlistId: Long): Int?

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position")
    suspend fun allRefs(): List<PlaylistTrackCrossRef>

    @Query("DELETE FROM playlist_tracks")
    suspend fun clearRefs()

    @Query("DELETE FROM playlists")
    suspend fun clearAll()

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrack(playlistId: Long, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylist(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun removeAllRefsForTrack(trackId: String)

    @Query(
        """
        SELECT s.* FROM saved_tracks s
        INNER JOIN playlist_tracks r ON r.trackId = s.id
        WHERE r.playlistId = :playlistId
        ORDER BY r.position ASC
        """
    )
    fun observeTracks(playlistId: Long): Flow<List<SavedTrackEntity>>

    @Query(
        """
        SELECT s.* FROM saved_tracks s
        INNER JOIN playlist_tracks r ON r.trackId = s.id
        WHERE r.playlistId = :playlistId
        ORDER BY r.position ASC
        """
    )
    suspend fun tracks(playlistId: Long): List<SavedTrackEntity>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    fun observeCount(playlistId: Long): Flow<Int>

    @Query(
        """
        SELECT p.name FROM playlists p
        INNER JOIN playlist_tracks r ON r.playlistId = p.id
        WHERE r.trackId = :trackId
        """
    )
    fun observePlaylistsFor(trackId: String): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun count(playlistId: Long): Int

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun countRefsForTrack(trackId: String): Int

    @Query(
        """
        SELECT s.artworkUri FROM saved_tracks s
        INNER JOIN playlist_tracks r ON r.trackId = s.id
        WHERE r.playlistId = :playlistId AND s.artworkUri IS NOT NULL
        LIMIT 1
        """
    )
    suspend fun coverOf(playlistId: Long): String?
}

@Dao
interface LyricsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LyricsEntity)

    @Query("SELECT * FROM lyrics WHERE `key` = :key")
    suspend fun get(key: String): LyricsEntity?

    @Query("SELECT * FROM lyrics WHERE `key` = :key")
    fun observe(key: String): Flow<LyricsEntity?>

    @Query("SELECT * FROM lyrics ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LyricsEntity>>

    @Query("DELETE FROM lyrics WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Dao
interface SearchHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(entity: SearchHistoryEntity)

    @Query("SELECT * FROM search_history ORDER BY at DESC LIMIT :limit")
    fun observe(limit: Int = 30): Flow<List<SearchHistoryEntity>>

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun remove(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE trackId = :trackId")
    suspend fun byId(trackId: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE trackId = :trackId")
    fun observeByTrackId(trackId: String): Flow<DownloadEntity?>

    @Query("DELETE FROM downloads WHERE trackId = :trackId")
    suspend fun delete(trackId: String)

    @Query("SELECT trackId FROM downloads WHERE status = 'done'")
    suspend fun completedIds(): List<String>

    @Query("SELECT * FROM downloads WHERE status = 'done' ORDER BY updatedAt DESC")
    suspend fun completed(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status IN ('queued', 'running')")
    suspend fun active(): List<DownloadEntity>

    @Query(
        "UPDATE downloads SET status = :status, progress = :progress, error = :error, updatedAt = :now " +
            "WHERE trackId = :trackId"
    )
    suspend fun updateStatus(trackId: String, status: String, progress: Int, error: String?, now: Long)

    @Query("UPDATE downloads SET progress = :progress, updatedAt = :now WHERE trackId = :trackId")
    suspend fun updateProgress(trackId: String, progress: Int, now: Long)

    @Query("UPDATE downloads SET status = :status, localUri = :localUri, updatedAt = :now WHERE trackId = :trackId")
    suspend fun updateResult(trackId: String, status: String, localUri: String?, now: Long)
}

@Dao
interface CoverDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CoverEntity)

    @Query("SELECT * FROM covers")
    suspend fun all(): List<CoverEntity>

    @Query("SELECT * FROM covers WHERE `key` = :key")
    suspend fun byKey(key: String): CoverEntity?

    @Query("DELETE FROM covers WHERE `key` = :key")
    suspend fun delete(key: String)
}
