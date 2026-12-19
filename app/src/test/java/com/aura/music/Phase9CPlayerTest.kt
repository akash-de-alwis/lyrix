package com.aura.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.aura.music.data.artist.WikipediaClient
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaySource
import com.aura.music.player.PlaybackState
import com.aura.music.player.RepeatMode
import com.aura.music.player.SourceKind
import com.aura.music.player.effects.BassMeter
import com.aura.music.ui.SongActions
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.argbToHsl
import com.aura.music.ui.player.compactCount
import com.aura.music.ui.player.upcoming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Phase 9C: the bass meter behind the cover glow, and the new player page's helpers. */
class Phase9CPlayerTest {

    @After
    fun stopListening() {
        BassMeter.listenForTest(false)
    }

    /** Feeds [seconds] of a sine at [hz] (stereo, 48 kHz) in the processor's 1024-frame blocks. */
    private fun feedSine(hz: Double, seconds: Double, amplitude: Float = 0.5f) {
        val rate = 48_000
        val block = 1024
        val left = FloatArray(block)
        val right = FloatArray(block)
        var n = 0
        val total = (rate * seconds).toInt()
        while (n < total) {
            for (i in 0 until block) {
                val v = (amplitude * sin(2 * PI * hz * (n + i) / rate)).toFloat()
                left[i] = v
                right[i] = v
            }
            BassMeter.feed(left, right, block, rate)
            n += block
        }
    }

    /** The level as heard right after the audio was "played". */
    private fun heardNow() = BassMeter.levelAt(System.nanoTime() + BassMeter.LatencyNanos)

    @Test
    fun `a bass note lights the meter but a high note does not`() {
        BassMeter.listenForTest(true)
        feedSine(60.0, 0.5)
        val bass = heardNow()
        assertTrue("60 Hz at half volume should read strong, was $bass", bass > 0.7f)

        feedSine(5_000.0, 0.5)
        val treble = heardNow()
        assertTrue("5 kHz should barely move the bass meter, was $treble", treble < 0.15f)
    }

    @Test
    fun `quiet bass reads lower than loud bass, and silence reads zero`() {
        BassMeter.listenForTest(true)
        feedSine(80.0, 0.4, amplitude = 0.05f)
        val quiet = heardNow()
        feedSine(80.0, 0.4, amplitude = 0.6f)
        val loud = heardNow()
        assertTrue("quiet $quiet should be below loud $loud", quiet < loud - 0.2f)
        feedSine(80.0, 0.6, amplitude = 0f)
        assertEquals(0f, heardNow(), 0.02f)
    }

    @Test
    fun `stale audio (paused) reads zero`() {
        BassMeter.listenForTest(true)
        feedSine(60.0, 0.3)
        assertEquals(0f, BassMeter.levelAt(System.nanoTime() + 10_000_000_000L), 0f)
    }

    @Test
    fun `nothing is measured while nobody listens`() {
        BassMeter.listenForTest(false)
        feedSine(60.0, 0.3)
        assertEquals(0f, heardNow(), 0f)
    }

    @Test
    fun `the level flow follows the music while collected`() = runBlocking {
        val seen = mutableListOf<Float>()
        val watcher = launch(Dispatchers.Default) { BassMeter.level.collect { seen += it } }
        delay(100) // let the meter notice it is being watched
        feedSine(60.0, 0.5)
        delay(BassMeter.LatencyNanos / 1_000_000 + 60)
        watcher.cancel()
        assertTrue("the flow should have shown a strong bass, saw max ${seen.maxOrNull()}", (seen.maxOrNull() ?: 0f) > 0.7f)
    }

    @Test
    fun `bass levels map loudness in decibels`() {
        assertEquals(0f, BassMeter.toLevel(0f), 0f)
        assertEquals(1f, BassMeter.toLevel(1f), 0f)
        val mid = BassMeter.toLevel(0.1f) // -20 dB
        assertTrue(mid in 0.3f..0.6f)
    }

    // ------------------------------------------------------------ Up next card

    private fun song(n: Int) = Song("id$n", "Song $n", "Artist", 200_000)

    @Test
    fun `up next shows the next two songs in play order`() {
        val queue = (0 until 5).map(::song)
        val state = PlaybackState(current = queue[1], queue = queue, currentIndex = 1, playOrder = listOf(3, 1, 4, 0, 2))
        assertEquals(listOf(4, 0), upcoming(state).map { it.first })
        assertEquals("Song 4", upcoming(state).first().second.title)
    }

    @Test
    fun `up next wraps around only when repeating the queue`() {
        val queue = (0 until 3).map(::song)
        val atEnd = PlaybackState(current = queue[2], queue = queue, currentIndex = 2, playOrder = listOf(0, 1, 2))
        assertTrue(upcoming(atEnd).isEmpty())
        assertEquals(listOf(0, 1), upcoming(atEnd.copy(repeatMode = RepeatMode.All)).map { it.first })
    }

    @Test
    fun `subscriber counts are short`() {
        assertEquals("950", compactCount(950))
        assertEquals("45.6K", compactCount(45_600))
        assertEquals("1.2M", compactCount(1_234_567))
        assertEquals("120M", compactCount(120_400_000))
        assertEquals("2B", compactCount(2_000_000_000))
    }

    // ------------------------------------------------------------ About the artist

    @Test
    fun `wikipedia pages are only used when the title is the artist`() {
        assertEquals("Dua Lipa", WikipediaClient.pickTitle("Dua Lipa", listOf("Future Nostalgia", "Dua Lipa")))
        assertEquals("Drake (musician)", WikipediaClient.pickTitle("Drake", listOf("Drake Bell", "Drake (musician)")))
        assertEquals("Queen (band)", WikipediaClient.pickTitle("Queen", listOf("Queen (band)", "Queen Elizabeth II")))
        assertEquals(
            "Bathiya and Santhush",
            WikipediaClient.pickTitle("Bathiya N Santhush", listOf("Sri Lankan music", "Bathiya and Santhush")),
        )
        assertNull(WikipediaClient.pickTitle("Master Sir", listOf("Master Sergeant", "Sir Master (film)")))
        assertNull(WikipediaClient.pickTitle("Mercury", listOf("Mercury (planet)")))
    }

    @Test
    fun `duos are also searched the way wikipedia writes them`() {
        assertEquals(listOf("Bathiya N Santhush", "Bathiya and Santhush"), WikipediaClient.searchSpellings("Bathiya N Santhush"))
        assertEquals(listOf("Simon & Garfunkel", "Simon and Garfunkel"), WikipediaClient.searchSpellings("Simon & Garfunkel"))
        assertEquals(listOf("Dua Lipa"), WikipediaClient.searchSpellings("Dua Lipa"))
        // A name that merely contains the letter n is left alone.
        assertEquals(listOf("Nirvana"), WikipediaClient.searchSpellings("Nirvana"))
    }

    @Test
    fun `wikipedia summaries lose pronunciation clutter`() {
        assertEquals(
            "Dua Lipa is an English singer and songwriter.",
            WikipediaClient.tidy("Dua Lipa (  DOO-ə LEE-pə; Albanian: [ˈdua ˈlipa] ; born 22 August 1995) is an English singer and songwriter."),
        )
        assertEquals(
            "Bathiya & Santhush, also known as BnS, are a Sri Lankan pop duo (BnS).",
            WikipediaClient.tidy("Bathiya & Santhush (Sinhala: බතිය සහ සන්තුෂ්), also known as BnS, are a Sri Lankan pop duo (BnS)."),
        )
        assertEquals(
            "a duo of Bathiya Jayakody and Santhush Weeraman.",
            WikipediaClient.tidy("a duo of Bathiya Jayakody (born on 22 December 1976) and Santhush Weeraman (born 5 September 1977)."),
        )
    }

    @Test
    fun `only music pages count as an artist summary`() {
        assertTrue(WikipediaClient.looksLikeMusician("English singer (born 1995)", ""))
        assertTrue(WikipediaClient.looksLikeMusician("", "Bathiya and Santhush are a Sri Lankan pop duo."))
        assertTrue(!WikipediaClient.looksLikeMusician("Planet in the Solar System", "Mercury is the first planet from the Sun."))
    }

    // ------------------------------------------------------------ colours and "Playing from"

    @Test
    fun `player shades stay readable and greys stay grey`() {
        val colors = PlayerColors.fromArgb(Color(0xFFE91E63).toArgb(), Color(0xFF3A0A1A).toArgb())
        val accent = argbToHsl(colors.accent.toArgb())
        assertTrue(accent[2] in 0.45f..0.51f)
        assertTrue(argbToHsl(colors.card.toArgb())[2] in 0.14f..0.19f)
        val grey = PlayerColors.fromArgb(Color(0xFF777777).toArgb(), Color(0xFF222222).toArgb())
        assertTrue("grey covers must not turn red", argbToHsl(grey.accent.toArgb())[1] < 0.05f)
    }

    @Test
    fun `song actions tell the player where the queue came from`() {
        var played: PlaySource? = PlaySource(SourceKind.Home, "unset")
        var listed: PlaySource? = null
        val base = SongActions(
            playFrom = { _, from -> played = from },
            playAllFrom = { _, _, _, from -> listed = from },
            playNext = {},
            addToQueue = {},
            openMenu = { _, _ -> },
        )
        base.play(song(1))
        assertNull(played)
        val album = PlaySource(SourceKind.Album, "Future Nostalgia")
        val fromAlbum = base.withSource(album)
        fromAlbum.playAll(listOf(song(1), song(2)), 0, false)
        assertEquals(album, listed)
        fromAlbum.play(song(2))
        assertEquals(album, played)
    }
}
