package com.aura.music.data.lyrics

import android.util.LruCache
import com.aura.music.data.local.LyricsDao
import com.aura.music.data.local.LyricsEntity
import com.aura.music.data.youtube.asMusicException
import com.aura.music.domain.model.LrcParser
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CancellationException

/**
 * Lyrics for a song: from memory, else from the phone's database, else from LRCLIB.
 *
 * The online part is [LyricsFinder].
 * "Nothing found" is remembered for [NOT_FOUND_RETRY_MS] (new lyrics get added to LRCLIB over time).
 */
class LyricsRepository(
    client: LrcLibClient,
    private val dao: LyricsDao,
    private val network: NetworkMonitor,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val finder = LyricsFinder(client)

    /** songId → lyrics (null value = known to have none). */
    private val memory = LruCache<String, Holder>(40)

    private class Holder(val lyrics: Lyrics?)

    /** The lyrics, or null if there are none. Throws a MusicException when LRCLIB can't be reached. */
    suspend fun lyricsFor(song: Song, durationMs: Long, refresh: Boolean = false): Lyrics? {
        if (!refresh) {
            memory.get(song.id)?.let { return it.lyrics }
            dao.get(song.id)?.let { row ->
                val fresh = row.found || now() - row.checkedAt < NOT_FOUND_RETRY_MS
                if (fresh) return row.toLyrics().also { memory.put(song.id, Holder(it)) }
            }
        }
        val lyrics = try {
            finder.find(LyricsMatcher.queryFor(song, durationMs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw e.asMusicException(network.isOnline())
        }
        memory.put(song.id, Holder(lyrics))
        dao.put(
            LyricsEntity(
                songId = song.id,
                synced = lyrics?.lines?.takeIf { it.isNotEmpty() }?.let(::toLrc),
                plain = lyrics?.plain,
                instrumental = lyrics?.instrumental == true,
                found = lyrics != null,
                checkedAt = now(),
            ),
        )
        return lyrics
    }

    /** Forget everything saved (Settings → Clear cache). */
    suspend fun clear() {
        memory.evictAll()
        dao.clear()
    }

    suspend fun approximateBytes(): Long = dao.approximateBytes()

    private fun LyricsEntity.toLyrics(): Lyrics? =
        if (!found) null else Lyrics(lines = LrcParser.parse(synced), plain = plain, instrumental = instrumental)

    private fun toLrc(lines: List<com.aura.music.domain.model.LyricLine>): String =
        lines.joinToString("\n") { line ->
            val t = line.timeMs
            "[%02d:%02d.%02d]%s".format(java.util.Locale.ROOT, t / 60_000, (t / 1000) % 60, (t % 1000) / 10, line.text)
        }

    private companion object {
        const val NOT_FOUND_RETRY_MS = 3L * 24 * 60 * 60 * 1000
    }
}

/**
 * Asks LRCLIB, from exact to loose, and stops at the first time-synced match:
 *  1. exact title + artist + length
 *  2. search by title + artist
 *  3. free-text search "title artist", then just "title"
 * Every result is checked by [LyricsMatcher], so a wrong song is never shown.
 * If only unsynced words turn up, those are returned.
 */
class LyricsFinder(private val client: LrcLibClient) {
    suspend fun find(query: LyricsQuery): Lyrics? {
        var fallback: Lyrics? = null // unsynced words, kept in case nothing synced turns up
        client.get(query)?.let { exact ->
            LyricsMatcher.choose(query, listOf(exact))?.let { if (it.isSynced) return it else fallback = it }
        }
        val searches = listOf(
            suspend { client.search(query.title, query.artist) },
            suspend { client.search("${query.title} ${query.artist}") },
            suspend { client.search(query.title) },
        )
        for (search in searches) {
            val found = LyricsMatcher.choose(query, search()) ?: continue
            if (found.isSynced) return found
            if (fallback == null) fallback = found
        }
        return fallback
    }

}
