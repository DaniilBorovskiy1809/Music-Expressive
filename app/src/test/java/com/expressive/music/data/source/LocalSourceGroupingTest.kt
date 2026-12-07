package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSourceGroupingTest {

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String,
        album: String? = null,
        albumKey: String? = null,
        artworkUri: String? = null,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumKey = albumKey,
        artworkUri = artworkUri,
        playbackUri = "https://example.com/$id.m4a",
        sourceId = "tidal",
        sourceName = "Tidal",
    )

    @Test
    fun `buildAlbums groups saved online tracks without albumKey using synthetic key`() {
        val t1 = sampleTrack("1", "Numb", "Linkin Park", album = "Meteora", artworkUri = "https://art/1.jpg")
        val t2 = sampleTrack("2", "Faint", "Linkin Park", album = "Meteora")
        val t3 = sampleTrack("3", "Single", "Linkin Park", album = null)

        val albums = LocalSource.buildAlbums(listOf(t1, t2, t3))
        assertEquals(1, albums.size)
        val meteora = albums.first()
        assertEquals("Meteora", meteora.title)
        assertEquals("Linkin Park", meteora.artist)
        assertEquals(2, meteora.trackCount)
        assertEquals("https://art/1.jpg", meteora.artworkUri)
        assertTrue(meteora.key.startsWith("album:"))
    }

    @Test
    fun `buildArtists normalizes casing and skips unknown or blank artists`() {
        val tracks = listOf(
            sampleTrack("1", "Track A", "Daft Punk", artworkUri = "https://art/dp.jpg"),
            sampleTrack("2", "Track B", "daft punk "),
            sampleTrack("3", "Track C", "<unknown>"),
            sampleTrack("4", "Track D", "   "),
            sampleTrack("5", "Track E", "Кино"),
        )

        val artists = LocalSource.buildArtists(tracks)
        assertEquals(2, artists.size)
        assertEquals("Daft Punk", artists[0].name)
        assertEquals(2, artists[0].trackCount)
        assertEquals("https://art/dp.jpg", artists[0].artworkUri)
        assertEquals("Кино", artists[1].name)
        assertEquals(1, artists[1].trackCount)
    }
}
