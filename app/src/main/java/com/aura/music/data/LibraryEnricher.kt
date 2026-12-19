package com.aura.music.data

import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ArtistInfoEntity
import com.aura.music.data.local.SongAlbumEntity
import com.aura.music.data.local.toSong
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.looseName
import com.aura.music.domain.primaryArtist
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Fills in details for the Library's Artists and Albums lists, quietly in the
 * background: each artist's picture, and which album each liked or played
 * song is on. Songs from search don't say their album, so it has to be looked
 * up. Every answer (even "no album") is saved, so each thing is only looked up once.
 *
 * To stay friendly with YouTube it does a few at a time, with pauses, and
 * stops as soon as YouTube asks us to slow down.
 */
class LibraryEnricher(
    private val youtube: YouTubeClient,
    private val db: AuraDatabase,
    private val network: NetworkMonitor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** Starts a round of lookups unless one is already running. */
    fun runSoon() {
        if (job?.isActive == true || !network.isOnline()) return
        job = scope.launch { runCatching { enrich() } }
    }

    private suspend fun enrich() {
        val lookups = db.lookups()
        val liked = db.likedSongs().observeAll().first().map { it.toSong() }
        val played = db.history().observeRecent(HISTORY_TO_CHECK).first().map { it.toSong() }

        // Artists first: one search each, and they make the list look finished.
        val knownArtists = lookups.checkedArtistKeys().toHashSet()
        val artists = (liked + played).map { primaryArtist(it.artist) }.filter { it.isNotBlank() }
            .distinctBy { looseName(it) }
            .filter { looseName(it) !in knownArtists }
            .take(ARTISTS_PER_ROUND)
        for (name in artists) {
            val result = attempt { youtube.findArtist(name) } ?: return
            val artist = result.getOrNull()
            lookups.upsertArtist(ArtistInfoEntity(looseName(name), artist?.name ?: name, artist?.id, artist?.artworkUrl, now()))
            delay(PAUSE_MS)
        }

        val checked = lookups.checkedSongIds().toHashSet()
        val songs = (liked + played).distinctBy { it.id }.filter { it.id !in checked }.take(SONGS_PER_ROUND)
        for (song in songs) {
            val result = attempt { youtube.findAlbumOf(song) } ?: return
            val album = result.getOrNull()
            lookups.upsertSongAlbum(SongAlbumEntity(song.id, album?.id, album?.title, album?.artist, album?.artworkUrl, now()))
            delay(PAUSE_MS)
        }
    }

    /**
     * Runs one lookup. Returns its answer (an empty answer counts), or null when
     * the round should stop (offline, or YouTube is limiting us).
     */
    private suspend fun <T> attempt(block: suspend () -> T?): Result<T?>? = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        when (classifyError(e, network.isOnline())) {
            ErrorKind.NoInternet, ErrorKind.BlockedByYouTube -> null
            else -> Result.success(null) // this one can't be found; remember that and move on
        }
    }

    private fun now() = System.currentTimeMillis()

    private companion object {
        const val HISTORY_TO_CHECK = 60
        const val ARTISTS_PER_ROUND = 10
        const val SONGS_PER_ROUND = 8
        const val PAUSE_MS = 400L
    }
}
