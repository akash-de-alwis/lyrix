package com.aura.music

import com.aura.music.data.RoomLibraryRepository
import com.aura.music.data.local.ArtistInfoEntity
import com.aura.music.data.local.SongAlbumEntity
import com.aura.music.data.youtube.FeedCandidate
import com.aura.music.data.youtube.FeedFilter
import com.aura.music.data.youtube.TitleCleaner
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.Album
import com.aura.music.domain.model.Artist
import com.aura.music.domain.model.PlayedSong
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Song
import com.aura.music.domain.looseName
import com.aura.music.domain.normalizeName
import com.aura.music.domain.primaryArtist
import com.aura.music.player.ListenTracker
import com.aura.music.ui.library.LibraryContent
import com.aura.music.ui.library.LibraryFilter
import com.aura.music.ui.library.LibraryRow
import com.aura.music.ui.library.libraryRowsFor
import com.aura.music.util.formatTotalLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4LogicTest {

    private fun song(id: String, title: String = id, artist: String = "A", ms: Long = 200_000) = Song(id, title, artist, ms)

    // ---- Title cleaning (Home rows come from normal videos) ----

    @Test
    fun cleansArtistDashTitleVideos() {
        assertEquals("Patient Zero" to "Taylor Swift", TitleCleaner.clean("Taylor Swift - Patient Zero (Official Music Video)", "Taylor Swift"))
        // Uploaded by a label: the artist comes from the title.
        assertEquals("Tarantino" to "LISA", TitleCleaner.clean("LISA - Tarantino (Official Music Video)", "LLOUD Official"))
        // More artists named in the title than in the uploader.
        assertEquals("Die With A Smile" to "Lady Gaga, Bruno Mars", TitleCleaner.clean("Lady Gaga, Bruno Mars - Die With A Smile (Official Music Video)", "Lady Gaga"))
    }

    @Test
    fun keepsSinhalaPartsAndDropsDecoration() {
        val (title, artist) = TitleCleaner.clean(
            "Magema Radha (මගේම රාධා) | Mage Prane E Wila | Imesh Sandeepa | Official Music Video",
            "Imesh Sandeepa and 3 more",
        )
        assertEquals("Magema Radha (මගේම රාධා)", title)
        assertEquals("Imesh Sandeepa", artist)
        // "Song - Artist ft. X": the song is on the left.
        assertEquals(
            "Bowitiya mal (බෝවිටියා මල්)" to "Ravi Jay",
            TitleCleaner.clean("Bowitiya mal (බෝවිටියා මල්) -  Ravi Jay Ft. Nipuni Sharada", "Ravi Jay"),
        )
        // Label upload "Song (own-script name) - Artist".
        assertEquals(
            "GUZARISH (गुज़ारिश)" to "SATINDER SARTAAJ",
            TitleCleaner.clean("GUZARISH (गुज़ारिश) - SATINDER SARTAAJ | BHUSHAN KUMAR | T-Series", "T-Series and 2 more"),
        )
        assertEquals("Uvindu Ayshcharya Ft. DILUBeats", TitleCleaner.clean("Noyanu Hitha Ma", "Uvindu Ayshcharya Ft. @DILUBeats").second)
        // Brackets that are part of the name stay.
        assertEquals("Closer (feat. Halsey)", TitleCleaner.clean("Closer (feat. Halsey) [Lyric Video]", "The Chainsmokers").first)
        assertEquals("Taylor Swift", TitleCleaner.cleanArtist("Taylor Swift - Topic"))
    }

    // ---- Home feed filtering ----

    @Test
    fun feedFilterKeepsRecentSongsAndDropsCompilations() {
        val now = 1_000L * 24 * 60 * 60 * 1000
        val day = 24 * 60 * 60 * 1000L
        fun ok(title: String, ms: Long = 200_000, ageDays: Long? = 10, english: Boolean = false, official: Boolean = false) =
            FeedFilter.accept(FeedCandidate(song("x", ms = ms), ageDays?.let { now - it * day }), title, now, 90, keepUndated = false, englishOnly = english, requireOfficial = official)

        assertTrue(ok("Piyath Rajapakse - Adare Wediwela Official Music Video"))
        assertFalse(ok("Trending Sinhala Songs Collection 2026", ms = 1_624_000)) // 27 minutes
        assertFalse(ok("New Sinhala Nonstop 2026"))
        assertFalse(ok("Sinhala Songs Vol 3"))
        assertFalse(ok("Song (Karaoke Version)"))
        assertFalse(ok("Dua Lipa - New Rules (Official Music Video)", ageDays = 3000)) // 2017
        assertFalse(ok("Song", ageDays = null)) // no date
        assertTrue(ok("Zara Larsson - Blue Moon (Official Music Video)", english = true, official = true))
        assertFalse(ok("Mere Wargi - Noor Chahal (Official Music Video) | New Punjabi Song 2026", english = true, official = true))
        assertFalse(ok("ආදරේ වැඩිවෙලා Official", english = true))
        assertFalse(ok("Shakira & Burna Boy - Dai Dai (Lyrics)", english = true, official = true))
    }

    @Test
    fun mergeTakesTurnsAndRemovesRepeats() {
        val a = listOf(song("1", "Paata As", "Praveen"), song("2", "Gammane", "Costa"))
        val b = listOf(song("3", "Paata As (පාට අස්)", "Praveen"), song("2", "Gammane", "Costa"), song("4", "Siththamak", "Kelwiz"))
        val merged = FeedFilter.mergeUnique(listOf(a, b), limit = 10)
        assertEquals(listOf("1", "2", "4"), merged.map { it.id })
        assertEquals(2, FeedFilter.mergeUnique(listOf(a, b), limit = 2).size)
    }

    // ---- YouTube helpers ----

    @Test
    fun albumTitlesAndCovers() {
        assertEquals("1989", YouTubeClient.cleanAlbumTitle("Album • 1989"))
        assertEquals("Paata As", YouTubeClient.cleanAlbumTitle("Single · Paata As"))
        assertEquals("Midnights", YouTubeClient.cleanAlbumTitle("Midnights"))
        assertEquals("1989", YouTubeClient.cleanAlbumTitle("Album – 1989"))
        val barred = org.schabi.newpipe.extractor.Image(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg?sqp=x", 480, 360, org.schabi.newpipe.extractor.Image.ResolutionLevel.MEDIUM,
        )
        assertEquals("https://i.ytimg.com/vi/abc/hq720.jpg", YouTubeClient.videoArtwork("abc", listOf(barred)))
        val square = org.schabi.newpipe.extractor.Image(
            "https://lh3.googleusercontent.com/x=w120-h120-l90-rj", 120, 120, org.schabi.newpipe.extractor.Image.ResolutionLevel.LOW,
        )
        assertEquals("https://lh3.googleusercontent.com/x=w544-h544-l90-rj", YouTubeClient.videoArtwork("abc", listOf(square)))
    }

    @Test
    fun albumNameIsReadFromAutoGeneratedDescriptions() {
        val desc = "Provided to YouTube by Universal Music Group<br><br>Blank Space · Taylor Swift<br><br>1989<br><br>" +
            "℗ 2014 Taylor Swift<br><br>Released on: 2014-01-01<br><br>Auto-generated by YouTube."
        assertEquals("1989", YouTubeClient.albumNameFromDescription(desc))
        assertEquals(
            "Rock & Roll's Best",
            YouTubeClient.albumNameFromDescription("Provided to YouTube by X<br><br>Song · A<br><br>Rock &amp; Roll&#39;s Best<br><br>℗ 2020"),
        )
        // A normal music video description has no album.
        assertNull(YouTubeClient.albumNameFromDescription("#song Stream on Spotify: https://open.spotify.com/…"))
        // Missing album paragraph.
        assertNull(YouTubeClient.albumNameFromDescription("Provided to YouTube by X<br><br>Song · A<br><br>℗ 2020 A"))
    }

    @Test
    fun namesCompareLooselyAndFirstArtistIsFound() {
        assertEquals(normalizeName("Bathiya & Santhush"), normalizeName("  bathiya  &  SANTHUSH "))
        assertEquals("Lady Gaga", primaryArtist("Lady Gaga, Bruno Mars"))
        assertEquals("Ravi Jay", primaryArtist("Ravi Jay Ft. Nipuni Sharada"))
        assertEquals("Bathiya & Santhush", primaryArtist("Bathiya & Santhush"))
        assertEquals(looseName("Bathiya & Santhush"), looseName("Bathiya N Santhush"))
        assertEquals(looseName("Bathiya and Santhush"), looseName("Bathiya Santhush"))
        assertEquals("andrew", looseName("Andrew"))
        assertEquals("Simon and Garfunkel", primaryArtist("Simon and Garfunkel"))
        assertEquals("යොහානි", primaryArtist("යොහානි"))
    }

    // ---- Play history counting ----

    @Test
    fun aPlayCountsOnceAfterTwentySecondsOfListening() {
        val t = ListenTracker(thresholdMs = 20_000)
        assertFalse(t.update("a", isPlaying = true, durationMs = 200_000, nowMs = 0))
        assertFalse(t.update("a", true, 200_000, 10_000))
        assertFalse(t.update("a", false, 200_000, 15_000)) // paused at 15 s
        assertFalse(t.update("a", false, 200_000, 60_000)) // paused time doesn't count
        assertFalse(t.update("a", true, 200_000, 60_000))
        assertTrue(t.update("a", true, 200_000, 65_000)) // 15 + 5 = 20 s
        assertFalse(t.update("a", true, 200_000, 90_000)) // only once
        // A new song starts from zero; skipping it early doesn't count.
        assertFalse(t.update("b", true, 200_000, 90_000))
        assertFalse(t.update("c", true, 200_000, 95_000))
        // Repeat-one counts again.
        assertTrue(t.update("c", true, 200_000, 120_000))
        assertFalse(t.update("c", true, 200_000, 120_000, restarted = true))
        assertTrue(t.update("c", true, 200_000, 141_000))
        // A very short song only needs half its length.
        assertFalse(t.update("d", true, 10_000, 200_000))
        assertTrue(t.update("d", true, 10_000, 205_000))
    }

    // ---- Library ----

    @Test
    fun libraryArtistsComeFromLikesAndPlays() {
        val liked = listOf(song("1", artist = "Yohani"), song("2", artist = "Bathiya & Santhush"))
        val played = listOf(
            PlayedSong(song("3", artist = "Bathiya & Santhush"), playCount = 5, lastPlayedAt = 1),
            PlayedSong(song("4", artist = "yohani"), playCount = 1, lastPlayedAt = 2),
            PlayedSong(song("5", artist = "Costa"), playCount = 2, lastPlayedAt = 3),
        )
        val infos = listOf(ArtistInfoEntity("yohani", "Yohani", "UC1", "https://pic", 0))
        val artists = RoomLibraryRepository.buildLibraryArtists(liked, played, infos)
        // Bathiya & Santhush: 3 + 5 = 8, Yohani: 3 + 1 = 4, Costa: 2
        assertEquals(listOf("Bathiya & Santhush", "Yohani", "Costa"), artists.map { it.name })
        assertEquals(Artist("UC1", "Yohani", "https://pic"), artists[1])
        assertNull(artists[0].artworkUrl)
    }

    @Test
    fun libraryAlbumsOnlyIncludeFoundOnesOnce() {
        val found = listOf(
            SongAlbumEntity("1", "OLAK1", "1989", "Taylor Swift", "art", 0),
            SongAlbumEntity("2", "OLAK1", "1989", "Taylor Swift", "art", 0),
            SongAlbumEntity("3", null, null, null, null, 0), // looked up, no album
        )
        val albums = RoomLibraryRepository.buildLibraryAlbums(listOf("3", "2", "1", "9"), found)
        assertEquals(listOf(Album("OLAK1", "1989", "Taylor Swift", "art")), albums)
    }

    @Test
    fun libraryChipsPickTheRightRows() {
        val content = LibraryContent(
            likedCount = 3,
            historyCount = 7,
            playlists = listOf(Playlist(1, "Road trip", 4)),
            artists = listOf(Artist(null, "Yohani")),
            albums = listOf(Album("OLAK1", "1989", "Taylor Swift")),
        )
        val all = libraryRowsFor(content, null)
        assertEquals(listOf("liked", "downloads", "history", "playlist-1", "artist-Yohani", "album-OLAK1"), all.map { it.key })
        assertTrue(libraryRowsFor(content, LibraryFilter.Playlists).first() is LibraryRow.Liked)
        assertEquals(listOf("artist-Yohani"), libraryRowsFor(content, LibraryFilter.Artists).map { it.key })
        assertEquals(listOf("album-OLAK1"), libraryRowsFor(content, LibraryFilter.Albums).map { it.key })
    }

    @Test
    fun totalLengthsReadNaturally() {
        assertEquals("48 min", formatTotalLength(48 * 60_000L + 20_000))
        assertEquals("1 hr 5 min", formatTotalLength(65 * 60_000L))
        assertEquals("1 min", formatTotalLength(10_000))
    }
}
