package com.aura.music.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Lives in the background player and carries out the [SleepTimer]:
 *  - Timed: waits, then over the last [SleepTimer.TIMED_FADE_MS] gently lowers the
 *    volume to silence, pauses, and puts the volume back for next time.
 *  - End of song: fades over the song's last seconds and pauses exactly at its
 *    end (ExoPlayer's "pause at end of item"), before the next song starts.
 * Works with the screen off, because the player service keeps running.
 */
class SleepTimerRunner(
    private val player: ExoPlayer,
    private val timer: SleepTimer,
    private val volume: PlayerVolume,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null
    private var reachedEnd = false

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) reachedEnd = true
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) reachedEnd = true
        }
    }

    fun start() {
        player.addListener(listener)
        job = scope.launch {
            timer.state.collectLatest { state ->
                try {
                    when (state) {
                        SleepTimerState.Off -> Unit
                        is SleepTimerState.Timed -> runTimed(state)
                        SleepTimerState.EndOfSong -> runEndOfSong()
                    }
                } finally {
                    // Cancelled, changed, or done: never leave the music quiet.
                    player.pauseAtEndOfMediaItems = false
                    volume.sleep = 1f
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        player.removeListener(listener)
    }

    private suspend fun runTimed(state: SleepTimerState.Timed) {
        val untilFade = state.remainingMs() - SleepTimer.TIMED_FADE_MS
        if (untilFade > 0) delay(untilFade)
        while (true) {
            val left = state.remainingMs()
            if (left <= 0) break
            volume.sleep = fadeCurve(left.toFloat() / SleepTimer.TIMED_FADE_MS)
            delay(STEP_MS)
        }
        pauseAndFinish()
    }

    private suspend fun runEndOfSong() {
        reachedEnd = false
        player.pauseAtEndOfMediaItems = true
        while (!reachedEnd) {
            val duration = player.duration
            if (duration != C.TIME_UNSET && duration > 0 && player.isPlaying) {
                // Time left in real seconds (a slowed song takes longer to finish).
                val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                val leftMs = ((duration - player.currentPosition) / speed).coerceAtLeast(0f)
                volume.sleep = fadeCurve(leftMs / SleepTimer.END_OF_SONG_FADE_MS)
            }
            delay(if (player.isPlaying) STEP_MS else IDLE_STEP_MS) // check rarely while paused
        }
        pauseAndFinish()
    }

    private suspend fun pauseAndFinish() {
        player.pause()
        delay(RESTORE_DELAY_MS) // let the pause land before the volume comes back up
        timer.finished() // switches the state to Off, which restores the volume (see finally above)
    }

    /** Equal steps of loudness sound more even to the ear when the volume falls faster at first. */
    private fun fadeCurve(fraction: Float): Float = fraction.coerceIn(0f, 1f).let { it * it }

    private companion object {
        const val STEP_MS = 50L
        const val IDLE_STEP_MS = 500L
        const val RESTORE_DELAY_MS = 300L
    }
}
