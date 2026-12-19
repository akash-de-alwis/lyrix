package com.aura.music.data.recommend

import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.asMusicException
import com.aura.music.domain.looseName
import com.aura.music.domain.model.Song
import com.aura.music.domain.normalizeName
import com.aura.music.domain.primaryArtist
import com.aura.music.player.QueueContinuation
import com.aura.music.util.NetworkMonitor
import kotlin.coroutines.cancellation.CancellationException

/**
 * "Radio": songs that go with a song, from YouTube Music's own radio for it.
 * Used by autoplay (when the queue runs out), "Start radio", and the Home mixes.
 */
class RadioRepository(
    private val youtube: YouTubeClient,
    private val network: NetworkMonitor,
) {
    /** Songs like [song]. Throws a [com.aura.music.domain.model.MusicException] saying what went wrong. */
    suspend fun songsLike(song: Song): List<Song> = try {
        youtube.radio(song.id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw e.asMusicException(network.isOnline())
    }

    /**
     * Autoplay: when the last song in the queue starts, add [AUTOPLAY_BATCH] songs like it
     * that aren't already in the queue. Offline (or if YouTube fails) nothing is added
     * and the music simply stops at the end, as before.
     */
    val autoplay = QueueContinuation { lastSong, recent ->
        if (!network.isOnline()) return@QueueContinuation emptyList()
        val found = runCatching { songsLike(lastSong) }.getOrDefault(emptyList())
        RadioFilter.fresh(found, exclude = recent + lastSong, limit = AUTOPLAY_BATCH)
    }

    companion object {
        const val AUTOPLAY_BATCH = 10

        /** How many songs "Start radio" queues after the chosen song. */
        const val START_RADIO_SIZE = 25
    }
}

/** Removes repeats from radio results. Plain logic, so it is unit-tested. */
object RadioFilter {
    /**
     * A key that is the same for the same song uploaded twice ("Starboy" by "The Weeknd"
     * as a music video and as audio): the title without brackets + the main artist.
     */
    fun songKey(song: Song): String =
        normalizeName(song.title.substringBefore(" (").substringBefore(" [")) + "|" + looseName(primaryArtist(song.artist))

    /** [candidates] minus anything in [exclude] (same video or same song), without repeats, at most [limit]. */
    fun fresh(candidates: List<Song>, exclude: List<Song>, limit: Int): List<Song> {
        val ids = exclude.mapTo(HashSet()) { it.id }
        val keys = exclude.mapTo(HashSet()) { songKey(it) }
        val out = ArrayList<Song>()
        for (song in candidates) {
            if (!ids.add(song.id) || !keys.add(songKey(song))) continue
            out += song
            if (out.size >= limit) break
        }
        return out
    }
}
