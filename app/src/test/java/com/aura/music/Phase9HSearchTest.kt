package com.aura.music

import com.aura.music.data.browse.BrowseRules
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.Song
import com.aura.music.util.SinhalaRuns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 9H: Search's Browse all categories, their covers, and Sinhala text rules. */
class Phase9HSearchTest {

    // ------------------------------------------------------------ categories

    @Test
    fun categories_keepTheOldOrderThenTheNewOnes() {
        val names = BrowseCategories.all.map { it.name }
        assertEquals(
            listOf(
                "Sinhala new", "Sinhala old hits", "Baila", "Sinhala rap", "Pop", "Hip-hop", "Rock", "Chill", "Love songs", "Workout",
                "Bollywood", "Tamil hits", "K-pop", "Party", "Focus", "Sleep", "Acoustic", "Dance",
            ),
            names,
        )
        assertEquals(names.size, BrowseCategories.all.map { it.id }.toSet().size)
        assertTrue(BrowseCategories.all.all { it.query.isNotBlank() })
    }

    @Test
    fun categories_neighbouringTilesNeverShareAColour() {
        val tiles = BrowseCategories.all
        tiles.indices.forEach { i ->
            if (i % 2 == 0 && i + 1 < tiles.size) assertNotEquals("row ${i / 2}", tiles[i].color, tiles[i + 1].color)
            if (i + 2 < tiles.size) assertNotEquals("column under ${tiles[i].name}", tiles[i].color, tiles[i + 2].color)
        }
    }

    @Test
    fun categories_coloursAreSolidAndDarkEnoughForWhiteText() {
        BrowseCategories.all.forEach { g ->
            val argb = g.color
            assertEquals("${g.name} must be opaque", 0xFF, ((argb shr 24) and 0xFF).toInt())
            fun lin(c: Long): Double = ((c and 0xFF) / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            val lum = 0.2126 * lin(argb shr 16) + 0.7152 * lin(argb shr 8) + 0.0722 * lin(argb)
            val contrast = 1.05 / (lum + 0.05)
            assertTrue("${g.name}: white text contrast $contrast", contrast >= 4.5)
        }
    }

    // ----------------------------------------------------------------- covers

    private val week = BrowseRules.COVER_KEEP_MS

    @Test
    fun cover_isLookedUpWhenMissingOrAWeekOld() {
        val now = 10 * week
        assertTrue(BrowseRules.needsCover(null, now))
        assertFalse(BrowseRules.needsCover(now - week + 1, now))
        assertTrue(BrowseRules.needsCover(now - week, now))
        assertTrue("clock went backwards", BrowseRules.needsCover(now + 5_000, now))
    }

    private fun song(id: String, art: String?) = Song(id, "t$id", "a$id", 200_000, art)

    @Test
    fun cover_prefersSquareAlbumArtAndAsksForASmallSquare() {
        val songs = listOf(
            song("1", "https://i.ytimg.com/vi/1/hq720.jpg"),
            song("2", "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"),
        )
        val (picked, url) = BrowseRules.pickCover(songs, emptySet())!!
        assertEquals("2", picked.id)
        assertEquals("https://lh3.googleusercontent.com/abc=w240-h240-l90-rj", url)
    }

    @Test
    fun cover_skipsPicturesOtherTilesAlreadyShow() {
        val songs = listOf(
            song("1", "https://lh3.googleusercontent.com/same=w120-h120"),
            song("2", "https://lh3.googleusercontent.com/other=w120-h120"),
        )
        val used = setOf("https://lh3.googleusercontent.com/same=w240-h240-l90-rj")
        assertEquals("2", BrowseRules.pickCover(songs, used)!!.first.id)
    }

    @Test
    fun cover_videoStillsAreKeptWhenThatsAllThereIs_andNothingMeansNoCover() {
        assertEquals("https://i.ytimg.com/vi/9/hq720.jpg", BrowseRules.pickCover(listOf(song("9", "https://i.ytimg.com/vi/9/hq720.jpg")), emptySet())!!.second)
        assertNull(BrowseRules.pickCover(listOf(song("1", null)), emptySet()))
        assertNull(BrowseRules.pickCover(emptyList(), emptySet()))
    }

    // ---------------------------------------------------------- Sinhala text

    @Test
    fun sinhalaRuns_findsEachSinhalaPartOfAMixedLine() {
        val text = "Snapback බැන්ඩනා mix ගම්මානේ"
        val runs = SinhalaRuns.find(text).map { text.substring(it) }
        assertEquals(listOf("බැන්ඩනා", "ගම්මානේ"), runs)
        assertTrue(SinhalaRuns.find("Blinding Lights").isEmpty())
        assertFalse(SinhalaRuns.containsSinhala("Blinding Lights"))
    }

    @Test
    fun sinhalaRuns_keepsJoinedLettersInOneWord() {
        // "ප්‍රේමය" uses an invisible zero-width joiner inside the word.
        val word = "ප්‍රේමය"
        assertEquals(listOf(0 until word.length), SinhalaRuns.find(word))
        // A joiner with no Sinhala after it is not part of the run.
        assertEquals(listOf(0 until 1), SinhalaRuns.find("ස‍ a"))
    }

    @Test
    fun appText_isEnglishOnly() {
        // Fixed app text (buttons, hints, tabs, messages) never mixes in Sinhala letters:
        // Sinhala only appears in content (song titles, artists, lyrics, playlist names, typing).
        val strings = listOf(File("src/main/res/values/strings.xml"), File("app/src/main/res/values/strings.xml")).first { it.exists() }
        val sinhalaLines = strings.readLines().filter { SinhalaRuns.containsSinhala(it) }
        assertTrue("Sinhala in strings.xml: $sinhalaLines", sinhalaLines.isEmpty())
        assertTrue(strings.readText().contains("<string name=\"search_hint\">What do you want to play?</string>"))
    }
}
