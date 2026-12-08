package com.expressive.music.data.model

/**
 * Отсекает интервью, подкасты и видеовыпуски от музыкальных треков.
 *
 * Это не «угадайка по жанру»: фильтр срабатывает на явные маркеры
 * (интервью/подкаст/выпуск/эпизод и т.п.) и на длинные видео-обзоры.
 * Длительность используется только для неоднозначных слов вроде
 * «обзор» или «reaction», чтобы не выкинуть обычную песню.
 */
object MusicContentFilter {

    private val strongMarkers = listOf(
        "интервью",
        "interview",
        "подкаст",
        "podcast",
        "аудиокнига",
        "audiobook",
        "лекция",
        "lecture",
        "вебинар",
        "webinar",
        "ток-шоу",
        "ток шоу",
        "talk show",
        "радиопередача",
        "радио-передача",
        "радиопрограмма",
        "радио программа",
        "прямой эфир",
        "запись эфира",
        "live stream",
        "livestream",
        "вопрос-ответ",
        "q&a",
        "документальный фильм",
        "documentary",
        "аудиоэкскурсия",
        "экскурсия",
    )

    private val weakMarkers = listOf(
        "обзор",
        "review",
        "реакция",
        "reaction",
        "трейлер",
        "trailer",
        "тизер",
        "teaser",
        "анонс",
        "новости",
        "news",
        "влог",
        "vlog",
        "распаковка",
        "unboxing",
        "смешные моменты",
        "лучшие моменты",
        "best moments",
        "funny moments",
        "highlights",
        "разговор",
        "беседа",
        "дебаты",
        "дискуссия",
        "комментарий",
        "анализ",
        "analysis",
    )

    private val numberedEpisode = Regex(
        """(?i)(^|[\s\-–—:(\[])(выпуск|episode|ep\.?)\s*#?\s*\d+""",
    )

    private const val WEAK_MARKER_MIN_DURATION_MS = 12 * 60 * 1000L

    fun isMusic(track: Track): Boolean = isMusic(
        title = track.title,
        artist = track.artist,
        album = track.album,
        durationMs = track.durationMs,
    )

    fun isMusic(
        title: String,
        artist: String = "",
        album: String? = null,
        durationMs: Long? = null,
    ): Boolean {
        val shortText = listOf(title, artist, album.orEmpty())
            .joinToString(" ")
            .lowercase()
        if (strongMarkers.any { shortText.contains(it) }) return false
        if (numberedEpisode.containsMatchIn(title)) return false

        if (weakMarkers.any { shortText.contains(it) }) {
            val duration = durationMs ?: 0L
            if (duration == 0L || duration >= WEAK_MARKER_MIN_DURATION_MS) return false
        }
        return true
    }

    fun filterMusic(tracks: List<Track>): List<Track> = tracks.filter(::isMusic)
}
