package com.expressive.music.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Сохранённый трек (плейлист, избранное) — может быть из любого источника. */
@Entity(tableName = "saved_tracks")
data class SavedTrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val albumKey: String?,
    val artworkUri: String?,
    val playbackUri: String,
    val sourceId: String,
    val sourceName: String,
    val artistId: String? = null,
    val isVideo: Boolean = false,
    val durationMs: Long?,
    val trackNumber: Int?,
    val year: String?,
    val isLocal: Boolean,
    val isLive: Boolean,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val trackId: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("playlistId"), Index("trackId")],
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: String,
    val position: Int,
)

@Entity(tableName = "lyrics")
data class LyricsEntity(
    /** Ключ вида "исполнитель|название" — общий для локальных и веб-треков. */
    @PrimaryKey val key: String,
    val plain: String?,
    val synced: String?,
    val source: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val at: Long = System.currentTimeMillis(),
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val trackId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val status: String,
    val progress: Int = 0,
    val totalBytes: Long = 0,
    val localUri: String?,
    val artworkUri: String?,
    val error: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val STATUS_QUEUED = "queued"
        const val STATUS_RUNNING = "running"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
    }
}

/** Локальные копии обложек, чтобы альбомы выглядели офлайн. */
@Entity(tableName = "covers")
data class CoverEntity(
    @PrimaryKey val key: String,
    val path: String,
    val updatedAt: Long = System.currentTimeMillis(),
)
