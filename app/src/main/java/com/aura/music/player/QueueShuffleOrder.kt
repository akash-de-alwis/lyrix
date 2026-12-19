package com.aura.music.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * The order songs play in while shuffle is on.
 *
 * [shuffled] lists queue positions in the order they will play, e.g. [2, 0, 1]
 * means "play the 3rd song, then the 1st, then the 2nd".
 *
 * ExoPlayer's built-in shuffle drops newly added songs at random spots, which
 * would break "Play next" and "Add to queue" while shuffling. This one keeps
 * them where the owner expects:
 *  - songs added at the end of the queue ("Add to queue") play last
 *  - songs added in the middle ("Play next" / "Play now") play right after
 *    the song in front of them, i.e. right after the current song
 */
@OptIn(UnstableApi::class)
class QueueShuffleOrder(private val shuffled: IntArray) : ShuffleOrder {

    /** positionOf[queueIndex] = where that song sits in [shuffled]. */
    private val positionOf = IntArray(shuffled.size).also { positions ->
        shuffled.forEachIndexed { position, index -> positions[index] = position }
    }

    /** The play order as a list, for tests and for moving songs around. */
    fun toList(): List<Int> = shuffled.toList()

    override fun getLength(): Int = shuffled.size

    override fun getNextIndex(index: Int): Int {
        val position = positionOf[index] + 1
        return if (position < shuffled.size) shuffled[position] else C.INDEX_UNSET
    }

    override fun getPreviousIndex(index: Int): Int {
        val position = positionOf[index] - 1
        return if (position >= 0) shuffled[position] else C.INDEX_UNSET
    }

    override fun getFirstIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.first()

    override fun getLastIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.last()

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        // Songs at or after the insertion point move down the queue by insertionCount.
        val order = shuffled.map { if (it >= insertionIndex) it + insertionCount else it }.toMutableList()
        val added = (insertionIndex until insertionIndex + insertionCount).toList()
        val at = when {
            insertionIndex >= shuffled.size -> order.size // added to the end of the queue: play last
            insertionIndex == 0 -> 0
            else -> positionOf[insertionIndex - 1] + 1 // play right after the song in front of them
        }
        order.addAll(at, added)
        return QueueShuffleOrder(order.toIntArray())
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val removed = indexToExclusive - indexFrom
        return QueueShuffleOrder(
            shuffled
                .filter { it < indexFrom || it >= indexToExclusive }
                .map { if (it >= indexToExclusive) it - removed else it }
                .toIntArray(),
        )
    }

    /** Songs moved around in the queue keep their place in the shuffled order. */
    override fun cloneAndMove(indexFrom: Int, indexToExclusive: Int, newIndexFrom: Int): ShuffleOrder {
        val queue = (0 until shuffled.size).toMutableList()
        val moved = queue.subList(indexFrom, indexToExclusive).toList()
        repeat(moved.size) { queue.removeAt(indexFrom) }
        queue.addAll(newIndexFrom.coerceAtMost(queue.size), moved)
        // queue[newIndex] = oldIndex; flip it round to translate old indexes into new ones.
        val newIndexOf = IntArray(queue.size)
        queue.forEachIndexed { newIndex, oldIndex -> newIndexOf[oldIndex] = newIndex }
        return QueueShuffleOrder(IntArray(shuffled.size) { newIndexOf[shuffled[it]] })
    }

    override fun cloneAndClear(): ShuffleOrder = QueueShuffleOrder(IntArray(0))

    /** Returns a copy where the song at play position [from] now plays at position [to]. */
    fun withMoved(from: Int, to: Int): QueueShuffleOrder {
        val order = shuffled.toMutableList()
        order.add(to, order.removeAt(from))
        return QueueShuffleOrder(order.toIntArray())
    }

    companion object {
        /** A fresh shuffle that starts with [first] (the song playing now), everything else random. */
        fun startingWith(first: Int, length: Int, random: Random = Random.Default): QueueShuffleOrder {
            val rest = (0 until length).filter { it != first }.shuffled(random)
            val head = if (first in 0 until length) listOf(first) else emptyList()
            return QueueShuffleOrder((head + rest).toIntArray())
        }

        /** Reads any shuffle order back as a plain list (first song to last). */
        fun playOrderOf(order: ShuffleOrder): List<Int> = buildList {
            var index = order.firstIndex
            while (index != C.INDEX_UNSET && size < order.length) {
                add(index)
                index = order.getNextIndex(index)
            }
        }
    }
}
