package com.expressive.music.playback

import android.media.audiofx.Equalizer

/**
 * Пресеты пятиполосного эквалайзера. Усиление задаётся в миллибелах.
 * Сам эквалайзер по умолчанию выключен — пользователь включает его вручную.
 */
enum class EqPreset(
    val id: String,
    val label: String,
    val gainsMb: IntArray,
) {
    FLAT("flat", "Ровно", intArrayOf(0, 0, 0, 0, 0)),
    BASS("bass", "Бас", intArrayOf(700, 450, 0, 120, 180)),
    POP("pop", "Поп", intArrayOf(180, 400, 520, 280, 160)),
    ROCK("rock", "Рок", intArrayOf(520, 240, -120, 340, 520)),
    ELECTRONIC("electronic", "Электро", intArrayOf(580, 280, -60, 280, 520)),
    VOCAL("vocal", "Вокал", intArrayOf(-180, 180, 520, 400, 120)),
    CUSTOM("custom", "Свои", intArrayOf(0, 0, 0, 0, 0)),
    ;

    /** Совместимый псевдоним для тестов/старых настроек. */
    val gainsPermille: IntArray get() = gainsMb

    val isCustom: Boolean get() = this == CUSTOM

    companion object {
        fun fromId(id: String?): EqPreset = entries.firstOrNull { it.id == id } ?: FLAT
    }
}

/**
 * Нативный эквалайзер Android AudioFX, привязанный к audioSessionId ExoPlayer.
 * Bass Boost больше не используется: вместо него пять полноценных полос.
 */
object AudioEffectsManager {

    private const val BAND_COUNT = 5

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = 0

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var bandLevelsMb: IntArray = IntArray(BAND_COUNT)

    @Synchronized
    fun attach(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (attachedSessionId == audioSessionId && equalizer != null) {
            applyCurrent()
            return
        }
        release()
        attachedSessionId = audioSessionId
        runCatching { equalizer = Equalizer(0, audioSessionId) }
        applyCurrent()
    }

    @Synchronized
    fun setEnabled(value: Boolean) {
        enabled = value
        applyCurrent()
    }

    @Synchronized
    fun setPreset(preset: EqPreset) {
        if (!preset.isCustom && preset.gainsMb.size == BAND_COUNT) {
            bandLevelsMb = preset.gainsMb.copyOf()
        }
        applyCurrent()
    }

    @Synchronized
    fun setBandLevels(levelsMb: IntArray) {
        if (levelsMb.size != BAND_COUNT) return
        bandLevelsMb = levelsMb.copyOf()
        applyCurrent()
    }

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        attachedSessionId = 0
    }

    private fun applyCurrent() {
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = enabled
            if (!enabled) return@runCatching
            val deviceBands = eq.numberOfBands.toInt()
            if (deviceBands <= 0) return@runCatching
            val minLevel = eq.bandLevelRange[0].toInt()
            val maxLevel = eq.bandLevelRange[1].toInt()
            for (band in 0 until deviceBands) {
                val slot = ((band * BAND_COUNT) / deviceBands)
                    .coerceIn(0, BAND_COUNT - 1)
                val level = bandLevelsMb[slot].coerceIn(minLevel, maxLevel).toShort()
                eq.setBandLevel(band.toShort(), level)
            }
        }
    }
}
