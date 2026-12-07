package com.expressive.music.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.album.AlbumScreen
import com.expressive.music.ui.artist.ArtistScreen
import com.expressive.music.ui.components.MiniPlayer
import com.expressive.music.ui.home.HomeScreen
import com.expressive.music.ui.library.LibraryScreen
import com.expressive.music.ui.library.LibraryTab
import com.expressive.music.ui.player.PlayerScreen
import com.expressive.music.ui.playlist.PlaylistScreen
import com.expressive.music.ui.search.SearchScreen
import com.expressive.music.ui.settings.SettingsScreen
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.util.decodeArg
import com.expressive.music.util.encodeArg

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library/{tabIndex}"
    const val SETTINGS = "settings"
    const val ALBUM = "album/{albumKey}"
    const val ARTIST = "artist/{artistName}"
    const val PLAYLIST = "playlist/{playlistId}"
    const val PLAYER = "player"

    fun library(tabIndex: Int = 0) = "library/$tabIndex"
    fun album(albumKey: String) = "album/${encodeArg(albumKey)}"
    fun artist(artistName: String) = "artist/${encodeArg(artistName)}"
    fun playlist(id: Long) = "playlist/$id"
}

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
        if (container != null) {
            container.pendingExternalUrl.collect { url ->
                if (url != null) {
                    container.pendingExternalUrl.value = null
                    navController.navigate(Routes.SEARCH)
                }
            }
        }
    }

    val showChrome = currentRoute != Routes.PLAYER

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showChrome) {
                Column(
                    modifier = Modifier.background(MaterialTheme.colorScheme.background),
                ) {
                    MiniPlayer(onOpen = { navController.navigate(Routes.PLAYER) })
                    BottomBar(navController = navController, currentRoute = currentRoute)
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
            enterTransition = {
                fadeIn(
                    animationSpec = tween(
                        durationMillis = ExpressiveMotion.DurationMedium1,
                        easing = ExpressiveMotion.EmphasizedDecelerate,
                    ),
                )
            },
            exitTransition = {
                fadeOut(
                    animationSpec = tween(
                        durationMillis = ExpressiveMotion.DurationShort4,
                        easing = ExpressiveMotion.EmphasizedAccelerate,
                    ),
                )
            },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                    onRoute = { route ->
                        when {
                            route.startsWith("library:") ->
                                navController.navigate(Routes.library(route.substringAfter(':').toIntOrNull() ?: 0))

                            route == "library" -> navController.navigate(Routes.library(0))
                            else -> navController.navigate(route)
                        }
                    },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    onPlayAll = { tracks, index -> container?.player?.playAll(tracks, index) },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist)) },
                )
            }

            composable(
                route = Routes.LIBRARY,
                arguments = listOf(navArgument("tabIndex") { type = NavType.IntType }),
            ) { entry ->
                val tabIndex = entry.arguments?.getInt("tabIndex") ?: 0
                LibraryScreen(
                    onAlbumClick = { album -> navController.navigate(Routes.album(album.key)) },
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist.name)) },
                    onPlaylistClick = { id -> navController.navigate(Routes.playlist(id)) },
                    onNeedPermission = onRequestPermissions,
                    initialTab = LibraryTab.entries.getOrElse(tabIndex) { LibraryTab.TRACKS },
                )
            }

            composable(
                route = Routes.ALBUM,
                arguments = listOf(navArgument("albumKey") { type = NavType.StringType }),
            ) { entry ->
                AlbumScreen(
                    albumKey = decodeArg(entry.arguments?.getString("albumKey").orEmpty()),
                    onBack = { navController.popBackStack() },
                    onArtistClick = { artist -> navController.navigate(Routes.artist(artist)) },
                )
            }

            composable(
                route = Routes.ARTIST,
                arguments = listOf(navArgument("artistName") { type = NavType.StringType }),
            ) { entry ->
                ArtistScreen(
                    artistName = decodeArg(entry.arguments?.getString("artistName").orEmpty()),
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
                route = Routes.PLAYER,
                enterTransition = {
                    slideInVertically(
                        animationSpec = tween(
                            durationMillis = ExpressiveMotion.DurationMedium3,
                            easing = ExpressiveMotion.EmphasizedDecelerate,
                        ),
                        initialOffsetY = { it },
                    )
                },
                exitTransition = {
                    slideOutVertically(
                        animationSpec = tween(
                            durationMillis = ExpressiveMotion.DurationMedium2,
                            easing = ExpressiveMotion.EmphasizedAccelerate,
                        ),
                        targetOffsetY = { it },
                    )
                },
            ) {
                PlayerScreen(
                    onBack = { navController.popBackStack() },
                    onArtistClick = { artist ->
                        navController.navigate(Routes.artist(artist))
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
                    val destination = if (item.route.startsWith("library")) Routes.library(0) else item.route
                    navController.navigate(destination) {
                        popUpTo(Routes.HOME) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(item.icon, contentDescription = item.label) },
                label = {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                    )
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
