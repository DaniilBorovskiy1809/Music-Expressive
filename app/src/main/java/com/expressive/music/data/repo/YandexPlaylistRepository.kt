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

    suspend fun playlists(): List<YandexRemotePlaylist> = source.remotePlaylists()

    suspend fun tracks(playlist: YandexRemotePlaylist): List<Track> =
        source.remotePlaylistTracks(playlist.uid, playlist.kind)

    suspend fun addTrack(playlist: YandexRemotePlaylist, track: Track): Boolean =
        source.addTrackToRemote(playlist, track)

    suspend fun removeTrack(playlist: YandexRemotePlaylist, track: Track): Boolean =
        source.removeTrackFromRemote(playlist, track)

    suspend fun create(title: String): YandexRemotePlaylist = source.createRemotePlaylist(title)

    suspend fun rename(playlist: YandexRemotePlaylist, name: String): Boolean =
        source.renameRemotePlaylist(playlist, name)

    suspend fun delete(playlist: YandexRemotePlaylist): Boolean = source.deleteRemotePlaylist(playlist)
}
