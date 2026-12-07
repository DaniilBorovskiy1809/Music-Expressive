package com.expressive.music.ui.home

import com.expressive.music.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WaveInterleaveTest {

    private fun track(id: String, artist: String) = Track(
        id = id,
        title = "Track $id",
        artist = artist,
        playbackUri = "https://example.com/$id.m4a",
        sourceId = "ytmusic",
        sourceName = "YouTube Music",
    )

    @Test
    fun `interleaveByArtist avoids consecutive tracks from the same artist when alternatives exist`() {
        val input = listOf(
            track("1", "Linkin Park"),
            track("2", "Linkin Park"),
            track("3", "Daft Punk"),
            track("4", "Daft Punk"),
            track("5", "Кино"),
        )

        val result = HomeViewModel.interleaveByArtist(input)
        assertEquals(input.size, result.size)
        for (i in 1 until result.size) {
            assertNotEquals(result[i - 1].artist.lowercase(), result[i].artist.lowercase())
        }
    }
}
