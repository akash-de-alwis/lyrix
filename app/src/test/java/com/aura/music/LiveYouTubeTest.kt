package com.aura.music

import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.StreamResolver
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.player.YouTubeStreamInterceptor
import com.aura.music.util.formatDuration
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Talks to the real YouTube. Skipped unless the environment variable
 * AURA_LIVE_TESTS=1 is set, so normal builds never depend on the internet.
 */
class LiveYouTubeTest {

    companion object {
        private lateinit var youtube: YouTubeClient
        private val streamClient = OkHttpClient.Builder()
            .addInterceptor(YouTubeStreamInterceptor())
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        @JvmStatic
        @BeforeClass
        fun setUp() {
            assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")
            youtube = YouTubeClient(OkHttpDownloader(OkHttpClient()), System.getenv("AURA_COUNTRY") ?: "LK")
        }
    }

    private fun search(query: String) = runBlocking { youtube.searchSongs(query) }.also { songs ->
        println("\n=== \"$query\" → ${songs.size} results")
        songs.take(6).forEach { println("  ${it.title} — ${it.artist} [${formatDuration(it.durationMs)}] id=${it.id} art=${it.artworkUrl?.take(60)}") }
    }

    /** Resolves the first result, then fetches audio bytes at the start and in the middle, like the player does. */
    private fun checkPlayable(videoId: String, expectedMinDurationMs: Long = 0) {
        val audio = runBlocking { StreamResolver(youtube).resolve(videoId) }
        println("  stream: ${if (audio.isOpus) "opus" else "m4a"} ${audio.bitrate / 1000} kbps, expires ${java.util.Date(audio.expiresAtMs)}")

        val start = streamClient.newCall(Request.Builder().url(audio.url).header("Range", "bytes=0-").build()).execute()
        val total = start.body.contentLength()
        val head = start.body.source().readByteArray(64 * 1024)
        start.close()
        println("  start request: HTTP ${start.code}, ${total / 1024} KB in total")
        assertEquals(200, start.code)
        assertTrue(head.size == 64 * 1024)

        val mid = total / 2
        val seek = streamClient.newCall(Request.Builder().url(audio.url).header("Range", "bytes=$mid-").build()).execute()
        println("  seek request: HTTP ${seek.code}, Content-Range=${seek.header("Content-Range")}, length=${seek.body.contentLength()}")
        assertEquals(206, seek.code)
        assertEquals(total - mid, seek.body.contentLength())
        seek.close()

        if (expectedMinDurationMs > 0) {
            // Download the whole long song to prove YouTube doesn't cut it off part way.
            val t0 = System.nanoTime()
            val whole = streamClient.newCall(Request.Builder().url(audio.url).build()).execute()
            val bytes = whole.body.source().use { src -> var n = 0L; val buf = okio.Buffer(); while (true) { val r = src.read(buf, 256 * 1024); if (r < 0) break; n += r; buf.clear() }; n }
            val secs = (System.nanoTime() - t0) / 1e9
            println("  full download: ${bytes / 1024} KB of ${total / 1024} KB in ${"%.1f".format(secs)} s")
            assertEquals(total, bytes)
        }
    }

    @Test
    fun recentEnglishHit() {
        val songs = search("Jamie Miller Babydoll")
        assertTrue(songs.isNotEmpty())
        checkPlayable(songs.first().id)
    }

    @Test
    fun recentSinhalaSongRomanised() {
        val songs = search("Adare Wediwela Piyath Rajapakse")
        assertTrue(songs.isNotEmpty())
        checkPlayable(songs.first().id)
    }

    @Test
    fun sinhalaScript() {
        val songs = search("ආදරේ වැඩිවෙලා")
        assertTrue(songs.isNotEmpty())
        checkPlayable(songs.first().id)
    }

    @Test
    fun romanisedSinhalaWord() {
        assertTrue(search("sindu").isNotEmpty())
        assertTrue(search("sinhala sindu").isNotEmpty())
    }

    @Test
    fun longSongOverTenMinutes() {
        val songs = search("All Too Well 10 Minute Version Taylor's Version")
        val long = songs.first { it.durationMs > 10 * 60_000 }
        println("  chosen long song: ${long.title} [${formatDuration(long.durationMs)}]")
        checkPlayable(long.id, expectedMinDurationMs = 10 * 60_000)
    }

    @Test
    fun unavailableVideoIsReportedAsSuch() {
        val error = runCatching { runBlocking { youtube.resolveAudio("aaaaaaaaaaa") } }.exceptionOrNull()
        println("\n=== bad id → ${error?.javaClass?.simpleName}: ${error?.message?.take(100)} → ${com.aura.music.data.youtube.classifyError(error!!)}")
        assertEquals(com.aura.music.domain.model.ErrorKind.VideoUnavailable, com.aura.music.data.youtube.classifyError(error))
    }
}

class LiveChunkSpeedTest {
    @Test
    fun chunkedDownloadSpeed() {
        assumeTrue(System.getenv("AURA_LIVE_TESTS") == "1")
        val yt = YouTubeClient(OkHttpDownloader(OkHttpClient()), "LK")
        val audio = runBlocking { yt.resolveAudio("7SqC7_f_-0M") }
        println("art sample: " + runBlocking { yt.searchSongs("Babydoll Jamie Miller") }.first().artworkUrl)
        val client = OkHttpClient.Builder().addInterceptor(YouTubeStreamInterceptor()).build()
        for (chunk in listOf(512 * 1024L, 2 * 1024 * 1024L)) {
            val t0 = System.nanoTime(); var pos = 0L; var total = Long.MAX_VALUE
            while (pos < total && pos < 8 * 1024 * 1024) {
                val r = client.newCall(Request.Builder().url(audio.url).header("Range", "bytes=$pos-${pos + chunk - 1}").build()).execute()
                total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: total
                val n = r.body.bytes().size; r.close(); if (n == 0) break; pos += n
            }
            println("chunk ${chunk / 1024} KB: ${pos / 1024} KB in ${"%.1f".format((System.nanoTime() - t0) / 1e9)} s")
        }
    }
}
