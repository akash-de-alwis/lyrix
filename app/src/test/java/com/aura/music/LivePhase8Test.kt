package com.aura.music

import com.aura.music.data.importer.TrackMatcher
import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.looseName
import com.aura.music.domain.model.MatchStatus
import com.aura.music.domain.model.SpotifyTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Phase 8 against the real YouTube: radio and Spotify matching. Skipped unless AURA_LIVE_TESTS=1. */
class LivePhase8Test {

    private fun client(): YouTubeClient {
        assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")
        return YouTubeClient(OkHttpDownloader(OkHttpClient.Builder().build()), "LK")
    }

    @Test
    fun radioGivesSimilarSongs() = runBlocking {
        val youtube = client()
        val started = System.currentTimeMillis()
        val radio = youtube.radio("4NRXx6U8ABQ") // The Weeknd – Blinding Lights
        println("\n=== radio: ${radio.size} songs in ${System.currentTimeMillis() - started} ms")
        radio.take(10).forEach { println("  ${it.title} – ${it.artist}") }
        assertTrue(radio.size >= 10)
        assertFalse(radio.any { it.id == "4NRXx6U8ABQ" })
        assertEquals(radio.size, radio.map { it.id }.toSet().size)
        assertTrue(radio.all { it.durationMs in 90_000..480_000 })
    }

    @Test
    fun spotifySongsAreMatched() = runBlocking {
        val youtube = client()
        val tracks = listOf(
            SpotifyTrack("Blinding Lights", listOf("The Weeknd"), "After Hours", 200_040),
            SpotifyTrack("Levitating (feat. DaBaby)", listOf("Dua Lipa", "DaBaby"), "Future Nostalgia", 203_064),
            SpotifyTrack("Bohemian Rhapsody - Remastered 2011", listOf("Queen"), "A Night At The Opera", 354_320),
            SpotifyTrack("Handana Tharam", listOf("Senanayaka Weraliyadda"), "", 218_000),
        )
        for (track in tracks) {
            val ranked = TrackMatcher.rank(track, youtube.matchSearch(TrackMatcher.query(track), videos = false))
            val status = TrackMatcher.decide(ranked)
            val best = ranked.first()
            println("=== ${track.title}: $status → ${best.title} – ${best.artist} (${best.durationMs / 1000}s, score ${best.score})")
            ranked.drop(1).take(3).forEach { println("    also: ${it.title} – ${it.artist} (${it.durationMs / 1000}s, ${it.score})") }
            assertEquals(MatchStatus.Matched, status)
            assertTrue(looseName(best.artist).contains(looseName(track.artists.first())))
            delay(1_200)
        }
    }
}
