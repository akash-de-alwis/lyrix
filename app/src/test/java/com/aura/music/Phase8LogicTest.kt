package com.aura.music

import com.aura.music.data.backup.AuraBackup
import com.aura.music.data.backup.BackupPlaylist
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.backup.BackupSong
import com.aura.music.data.backup.NotABackupException
import com.aura.music.data.importer.ExportifyCsv
import com.aura.music.data.importer.NotAPlaylistFileException
import com.aura.music.data.importer.TrackMatcher
import com.aura.music.data.recommend.RadioFilter
import com.aura.music.data.recommend.TasteProfile
import com.aura.music.data.youtube.MatchResult
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.MatchCandidate
import com.aura.music.domain.model.MatchStatus
import com.aura.music.domain.model.Song
import com.aura.music.domain.model.SpotifyTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Phase 8: autoplay de-duplication, the Home mix maths, the Spotify importer and backups. */
class Phase8LogicTest {

    private fun song(id: String, title: String = "Song $id", artist: String = "Artist", ms: Long = 200_000) =
        Song(id, title, artist, ms, "https://img/$id.jpg")

    // ------------------------------------------------------------- radio

    @Test
    fun radioFilterDropsQueueSongsAndReuploads() {
        val queue = listOf(song("a", "Starboy", "The Weeknd"), song("b", "Levitating", "Dua Lipa"))
        val found = listOf(
            song("a", "Starboy", "The Weeknd"), // same video
            song("x", "Starboy (Official Video)", "The Weeknd"), // same song, other upload
            song("c", "Blinding Lights", "The Weeknd"),
            song("c", "Blinding Lights", "The Weeknd"), // repeated
            song("d", "Espresso", "Sabrina Carpenter"),
            song("e", "Shape of You", "Ed Sheeran"),
        )
        val fresh = RadioFilter.fresh(found, queue, limit = 2)
        assertEquals(listOf("c", "d"), fresh.map { it.id })
    }

    // ------------------------------------------------------------- taste profile

    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun recentPlaysAndLikesCountMore() {
        val scored = TasteProfile.score(
            history = listOf(
                TasteProfile.Played(song("old"), plays = 10, lastPlayedAt = now - 120 * day), // floor: 10 × 0.25
                TasteProfile.Played(song("new"), plays = 4, lastPlayedAt = now),
            ),
            likes = listOf(TasteProfile.Liked(song("new"), now), TasteProfile.Liked(song("liked-only"), now)),
            now = now,
        )
        assertEquals(listOf("new", "liked-only", "old"), scored.map { it.song.id })
        assertEquals(7.0, scored.first().score, 0.001) // 4 plays + a like (3)
        assertEquals(2.5, scored.last().score, 0.001)
    }

    @Test
    fun artistsAreGroupedByMainArtist() {
        val scored = TasteProfile.score(
            history = listOf(
                TasteProfile.Played(song("1", artist = "Dua Lipa"), 3, now),
                TasteProfile.Played(song("2", artist = "Dua Lipa, DaBaby"), 2, now),
                TasteProfile.Played(song("3", artist = "Bathiya & Santhush"), 1, now),
            ),
            likes = emptyList(),
            now = now,
        )
        val artists = TasteProfile.topArtists(scored, 5)
        assertEquals(listOf("Dua Lipa", "Bathiya & Santhush"), artists.map { it.name })
        assertEquals(listOf("1", "2"), artists.first().songs.map { it.song.id })
    }

    @Test
    fun clustersKeepSimilarArtistsTogether() {
        fun artist(key: String, score: Double) = com.aura.music.data.recommend.ArtistTaste(key, key, score, emptyList())
        // Two "genres": English pop (a, b, c) and Sinhala (s1, s2), told apart by their radios.
        val artists = listOf(artist("a", 10.0), artist("s1", 8.0), artist("b", 6.0), artist("s2", 5.0), artist("c", 4.0))
        val related = mapOf(
            "a" to setOf("b", "c", "x"), "b" to setOf("a", "c", "x"), "c" to setOf("a", "b"),
            "s1" to setOf("s2", "y"), "s2" to setOf("s1", "y"),
        )
        val groups = TasteProfile.clusters(artists, related, 2).map { g -> g.map { it.key }.toSet() }
        assertEquals(listOf(setOf("a", "b", "c"), setOf("s1", "s2")), groups)
        // Asking for three mixes gives three groups, still one artist each at the centre.
        assertEquals(3, TasteProfile.clusters(artists, related, 3).size)
        assertTrue(TasteProfile.clusters(emptyList(), related, 3).isEmpty())
    }

    @Test
    fun mixSongsAlternateFavouritesAndFindsWithoutRepeats() {
        val own = (1..4).map { song("own$it", artist = "Me") }
        val finds = listOf(song("f1", artist = "X"), song("f2", artist = "X"), song("f3", artist = "X"), song("f4", artist = "X"), song("own1", artist = "Me"), song("f5", artist = "Y"))
        val mix = TasteProfile.mixSongs(own, finds, size = 30, seed = 1, perArtist = 3)
        assertEquals(mix.size, mix.map { it.id }.toSet().size) // no song twice
        assertEquals(3, mix.count { it.artist == "X" }) // at most 3 finds per artist
        assertTrue(mix.first().id.startsWith("own")) // a favourite first, then two finds
        assertFalse(mix[1].id.startsWith("own"))
        assertFalse(mix[2].id.startsWith("own"))
        assertEquals(8, mix.size) // 4 favourites + 3 from X + 1 from Y
        // Same day → same order; another day → favourites reshuffled.
        assertEquals(mix, TasteProfile.mixSongs(own, finds, 30, seed = 1, perArtist = 3))
    }

    @Test
    fun becauseSeedsAreRecentAndFromDifferentArtists() {
        val scored = TasteProfile.score(
            history = listOf(
                TasteProfile.Played(song("a1", artist = "A"), 9, now - day),
                TasteProfile.Played(song("a2", artist = "A"), 8, now - day),
                TasteProfile.Played(song("b1", artist = "B"), 5, now - 2 * day),
                TasteProfile.Played(song("old", artist = "C"), 50, now - 40 * day), // too long ago
            ),
            likes = emptyList(),
            now = now,
        )
        assertEquals(listOf("a1", "b1"), TasteProfile.becauseSeeds(scored, now, 2).map { it.id })
        assertEquals(listOf("b1", "a1"), TasteProfile.becauseSeeds(scored, now, 2, excludeArtists = setOf("a")).map { it.id })
    }

    @Test
    fun commaTheIsPartOfAnArtistName() {
        assertEquals("Tyler, The Creator", com.aura.music.domain.primaryArtist("Tyler, The Creator"))
        assertEquals("Tyler, The Creator", com.aura.music.domain.primaryArtist("Tyler, The Creator, Kali Uchis"))
        assertEquals("Dua Lipa", com.aura.music.domain.primaryArtist("Dua Lipa, DaBaby"))
        assertEquals("Bathiya & Santhush", com.aura.music.domain.primaryArtist("Bathiya & Santhush ft. Umara"))
    }

    // ------------------------------------------------------------- Exportify CSV

    private val exportifyCsv = "﻿" + listOf(
        "\"Track URI\",\"Track Name\",\"Artist URI(s)\",\"Artist Name(s)\",\"Album URI\",\"Album Name\",\"Album Artist URI(s)\",\"Album Artist Name(s)\",\"Album Release Date\",\"Album Image URL\",\"Disc Number\",\"Track Number\",\"Track Duration (ms)\",\"Track Preview URL\",\"Explicit\",\"Popularity\",\"ISRC\",\"Added By\",\"Added At\"",
        "\"spotify:track:1\",\"Levitating (feat. DaBaby)\",\"spotify:artist:1, spotify:artist:2\",\"Dua Lipa, DaBaby\",\"\",\"Future Nostalgia\",\"\",\"Dua Lipa\",\"2020\",\"\",\"1\",\"5\",\"203064\",\"\",\"false\",\"80\",\"GB\",\"spotify:user:me\",\"2024-01-01\"",
        "\"spotify:track:2\",\"Say \"\"Hello\"\"\",\"spotify:artist:3\",\"Tyler\\, The Creator\",\"\",\"Album, With Comma\",\"\",\"\",\"\",\"\",\"1\",\"1\",\"180000\",\"\",\"false\",\"1\",\"\",\"\",\"\"",
        "",
    ).joinToString("\n")

    @Test
    fun readsExportifyFiles() {
        val tracks = ExportifyCsv.parse(exportifyCsv)
        assertEquals(2, tracks.size)
        assertEquals(SpotifyTrack("Levitating (feat. DaBaby)", listOf("Dua Lipa", "DaBaby"), "Future Nostalgia", 203_064), tracks[0])
        assertEquals("Say \"Hello\"", tracks[1].title)
        assertEquals(listOf("Tyler, The Creator"), tracks[1].artists) // "\," is a comma inside a name
        assertEquals("Album, With Comma", tracks[1].album)
    }

    @Test
    fun readsTranslatedHeadersByColumnOrder() {
        val german = exportifyCsv.lines().toMutableList()
        german[0] = german[0].replace("Track Name", "Titelname").replace("Artist Name(s)", "Künstlername(n)")
            .replace("Album Name", "Albumname").replace("Track Duration (ms)", "Dauer")
        val tracks = ExportifyCsv.parse(german.joinToString("\n"))
        assertEquals("Levitating (feat. DaBaby)", tracks[0].title)
        assertEquals(203_064L, tracks[0].durationMs)
    }

    @Test
    fun csvValuesMayHoldLineBreaksAndWindowsLineEnds() {
        val rows = ExportifyCsv.readCsv("\"a\",\"two\nlines\"\r\n\"b\",\"c\"\r\n")
        assertEquals(listOf(listOf("a", "two\nlines"), listOf("b", "c")), rows)
    }

    @Test
    fun rejectsFilesThatAreNotPlaylists() {
        fun reason(text: String) = try {
            ExportifyCsv.parse(text)
            null
        } catch (e: NotAPlaylistFileException) {
            e.reason
        }
        assertEquals(NotAPlaylistFileException.Reason.NotCsv, reason(""))
        assertEquals(NotAPlaylistFileException.Reason.NotCsv, reason("{\"json\": true}\n{\"more\": 1}"))
        assertEquals(NotAPlaylistFileException.Reason.NoSongs, reason("\"Track Name\",\"Artist Name(s)\"\n"))
    }

    @Test
    fun playlistNameComesFromTheFileName() {
        assertEquals("My chill mix", ExportifyCsv.playlistName("my_chill_mix.csv"))
        assertEquals("Liked songs", ExportifyCsv.playlistName("/storage/Download/liked_songs.csv"))
        assertEquals("Imported playlist", ExportifyCsv.playlistName(".csv"))
    }

    // ------------------------------------------------------------- matching

    private fun result(id: String, title: String, artist: String, ms: Long, raw: String = title, songs: Boolean = true) =
        MatchResult(Song(id, title, artist, ms), raw, songs)

    @Test
    fun clearMatchIsUsedWithoutAsking() {
        val track = SpotifyTrack("Levitating (feat. DaBaby)", listOf("Dua Lipa", "DaBaby"), "", 203_064)
        assertEquals("Levitating Dua Lipa", TrackMatcher.query(track))
        val ranked = TrackMatcher.rank(
            track,
            listOf(
                result("live", "Levitating (Live at the BRITs)", "Dua Lipa", 260_000, songs = false),
                result("ok", "Levitating", "Dua Lipa", 204_000),
                result("cover", "Levitating", "Some Cover Band", 199_000, raw = "Levitating (Cover)", songs = false),
            ),
        )
        assertEquals("ok", ranked.first().id)
        assertTrue(ranked.first().score >= TrackMatcher.SURE)
        assertEquals(MatchStatus.Matched, TrackMatcher.decide(ranked))
    }

    @Test
    fun remasteredSuffixAndOfficialAudioWin() {
        val track = SpotifyTrack("Bohemian Rhapsody - Remastered 2011", listOf("Queen"), "", 354_000)
        val ranked = TrackMatcher.rank(
            track,
            listOf(
                result("video", "Bohemian Rhapsody", "Queen", 360_000, raw = "Queen – Bohemian Rhapsody (Official Video Remastered)", songs = false),
                result("audio", "Bohemian Rhapsody (Remastered 2011)", "Queen", 355_000),
            ),
        )
        assertEquals("audio", ranked.first().id)
        assertTrue(ranked.first().official)
    }

    @Test
    fun wrongLengthOrArtistNeedsACheck() {
        val track = SpotifyTrack("Sanda Mama", listOf("Some Singer"), "", 240_000)
        // Same title and length but another singer: could be a cover, so ask.
        val otherSinger = TrackMatcher.rank(track, listOf(result("x", "Sanda Mama", "Another Singer", 241_000, songs = false)))
        assertEquals(MatchStatus.Uncertain, TrackMatcher.decide(otherSinger))
        // Right singer, a minute longer: maybe another version, so ask.
        val longer = TrackMatcher.rank(track, listOf(result("x", "Sanda Mama", "Some Singer", 300_000, songs = false)))
        assertEquals(MatchStatus.Uncertain, TrackMatcher.decide(longer))
        // Only some title words in common and no sign of the singer: not found (seen live).
        val walrus = SpotifyTrack("Zzyzx Purple Walrus Lullaby", listOf("Nobody Qwertyuiop"), "", 123_000)
        val lookalike = TrackMatcher.rank(walrus, listOf(result("w", "Walrus Lullaby", "Cinema Serenades by Richard Bean", 104_000)))
        assertEquals(MatchStatus.NotFound, TrackMatcher.decide(lookalike))
        val nothing = TrackMatcher.rank(track, listOf(result("y", "Completely Different", "Nobody", 100_000, songs = false)))
        assertEquals(MatchStatus.NotFound, TrackMatcher.decide(nothing))
        assertEquals(MatchStatus.NotFound, TrackMatcher.decide(emptyList()))
    }

    @Test
    fun twoCloseDifferentSongsNeedACheck() {
        val a = MatchCandidate("a", "Hello", "Adele", 295_000, score = 0.9f)
        val b = MatchCandidate("b", "Hello", "Lionel Richie", 295_000, score = 0.88f)
        assertEquals(MatchStatus.Uncertain, TrackMatcher.decide(listOf(a, b)))
        // The same song twice (two uploads) is not a reason to ask.
        assertEquals(MatchStatus.Matched, TrackMatcher.decide(listOf(a, b.copy(artist = "Adele"))))
    }

    // ------------------------------------------------------------- backup

    @Test
    fun backupRoundTripsAndRejectsOtherFiles() {
        val backup = AuraBackup(
            app = AuraBackup.APP_MARK,
            createdAt = 123,
            likedSongs = listOf(BackupSong("v1", "සිංහල ගීතය", "Artist", 1000, null, 5)),
            playlists = listOf(BackupPlaylist("Chill", 1, 2, listOf(BackupSong("v2", "Two", "B")))),
            settings = AppSettings(crossfadeSeconds = 6, audioQuality = AudioQuality.Low, keepPlaying = false),
        )
        val text = BackupRepository.json.encodeToString(backup)
        assertEquals(backup, BackupRepository.parse(text))
        // A newer app's extra fields, and an unknown quality name, still open.
        val newer = text.replace("\"createdAt\"", "\"somethingNew\": 1, \"createdAt\"").replace("\"Low\"", "\"Ultra\"")
        val read = BackupRepository.parse(newer)
        assertEquals(AudioQuality.High, read.settings?.audioQuality)
        assertEquals(6, read.settings?.crossfadeSeconds)
        for (bad in listOf("", "hello", "{\"createdAt\": 1}", "[1,2,3]")) {
            try {
                BackupRepository.parse(bad)
                fail("accepted: $bad")
            } catch (e: NotABackupException) {
                // expected
            }
        }
    }
}
