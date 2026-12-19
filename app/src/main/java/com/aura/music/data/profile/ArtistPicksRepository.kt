package com.aura.music.data.profile

import android.content.Context
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.looseName
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.PickedArtist
import com.aura.music.domain.model.toPick
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** The artist grid while it fills in: a spot is null until that artist has been found. */
data class SuggestedArtists(val spots: List<PickedArtist?>, val error: ErrorKind? = null)

/**
 * Finds the suggested artists (channel and photo) with YouTube Music's artist search, a few at a
 * time. Found artists are remembered on disk for a month, so next time the grid is instant and
 * works offline.
 */
class ArtistPicksRepository(
    context: Context,
    private val youtube: YouTubeClient,
    private val network: NetworkMonitor,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Saved(val artist: PickedArtist, val at: Long)

    private val file = File(context.cacheDir, "artist-picks.json")
    private val lock = Mutex()

    fun suggestions(names: List<String>): Flow<SuggestedArtists> = channelFlow {
        val online = network.isOnline()
        val saved = lock.withLock { read() }
        val found = HashMap<String, PickedArtist>()
        for (name in names) saved[looseName(name)]?.let { if (!online || now() - it.at in 0..KEEP_MS) found[name] = it.artist }
        val missing = names.filter { it !in found }
        if (missing.isEmpty() || !online) {
            send(SuggestedArtists(names.mapNotNull { found[it] }, if (found.size < ENOUGH) ErrorKind.NoInternet else null))
            return@channelFlow
        }
        send(SuggestedArtists(names.map { found[it] }))

        val gone = HashSet<String>() // not on YouTube Music under that name: their spot disappears
        val state = Mutex()
        var failure: ErrorKind? = null
        val gate = Semaphore(PARALLEL)
        coroutineScope {
            for (name in missing) launch {
                gate.withPermit {
                    if (state.withLock { failure } != null) return@withPermit
                    val result = try {
                        Result.success(youtube.findArtist(name)?.toPick())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    state.withLock {
                        val artist = result.getOrNull()
                        if (artist != null) found[name] = artist else gone += name
                        result.exceptionOrNull()?.let { e ->
                            // No internet, or YouTube asking "are you a robot?": stop here, don't hammer it.
                            val kind = classifyError(e, network.isOnline())
                            if (kind == ErrorKind.NoInternet || kind == ErrorKind.BlockedByYouTube) failure = kind
                        }
                        send(SuggestedArtists(names.filter { it !in gone }.map { found[it] }))
                    }
                    delay(PAUSE_MS)
                }
            }
        }
        val artists = names.mapNotNull { found[it] }
        send(SuggestedArtists(artists, if (artists.size < ENOUGH) failure ?: ErrorKind.Unknown else null))
        lock.withLock {
            val all = read() + missing.mapNotNull { name -> found[name]?.let { looseName(name) to Saved(it, now()) } }
            runCatching { file.writeText(Json.encodeToString(all)) }
        }
    }.flowOn(Dispatchers.IO)

    private fun read(): Map<String, Saved> =
        runCatching { Json.decodeFromString<Map<String, Saved>>(file.readText()) }.getOrDefault(emptyMap())

    private companion object {
        const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        const val PARALLEL = 3
        const val PAUSE_MS = 150L

        /** Fewer than this and the page says what went wrong instead. */
        const val ENOUGH = 3
    }
}
