package com.aura.music.player

import com.aura.music.domain.model.ErrorKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A song that failed to play, and why. */
data class PlaybackFailure(val kind: ErrorKind, val songTitle: String?)

/**
 * The playback service writes the latest playback problem here, and the screens
 * read it. (The app and its service share one process, so a simple shared value
 * is enough; the media controller connection can't carry the detailed reason.)
 */
object PlaybackErrors {
    private val _current = MutableStateFlow<PlaybackFailure?>(null)
    val current: StateFlow<PlaybackFailure?> = _current.asStateFlow()

    /**
     * Songs keep failing because YouTube changed something the extractor relies on
     * (several "extractor" failures close together, nothing played in between). Usually only a
     * newer LYRIX fixes that, so the app shows "Playback problem: check for an update".
     */
    private val _extractorTrouble = MutableStateFlow(false)
    val extractorTrouble: StateFlow<Boolean> = _extractorTrouble.asStateFlow()
    private val trouble = ExtractorTroubleCounter()

    fun report(failure: PlaybackFailure) {
        _current.value = failure
        if (failure.kind == ErrorKind.ExtractorFailed) {
            _extractorTrouble.value = trouble.failed(System.currentTimeMillis())
        }
    }

    fun clear() {
        _current.value = null
    }

    /** A song really started playing: the extractor works. */
    fun playedOk() {
        trouble.reset()
        _extractorTrouble.value = false
    }

    /** The owner dismissed the banner (or ran the update check). */
    fun dismissTrouble() {
        trouble.reset()
        _extractorTrouble.value = false
    }
}

/** Counts extractor failures: [limit] within [windowMs] means trouble. Plain logic (unit-tested). */
class ExtractorTroubleCounter(private val limit: Int = 3, private val windowMs: Long = 15 * 60_000L) {
    private val times = ArrayDeque<Long>()

    fun failed(now: Long): Boolean {
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
        return times.size >= limit
    }

    fun reset() = times.clear()
}
