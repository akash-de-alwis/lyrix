package com.aura.music

import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.ArtistSuggestions
import com.aura.music.domain.model.MusicLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Phase 9J against the real YouTube: the setup's suggested artists. Skipped unless AURA_LIVE_TESTS=1. */
class LivePhase9JTest {
    private val youtube = YouTubeClient(OkHttpDownloader(OkHttpClient()), "LK")

    private fun live() = assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")

    /** Every name in our lists must be found by the artist search, with a photo. */
    @Test
    fun everySuggestedArtistIsFound() = runBlocking {
        live()
        val names = (MusicLanguage.entries.flatMap { it.artists } + ArtistSuggestions.byGenre.values.flatten()).distinct()
        val missing = names.filter { name ->
            delay(150)
            val found = youtube.findArtist(name)
            if (found?.artworkUrl == null) println("### missing: $name → " + youtube.searchArtists(name).take(4).joinToString { it.name })
            found?.artworkUrl == null
        }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun aChosenArtistHasSongsToGrowFrom() = runBlocking {
        live()
        for (name in listOf("Bathiya & Santhush", "Dua Lipa", "BTS", "A. R. Rahman")) {
            val songs = youtube.songsBy(name, youtube.findArtist(name)?.id)
            println("### $name: " + songs.take(4).joinToString { "${it.title} (${it.artist})" })
            assertTrue(name, songs.size >= 3)
        }
    }
}
