package com.aura.music.player

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the sleep timer is set to. */
sealed interface SleepTimerState {
    data object Off : SleepTimerState

    /** Stop at [endsAtElapsedMs] ([SystemClock.elapsedRealtime] time, which keeps counting in deep sleep). */
    data class Timed(val endsAtElapsedMs: Long, val totalMs: Long) : SleepTimerState {
        fun remainingMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long = (endsAtElapsedMs - nowElapsedMs).coerceAtLeast(0)
    }

    /** Stop when the song playing now ends. */
    data object EndOfSong : SleepTimerState
}

/**
 * The sleep timer's setting, shared by the screens (which show the countdown)
 * and the background player (which fades the music out and pauses it, see
 * [SleepTimerRunner]). It is not saved: a sleep timer is only for tonight.
 */
class SleepTimer {
    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var fallback: Job? = null

    fun start(minutes: Int) {
        val total = minutes * 60_000L
        set(SleepTimerState.Timed(SystemClock.elapsedRealtime() + total, total))
    }

    fun startEndOfSong() = set(SleepTimerState.EndOfSong)

    fun cancel() = set(SleepTimerState.Off)

    /** Called by the player once it has paused the music. */
    internal fun finished() = set(SleepTimerState.Off)

    private fun set(state: SleepTimerState) {
        _state.value = state
        fallback?.cancel()
        // If the player isn't running at all, nothing will switch the timer off; do it here.
        if (state is SleepTimerState.Timed) {
            fallback = scope.launch {
                delay(state.remainingMs() + FALLBACK_GRACE_MS)
                if (_state.value == state) _state.value = SleepTimerState.Off
            }
        }
    }

    companion object {
        /** The choices offered, in minutes. */
        val Choices = listOf(5, 15, 30, 45, 60)

        /** A timed stop fades out over this long… */
        const val TIMED_FADE_MS = 20_000L

        /** …and "end of song" over the song's last few seconds. */
        const val END_OF_SONG_FADE_MS = 8_000L

        private const val FALLBACK_GRACE_MS = 3_000L
    }
}
