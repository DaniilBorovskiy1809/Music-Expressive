package com.expressive.music.di

import android.content.Context
import com.expressive.music.data.backup.BackupManager
import com.expressive.music.data.db.MusicDatabase
import com.expressive.music.data.lyrics.LyricsRepository
import com.expressive.music.data.repo.CoverStore
import com.expressive.music.data.repo.DownloadRepository
import com.expressive.music.data.repo.LibraryRepository
import com.expressive.music.data.repo.PreferencesRepository
import com.expressive.music.data.repo.SearchHistoryRepository
import com.expressive.music.data.repo.YandexPlaylistRepository
import com.expressive.music.data.source.ArchiveSource
import com.expressive.music.data.source.AudiusSource
import com.expressive.music.data.source.DeezerSource
import com.expressive.music.data.source.EclipsePluginManager
import com.expressive.music.data.source.FeedSource
import com.expressive.music.data.source.ITunesSource
import com.expressive.music.data.source.LocalSource
import com.expressive.music.data.source.MonochromeTidalSource
import com.expressive.music.data.source.MusicSource
import com.expressive.music.data.source.SoundCloudSource
import com.expressive.music.data.source.SourceRegistry
import com.expressive.music.data.source.WebPageSource
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.data.source.YouTubeMusicSource
import com.expressive.music.playback.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Ручная DI-контейнер: один экземпляр на процесс, без лишних зависимостей.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val database: MusicDatabase = MusicDatabase.get(appContext)

    val preferences: PreferencesRepository = PreferencesRepository(appContext)

    val localSource: LocalSource = LocalSource(
        context = appContext,
        isEnabled = { preferences.showLocalDeviceMusicCached },
        folderUris = { preferences.localFoldersCached },
        foldersOnly = { preferences.localFoldersOnlyCached },
    )

    val ytMusicSource: YouTubeMusicSource = YouTubeMusicSource()

    val yandexMusicSource: YandexMusicSource = YandexMusicSource()

    val yandexPlaylists: YandexPlaylistRepository = YandexPlaylistRepository(yandexMusicSource)

    val deezerSource: DeezerSource = DeezerSource()

    val itunesSource: ITunesSource = ITunesSource()

    val archiveSource: ArchiveSource = ArchiveSource()

    val eclipseManager: EclipsePluginManager = EclipsePluginManager(preferences)

    val sources: List<MusicSource> = listOf(
        MonochromeTidalSource(),
        yandexMusicSource,
        deezerSource,
        ytMusicSource,
        SoundCloudSource(),
        AudiusSource(),
        localSource,
        WebPageSource(),
        archiveSource,
        FeedSource(),
    )

    val registry: SourceRegistry = SourceRegistry(
        baseSources = sources,
        dynamicSources = { eclipseManager.sources },
        disabledSourceIds = { preferences.disabledSourcesCached },
    )

    val covers: CoverStore = CoverStore(appContext, database.covers())

    val library: LibraryRepository = LibraryRepository(database, localSource, covers, appContext)

    val lyrics: LyricsRepository = LyricsRepository(appContext, database.lyrics(), preferences)

    val downloads: DownloadRepository = DownloadRepository(appContext, database, preferences, registry)

    val history: SearchHistoryRepository = SearchHistoryRepository(database.history())

    val backups: BackupManager = BackupManager(appContext, database, preferences)

    val player: PlayerController = PlayerController(
        context = appContext,
        preferences = preferences,
        playbackFallback = { track -> library.recoverForPlayback(track) },
    )

    /** Внешний переход по ссылке (Intent VIEW) — открывается в поиске. */
    val pendingExternalUrl = MutableStateFlow<String?>(null)
}
