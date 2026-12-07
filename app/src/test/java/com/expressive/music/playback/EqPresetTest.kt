package com.expressive.music.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class EqPresetTest {

    @Test
    fun `fromId resolves known presets and defaults to FLAT`() {
        assertEquals(EqPreset.BASS, EqPreset.fromId("bass"))
        assertEquals(EqPreset.ROCK, EqPreset.fromId("rock"))
        assertEquals(EqPreset.VOCAL, EqPreset.fromId("vocal"))
        assertEquals(EqPreset.FLAT, EqPreset.fromId("unknown"))
        assertEquals(EqPreset.FLAT, EqPreset.fromId(null))
    }

    @Test
    fun `all presets define 5 equalizer bands`() {
        EqPreset.entries.forEach { preset ->
            assertEquals(5, preset.gainsPermille.size)
        }
    }
}
