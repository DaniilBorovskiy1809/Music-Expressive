package com.expressive.music.data.repo

import com.expressive.music.data.model.Track
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.data.source.YandexSession

/**
 * Отдельный слой для удалённых плейлистов Яндекс Музыки. Локальные
 * PlaylistEntity сюда не попадают, и наоборот: это две независимые системы.
 */
class YandexPlaylistRepository(
    private val source: YandexMusicSource = YandexMusicSource(),
) {
    val isConnected: Boolean
        get() = !YandexSession.token.isNullOrBlank()

    suspend fun playlists(): List<YandexRemotePlaylist> = source.remotePlaylistsInternal()

    suspend fun tracks(playlist: YandexRemotePlaylist): List<Track> =
        source.remotePlaylistTracksInternal(playlist.uid, playlist.kind)

    suspend fun likedTracks(): List<Track> = source.remoteLikedTracksInternal()

    suspend fun addTrack(playlist: YandexRemotePlaylist, track: Track): Boolean =
        source.addTrackToRemoteInternal(playlist, track)

    suspend fun removeTrack(playlist: YandexRemotePlaylist, track: Track): Boolean =
        source.removeTrackFromRemoteInternal(playlist, track)

    suspend fun create(title: String): YandexRemotePlaylist = source.createRemotePlaylistInternal(title)

    suspend fun rename(playlist: YandexRemotePlaylist, name: String): Boolean =
        source.renameRemotePlaylistInternal(playlist, name)

    suspend fun delete(playlist: YandexRemotePlaylist): Boolean = source.deleteRemotePlaylistInternal(playlist)
}
