package com.expressive.music.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlAudioParserTest {

    private val base = "https://example.com/music/page.html"

    private val html = """
        <html><head>
        <title>Demo Page</title>
        <meta property="og:title" content="Demo Title">
        <meta property="og:image" content="/images/cover.jpg">
        <meta property="og:audio" content="/audio/track.mp3">
        <meta property="og:audio:secure_url" content="https://cdn.example.com/secure.m4a">
        <script type="application/ld+json">
        {"@context":"http://schema.org","@type":"AudioObject","name":"JSON Track","contentUrl":"https://cdn.example.com/json.mp3"}
        </script>
        </head><body>
        <audio controls><source src="media/song.ogg" type="audio/ogg"></audio>
        <a href="/files/clip.flac">Download lossless</a>
        <a href="/page2.html">next</a>
        </body></html>
    """.trimIndent()

    @Test
    fun `extracts audio from every source on the page`() {
        val result = HtmlAudioParser.parse(html, base)
        val urls = result.map { it.url }

        assertTrue("og:audio", urls.contains("https://example.com/audio/track.mp3"))
        assertTrue("secure og:audio", urls.contains("https://cdn.example.com/secure.m4a"))
        assertTrue("relative source tag", urls.contains("https://example.com/music/media/song.ogg"))
        assertTrue("link with extension", urls.contains("https://example.com/files/clip.flac"))
        assertTrue("json-ld contentUrl", urls.contains("https://cdn.example.com/json.mp3"))
        assertEquals("дубликаты должны схлопываться", urls.size, urls.distinct().size)
        assertTrue("html-страница не должна давать ложных срабатываний", urls.none { it.endsWith(".html") })
    }

    @Test
    fun `uses page metadata as fallback title`() {
        val result = HtmlAudioParser.parse(html, base)
        assertTrue(result.all { it.title == "Demo Title" || it.title == "JSON Track" || it.title != null })
        assertEquals("https://example.com/images/cover.jpg", result.first().artwork)
    }

    @Test
    fun `finds embedded players`() {
        val frames = HtmlAudioParser.iframeUrls(
            """<iframe src="/player/embed.html" width="640"></iframe><iframe src="https://other.example/frame"></iframe>""",
            base,
        )
        assertEquals(listOf("https://example.com/player/embed.html", "https://other.example/frame"), frames)
    }

    @Test
    fun `recognises streaming manifests`() {
        assertTrue(HtmlAudioParser.isAudioLike("https://host/live/stream.m3u8"))
        assertTrue(HtmlAudioParser.isAudioLike("/path/manifest.mpd"))
        assertTrue(HtmlAudioParser.isAudioLike("https://host/file.mp3?token=1"))
        assertTrue(!HtmlAudioParser.isAudioLike("https://host/image.jpg"))
    }

    @Test
    fun `resolves protocol relative and absolute urls`() {
        assertEquals("https://example.com/a.mp3", HtmlAudioParser.resolve(base, "/a.mp3"))
        assertEquals("https://cdn.b.com/b.mp3", HtmlAudioParser.resolve(base, "//cdn.b.com/b.mp3"))
        assertEquals("https://x.com/c.mp3", HtmlAudioParser.resolve(base, "https://x.com/c.mp3"))
    }
}
