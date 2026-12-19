package com.aura.music

import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.Song
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 4 features against the real YouTube. Skipped unless AURA_LIVE_TESTS=1.
 * Prints what it found so the results can be eyeballed too.
 */
class LivePhase4Test {

    companion object {
        private lateinit var youtube: YouTubeClient

        @JvmStatic
        @BeforeClass
        fun setUp() {
            assumeTrue("Set AURA_LIVE_TESTS=1 to run", System.getenv("AURA_LIVE_TESTS") == "1")
            youtube = YouTubeClient(OkHttpDownloader(OkHttpClient()), System.getenv("AURA_COUNTRY") ?: "LK")
        }
    }

    private fun show(label: String, songs: List<Song>) {
        println("\n=== $label → ${songs.size}")
        songs.take(12).forEach { println("  ${it.title} — ${it.artist} [${it.durationMs / 1000}s] ${it.artworkUrl?.take(50)}") }
    }

    @Test
    fun suggestions() {
        val s = runBlocking { youtube.suggestions("sinhala so") }
        println("\n=== suggestions: $s")
        assertTrue(s.isNotEmpty())
    }

    @Test
    fun trendingHasSongs() {
        val songs = runBlocking { youtube.trending() }
        show("trending", songs)
        assertTrue(songs.size >= 10)
        assertEquals(songs.size, songs.map { it.id }.toSet().size)
    }

    @Test
    fun newSinhalaSongs() {
        val year = LocalDate.now().year
        val songs = runBlocking {
            youtube.newSongs(listOf("new sinhala songs $year"), listOf("new sinhala songs $year"), 120, englishOnly = false, requireOfficial = false)
        }
        show("new sinhala", songs)
        assertTrue(songs.size >= 8)
        assertTrue(songs.all { it.durationMs in 90_000..480_000 })
    }

    @Test
    fun newEnglishReleases() {
        val year = LocalDate.now().year
        val songs = runBlocking {
            youtube.newSongs(
                emptyList(),
                listOf("new english songs official music video $year", "new pop songs official video $year", "new english song november 2026 official video"),
                75, englishOnly = true, requireOfficial = true, country = "US",
            )
        }
        show("new releases", songs)
        assertTrue(songs.size >= 5)
    }

    @Test
    fun artistPageHasSongsAndAlbums() {
        val details = runBlocking { youtube.artist("Taylor Swift", null) }
        println("\n=== artist ${details.artist}")
        show("top songs", details.topSongs)
        details.albums.take(6).forEach { println("  album ${it.title} — ${it.artist} ${it.id}") }
        assertNotNull(details.artist.id)
        assertTrue(details.topSongs.size >= 5)
        assertTrue(details.albums.isNotEmpty())

        val sinhala = runBlocking { youtube.artist("Bathiya & Santhush", null) }
        println("\n=== artist ${sinhala.artist}")
        show("top songs", sinhala.topSongs)
        assertTrue(sinhala.topSongs.isNotEmpty())
    }

    @Test
    fun albumPageAndAlbumLookup() {
        val album = runBlocking { youtube.searchAlbums("Taylor Swift 1989") }.first()
        val page = runBlocking { youtube.collection(album.id, album.artworkUrl) }
        println("\n=== album ${page.title} by ${page.subtitle} art=${page.artworkUrl}")
        show("tracks", page.songs)
        assertTrue(page.isAlbum)
        assertTrue(page.songs.size >= 10)
        assertTrue(page.subtitle.contains("Taylor Swift"))

        val song = runBlocking { youtube.searchSongs("Blank Space Taylor Swift") }.first()
        val found = runBlocking { youtube.findAlbumOf(song) }
        println("\n=== ${song.title} is on album: $found")
        assertNotNull(found)

        val playlists = runBlocking { youtube.searchPlaylists("sinhala love songs") }
        println("\n=== playlists: ${playlists.take(3)}")
        assertTrue(playlists.isNotEmpty())
        val pl = runBlocking { youtube.collection(playlists.first().id, null) }
        show("playlist ${pl.title} by ${pl.subtitle}", pl.songs)
        assertTrue(!pl.isAlbum && pl.songs.isNotEmpty())
    }
}
