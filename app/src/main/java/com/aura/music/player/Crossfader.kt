package com.aura.music.player

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.player.effects.SoundEffectsProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crossfade: the end of one song overlaps the start of the next.
 *
 * ExoPlayer plays one song at a time, so a second, hidden "helper" player
 * takes over the old song's last few seconds:
 *  1. A few seconds before the fade, the helper quietly loads the current song
 *     at the spot where the fade will start, and waits (silent, paused).
 *  2. At that spot the helper starts playing too, so for a quarter of a second
 *     both play the same music; the main player fades out and the helper fades in
 *     (this hides any tiny timing difference between the two).
 *  3. The main player jumps to the next song, which fades in while the helper's
 *     old song fades out. Then the helper stops.
 * The main player (the one the notification, lock screen and queue know about)
 * therefore always holds the "current" song, and the next song's time and lyrics
 * stay exact.
 *
 * Only automatic song changes crossfade: skipping, seeking or pausing cancels it.
 * The helper shares the main player's audio session (so the equalizer applies to
 * it too) and gets the same slowed + reverb settings and speed.
 */
@OptIn(UnstableApi::class)
class Crossfader(
    private val main: ExoPlayer,
    private val mainEffects: SoundEffectsProcessor,
    private val volume: PlayerVolume,
    private val scope: CoroutineScope,
    /** Crossfade length in seconds; 0 = off. */
    private val seconds: () -> Int,
    /** False while something else needs the song to end normally (sleep timer "end of song"). */
    private val allowed: () -> Boolean,
    /** Builds the helper player (once, when first needed) with its own effects processor. */
    private val buildHelper: () -> Pair<ExoPlayer, SoundEffectsProcessor>,
) {
    private var helper: ExoPlayer? = null
    private var helperEffects: SoundEffectsProcessor? = null

    /** The song + spot the helper is loaded with, or null. */
    private var prepared: Pair<String, Long>? = null
    private var watchJob: Job? = null
    private var fadeJob: Job? = null
    private var fading = false
    private var ourSkip = false

    /**
     * How early (real ms) to start the helper so its sound lines up with the main player.
     * Phones differ, so after every crossfade this is nudged by the difference we measured.
     */
    private var startLeadMs = START_LATENCY_MS.toFloat()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = rewatch()

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) cancelFade() // paused by the owner, a call, headphones unplugged…
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!ourSkip) {
                cancelFade()
                unloadHelper()
            }
            rewatch()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !ourSkip) cancelFade()
            rewatch()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = rewatch()
        override fun onRepeatModeChanged(repeatMode: Int) = rewatch()
    }

    fun start() {
        main.addListener(listener)
        rewatch()
    }

    fun stop() {
        main.removeListener(listener)
        watchJob?.cancel()
        cancelFade()
        helper?.release()
        helper = null
    }

    /** Settings changed (e.g. crossfade length): re-plan. */
    fun settingsChanged() = rewatch()

    /** The audio session changed: the helper must follow so the equalizer covers it. */
    fun audioSessionChanged(sessionId: Int) {
        helper?.setAudioSessionId(sessionId)
    }

    // ---------------------------------------------------------------- planning

    private class Plan(val songId: String, val item: MediaItem, val handoffMs: Long, val fadeMs: Long, val untilHandoffMs: Long)

    /** When and how long to fade for the song playing now, or null if it shouldn't crossfade. */
    private fun plan(): Plan? {
        val fadeSetting = seconds() * 1000L
        if (fadeSetting <= 0 || !allowed()) return null
        if (main.repeatMode == Player.REPEAT_MODE_ONE || main.nextMediaItemIndex == C.INDEX_UNSET) return null
        val item = main.currentMediaItem ?: return null
        val duration = main.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
        val speed = main.playbackParameters.speed.coerceAtLeast(0.1f)
        // Never more than a third of the song (short songs get a shorter fade).
        val fadeMs = minOf(fadeSetting, (duration / speed / 3).toLong())
        if (fadeMs < MIN_FADE_MS) return null
        val handoffMs = duration - (fadeMs * speed).toLong()
        val untilHandoff = ((handoffMs - main.currentPosition) / speed).toLong()
        return Plan(item.mediaId, item, handoffMs, fadeMs, untilHandoff)
    }

    /** Re-checks the plan while music plays; sleeps while paused. */
    private fun rewatch() {
        watchJob?.cancel()
        if (fading || !main.isPlaying) return
        watchJob = scope.launch {
            while (isActive) {
                val plan = plan()
                if (plan == null) {
                    unloadHelper()
                    return@launch // something changes first (a new song, a setting…), which calls rewatch again
                }
                if (plan.untilHandoffMs < -LATE_MS) return@launch // seeked past the spot: just play on normally
                if (plan.untilHandoffMs <= PREPARE_AHEAD_MS) load(plan)
                val lead = startLeadMs.toLong()
                if (plan.untilHandoffMs <= lead) {
                    begin(plan)
                    return@launch
                }
                delay((plan.untilHandoffMs - lead).coerceIn(10, if (plan.untilHandoffMs > PREPARE_AHEAD_MS + 2_000) 1_000 else 100))
            }
        }
    }

    // ----------------------------------------------------------------- helper

    private fun ensureHelper(): ExoPlayer = helper ?: buildHelper().let { (player, effects) ->
        player.setAudioSessionId(main.audioSessionId)
        helper = player
        helperEffects = effects
        player
    }

    /** Loads the current song into the helper at the hand-off spot, paused and silent. */
    private fun load(plan: Plan) {
        val current = prepared
        if (current != null && current.first == plan.songId && kotlin.math.abs(current.second - plan.handoffMs) < 300) return
        val h = ensureHelper()
        volume.helper = h
        volume.helperFade = 0f
        h.playWhenReady = false
        h.setMediaItem(plan.item, plan.handoffMs)
        h.prepare()
        prepared = plan.songId to plan.handoffMs
    }

    private fun unloadHelper() {
        if (prepared == null) return
        prepared = null
        helper?.let {
            it.stop()
            it.clearMediaItems()
        }
        volume.helperFade = 0f
    }

    // ------------------------------------------------------------------- fade

    private fun begin(plan: Plan) {
        val h = helper
        if (h == null || prepared?.first != plan.songId || h.playbackState != Player.STATE_READY) {
            // The helper couldn't load in time (slow internet): skip the crossfade this once.
            Log.i(TAG, "helper not ready; normal transition")
            unloadHelper()
            return
        }
        fading = true
        h.playbackParameters = main.playbackParameters
        helperEffects?.setParams(mainEffects.params)
        h.play()
        fadeJob = scope.launch {
            try {
                // 1) Both players play the old song: swap from main to helper.
                ramp(OVERLAP_MS) { f ->
                    volume.mainFade = cos(f * HALF_PI)
                    volume.helperFade = sin(f * HALF_PI)
                }
                // Behind (negative) means the helper should start earlier next time, and the other way round.
                val offsetMs = h.currentPosition - main.currentPosition
                val speed = main.playbackParameters.speed.coerceAtLeast(0.1f)
                // Readings right after a player starts are noisy, so only move part of the way, in small steps.
                val correction = (-offsetMs / speed * 0.35f).coerceIn(-60f, 60f)
                startLeadMs = (startLeadMs + correction).coerceIn(0f, MAX_LEAD_MS)
                Log.d(TAG, "hand-off offset $offsetMs ms; next lead ${startLeadMs.toLong()} ms")
                // 2) The main player moves on to the next song, which fades in under the old one.
                volume.mainFade = 0f
                ourSkip = true
                try {
                    main.seekToNextMediaItem()
                } finally {
                    ourSkip = false
                }
                ramp((plan.fadeMs - OVERLAP_MS).coerceAtLeast(500)) { f ->
                    volume.mainFade = sin(f * HALF_PI)
                    volume.helperFade = cos(f * HALF_PI)
                }
            } finally {
                endFade()
            }
        }
    }

    /** Runs [step] with 0 → 1 over [durationMs] of real time, about 60 times a second. */
    private suspend fun ramp(durationMs: Long, step: (Float) -> Unit) {
        val start = SystemClock.elapsedRealtime()
        while (true) {
            val f = ((SystemClock.elapsedRealtime() - start).toFloat() / durationMs).coerceIn(0f, 1f)
            step(f)
            if (f >= 1f) break
            delay(16)
        }
    }

    private fun cancelFade() {
        if (fading) fadeJob?.cancel()
    }

    private fun endFade() {
        fading = false
        fadeJob = null
        unloadHelper()
        volume.mainFade = 1f
        rewatch()
    }

    private companion object {
        const val TAG = "AuraCrossfade"
        const val HALF_PI = (PI / 2).toFloat()

        /** Shortest fade worth doing. */
        const val MIN_FADE_MS = 1_000L

        /** Load the helper this long before the fade starts (time to fetch ~1 MB). */
        const val PREPARE_AHEAD_MS = 12_000L

        /** Both players play the old song together for this long. */
        const val OVERLAP_MS = 250L

        /** A paused, ready player takes roughly this long before its sound comes out, so start it a bit early. */
        const val START_LATENCY_MS = 120L
        const val MAX_LEAD_MS = 400f

        /** If we notice the spot more than this late (the phone was busy), skip the crossfade. */
        const val LATE_MS = 400L
    }
}
