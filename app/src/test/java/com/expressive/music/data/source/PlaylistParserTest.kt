package com.expressive.music.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistParserTest {

    private val playlist = """
        #EXTM3U
        #EXTINF:123,Artist - First
        /audio/one.mp3
        #EXTINF:45,Second track
        https://cdn.example.com/two.ogg
        # some comment
        ./three.flac
    """.trimIndent()

    @Test
    fun `parses extended m3u entries`() {
        val entries = PlaylistParser.parse(playlist, "https://example.com/list.m3u")

        assertEquals(3, entries.size)
        assertEquals("Artist - First", entries[0].title)
        assertEquals(123_000L, entries[0].durationMs)
        assertEquals("https://example.com/audio/one.mp3", entries[0].url)
        assertEquals("Second track", entries[1].title)
        assertEquals("https://cdn.example.com/two.ogg", entries[1].url)
        assertEquals("https://example.com/three.flac", entries[2].url)
        assertEquals(null, entries[2].title)
    }

    @Test
    fun `detects playlist-like payloads`() {
        assertTrue(PlaylistParser.looksLikePlaylist("#EXTM3U\n#EXTINF:-1,x\nhttp://a/b.mp3"))
        assertTrue(!PlaylistParser.looksLikePlaylist("<html><body>hello</body></html>"))
    }
}
