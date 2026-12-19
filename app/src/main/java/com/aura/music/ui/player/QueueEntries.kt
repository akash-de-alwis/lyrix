package com.aura.music.ui.player

import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackState

/** One row in the queue sheet. */
data class QueueEntry(
    /** Stays the same while the row is dragged around, even if the same song is queued twice. */
    val key: String,
    /** The song's position in the player's queue (what the player commands use). */
    val index: Int,
    val song: Song,
    val isCurrent: Boolean,
    /** Already played (it's above the current song). Shown dimmed. */
    val isPlayed: Boolean,
)

/** The queue in the order it will actually play (follows shuffle). */
fun queueEntries(state: PlaybackState): List<QueueEntry> {
    val order = state.playOrder.ifEmpty { state.queue.indices.toList() }
    val currentPosition = order.indexOf(state.currentIndex)
    val seen = HashMap<String, Int>()
    return order.mapIndexedNotNull { position, index ->
        val song = state.queue.getOrNull(index) ?: return@mapIndexedNotNull null
        val copy = (seen[song.id] ?: 0) + 1
        seen[song.id] = copy
        QueueEntry(
            key = "${song.id}#$copy",
            index = index,
            song = song,
            isCurrent = index == state.currentIndex,
            isPlayed = currentPosition >= 0 && position < currentPosition,
        )
    }
}
