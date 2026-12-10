package com.expressive.music.data.source

/** Что именно скачиваем: аудиодорожку или видеозапись со звуком. */
enum class DownloadKind {
    AUDIO,
    VIDEO,
}

/**
 * Конкретный вариант загрузки. В отличие от абстрактных «Высокое/Lossless»
 * здесь всегда указан реальный кодек, битрейт или разрешение видео.
 */
data class DownloadOption(
    val id: String,
    val kind: DownloadKind,
    val label: String,
    val hint: String,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val height: Int? = null,
) {
    val isVideo: Boolean get() = kind == DownloadKind.VIDEO
}

data class DownloadOptions(
    val audio: List<DownloadOption> = emptyList(),
    val video: List<DownloadOption> = emptyList(),
) {
    val isEmpty: Boolean get() = audio.isEmpty() && video.isEmpty()
    val hasVideo: Boolean get() = video.isNotEmpty()

    fun defaultAudio(preferred: StreamQuality): DownloadOption? {
        if (audio.isEmpty()) return null
        return when (preferred) {
            StreamQuality.LOSSLESS -> audio.maxWithOrNull(
                compareBy<DownloadOption> { it.codec?.contains("flac", true) == true }
                    .thenBy { it.bitrateKbps ?: 0 },
            )
            StreamQuality.HIGH -> audio.maxByOrNull { option ->
                if (option.codec?.contains("flac", true) == true) 0 else option.bitrateKbps ?: 0
            }
        } ?: audio.first()
    }

    fun defaultVideo(): DownloadOption? = video.firstOrNull()

    fun optionById(id: String?): DownloadOption? =
        (audio + video).firstOrNull { it.id == id }

    companion object {
        val EMPTY = DownloadOptions()
    }
}

