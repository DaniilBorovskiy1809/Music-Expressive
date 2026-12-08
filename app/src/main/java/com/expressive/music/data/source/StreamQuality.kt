package com.expressive.music.data.source

/**
 * Предпочтение качества стриминга. Применяется к источникам, которые умеют
 * отдавать несколько вариантов (Monochrome/TIDAL, Яндекс Музыка).
 */
enum class StreamQuality(
    val id: String,
    val label: String,
    val hint: String,
) {
    HIGH(
        id = "high",
        label = "Высокое",
        hint = "AAC/MP3 ~320 kbps — быстрее и меньше трафика",
    ),
    LOSSLESS(
        id = "lossless",
        label = "Lossless",
        hint = "FLAC без потерь, где доступно — больше трафика",
    ),
    ;

    companion object {
        fun fromId(id: String?): StreamQuality = entries.firstOrNull { it.id == id } ?: HIGH

        /** У источника есть несколько вариантов качества, которые можно выбрать при скачивании. */
        fun supportsDownloadChoice(sourceId: String): Boolean =
            sourceId == YandexMusicSource.SOURCE_ID ||
                sourceId == DeezerSource.SOURCE_ID ||
                sourceId == "monochrome"
    }
}

/**
 * Глобальный кэш настройки, чтобы источники могли читать её без Context
 * (аналогично showLocalDeviceMusicCached в PreferencesRepository).
 */
object StreamQualityHolder {
    @Volatile
    var cached: StreamQuality = StreamQuality.HIGH
}
