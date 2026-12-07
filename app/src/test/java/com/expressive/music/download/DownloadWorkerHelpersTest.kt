package com.expressive.music.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadWorkerHelpersTest {

    @Test
    fun `extensionFor prefers accurate MIME type over opaque stream URLs`() {
        val ytStream = "https://rr1---sn.googlevideo.com/videoplayback?expire=12345&itag=251"
        assertEquals("webm", DownloadWorker.extensionFor(ytStream, "audio/webm"))
        assertEquals("m4a", DownloadWorker.extensionFor(ytStream, "audio/mp4"))
        assertEquals("flac", DownloadWorker.extensionFor("https://cdn.tidal.com/stream?token=abc", "audio/flac"))
        assertEquals("mp3", DownloadWorker.extensionFor("https://example.com/song.mp3?v=2", null))
        assertEquals("m4a", DownloadWorker.extensionFor("https://example.com/stream", null))
    }

    @Test
    fun `guessMime maps audio extensions including webm and flac`() {
        assertEquals("audio/webm", DownloadWorker.guessMime("webm"))
        assertEquals("audio/mp4", DownloadWorker.guessMime("m4a"))
        assertEquals("audio/mpeg", DownloadWorker.guessMime("mp3"))
        assertEquals("audio/flac", DownloadWorker.guessMime("flac"))
        assertEquals("audio/ogg", DownloadWorker.guessMime("ogg"))
    }

    @Test
    fun `sanitizeName strips forbidden filesystem characters and handles blanks`() {
        assertEquals("Artist _ Track_Name_", DownloadWorker.sanitizeName("Artist / Track:Name?"))
        assertEquals("track", DownloadWorker.sanitizeName("   "))
        assertEquals(80, DownloadWorker.sanitizeName("a".repeat(120)).length)
    }
}
