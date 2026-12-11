package com.expressive.music

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.EclipsePluginManager
import com.expressive.music.data.source.LocalArtFetcher
import com.expressive.music.demo.DemoSeeder
import com.expressive.music.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MusicApp : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                Http.client.newBuilder()
                    .addInterceptor { chain ->
                        val headers = EclipsePluginManager.cachedImageHeaders(
                            chain.request().url.toString(),
                        )
                        if (headers.isEmpty()) {
                            chain.proceed(chain.request())
                        } else {
                            val request = chain.request().newBuilder().apply {
                                headers.forEach { (name, value) -> header(name, value) }
                            }.build()
                            chain.proceed(request)
                        }
                    }
                    .build()
            }
            .components {
                add(LocalArtFetcher.Factory(this@MusicApp))
            }
            .crossfade(true)
            .build()

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        if (BuildConfig.DEMO_BUILD) {
            appScope.launch {
                DemoSeeder.seedIfNeeded(this@MusicApp, container)
            }
        }

        // прогреваем флаг видимости локальных файлов устройства
        appScope.launch {
            container.preferences.showLocalDeviceMusic.collect { }
        }

        // держим глобальные настройки качества и токен Яндекс Музыки в актуальном состоянии
        appScope.launch {
            container.preferences.streamQuality.collect { }
        }
        appScope.launch {
            container.preferences.yandexToken.collect { }
        }
        appScope.launch {
            container.preferences.eclipsePlugins.collect { list ->
                container.eclipseManager.applyPlugins(list)
            }
        }
        // держим токен аккаунта Eclipse в памяти для защищённых аддонов (Eclipse-Only)
        appScope.launch {
            container.preferences.eclipseAccountToken.collect { }
        }

        // Эквалайзер должен помнить состояние между запусками и применяться
        // сразу после создания аудиосессии, даже если настройки не открыты.
        appScope.launch {
            container.preferences.eqEnabled.collect { }
        }
        appScope.launch {
            container.preferences.eqBands.collect { }
        }
        appScope.launch {
            container.preferences.eqPreset.collect { }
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
