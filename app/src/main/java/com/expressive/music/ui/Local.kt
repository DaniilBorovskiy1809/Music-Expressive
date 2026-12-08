package com.expressive.music.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.expressive.music.di.AppContainer

/** Доступ к контейнеру зависимостей из любого места Compose-дерева. */
val LocalApp = staticCompositionLocalOf<AppContainer?> { null }

/** Переход к альбому из контекстного меню трека (без протаскивания колбэка через все экраны). */
val LocalAlbumNavigation = androidx.compose.runtime.compositionLocalOf<(String) -> Unit> { {} }
