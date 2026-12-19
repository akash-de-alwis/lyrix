package com.aura.music

import com.aura.music.data.downloads.DownloadSpace
import com.aura.music.data.downloads.DownloadStoppedException
import com.aura.music.data.downloads.HttpStatusException
import com.aura.music.data.downloads.LinkSource
import com.aura.music.data.downloads.RangeDownloader
import com.aura.music.data.downloads.RangeFetcher
import com.aura.music.data.downloads.StreamLink
import com.aura.music.domain.model.CollectionDownloadState
import com.aura.music.domain.model.Download
import com.aura.music.domain.model.DownloadProblem
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Song
import com.aura.music.ui.library.LibraryContent
import com.aura.music.ui.library.LibraryFilter
import com.aura.music.ui.library.LibraryRow
import com.aura.music.ui.library.libraryRowsFor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.random.Random

/** Phase 7: the download engine, space checks, and the download states shown on screen. */
class Phase7DownloadTest {

    private val audio = Random(7).nextBytes(10_000)
    private fun tempPart(): File = File.createTempFile("aura", ".part").apply { delete(); deleteOnExit() }

    /** A pretend YouTube: serves [audio] in byte ranges; links can "expire". */
    private inner class FakeServer {
        var linkNumber = 0
        val expired = HashSet<String>()
        val requests = mutableListOf<Pair<Long, Long>>()

        /** Cut the connection after this many bytes of the next request (simulates Wi-Fi dropping). */
        var dropAfter: Int? = null

        fun links(itag: Int = 251, total: Long = audio.size.toLong()) = LinkSource { keep ->
            linkNumber++
            StreamLink("https://x/videoplayback?n=$linkNumber", if (keep != null) keep else itag, total, "webm", 160_000)
        }

        val fetcher = RangeFetcher { url, from, to ->
            requests += from to to
            if (url in expired) throw HttpStatusException(403)
            val end = if (to < 0) audio.size - 1 else to.toInt()
            val bytes = audio.copyOfRange(from.toInt(), end + 1)
            val cut = dropAfter
            if (cut != null) {
                dropAfter = null
                return@RangeFetcher object : InputStream() {
                    var i = 0
                    override fun read(): Int = if (i < cut) bytes[i++].toInt() and 0xFF else throw IOException("connection lost")
                }
            }
            ByteArrayInputStream(bytes)
        }
    }

    @Test
    fun downloadsTheWholeFileInPieces() = runBlocking {
        val server = FakeServer()
        val part = tempPart()
        val link = RangeDownloader(server.fetcher, chunkSize = 3_000).download(part, 0, server.links())
        assertArrayEquals(audio, part.readBytes())
        assertEquals(10_000L, link.totalBytes)
        // 0-2999, 3000-5999, 6000-8999, 9000-9999
        assertEquals(listOf(0L to 2999L, 3000L to 5999L, 6000L to 8999L, 9000L to 9999L), server.requests)
    }

    @Test
    fun anInterruptedDownloadContinuesWhereItStopped() = runBlocking {
        val server = FakeServer()
        val part = tempPart()
        val downloader = RangeDownloader(server.fetcher, chunkSize = 4_000)
        // First piece fine, then the connection drops 1500 bytes into the second piece.
        var pieces = 0
        try {
            downloader.download(part, 0, server.links(), onPiece = { _, _ -> if (++pieces == 1) server.dropAfter = 1_500 })
            fail("should have failed")
        } catch (e: IOException) {
            assertEquals("connection lost", e.message)
        }
        assertEquals(5_500L, part.length()) // 4000 + 1500 kept
        server.requests.clear()
        // Next try (same stream): asks only for the rest.
        downloader.download(part, 251, server.links())
        assertArrayEquals(audio, part.readBytes())
        assertEquals(5_500L, server.requests.first().first)
    }

    @Test
    fun aDifferentStreamStartsOver() = runBlocking {
        val server = FakeServer()
        val part = tempPart()
        part.writeBytes(audio.copyOfRange(0, 2_000))
        // The half-finished file was itag 140, but YouTube now only offers 251.
        val links = LinkSource { StreamLink("https://x/new", 251, audio.size.toLong(), "webm", 160_000) }
        RangeDownloader(server.fetcher, chunkSize = 4_000).download(part, partItag = 140, links = links)
        assertArrayEquals(audio, part.readBytes())
        assertEquals(0L, server.requests.first().first)
    }

    @Test
    fun anExpiredLinkIsRefreshedAndTheDownloadGoesOn() = runBlocking {
        val server = FakeServer()
        val part = tempPart()
        var pieces = 0
        val link = RangeDownloader(server.fetcher, chunkSize = 3_000).download(
            part, 0, server.links(),
            onPiece = { _, l -> if (++pieces == 2) server.expired += l.url }, // link dies after 2 pieces
        )
        assertArrayEquals(audio, part.readBytes())
        assertEquals(2, server.linkNumber) // one refresh
        assertTrue(link.url.endsWith("n=2"))
        // The refreshed link continued at byte 6000, not from the start.
        assertEquals(listOf(0L, 3000L, 6000L, 6000L, 9000L), server.requests.map { it.first })
    }

    @Test
    fun aLinkThatKeepsFailingGivesUp() = runBlocking {
        val server = FakeServer()
        val alwaysDead = LinkSource { keep ->
            StreamLink("https://x/dead", keep ?: 251, audio.size.toLong(), "webm", 0).also { server.expired += it.url }
        }
        try {
            RangeDownloader(server.fetcher).download(tempPart(), 0, alwaysDead)
            fail("should have given up")
        } catch (e: HttpStatusException) {
            assertEquals(403, e.code)
        }
    }

    @Test
    fun pausingStopsBetweenPiecesAndKeepsTheBytes() = runBlocking {
        val server = FakeServer()
        val part = tempPart()
        var pieces = 0
        try {
            RangeDownloader(server.fetcher, chunkSize = 2_500).download(
                part, 0, server.links(),
                shouldStop = { pieces >= 2 },
                onPiece = { _, _ -> pieces++ },
            )
            fail("should have stopped")
        } catch (_: DownloadStoppedException) {
        }
        assertEquals(5_000L, part.length())
    }

    @Test
    fun spaceAndLimitChecksRefuseBeforeDownloading() = runBlocking {
        val server = FakeServer()
        try {
            RangeDownloader(server.fetcher).download(
                tempPart(), 0, server.links(),
                beforeStart = { _, remaining -> if (!DownloadSpace.fitsOnPhone(remaining, usableBytes = 100)) throw IOException("full") },
            )
            fail("should have refused")
        } catch (e: IOException) {
            assertEquals("full", e.message)
        }
        assertTrue(server.requests.isEmpty())

        val mb = 1024L * 1024
        assertTrue(DownloadSpace.fitsOnPhone(5 * mb, 500 * mb))
        assertFalse(DownloadSpace.fitsOnPhone(5 * mb, 152 * mb)) // would leave less than the 150 MB reserve
        assertTrue(DownloadSpace.fitsUnderLimit(900 * mb, 100 * mb, 1024 * mb))
        assertFalse(DownloadSpace.fitsUnderLimit(1000 * mb, 100 * mb, 1024 * mb))
        assertTrue(DownloadSpace.fitsUnderLimit(99_999 * mb, 100 * mb, 0)) // 0 = no limit
        assertEquals(4_800_000L, DownloadSpace.estimate(240_000, 160_000)) // 4 min at 160 kbps
        assertTrue(DownloadSpace.isDiskFull(IOException("write failed: ENOSPC (No space left on device)")))
        assertFalse(DownloadSpace.isDiskFull(IOException("timeout")))
    }

    @Test
    fun emptyPiecesAreNotAcceptedForever() = runBlocking {
        val empty = RangeFetcher { _, _, _ -> ByteArrayInputStream(ByteArray(0)) }
        try {
            RangeDownloader(empty).download(tempPart(), 0, FakeServer().links())
            fail("should have failed")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("empty"))
        }
    }

    // ------------------------------------------------------------ on screen

    private fun song(id: String) = Song(id, "Song $id", "Artist", 200_000)
    private fun dl(id: String, status: DownloadStatus, done: Long = 0, total: Long = 100) =
        Download(song(id), status, done, total)

    @Test
    fun downloadAllButtonFollowsTheSongs() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(CollectionDownloadState.None, CollectionDownloadState.of(ids, emptyMap()))
        val moving = mapOf(
            "a" to dl("a", DownloadStatus.Completed, 100),
            "b" to dl("b", DownloadStatus.Downloading, 50),
            "c" to dl("c", DownloadStatus.Queued),
        )
        val state = CollectionDownloadState.of(ids, moving) as CollectionDownloadState.InProgress
        assertEquals(0.5f, state.progress, 0.001f) // (1 + 0.5 + 0) / 3
        assertEquals(1, state.done)
        val allDone = ids.associateWith { dl(it, DownloadStatus.Completed, 100) }
        assertEquals(CollectionDownloadState.Done, CollectionDownloadState.of(ids, allDone))
        val partial = mapOf("a" to dl("a", DownloadStatus.Completed, 100), "b" to dl("b", DownloadStatus.Failed))
        assertEquals(CollectionDownloadState.Partial(1, 4), CollectionDownloadState.of(ids, partial))
        assertEquals(1f, dl("x", DownloadStatus.Completed, 0, 0).progress)
        assertEquals(DownloadProblem.NoInternet, DownloadProblem.from(ErrorKind.WifiOnly))
    }

    @Test
    fun offlineLibraryListsDownloadedSongs() {
        val content = LibraryContent(
            likedCount = 3,
            historyCount = 7,
            playlists = listOf(Playlist(1, "Road trip", 4)),
            artists = emptyList(),
            albums = emptyList(),
            downloaded = listOf(song("s1"), song("s2")),
        )
        assertEquals(listOf("liked", "downloads", "history", "playlist-1"), libraryRowsFor(content, null).map { it.key })
        val offline = libraryRowsFor(content, null, offline = true).map { it.key }
        assertEquals(listOf("liked", "downloads", "history"), offline.take(3)) // same places as online
        assertTrue(offline.containsAll(listOf("playlist-1", "song-s1", "song-s2")))
        assertTrue(offline.indexOf("playlist-1") < offline.indexOf("song-s1"))
        val chip = libraryRowsFor(content, LibraryFilter.Downloaded)
        assertEquals(listOf("song-s1", "song-s2"), chip.map { it.key })
        assertEquals(2, (chip.first() as LibraryRow.SongItem).all.size)
    }

    @Test
    fun newestBatchFirstButAlbumOrderInside() {
        fun at(id: String, ms: Long, place: Int) = Download(song(id), DownloadStatus.Completed, 1, 1, createdAt = ms * 1000 + place)
        val list = listOf(at("old1", 100, 0), at("old2", 100, 1), at("new1", 200, 0), at("new2", 200, 1), at("new3", 200, 2))
        assertEquals(listOf("new1", "new2", "new3", "old1", "old2"), list.shuffled().sortedWith(Download.NewestFirst).map { it.song.id })
    }
}
