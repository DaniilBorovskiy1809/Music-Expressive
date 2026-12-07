package com.expressive.music.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrclibApiTest {

    @Test
    fun `strips official video and audio tags`() {
        assertEquals("Blinding Lights", LrclibApi.cleanTitle("Blinding Lights (Official Video)"))
        assertEquals("Starboy", LrclibApi.cleanTitle("Starboy [Official Music Video]"))
        assertEquals("After Hours", LrclibApi.cleanTitle("After Hours (Official Audio)"))
    }

    @Test
    fun `strips featuring and remastered suffixes`() {
        assertEquals("Midnight City", LrclibApi.cleanTitle("Midnight City (Remastered 2023)"))
        assertEquals("Save Your Tears", LrclibApi.cleanTitle("Save Your Tears (feat. Ariana Grande)"))
        assertEquals("One More Time", LrclibApi.cleanTitle("One More Time ft. Romanthony"))
    }

    @Test
    fun `preserves clean titles`() {
        assertEquals("Группа крови", LrclibApi.cleanTitle("Группа крови"))
        assertEquals("Bohemian Rhapsody", LrclibApi.cleanTitle("Bohemian Rhapsody"))
    }
}
