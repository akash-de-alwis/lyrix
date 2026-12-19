package com.aura.music

import com.aura.music.data.downloads.OkHttpRangeFetcher
import com.aura.music.data.downloads.RangeDownloader
import com.aura.music.data.downloads.YouTubeLinkSource
import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.AudioQuality
import com.aura.music.player.YouTubeStreamInterceptor
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Phase 7 against the real YouTube: downloads a whole song. Skipped unless AURA_LIVE_TESTS=1. */
class LivePhase7Test {

    @Test
    fun downloadsARealSongCompletely() = runBlocking {
        assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")
        val http = OkHttpClient()
        val youtube = YouTubeClient(OkHttpDownloader(http), "LK")
        val streamHttp = http.newBuilder().addInterceptor(YouTubeStreamInterceptor()).build()
        val part = File.createTempFile("aura-live", ".part").apply { deleteOnExit() }
        val started = System.currentTimeMillis()
        val link = RangeDownloader(OkHttpRangeFetcher(streamHttp)).download(
            part = part,
            partItag = 0,
            links = YouTubeLinkSource(youtube, "4NRXx6U8ABQ", AudioQuality.Normal),
        )
        val seconds = (System.currentTimeMillis() - started) / 1000.0
        println("\n=== itag ${link.itag} ${link.extension} ${link.bitrate / 1000} kbps: ${part.length()} bytes in $seconds s")
        assertTrue(link.totalBytes > 500_000)
        assertEquals(link.totalBytes, part.length())
        val head = part.inputStream().use { it.readNBytes(8) }
        // webm files start with the EBML mark 1A 45 DF A3; m4a files have "ftyp" at byte 4.
        val isWebm = head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        val isM4a = String(head, 4, 4) == "ftyp"
        assertTrue("not an audio file", isWebm || isM4a)
    }
}
