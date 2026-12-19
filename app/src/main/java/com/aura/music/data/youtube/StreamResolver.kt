package com.aura.music.data.youtube

import com.aura.music.domain.model.AudioQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns a video id into a fresh audio link, at play time.
 *
 * Links are kept in memory only, and only until shortly before YouTube's expiry
 * time, so seeking or replaying a song doesn't ask YouTube again every time.
 * If the same song is requested twice at once (e.g. "pre-load next" and "play"),
 * both share one lookup.
 *
 * Quality: [quality] says which stream to pick (it follows the Settings and
 * whether the phone is on mobile data). Once a song has started with one
 * stream it keeps that stream, even if the setting or the network changes
 * half-way: the player jumps around inside the file by byte position, and a
 * different stream has different bytes.
 */
class StreamResolver(
    private val lookUp: suspend (videoId: String) -> ResolvedStreams,
    private val now: () -> Long = System::currentTimeMillis,
    private val quality: () -> AudioQuality = { AudioQuality.High },
) {
    constructor(
        youtube: YouTubeClient,
        now: () -> Long = System::currentTimeMillis,
        quality: () -> AudioQuality = { AudioQuality.High },
    ) : this(youtube::resolveStreams, now, quality)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = ConcurrentHashMap<String, Deferred<ResolvedStreams>>()

    /** The stream (itag) each loaded song started with, so it sticks to it. */
    private val chosen = ConcurrentHashMap<String, Int>()

    suspend fun resolve(videoId: String): ResolvedAudio {
        val streams = streams(videoId)
        val keep = chosen[videoId]?.let { itag -> streams.candidates.firstOrNull { it.itag != 0 && it.itag == itag } }
        val pick = keep ?: AudioStreamPicker.pick(streams.candidates, quality()) ?: throw NoPlayableAudioException(videoId)
        if (pick.itag != 0) chosen[videoId] = pick.itag
        return ResolvedAudio(videoId = videoId, url = pick.url, bitrate = pick.bitrate, isOpus = pick.isOpus, fetchedAtMs = streams.fetchedAtMs)
    }

    private suspend fun streams(videoId: String): ResolvedStreams {
        while (true) {
            val pending = cache.computeIfAbsent(videoId) { scope.async { lookUp(videoId) } }
            val result = runCatching { pending.await() }
            result.onFailure {
                cache.remove(videoId, pending) // don't remember failures; "Try again" must really retry
                throw it
            }
            val streams = result.getOrThrow()
            if (now() < streams.expiresAtMs - EXPIRY_MARGIN_MS) return streams
            cache.remove(videoId, pending) // expired: drop it and loop to fetch a new link
        }
    }

    /** For the player's loading thread, which is not a coroutine. */
    fun resolveBlocking(videoId: String): ResolvedAudio = runBlocking { resolve(videoId) }

    /** Look up the next song in the background so it starts with no pause. Errors are ignored here. */
    fun prefetch(videoId: String) {
        scope.async { runCatching { streams(videoId) } }
    }

    /** Forget a link, e.g. after YouTube refused it. The next play fetches a new one. */
    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }

    /**
     * Songs that aren't loaded right now may pick a fresh stream next time, so a
     * changed quality setting applies to them. Called whenever the song changes.
     */
    fun releaseStreamChoices(keep: Set<String>) {
        chosen.keys.retainAll(keep)
    }

    private companion object {
        /** Treat links as expired 15 minutes early, so a song never fails half-way through. */
        const val EXPIRY_MARGIN_MS = 15 * 60 * 1000L
    }
}
