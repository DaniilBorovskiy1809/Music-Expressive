package com.expressive.music.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parses timestamps, sorts lines and skips metadata`() {
        val lrc = """
            [ti:Test Song]
            [ar:Test Artist]
            [offset:500]
            [00:12.50]First line
            [00:05][00:40.25]Second line
            no timestamps at all
        """.trimIndent()

        val lines = LrcParser.parse(lrc)

        assertEquals(3, lines.size)
        // offset сдвигает всё на 500 мс назад
        assertEquals(4_500, lines[0].timeMs)
        assertEquals("Second line", lines[0].text)
        assertEquals(12_000, lines[1].timeMs)
        assertEquals("First line", lines[1].text)
        assertEquals(39_750, lines[2].timeMs)
    }

    @Test
    fun `supports different fractional precision`() {
        val lrc = "[01:02]a\n[01:03.4]b\n[01:04.56]c\n[01:05.789]d"
        val lines = LrcParser.parse(lrc)

        assertEquals(listOf(62_000L, 63_400L, 64_560L, 65_789L), lines.map { it.timeMs })
    }

    @Test
    fun `round trips through lrc serialization`() {
        val original = LrcParser.parse("[00:10.00]Hello\n[00:20.50]World")
        val serialized = LrcParser.toLrc(original)
        val restored = LrcParser.parse(serialized)

        assertEquals(original, restored)
        assertTrue(serialized.contains("[00:20.50]World"))
    }

    @Test
    fun `detects lrc format`() {
        assertTrue(LrcParser.isLrc("[00:01.00]hey"))
        assertEquals(emptyList<com.expressive.music.data.model.LyricLine>(), LrcParser.parse("just plain text"))
    }
}
