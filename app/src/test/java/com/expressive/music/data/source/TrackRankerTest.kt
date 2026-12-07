package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackRankerTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        sourceId: String,
        durationMs: Long,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = null,
        durationMs = durationMs,
        artworkUri = null,
        playbackUri = "https://example.com/$id.m4a",
        sourceId = sourceId,
        sourceName = sourceId,
    )

    @Test
    fun `prefers exact full track over 30s preview`() {
        val preview = track("1", "Blinding Lights", "The Weeknd", "itunes", 30_000L)
        val full = track("2", "Blinding Lights", "The Weeknd", "ytmusic", 200_000L)
        val unrelated = track("3", "Blinding Lights Remix 1 Hour", "DJ X", "ytmusic", 3_600_000L)

        val ranked = TrackRanker.rank(listOf(unrelated, preview, full), "the weeknd blinding lights")
        assertEquals("2", ranked.first().id)
    }

    @Test
    fun `matches cyrillic artist and title`() {
        val wrong = track("a", "Звезда по имени Солнце", "Кино", "ytmusic", 225_000L)
        val exact = track("b", "Группа крови", "Кино", "ytmusic", 285_000L)

        val ranked = TrackRanker.rank(listOf(wrong, exact), "кино группа крови")
        assertEquals("b", ranked.first().id)
    }
}
