package com.aura.music

import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.player.QueueShuffleOrder
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.argbToHsl
import com.aura.music.ui.player.hslToArgb
import com.aura.music.ui.player.queueEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Phase3LogicTest {

    private fun order(vararg playOrder: Int) = QueueShuffleOrder(playOrder)
    private fun QueueShuffleOrder.asList() = QueueShuffleOrder.playOrderOf(this)

    @Test
    fun freshShuffleStartsWithTheCurrentSong() {
        repeat(20) { seed ->
            val shuffled = QueueShuffleOrder.startingWith(first = 3, length = 8, random = Random(seed))
            val list = shuffled.asList()
            assertEquals(3, list.first())
            assertEquals((0 until 8).toSet(), list.toSet()) // every song exactly once
            assertEquals(8, list.size)
        }
        assertEquals(emptyList<Int>(), QueueShuffleOrder.startingWith(0, 0).asList())
    }

    @Test
    fun playNextWhileShufflingPlaysRightAfterTheCurrentSong() {
        // Queue A B C D, shuffled to play C(2) → A(0) → D(3) → B(1); C is playing.
        // "Play next" inserts X at queue position 3 (right after C): X becomes 3, D → 4.
        val after = order(2, 0, 3, 1).cloneAndInsert(3, 1) as QueueShuffleOrder
        assertEquals(listOf(2, 3, 0, 4, 1), after.asList())
    }

    @Test
    fun addToQueueWhileShufflingPlaysLast() {
        val after = order(2, 0, 3, 1).cloneAndInsert(4, 2) as QueueShuffleOrder
        assertEquals(listOf(2, 0, 3, 1, 4, 5), after.asList())
    }

    @Test
    fun removingSongsKeepsTheRestInOrder() {
        // Remove queue positions 1..2 (B, C) from C → A → D → B.
        val after = order(2, 0, 3, 1).cloneAndRemove(1, 3) as QueueShuffleOrder
        assertEquals(listOf(0, 1), after.asList()) // A, then D (now at position 1)
        assertEquals(emptyList<Int>(), (order(0).cloneAndClear() as QueueShuffleOrder).asList())
    }

    @Test
    fun movingInTheQueueKeepsTheShuffledPlayOrder() {
        // Play order C → A → D → B. Move A (queue 0) to the end: queue becomes B C D A.
        val after = order(2, 0, 3, 1).cloneAndMove(0, 1, 3) as QueueShuffleOrder
        // Same songs in the same play order: C(1) → A(3) → D(2) → B(0).
        assertEquals(listOf(1, 3, 2, 0), after.asList())
    }

    @Test
    fun reorderingInPlayOrder() {
        assertEquals(listOf(2, 3, 1, 0), order(2, 0, 3, 1).withMoved(1, 3).asList())
        assertEquals(listOf(1, 2, 0, 3), order(2, 0, 3, 1).withMoved(3, 0).asList())
        // Next/previous follow the new order.
        val moved = order(2, 0, 3, 1).withMoved(1, 3)
        assertEquals(3, moved.getNextIndex(2))
        assertEquals(1, moved.getPreviousIndex(0))
        assertEquals(androidx.media3.common.C.INDEX_UNSET, moved.getNextIndex(0))
    }

    @Test
    fun livePositionMovesWithTimeOnlyWhilePlaying() {
        val playing = PlaybackProgress(positionMs = 10_000, durationMs = 60_000, isAdvancing = true, speed = 1f, measuredAtNanos = 0)
        assertEquals(10_000, playing.positionAt(0))
        assertEquals(12_500, playing.positionAt(2_500_000_000))
        assertEquals(60_000, playing.positionAt(999_000_000_000)) // never past the end
        assertEquals(10_000, playing.positionAt(-5)) // clock oddities don't go backwards

        val slowed = playing.copy(speed = 0.8f)
        assertEquals(11_600, slowed.positionAt(2_000_000_000))

        val paused = playing.copy(isAdvancing = false)
        assertEquals(10_000, paused.positionAt(9_000_000_000))
    }

    @Test
    fun playerColoursStayDarkEnoughForWhiteText() {
        val brightYellow = 0xFFFFF176.toInt()
        val nearWhite = 0xFFF5F5F5.toInt()
        val colors = PlayerColors.fromArgb(brightYellow, nearWhite)
        val topLightness = argbToHsl(colors.top.toArgbInt())[2]
        val bottomLightness = argbToHsl(colors.bottom.toArgbInt())[2]
        assertTrue("top $topLightness", topLightness in 0.25f..0.41f)
        assertTrue("bottom $bottomLightness", bottomLightness in 0.09f..0.20f)

        // Swatch choice: vibrant first, falling back to the others; none at all → no colours.
        val fromMuted = PlayerColors.fromSwatches(null, null, 0xFF336699.toInt(), null, null)
        assertTrue(fromMuted != null)
        assertEquals(null, PlayerColors.fromSwatches(null, null, null, null, null))
    }

    @Test
    fun hslConversionRoundTrips() {
        for (argb in listOf(0xFF6A47FF, 0xFF00B89C, 0xFFFF4F9A, 0xFF808080, 0xFF000000, 0xFFFFFFFF)) {
            val back = hslToArgb(argbToHsl(argb.toInt()))
            for (shift in listOf(16, 8, 0)) {
                val a = (argb.toInt() shr shift) and 0xFF
                val b = (back shr shift) and 0xFF
                assertTrue("channel $shift of ${argb.toString(16)}: $a vs $b", kotlin.math.abs(a - b) <= 1)
            }
        }
    }

    @Test
    fun queueRowsFollowPlayOrderAndHandleDuplicates() {
        fun song(id: String) = Song(id, "Title $id", "Artist", 1000)
        val state = PlaybackState(
            current = song("b"),
            queue = listOf(song("a"), song("b"), song("a"), song("c")),
            currentIndex = 1,
            playOrder = listOf(3, 1, 0, 2), // shuffled: c, b (playing), a, a
            shuffleEnabled = true,
        )
        val rows = queueEntries(state)
        assertEquals(listOf("c", "b", "a", "a"), rows.map { it.song.id })
        assertEquals(listOf(3, 1, 0, 2), rows.map { it.index })
        assertEquals(rows.size, rows.map { it.key }.toSet().size) // the same song twice still gets unique keys
        assertTrue(rows[0].isPlayed)
        assertTrue(rows[1].isCurrent)
        assertFalse(rows[2].isPlayed || rows[2].isCurrent)

        // Before the player reports an order, the plain queue order is used.
        assertEquals(listOf("a", "b", "a", "c"), queueEntries(state.copy(playOrder = emptyList())).map { it.song.id })
    }

    private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int =
        ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
}
