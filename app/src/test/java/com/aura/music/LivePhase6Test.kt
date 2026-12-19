package com.aura.music

import com.aura.music.data.lyrics.LrcLibClient
import com.aura.music.data.lyrics.LyricsFinder
import com.aura.music.data.lyrics.LyricsMatcher
import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.Song
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/** Phase 6 against the real LRCLIB and YouTube. Skipped unless AURA_LIVE_TESTS=1. */
class LivePhase6Test {

    companion object {
        private lateinit var finder: LyricsFinder
        private lateinit var youtube: YouTubeClient

        @JvmStatic
        @BeforeClass
        fun setUp() {
            assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")
            val http = OkHttpClient()
            finder = LyricsFinder(LrcLibClient(http))
            youtube = YouTubeClient(OkHttpDownloader(http), "LK")
        }
    }

    private fun find(song: Song) = runBlocking {
        val query = LyricsMatcher.queryFor(song, 0)
        finder.find(query).also { l ->
            println("\n=== $query → synced=${l?.isSynced} lines=${l?.lines?.size} first=${l?.lines?.firstOrNull()}")
        }
    }

    @Test
    fun englishHitHasSyncedLyrics() {
        val lyrics = find(Song("4NRXx6U8ABQ", "Blinding Lights", "The Weeknd", 200_000))
        assertNotNull(lyrics)
        assertTrue(lyrics!!.isSynced)
    }

    @Test
    fun youtubeVideoTitleStillMatches() {
        val lyrics = find(Song("x", "The Weeknd - Blinding Lights (Official Audio)", "TheWeekndVEVO", 201_000))
        assertNotNull(lyrics)
        assertTrue(lyrics!!.isSynced)
    }

    @Test
    fun sinhalaSongHasLyrics() {
        val lyrics = find(Song("x", "Manike Mage Hithe", "Yohani", 163_000))
        assertNotNull(lyrics)
    }

    @Test
    fun madeUpSongHasNone() {
        val lyrics = find(Song("x", "Zzqx Not A Real Song Title 9182", "Nobody Atall", 200_000))
        assertTrue(lyrics == null)
    }

    @Test
    fun qualitySettingPicksSmallerStreams() = runBlocking {
        val id = "4NRXx6U8ABQ"
        val low = youtube.resolveAudio(id, AudioQuality.Low)
        val normal = youtube.resolveAudio(id, AudioQuality.Normal)
        val high = youtube.resolveAudio(id, AudioQuality.High)
        println("\n=== bitrates low=${low.bitrate} normal=${normal.bitrate} high=${high.bitrate}")
        assertTrue(low.bitrate <= normal.bitrate && normal.bitrate <= high.bitrate)
        assertTrue(low.bitrate < high.bitrate)
    }
}
