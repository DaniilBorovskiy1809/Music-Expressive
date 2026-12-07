package com.expressive.music.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer

enum class EqPreset(
    val id: String,
    val label: String,
    val gainsPermille: IntArray, // 5-band target gains in millibels (-600..+600)
) {
    FLAT("flat", "Выкл", intArrayOf(0, 0, 0, 0, 0)),
    BASS("bass", "Бас", intArrayOf(550, 350, 0, 100, 150)),
    POP("pop", "Поп", intArrayOf(150, 350, 450, 250, 150)),
    ROCK("rock", "Рок", intArrayOf(450, 200, -100, 300, 450)),
    ELECTRONIC("electronic", "Электро", intArrayOf(500, 250, -50, 250, 450)),
    VOCAL("vocal", "Вокал", intArrayOf(-150, 150, 450, 350, 100)),
    ;

    companion object {
        fun fromId(id: String?): EqPreset = entries.firstOrNull { it.id == id } ?: FLAT
    }
}

/**
 * Нативный 5-полосный эквалайзер и Bass Boost на базе Android AudioFX,
 * подключаемый напрямую к audioSessionId ExoPlayer.
 */
object AudioEffectsManager {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedSessionId: Int = 0

    @Volatile
    private var currentPreset: EqPreset = EqPreset.FLAT

    @Volatile
    private var currentBassStrength: Int = 0 // 0..1000

    @Synchronized
    fun attach(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (attachedSessionId == audioSessionId && equalizer != null) {
            applyCurrent()
            return
        }
        release()
        attachedSessionId = audioSessionId
        runCatching {
            equalizer = Equalizer(0, audioSessionId)
        }
        runCatching {
            bassBoost = BassBoost(0, audioSessionId)
        }
        applyCurrent()
    }

    @Synchronized
    fun setPreset(preset: EqPreset) {
        currentPreset = preset
        applyCurrent()
    }

    @Synchronized
    fun setBassBoostPercent(percent: Int) {
        currentBassStrength = (percent.coerceIn(0, 100) * 10)
        applyCurrent()
    }

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        attachedSessionId = 0
    }

    private fun applyCurrent() {
        equalizer?.let { eq ->
            runCatching {
                val enabled = currentPreset != EqPreset.FLAT
                eq.enabled = enabled
                if (enabled) {
                    val bands = eq.numberOfBands.toInt()
                    val minLevel = eq.bandLevelRange[0].toInt()
                    val maxLevel = eq.bandLevelRange[1].toInt()
                    val gains = currentPreset.gainsPermille
                    for (b in 0 until bands) {
                        val idx = ((b * gains.size) / bands.coerceAtLeast(1)).coerceIn(0, gains.lastIndex)
                        val level = gains[idx].coerceIn(minLevel, maxLevel).toShort()
                        eq.setBandLevel(b.toShort(), level)
                    }
                }
            }
        }
        bassBoost?.let { bb ->
            runCatching {
                val enabled = currentBassStrength > 0
                bb.enabled = enabled
                if (enabled && bb.strengthSupported) {
                    bb.setStrength(currentBassStrength.toShort())
                }
            }
        }
    }
}
