package com.aura.music

import com.aura.music.domain.model.Song
import com.aura.music.player.PlaySource
import com.aura.music.player.SavedQueue
import com.aura.music.player.SourceKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Swipe-away stop: the queue saved when the app is removed from Recent apps. */
class SavedQueueTest {

    private fun songs(n: Int) = (0 until n).map { Song("id$it", "Title $it", "Artist", 180_000L, "https://img/$it") }

    @Test
    fun emptyQueueSavesNothing() {
        assertNull(SavedQueue.capture(emptyList(), -1, 0, false, emptyList(), 0, null))
        assertNull(SavedQueue.capture(songs(3), 5, 0, false, emptyList(), 0, null))
    }

    @Test
    fun smallQueueIsKeptWholeAndSurvivesJson() {
        val source = PlaySource(SourceKind.Playlist, "Road trip ගීත")
        val saved = SavedQueue.capture(songs(5), 2, 83_500, true, listOf(2, 4, 0, 1, 3), 2, source)!!
        val json = Json { ignoreUnknownKeys = true }
        val back = json.decodeFromString(SavedQueue.serializer(), json.encodeToString(SavedQueue.serializer(), saved))
        assertEquals(saved, back)
        assertEquals(songs(5), back.toSongs())
        assertEquals(2, back.currentIndex)
        assertEquals(83_500, back.positionMs)
        assertArrayEquals(intArrayOf(2, 4, 0, 1, 3), back.validPlayOrder())
        assertEquals(source, back.source())
    }

    @Test
    fun hugeQueueKeepsAWindowAroundTheCurrentSong() {
        val order = (0 until 50).reversed().toList()
        val saved = SavedQueue.capture(songs(50), 30, 0, true, order, 0, null, maxSongs = 10)!!
        assertEquals((25 until 35).map { "id$it" }, saved.songs.map { it.id })
        assertEquals("id30", saved.songs[saved.currentIndex].id)
        // The play order only lists the kept songs, renumbered, still in the same order.
        assertArrayEquals((0 until 10).reversed().toList().toIntArray(), saved.validPlayOrder())
    }

    @Test
    fun windowStaysInsideTheQueueAtTheEnds() {
        assertEquals("id0", SavedQueue.capture(songs(50), 0, 0, false, emptyList(), 0, null, 10)!!.songs.first().id)
        val atEnd = SavedQueue.capture(songs(50), 49, 0, false, emptyList(), 0, null, 10)!!
        assertEquals((40 until 50).map { "id$it" }, atEnd.songs.map { it.id })
        assertEquals(9, atEnd.currentIndex)
    }

    @Test
    fun brokenPlayOrderOrUnknownSourceIsIgnored() {
        val saved = SavedQueue.capture(songs(3), 0, -50, true, listOf(0, 0, 1), 0, null)!!
        assertNull(saved.validPlayOrder())
        assertEquals(0, saved.positionMs)
        assertNull(saved.copy(sourceKind = "Gone", sourceName = "x").source())
    }
}
