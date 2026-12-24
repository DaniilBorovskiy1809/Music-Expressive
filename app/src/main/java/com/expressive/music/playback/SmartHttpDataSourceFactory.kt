package com.expressive.music.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.EclipsePluginManager

/**
 * HTTP-заголовки для конкретных источников + прозрачная расшифровка Deezer.
 *
 * Раньше Referer/Origin от YouTube отправлялись вообще всем источникам.
 * Яндекс Музыка отвечает на такой Referer ошибкой 403, из-за чего плеер
 * считал трек битым и автоматически перелистывал всю очередь.
 */
class SmartHttpDataSourceFactory(
    private val context: Context,
) : DataSource.Factory {

    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(Http.BROWSER_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)

    override fun createDataSource(): DataSource = HeaderRoutingDataSource(context, httpFactory)

    @OptIn(UnstableApi::class)
    private class HeaderRoutingDataSource(
        private val context: Context,
        private val httpFactory: DefaultHttpDataSource.Factory,
    ) : BaseDataSource(true) {

        private var delegate: DataSource? = null
        private var started = false

        override fun open(dataSpec: DataSpec): Long {
            close()
            val scheme = dataSpec.uri.scheme.orEmpty().lowercase()
            val active = when {
                YandexDataSource.isEncrypted(dataSpec.uri) -> YandexDataSource()
                DeezerDataSource.isEncrypted(dataSpec.uri) -> DeezerDataSource()
                scheme == "http" || scheme == "https" -> httpFactory.createDataSource()
                else -> DefaultDataSource.Factory(context, httpFactory).createDataSource()
            }
            delegate = active
            val host = dataSpec.uri.host.orEmpty().lowercase()
            val headers = if (
                host.endsWith("googlevideo.com") ||
                host.endsWith("youtube.com") ||
                host.endsWith("youtu.be")
            ) {
                mapOf(
                    "Referer" to "https://www.youtube.com/",
                    "Origin" to "https://www.youtube.com",
                )
            } else if (host.endsWith("sndcdn.com") || host.endsWith("soundcloud.cloud")) {
                mapOf(
                    "Referer" to "https://soundcloud.com/",
                    "Origin" to "https://soundcloud.com",
                )
            } else {
                emptyMap()
            }
            val eclipseHeaders = EclipsePluginManager.headersForResolvedUrl(dataSpec.uri.toString())
            val mergedHeaders = if (eclipseHeaders.isEmpty()) headers else eclipseHeaders + headers
            val length = active.open(
                if (mergedHeaders.isEmpty()) dataSpec else dataSpec.withAdditionalHeaders(mergedHeaders),
            )
            transferStarted(dataSpec)
            started = true
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val active = delegate ?: return C.RESULT_END_OF_INPUT
            val read = active.read(buffer, offset, length)
            if (read > 0) bytesTransferred(read)
            return read
        }

        override fun close() {
            try {
                delegate?.close()
            } finally {
                delegate = null
                if (started) {
                    started = false
                    transferEnded()
                }
            }
        }

        override fun getUri(): Uri? = delegate?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            delegate?.responseHeaders ?: emptyMap()
    }
}
