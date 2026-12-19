package com.aura.music

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.aura.music.data.backup.AuraBackup
import com.aura.music.data.backup.BackupProfile
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.backup.mergedInto
import com.aura.music.data.recommend.StarterSeed
import com.aura.music.data.recommend.StarterSeeds
import com.aura.music.domain.model.ArtistSuggestions
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.MusicLanguage
import com.aura.music.domain.model.Nickname
import com.aura.music.domain.model.PhotoCrop
import com.aura.music.domain.model.PickedArtist
import com.aura.music.domain.model.Profile
import com.aura.music.ui.profile.nicknameInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9J: nickname, photo crop, interests, how they seed the mixes, and the backup. */
class Phase9JProfileTest {

    // --------------------------------------------------------------- nickname

    @Test
    fun nickname_isTrimmedAndLimited() {
        assertEquals("Akash", Nickname.clean("  Akash \n"))
        assertEquals("Mary Jane", Nickname.clean("Mary   Jane"))
        assertEquals("a".repeat(20), Nickname.clean("a".repeat(45)))
        assertEquals("", Nickname.clean("   "))
        assertEquals("", Nickname.clean("​‍")) // only invisible characters
        assertEquals("A", Nickname.initial("akash"))
        assertNull(Nickname.initial("  "))
    }

    @Test
    fun nickname_sinhalaAndEmojiAreNeverCutInHalf() {
        assertEquals("නිමල්", Nickname.clean(" නිමල් "))
        assertTrue(Nickname.initial("නිමල්")!!.startsWith("න"))
        val long = "නි".repeat(30)
        assertEquals("නි".repeat(20), Nickname.clean(long))
        assertEquals("😀", Nickname.initial("😀 Nick"))
        assertEquals("😀".repeat(20), Nickname.clean("😀".repeat(25)))
    }

    @Test
    fun nickname_fullFieldIgnoresTypingAndLongPasteKeepsItsStart() {
        val full = TextFieldValue("a".repeat(20), TextRange(3))
        assertEquals(full, nicknameInput(full, TextFieldValue("b" + "a".repeat(20), TextRange(1))))
        assertEquals("c".repeat(20), nicknameInput(TextFieldValue(""), TextFieldValue("c".repeat(50))).text)
    }

    // ------------------------------------------------------------------- crop

    @Test
    fun crop_squareAlwaysStaysInsideThePicture() {
        for ((w, h) in listOf(2048 to 1365, 1000 to 2048, 600 to 600, 2048 to 60)) {
            for (zoom in listOf(0.2f, 1f, 2.7f, 9f)) for (x in listOf(-1f, 0f, 0.5f, 1f, 3f)) {
                val crop = PhotoCrop(zoom, x, 1f - x).within(w, h)
                val side = crop.side(w, h)
                assertTrue("$w×$h $crop", crop.left(w, h) >= 0 && crop.top(w, h) >= 0 && crop.left(w, h) + side <= w && crop.top(w, h) + side <= h)
                assertTrue(crop.zoom in 1f..PhotoCrop.MAX_ZOOM)
            }
        }
        assertEquals(1000, PhotoCrop().side(2000, 1000))
        assertEquals(500, PhotoCrop().left(2000, 1000))
    }

    @Test
    fun crop_pinchKeepsTheSpotUnderTheFingers() {
        val w = 2000; val h = 1500; val circle = 900f
        val before = PhotoCrop(2f, 0.5f, 0.5f)
        val after = before.moved(w, h, circle, panX = 10f, panY = -20f, zoomBy = 1.3f, fromX = 120f, fromY = 60f)
        val spotBefore = before.x * w + 120f / before.scale(w, h, circle)
        val spotAfter = after.x * w + 130f / after.scale(w, h, circle)
        assertEquals(spotBefore, spotAfter, 0.5f)
        // Dragging right shows what is further left.
        assertTrue(before.moved(w, h, circle, panX = 50f, panY = 0f).x < before.x)
    }

    // -------------------------------------------------------------- interests

    @Test
    fun suggestions_coverEveryChoiceAndEveryGenre() {
        assertEquals(BrowseCategories.all.map { it.id }.toSet(), ArtistSuggestions.byGenre.keys)
        assertTrue(MusicLanguage.entries.flatMap { it.categories }.all { BrowseCategories.byId(it) != null })
        val names = ArtistSuggestions.namesFor(listOf("sinhala", "korean"), listOf("rock"))
        assertEquals(listOf(MusicLanguage.Sinhala.artists[0], MusicLanguage.Korean.artists[0], ArtistSuggestions.byGenre.getValue("rock")[0]), names.take(3))
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.size <= ArtistSuggestions.MAX)
        assertTrue(ArtistSuggestions.namesFor(emptyList(), emptyList()).size >= 12)
    }

    @Test
    fun browseTiles_chosenFirstAndNeighboursNeverShareAColour() {
        assertEquals(BrowseCategories.all, BrowseCategories.orderedFor(emptyList(), emptyList()))
        assertEquals(listOf("rock", "kpop"), BrowseCategories.orderedFor(listOf("korean"), listOf("rock")).take(2).map { it.id })
        val ids = BrowseCategories.all.map { it.id }
        for (a in ids) for (b in ids) for (language in listOf("sinhala", "english", "hindi")) {
            val tiles = BrowseCategories.orderedFor(listOf(language), listOf(a, b))
            assertEquals(ids.toSet(), tiles.map { it.id }.toSet())
            tiles.indices.forEach { i ->
                if (i % 2 == 1) assertNotEquals("$a $b $language", tiles[i - 1].color, tiles[i].color)
                if (i >= 2) assertNotEquals("$a $b $language", tiles[i - 2].color, tiles[i].color)
            }
        }
    }

    // ------------------------------------------------------------------ seeds

    @Test
    fun seeds_fadeAsRealListeningGrows() {
        assertEquals(1.0, StarterSeeds.weight(0), 0.0)
        assertEquals(0.5, StarterSeeds.weight(15), 1e-9)
        assertEquals(0.0, StarterSeeds.weight(200), 0.0)
        // A brand-new phone: every place. Lots of history: 4 of 6, then fewer, then none.
        assertEquals(6, StarterSeeds.places(1.0, listened = 0, places = 6))
        assertEquals(listOf(4, 3, 2, 1, 0), listOf(0, 8, 15, 22, 30).map { StarterSeeds.places(StarterSeeds.weight(it), listened = 6, places = 6) })
        assertEquals(2, StarterSeeds.likeRows(1.0, listenedRows = 0, rows = 2))
        assertEquals(1, StarterSeeds.likeRows(1.0, listenedRows = 2, rows = 2))
        assertEquals(0, StarterSeeds.likeRows(0.4, listenedRows = 2, rows = 2))
        assertEquals(0, StarterSeeds.likeRows(0.0, listenedRows = 0, rows = 2))
    }

    @Test
    fun seeds_mixArtistsWithGenresAndLanguages() {
        val me = Profile(languages = listOf("sinhala"), genres = listOf("rock"), artists = (1..7).map { PickedArtist("Artist $it") })
        val seeds = StarterSeeds.from(me, daySeed = 5)
        assertEquals(9, seeds.size)
        assertEquals(listOf(true, true, true, false), seeds.take(4).map { it is StarterSeed.ByArtist })
        assertEquals(seeds, StarterSeeds.from(me, daySeed = 5))
        assertTrue((1..10).map { StarterSeeds.from(me, it).first().name }.toSet().size > 1) // takes turns
        assertTrue(StarterSeeds.from(Profile(), 1).isEmpty())
        assertTrue((BrowseCategories.all + MusicLanguage.entries.map { it.songs }).all { ArtistSuggestions.forCategory(it.id).size >= 5 })
    }

    // ----------------------------------------------------------------- backup

    @Test
    fun backup_keepsTheProfileAndOldFilesStillOpen() {
        val profile = BackupProfile("නිමල් 😀", listOf("sinhala"), listOf("baila"), listOf(PickedArtist("Iraj", "UC1", "https://x/y")), 42, photo = "AAAA")
        val backup = AuraBackup(app = AuraBackup.APP_MARK, createdAt = 1, profile = profile)
        assertEquals(profile, BackupRepository.parse(BackupRepository.json.encodeToString(backup)).profile)
        assertNull(BackupRepository.parse("""{"app":"aura-music-backup","createdAt":1}""").profile)
    }

    @Test
    fun restore_replacesOnlyWhatTheBackupHas() {
        val now = Profile("Nick", "old.jpg", listOf("english"), listOf("pop"), listOf(PickedArtist("Queen")), chosenAt = 9)
        assertEquals(now, BackupProfile().mergedInto(now, newPhoto = null))
        val merged = BackupProfile("Nimal", listOf("sinhala", "klingon"), chosenAt = 3).mergedInto(now, newPhoto = "new.jpg")
        assertEquals(Profile("Nimal", "new.jpg", listOf("sinhala"), chosenAt = 3), merged)
    }
}
