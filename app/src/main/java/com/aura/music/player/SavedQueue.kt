package com.aura.music.player

import com.aura.music.domain.model.Song
import kotlinx.serialization.Serializable

/**
 * What was playing when the app was swiped away from Recent apps: the queue, the
 * song and the spot in it, so the next time the app opens it shows that song
 * (paused) and Play carries on from there.
 */
@Serializable
data class SavedQueue(
    val songs: List<SavedSong>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffle: Boolean = false,
    /** Queue positions in play order (only used while shuffling). */
    val playOrder: List<Int> = emptyList(),
    /** Media3's repeat mode number (off / one / all). */
    val repeatMode: Int = 0,
    val sourceKind: String? = null,
    val sourceName: String? = null,
) {
    fun toSongs(): List<Song> = songs.map { Song(it.id, it.title, it.artist, it.durationMs, it.artworkUrl) }

    /** A shuffle order that really fits the saved queue, or null (then a fresh shuffle is made). */
    fun validPlayOrder(): IntArray? =
        playOrder.takeIf { it.size == songs.size && it.sorted() == songs.indices.toList() }?.toIntArray()

    fun source(): PlaySource? {
        val kind = SourceKind.entries.firstOrNull { it.name == sourceKind } ?: return null
        return sourceName?.let { PlaySource(kind, it) }
    }

    companion object {
        /** Huge queues (a 10,000-song import) are cut to this many songs around the current one. */
        const val MAX_SONGS = 1_000

        /** Builds the snapshot, or null when there is nothing worth remembering. */
        fun capture(
            queue: List<Song>,
            currentIndex: Int,
            positionMs: Long,
            shuffle: Boolean,
            playOrder: List<Int>,
            repeatMode: Int,
            source: PlaySource?,
            maxSongs: Int = MAX_SONGS,
        ): SavedQueue? {
            if (queue.isEmpty() || currentIndex !in queue.indices) return null
            // Keep a window of songs around the current one (the whole queue when it is small).
            val start = (currentIndex - maxSongs / 2).coerceIn(0, (queue.size - maxSongs).coerceAtLeast(0))
            val end = minOf(queue.size, start + maxSongs)
            // The play order, limited to the kept songs and renumbered to their new positions.
            val order = if (shuffle) playOrder.filter { it in start until end }.map { it - start } else emptyList()
            return SavedQueue(
                songs = queue.subList(start, end).map { SavedSong(it.id, it.title, it.artist, it.durationMs, it.artworkUrl) },
                currentIndex = currentIndex - start,
                positionMs = positionMs.coerceAtLeast(0),
                shuffle = shuffle,
                playOrder = order,
                repeatMode = repeatMode,
                sourceKind = source?.kind?.name,
                sourceName = source?.name,
            )
        }
    }
}

@Serializable
data class SavedSong(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
)
