package com.aura.music

import com.aura.music.data.lyrics.LrcLibTrack
import com.aura.music.data.lyrics.LyricsMatcher
import com.aura.music.data.lyrics.LyricsQuery
import com.aura.music.data.youtube.AudioCandidate
import com.aura.music.data.youtube.AudioStreamPicker
import com.aura.music.data.youtube.ResolvedStreams
import com.aura.music.data.youtube.StreamResolver
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.EqualizerSettings
import com.aura.music.domain.model.LrcParser
import com.aura.music.domain.model.LyricLine
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.effects.EqualizerInfo
import com.aura.music.player.effects.EqualizerPreset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 6: lyrics parsing + matching + sync maths, audio quality, settings helpers. */
class Phase6LogicTest {

    // ---------------------------------------------------------------- LRC

    @Test
    fun parsesLrcLinesInTimeOrder() {
        val lines = LrcParser.parse(
            """
            [ar:The Weeknd]
            [ti:Blinding Lights]
            [00:27.39]I been tryna call
            [00:30.18] I've been on my own for long enough
            [01:02.5]short fraction
            [01:03.123]long fraction
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(27_390, "I been tryna call"),
                LyricLine(30_180, "I've been on my own for long enough"),
                LyricLine(62_500, "short fraction"),
                LyricLine(63_123, "long fraction"),
            ),
            lines,
        )
    }

    @Test
    fun lineWithSeveralTimesAppearsAtEach() {
        val lines = LrcParser.parse("[00:10.00][00:50.00]Chorus\n[00:20.00]Verse")
        assertEquals(listOf(10_000L, 20_000L, 50_000L), lines.map { it.timeMs })
        assertEquals(listOf("Chorus", "Verse", "Chorus"), lines.map { it.text })
    }

    @Test
    fun offsetTagShiftsLinesEarlier() {
        val lines = LrcParser.parse("[offset:+500]\n[00:10.00]Hello")
        assertEquals(9_500L, lines.single().timeMs)
    }

    @Test
    fun blankBreaksAreTidied() {
        // Leading blanks dropped, runs of blanks merged, one trailing blank kept (it ends the last line).
        val lines = LrcParser.parse("[00:01.00]\n[00:05.00]One\n[00:08.00]\n[00:09.00]\n[00:12.00]Two\n[00:20.00]\n[00:21.00]")
        assertEquals(listOf("One", "", "Two", ""), lines.map { it.text })
    }

    @Test
    fun emptyOrPlainTextGivesNoSyncedLines() {
        assertTrue(LrcParser.parse(null).isEmpty())
        assertTrue(LrcParser.parse("just words\nno times").isEmpty())
    }

    @Test
    fun findsTheLineBeingSung() {
        val lyrics = Lyrics(lines = listOf(LyricLine(1_000, "a"), LyricLine(5_000, "b"), LyricLine(9_000, "c")))
        assertEquals(-1, lyrics.lineIndexAt(500))
        assertEquals(0, lyrics.lineIndexAt(1_000))
        assertEquals(0, lyrics.lineIndexAt(4_999))
        assertEquals(1, lyrics.lineIndexAt(5_000))
        assertEquals(2, lyrics.lineIndexAt(60_000))
    }

    @Test
    fun songPositionFollowsSlowedSpeed() {
        // At 0.85× speed, 10 real seconds move the song 8.5 seconds: lyrics must use song time.
        val start = 1_000_000_000L
        val p = PlaybackProgress(positionMs = 20_000, durationMs = 200_000, isAdvancing = true, speed = 0.85f, measuredAtNanos = start)
        assertEquals(28_500L, p.positionAt(start + 10_000_000_000L))
        val lyrics = Lyrics(lines = listOf(LyricLine(28_000, "now"), LyricLine(29_000, "not yet")))
        assertEquals(0, lyrics.lineIndexAt(p.positionAt(start + 10_000_000_000L)))
    }

    // ----------------------------------------------------------- matching

    private fun track(title: String, artist: String, duration: Double, synced: Boolean = true, plain: Boolean = true) = LrcLibTrack(
        trackName = title,
        artistName = artist,
        durationSec = duration,
        instrumental = false,
        plainLyrics = if (plain) "words of $title" else null,
        syncedLyrics = if (synced) "[00:01.00]words of $title" else null,
    )

    @Test
    fun queryCleansYouTubeNames() {
        val q = LyricsMatcher.queryFor(Song("id", "The Weeknd - Blinding Lights (Official Video)", "The Weeknd - Topic", 200_400), 0)
        assertEquals(LyricsQuery("Blinding Lights", "The Weeknd", 200), q)
        val feat = LyricsMatcher.queryFor(Song("id", "Song Name (feat. Someone) [Lyrics]", "Main Artist, Other", 0), 185_600)
        assertEquals(LyricsQuery("Song Name", "Main Artist", 186), feat)
        val remaster = LyricsMatcher.queryFor(Song("id", "Bohemian Rhapsody - Remastered 2011", "Queen", 355_000), 0)
        assertEquals("Bohemian Rhapsody", remaster.title)
    }

    @Test
    fun prefersSyncedLyricsWithMatchingLength() {
        val q = LyricsQuery("Blinding Lights", "The Weeknd", 200)
        val chosen = LyricsMatcher.choose(
            q,
            listOf(
                track("Blinding Lights", "The Weeknd", 263.0), // music-video length: timing would be off
                track("Blinding Lights", "Teddy Swims", 215.0), // a cover
                track("Blinding Lights", "The Weeknd", 201.0),
            ),
        )
        assertNotNull(chosen)
        assertTrue(chosen!!.isSynced)
        assertEquals("words of Blinding Lights", chosen.plain)
    }

    @Test
    fun syncedLyricsOfADifferentLengthFallBackToPlainWords() {
        val q = LyricsQuery("Blinding Lights", "The Weeknd", 263)
        val chosen = LyricsMatcher.choose(q, listOf(track("Blinding Lights", "The Weeknd", 200.0)))
        assertNotNull(chosen)
        assertFalse(chosen!!.isSynced) // 63 s apart: show the words, but don't pretend they're timed
        assertEquals("words of Blinding Lights", chosen.plain)
    }

    @Test
    fun rejectsOtherSongsAndUnrelatedArtists() {
        val q = LyricsQuery("Blinding Lights", "The Weeknd", 200)
        assertNull(LyricsMatcher.choose(q, listOf(track("Instrumental", "Blinding Lights", 262.0))))
        assertNull(LyricsMatcher.choose(q, listOf(track("Blinding Lights", "Saint Asonia", 183.0))))
    }

    @Test
    fun differentArtistSpellingIsAcceptedWhenLengthMatchesExactly() {
        // e.g. the artist written in Sinhala on one side and in English on the other.
        val q = LyricsQuery("Manike Mage Hithe", "Yohani", 163)
        assertNotNull(LyricsMatcher.choose(q, listOf(track("Manike Mage Hithe", "යොහානි", 163.0))))
        assertNull(LyricsMatcher.choose(q, listOf(track("Manike Mage Hithe", "යොහානි", 194.0))))
        // Several artists in one name.
        assertNotNull(LyricsMatcher.choose(q, listOf(track("Manike Mage Hithe", "Chamath Sangeeth • Yohani • Satheeshan", 170.0))))
    }

    // ------------------------------------------------------------- quality

    private fun stream(bitrate: Int, opus: Boolean, itag: Int) =
        AudioCandidate("https://x/$itag?expire=4000000000", isOpus = opus, isM4a = !opus, bitrate = bitrate, isDrc = false, isOriginalTrack = true, isDirectLink = true, itag = itag)

    private val youtubeStreams = listOf(
        stream(52_000, true, 249),
        stream(70_000, true, 250),
        stream(140_000, true, 251),
        stream(48_000, false, 139),
        stream(130_000, false, 140),
    )

    @Test
    fun qualityPicksTheMatchingStream() {
        assertEquals(249, AudioStreamPicker.pick(youtubeStreams, AudioQuality.Low)!!.itag)
        assertEquals(250, AudioStreamPicker.pick(youtubeStreams, AudioQuality.Normal)!!.itag)
        assertEquals(251, AudioStreamPicker.pick(youtubeStreams, AudioQuality.High)!!.itag)
    }

    @Test
    fun saveDataUsesLowOnMobileOnly() {
        val s = AppSettings(audioQuality = AudioQuality.High, saveDataOnMobile = true)
        assertEquals(AudioQuality.Low, s.qualityFor(onMobileData = true))
        assertEquals(AudioQuality.High, s.qualityFor(onMobileData = false))
        assertEquals(AudioQuality.High, s.copy(saveDataOnMobile = false).qualityFor(onMobileData = true))
    }

    @Test
    fun aSongKeepsItsStreamUntilReleased() = runBlocking {
        var quality = AudioQuality.High
        val resolver = StreamResolver(
            lookUp = { id -> ResolvedStreams(id, youtubeStreams) },
            now = { 0L },
            quality = { quality },
        )
        assertTrue(resolver.resolve("a").url.contains("/251"))
        quality = AudioQuality.Low
        // Same song (e.g. a seek, or the link refreshed): same stream, so byte positions still match.
        assertTrue(resolver.resolve("a").url.contains("/251"))
        // A different song uses the new setting straight away.
        assertTrue(resolver.resolve("b").url.contains("/249"))
        // After the song changes, "a" may pick again.
        resolver.releaseStreamChoices(setOf("b"))
        assertTrue(resolver.resolve("a").url.contains("/249"))
    }

    // ----------------------------------------------------------- equalizer

    @Test
    fun equalizerLevelsComeFromPresetOrOwnCurve() {
        val info = EqualizerInfo(
            bandCentersHz = listOf(60, 230, 910, 3600, 14000),
            minLevel = -1500,
            maxLevel = 1500,
            presets = listOf(EqualizerPreset("Rock", listOf(500, 300, -100, 300, 500))),
            bassSupported = true,
            loudnessSupported = true,
        )
        assertEquals(listOf(500, 300, -100, 300, 500), info.levelsFor(EqualizerSettings(preset = "Rock")))
        assertEquals(listOf(0, 1500, 0, -1500, 100), info.levelsFor(EqualizerSettings(bandLevels = listOf(0, 9000, 0, -9000, 100))))
        // A saved curve from a phone with a different number of bands is ignored (flat).
        assertEquals(List(5) { 0 }, info.levelsFor(EqualizerSettings(bandLevels = listOf(100, 200, 300))))
    }
}
