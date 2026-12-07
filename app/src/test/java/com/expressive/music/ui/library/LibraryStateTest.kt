package com.expressive.music.ui.library

import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryStateTest {

    @Test
    fun `tracksOf matches artist using normalized names`() {
        val tracks = listOf(
            Track(
                id = "1",
                title = "One More Time",
                artist = "Daft Punk",
                playbackUri = "https://example.com/1.m4a",
                sourceId = "tidal",
                sourceName = "Tidal",
            ),
            Track(
                id = "2",
                title = "Harder Better Faster Stronger",
                artist = "daft punk",
                playbackUri = "https://example.com/2.m4a",
                sourceId = "ytmusic",
                sourceName = "YouTube Music",
            ),
            Track(
                id = "3",
                title = "Other",
                artist = "Justice",
                playbackUri = "https://example.com/3.m4a",
                sourceId = "tidal",
                sourceName = "Tidal",
            ),
        )

        val state = LibraryState(tracks = tracks)
        val matched = state.tracksOf(Artist(name = "Daft Punk", trackCount = 2))
        assertEquals(listOf("1", "2"), matched.map { it.id })
    }
}
