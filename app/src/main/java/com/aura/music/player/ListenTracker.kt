package com.aura.music.player

/**
 * Decides when a song "counts" as played for the play history: after it has
 * really been playing for [thresholdMs] (or half the song, if it is very short).
 * Paused time doesn't count, each song counts once per play, and a song that
 * repeats (repeat-one) counts again each time round.
 *
 * Pure logic with no Android parts, so it can be unit-tested.
 */
class ListenTracker(private val thresholdMs: Long = 20_000L) {
    private var songId: String? = null
    private var listenedMs = 0L
    private var playingSince: Long? = null
    private var counted = false

    /**
     * Call whenever something changes (and every few seconds while playing).
     * @param restarted the same song started again from the top (repeat).
     * @return true exactly once per play, when the song should be recorded.
     */
    fun update(songId: String?, isPlaying: Boolean, durationMs: Long, nowMs: Long, restarted: Boolean = false): Boolean {
        if (songId != this.songId || restarted) {
            // A different song (or the same one again): start counting from zero.
            this.songId = songId
            listenedMs = 0
            playingSince = null
            counted = false
        }
        playingSince?.let { listenedMs += (nowMs - it).coerceAtLeast(0) }
        playingSince = if (isPlaying && songId != null) nowMs else null

        val needed = if (durationMs > 0) minOf(thresholdMs, durationMs / 2) else thresholdMs
        if (!counted && songId != null && listenedMs >= needed) {
            counted = true
            return true
        }
        return false
    }
}
