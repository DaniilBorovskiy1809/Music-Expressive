package com.expressive.music

import android.app.Application
import com.expressive.music.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MusicApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // прогреваем флаг видимости локальных файлов устройства
        appScope.launch {
            container.preferences.showLocalDeviceMusic.collect { }
        }

        // запоминаем последний трек и ведём статистику прослушиваний
        container.player.onTrackChanged = { track ->
            appScope.launch {
                container.preferences.saveLastPlayed(track)
                container.preferences.recordPlay(track)
            }
        }
    }
}
