package com.aura.music

import com.aura.music.data.artist.ArtistAboutRepository
import com.aura.music.data.artist.WikipediaClient
import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Phase 9C against the real YouTube and Wikipedia: "About the artist". Skipped unless AURA_LIVE_TESTS=1. */
class LivePhase9CTest {

    private val http = OkHttpClient.Builder().build()

    private fun live() = assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")

    @Test
    fun aboutTheArtistForEnglishAndSinhalaArtists() = runBlocking {
        live()
        val repo = ArtistAboutRepository(YouTubeClient(OkHttpDownloader(http), "LK"), WikipediaClient(http))
        for (name in listOf("Dua Lipa", "Bathiya N Santhush", "The Weeknd, Daft Punk", "Senanayaka Weraliyadda")) {
            val started = System.currentTimeMillis()
            val about = repo.aboutArtistOf(name)
            println(
                "=== $name (${System.currentTimeMillis() - started} ms): ${about?.name} · photo=${about?.photoUrl != null} · " +
                    "subs=${about?.subscribers} · bio=${about?.bio?.take(90)}",
            )
            assertNotNull(about)
            assertNotNull(about!!.photoUrl)
            delay(1_000)
        }
    }

    @Test
    fun wikipediaKnowsBigArtistsAndSkipsUnknownOnes() = runBlocking {
        live()
        val wiki = WikipediaClient(http)
        val dua = wiki.bioFor("Dua Lipa")
        println("=== Dua Lipa: ${dua?.title} → ${dua?.summary?.take(100)}")
        assertTrue(dua?.summary?.contains("singer") == true)
        val queen = wiki.bioFor("Queen")
        println("=== Queen: ${queen?.title}")
        assertTrue(queen?.title == "Queen (band)")
        val nobody = wiki.bioFor("Zxqv Plorbington")
        assertNull(nobody)
    }
}
