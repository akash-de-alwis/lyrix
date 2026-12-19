package com.aura.music.data.browse

import android.util.Log
import com.aura.music.data.local.BrowseArtworkDao
import com.aura.music.data.local.BrowseArtworkEntity
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Genre
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.Song
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Search's "Browse all" categories: the cover on each tile and the songs on each category page.
 *
 * Covers: each category's search is run once in the background (two at a time, with a short
 * pause, so YouTube isn't flooded), the top song's square cover is saved in Room for 7 days
 * (Coil keeps the picture itself on disk), and old ones are quietly looked up again. Tiles
 * without a cover simply show their flat colour. Nothing is looked up while offline.
 */
class BrowseRepository(
    private val music: MusicRepository,
    private val dao: BrowseArtworkDao,
    private val network: NetworkMonitor,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Category id → cover link, live. */
    val covers: Flow<Map<String, String>> = dao.observeAll().map { rows -> rows.associate { it.categoryId to it.artworkUrl } }

    private val refreshing = AtomicBoolean(false)

    /** Looks up missing or week-old covers in the background (does nothing if already running or offline). */
    fun refreshCovers(categories: List<Genre>) {
        if (!network.isOnline() || !refreshing.compareAndSet(false, true)) return
        scope.launch {
            try {
                refresh(categories)
            } finally {
                refreshing.set(false)
            }
        }
    }

    private suspend fun refresh(categories: List<Genre>) {
        val saved = dao.all().associateBy { it.categoryId }
        val todo = categories.filter { BrowseRules.needsCover(saved[it.id]?.fetchedAt, now()) }
        if (todo.isEmpty()) return
        // Covers already used by other tiles, so two tiles don't show the same picture.
        val used = HashSet(saved.values.filter { row -> todo.none { it.id == row.categoryId } }.map { it.artworkUrl })
        val usedLock = Mutex()
        val gate = Semaphore(PARALLEL)
        val blocked = AtomicBoolean(false)
        coroutineScope {
            todo.forEachIndexed { index, category ->
                launch {
                    gate.withPermit {
                        if (blocked.get() || !network.isOnline()) return@withPermit
                        delay(if (index < PARALLEL) 0 else PAUSE_MS)
                        val songs = try {
                            songsFor(category)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // YouTube asking "are you a robot?": stop for now, try again next time.
                            if (e.musicErrorKind() == ErrorKind.BlockedByYouTube) blocked.set(true)
                            Log.w(TAG, "No cover for ${category.id}: ${e.message}")
                            return@withPermit
                        }
                        val pick = usedLock.withLock {
                            BrowseRules.pickCover(songs, used)?.also { used += it.second }
                        } ?: return@withPermit
                        dao.put(BrowseArtworkEntity(category.id, pick.second, pick.first.id, now()))
                    }
                }
            }
        }
    }

    // The songs of each category, kept for a while so opening a page right after the
    // tiles loaded (or going back and forth) is instant.
    private val songCache = HashMap<String, Pair<Long, List<Song>>>()
    private val songLock = Mutex()

    /** The songs of a category page (its YouTube Music "Songs" search). Throws on failure. */
    suspend fun songsFor(category: Genre, forceFresh: Boolean = false): List<Song> {
        if (!forceFresh) {
            songLock.withLock { songCache[category.id] }?.let { (at, songs) -> if (now() - at < SONGS_KEEP_MS) return songs }
        }
        val songs = (music.search(category.query, SearchFilter.Songs) as SearchResults.Songs).items
        songLock.withLock { songCache[category.id] = now() to songs }
        return songs
    }

    private companion object {
        const val TAG = "Browse"
        const val PARALLEL = 2
        const val PAUSE_MS = 600L
        const val SONGS_KEEP_MS = 30 * 60 * 1000L
    }
}

/** The small decisions behind the tile covers (kept apart so they can be tested). */
object BrowseRules {
    const val COVER_KEEP_MS = 7L * 24 * 60 * 60 * 1000
    /** Covers are shown at 68 dp (≈ 180–200 px on a phone); a bit more stays sharp. */
    const val COVER_PX = 240

    fun needsCover(fetchedAt: Long?, now: Long): Boolean = fetchedAt == null || now - fetchedAt >= COVER_KEEP_MS || fetchedAt > now

    /**
     * The cover for a tile: the best-ranked of the top results whose picture no other tile
     * shows, preferring YouTube Music's square album covers over video stills. Returns the
     * song and its (square, small) cover link.
     */
    fun pickCover(songs: List<Song>, used: Set<String>): Pair<Song, String>? {
        val candidates = songs.take(8).mapNotNull { song -> song.artworkUrl?.let { song to squareCover(it) } }
            .filter { it.second !in used }
        return candidates.firstOrNull { isAlbumCover(it.second) } ?: candidates.firstOrNull()
    }

    /** YouTube Music album art lives on Google's image server and can be asked for any square size. */
    fun isAlbumCover(url: String): Boolean = "googleusercontent.com" in url || "ggpht.com" in url

    /**
     * Asks Google's image server for a [COVER_PX] square ("=w240-h240-…"). Video stills
     * (i.ytimg.com) stay as they are; the tile crops them to a square from the centre.
     */
    fun squareCover(url: String): String =
        if (isAlbumCover(url)) url.replace(Regex("=w\\d+-h\\d+.*$"), "=w$COVER_PX-h$COVER_PX-l90-rj") else url
}
