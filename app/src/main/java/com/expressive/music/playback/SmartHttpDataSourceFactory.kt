package com.expressive.music.playback

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import com.expressive.music.data.net.Http

/**
 * HTTP-заголовки только для YouTube.
 *
 * Раньше Referer/Origin от YouTube отправлялись вообще всем источникам.
 * Яндекс Музыка отвечает на такой Referer ошибкой 403, из-за чего плеер
 * считал трек битым и автоматически перелистывал всю очередь.
 */
class SmartHttpDataSourceFactory : DataSource.Factory {

    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(Http.BROWSER_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)

    override fun createDataSource(): DataSource = HeaderRoutingDataSource(httpFactory.createDataSource())

    private class HeaderRoutingDataSource(
        private val upstream: DataSource,
    ) : DataSource by upstream {

        override fun open(dataSpec: DataSpec): Long {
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
            return upstream.open(if (headers.isEmpty()) dataSpec else dataSpec.withAdditionalHeaders(headers))
        }
    }
}
