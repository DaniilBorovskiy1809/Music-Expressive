package com.expressive.music.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.DownloadPrompt
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.ui.LocalAlbumNavigation
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.album.AlbumScreen
import com.expressive.music.ui.artist.ArtistScreen
import com.expressive.music.ui.components.DownloadQualityDialog
import com.expressive.music.ui.components.MiniPlayer
import com.expressive.music.ui.home.HomeScreen
import com.expressive.music.ui.library.LibraryScreen
import com.expressive.music.ui.library.LibraryTab
import com.expressive.music.ui.player.PlayerScreen
import com.expressive.music.ui.playlist.PlaylistScreen
import com.expressive.music.ui.search.SearchScreen
import com.expressive.music.ui.settings.SettingsScreen
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.ui.yandex.YandexPlaylistScreen
import com.expressive.music.util.decodeArg
import com.expressive.music.util.encodeArg
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library/{tabIndex}?favorites={favorites}"
    const val SETTINGS = "settings"
    const val ALBUM = "album/{albumKey}"
    const val ARTIST = "artist/{artistKey}?name={name}"
    const val PLAYLIST = "playlist/{playlistId}"
    const val YANDEX_PLAYLIST = "yandexPlaylist/{uid}/{kind}?title={title}"
    const val YANDEX_LIKES = "yandexLikes"
    const val PLAYER = "player"

    fun library(tabIndex: Int = 0, favorites: Boolean = false) =
        "library/$tabIndex?favorites=$favorites"
    fun album(albumKey: String) = "album/${encodeArg(albumKey)}"
    fun artist(artistName: String, sourceId: String? = null, artistId: String? = null): String {
        val name = artistName.trim()
        val safeSource = sourceId?.trim().orEmpty()
        val key = when {
            safeSource.isBlank() -> name
            !artistId.isNullOrBlank() -> "$safeSource|${artistId.trim()}"
            else -> "$safeSource|name:$name"
        }
        return "artist/${encodeArg(key)}?name=${encodeArg(name)}"
    }

    fun artist(artist: Artist): String =
        artist(artist.name, artist.sourceId.ifBlank { null }, artist.id)
    fun playlist(id: Long) = "playlist/$id"
    fun yandexPlaylist(playlist: YandexRemotePlaylist) =
        "yandexPlaylist/${playlist.uid}/${playlist.kind}?title=${encodeArg(playlist.title)}"
}

private val TopLevelRoutes = setOf(Routes.HOME, Routes.SEARCH, Routes.LIBRARY, Routes.SETTINGS)

private fun isTopLevelRoute(route: String?): Boolean = route != null && route in TopLevelRoutes

@Composable
fun AppRoot(
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalApp.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    LaunchedEffect(Unit) {
        container?.player?.connect()
    }

    LaunchedEffect(Unit) {
        val current = container ?: return@LaunchedEffect
        runCatching { current.preferences.disabledSources.first() }
        runCatching { current.eclipseManager.loadInitial() }
        runCatching { current.preferences.defaultSearchSource.first() }
        runCatching { current.preferences.deezerArl.first() }
        runCatching { current.preferences.localFolders.first() }
        runCatching { current.preferences.localFoldersOnly.first() }
        runCatching { current.preferences.yandexToken.first() }
        runCatching { current.preferences.showLocalDeviceMusic.first() }
        runCatching {
            if (current.preferences.autoBackup.first()) {
                current.backups.autoBackupIfDue()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (container != null) {
            container.pendingExternalUrl.collect { url ->
                if (url != null) {
                    container.pendingExternalUrl.value = null
                    navController.navigate(Routes.SEARCH)
                }
            }
        }
    }

    var playerOpen by rememberSaveable { mutableStateOf(false) }

    val downloads = container?.downloads
    val qualityPrompt by (downloads?.qualityPrompt ?: emptyFlow<DownloadPrompt?>())
        .collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = playerOpen) { playerOpen = false }

    CompositionLocalProvider(
        LocalAlbumNavigation provides { key -> navController.navigate(Routes.album(key)) },
    ) {
    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column(
                    modifier = Modifier.background(MaterialTheme.colorScheme.background),
                ) {
                    MiniPlayer(onOpen = { playerOpen = true })
                    BottomBar(navController = navController, currentRoute = currentRoute)
                }
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.padding(padding),
                enterTransition = {
                    val fromTop = isTopLevelRoute(initialState.destination.route)
                    val toTop = isTopLevelRoute(targetState.destination.route)
                    if (fromTop && toTop) {
                        // Переключение вкладок: быстрый fade, без «долгого растворения».
                        fadeIn(tween(150, easing = ExpressiveMotion.EmphasizedDecelerate)) +
                            scaleIn(
                                initialScale = 0.985f,
                                animationSpec = tween(180, easing = ExpressiveMotion.EmphasizedDecelerate),
                            )
                    } else {
                        slideIntoContainer(
                            towards = SlideDirection.Left,
                            animationSpec = tween(
                                durationMillis = 280,
                                easing = ExpressiveMotion.EmphasizedDecelerate,
                            ),
                        ) + fadeIn(tween(160))
                    }
                },
                exitTransition = {
                    val fromTop = isTopLevelRoute(initialState.destination.route)
                    val toTop = isTopLevelRoute(targetState.destination.route)
                    if (fromTop && toTop) {
                        fadeOut(tween(110, easing = ExpressiveMotion.EmphasizedAccelerate))
                    } else if (toTop) {
                        slideOutOfContainer(
                            towards = SlideDirection.Right,
                            animationSpec = tween(
                                durationMillis = 240,
                                easing = ExpressiveMotion.EmphasizedAccelerate,
                            ),
                        ) + fadeOut(tween(130))
                    } else {
                        slideOutOfContainer(
                            towards = SlideDirection.Left,
                            animationSpec = tween(
                                durationMillis = 240,
                                easing = ExpressiveMotion.EmphasizedAccelerate,
                            ),
                        ) + fadeOut(tween(130))
                    }
                },
                popEnterTransition = {
                    val fromTop = isTopLevelRoute(initialState.destination.route)
                    val toTop = isTopLevelRoute(targetState.destination.route)
                    if (fromTop && toTop) {
                        fadeIn(tween(150, easing = ExpressiveMotion.EmphasizedDecelerate))
                    } else {
                        slideIntoContainer(
                            towards = SlideDirection.Right,
                            animationSpec = tween(
                                durationMillis = 280,
                                easing = ExpressiveMotion.EmphasizedDecelerate,
                            ),
                        ) + fadeIn(tween(160))
                    }
                },
                popExitTransition = {
                    val fromTop = isTopLevelRoute(initialState.destination.route)
                    val toTop = isTopLevelRoute(targetState.destination.route)
                    if (fromTop && toTop) {
                        fadeOut(tween(110, easing = ExpressiveMotion.EmphasizedAccelerate))
                    } else {
                        slideOutOfContainer(
                            towards = SlideDirection.Right,
                            animationSpec = tween(
                                durationMillis = 240,
                                easing = ExpressiveMotion.EmphasizedAccelerate,
                            ),
                        ) + fadeOut(tween(130))
                    }
                },
            ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                    onRoute = { route ->
                        when {
                            route.startsWith("library:") -> {
                                val rest = route.substringAfter(':')
                                val tab = rest.substringBefore('?').toIntOrNull() ?: 0
                                val favorites = rest.contains("favorites=true")
                                navController.navigate(Routes.library(tab, favorites))
                            }

                            route == "library" -> navController.navigate(Routes.library(0))
                            else -> navController.navigate(route)
                        }
                    },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    onPlayAll = { tracks, index -> container?.player?.playAll(tracks, index) },
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist)) },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist)) },
                )
            }

            composable(
                route = Routes.LIBRARY,
                arguments = listOf(
                    navArgument("tabIndex") { type = NavType.IntType },
                    navArgument("favorites") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { entry ->
                val tabIndex = entry.arguments?.getInt("tabIndex") ?: 0
                val favorites = entry.arguments?.getBoolean("favorites") ?: false
                LibraryScreen(
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist)) },
                    onPlaylistClick = { id -> navController.navigate(Routes.playlist(id)) },
                    onYandexPlaylistClick = { playlist ->
                        navController.navigate(Routes.yandexPlaylist(playlist))
                    },
                    onYandexLikesClick = { navController.navigate(Routes.YANDEX_LIKES) },
                    onNeedPermission = onRequestPermissions,
                    initialTab = LibraryTab.entries.getOrElse(tabIndex) { LibraryTab.TRACKS },
                    initialFavorites = favorites,
                )
            }

            composable(
                route = Routes.ALBUM,
                arguments = listOf(navArgument("albumKey") { type = NavType.StringType }),
            ) { entry ->
                AlbumScreen(
                    albumKey = decodeArg(entry.arguments?.getString("albumKey").orEmpty()),
                    onBack = { navController.popBackStack() },
                    onArtistClick = { album ->
                        navController.navigate(Routes.artist(album.artist, album.sourceId))
                    },
                )
            }

            composable(
                route = Routes.ARTIST,
                arguments = listOf(
                    navArgument("artistKey") { type = NavType.StringType },
                    navArgument("name") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                ArtistScreen(
                    artistName = decodeArg(entry.arguments?.getString("name").orEmpty()),
                    artistKey = decodeArg(entry.arguments?.getString("artistKey").orEmpty()),
                    onBack = { navController.popBackStack() },
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                )
            }

            composable(
                route = Routes.PLAYLIST,
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
            ) { entry ->
                PlaylistScreen(
                    playlistId = entry.arguments?.getLong("playlistId") ?: -1L,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.YANDEX_PLAYLIST,
                arguments = listOf(
                    navArgument("uid") { type = NavType.LongType },
                    navArgument("kind") { type = NavType.IntType },
                    navArgument("title") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                YandexPlaylistScreen(
                    uid = entry.arguments?.getLong("uid") ?: 0L,
                    kind = entry.arguments?.getInt("kind") ?: 0,
                    title = decodeArg(entry.arguments?.getString("title").orEmpty()),
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.YANDEX_LIKES) {
                YandexPlaylistScreen(
                    uid = 0L,
                    kind = -1,
                    title = "Любимые",
                    onBack = { navController.popBackStack() },
                )
            }
        }
        }

        // Полноэкранный плеер — оверлей поверх Scaffold, а не отдельный route.
        // Так нижняя панель не «пересобирает» раскладку во время анимации
        // сворачивания, и плеер уезжает вниз плавно, без рывка.
        AnimatedVisibility(
            visible = playerOpen,
            enter = slideInVertically(
                animationSpec = tween(
                    durationMillis = ExpressiveMotion.DurationMedium3,
                    easing = ExpressiveMotion.EmphasizedDecelerate,
                ),
                initialOffsetY = { it },
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = ExpressiveMotion.DurationShort4,
                ),
            ),
            exit = slideOutVertically(
                animationSpec = tween(
                    durationMillis = ExpressiveMotion.DurationMedium2,
                    easing = ExpressiveMotion.EmphasizedAccelerate,
                ),
                targetOffsetY = { it },
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = ExpressiveMotion.DurationShort4,
                ),
            ),
        ) {
            PlayerScreen(
                onBack = { playerOpen = false },
                onArtistClick = { track ->
                    playerOpen = false
                    navController.navigate(
                        Routes.artist(track.artist, track.sourceId, track.artistId),
                    )
                },
                onAlbumClick = { key ->
                    playerOpen = false
                    navController.navigate(Routes.album(key))
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        qualityPrompt?.let { prompt ->
            DownloadQualityDialog(
                prompt = prompt,
                onDismiss = { downloads?.dismissQualityPrompt() },
                onConfirm = { option, remember ->
                    scope.launch { downloads?.confirmQuality(prompt, option, remember) }
                },
            )
        }
    }
    }
}

private data class NavItem(val route: String, val label: String, val icon: ImageVector)

@Composable
private fun BottomBar(navController: NavHostController, currentRoute: String?) {
    val items = listOf(
        NavItem(Routes.HOME, "Главная", Icons.Default.Home),
        NavItem(Routes.SEARCH, "Поиск", Icons.Default.Search),
        NavItem("library/{tabIndex}", "Медиатека", Icons.Default.LibraryMusic),
        NavItem(Routes.SETTINGS, "Настройки", Icons.Default.Settings),
    )

    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
    ) {
        items.forEach { item ->
            val selected = currentRoute == item.route ||
                (item.route.startsWith("library") && currentRoute?.startsWith("library") == true)
            NavigationBarItem(
                selected = selected,
                onClick = {
                    if (item.route == Routes.HOME) {
                        // Явный возврат на главную: работает и после перехода
                        // из плитки «Любимые», когда верхний экран — медиатека.
                        val popped = navController.popBackStack(Routes.HOME, inclusive = false)
                        if (!popped) {
                            navController.navigate(Routes.HOME) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    } else {
                        val destination =
                            if (item.route.startsWith("library")) Routes.library(0) else item.route
                        val startId = navController.graph.findStartDestination().id
                        navController.navigate(destination) {
                            popUpTo(startId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                icon = { Icon(item.icon, contentDescription = item.label) },
                label = if (selected) {
                    {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                } else {
                    null
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        }
    }
}
