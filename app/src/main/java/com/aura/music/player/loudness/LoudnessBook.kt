package com.aura.music.player.loudness

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The normaliser settings, as the audio threads read them. Written by the player
 * service whenever the owner changes the setting; read on every block of sound.
 */
class NormalizerConfig {
    @Volatile var enabled: Boolean = true

    /** Where every song is brought to (LUFS): −19 Quiet, −14 Normal, −11 Loud. */
    @Volatile var targetLufs: Float = -14f

    /** The final limiter's ceiling: −1 dBFS, a little lower while the equaliser boosts. */
    @Volatile var finalCeilingDb: Float = -1f
}

/** A song's loudness we already know (from an earlier listen or from scanning its file). */
data class KnownLoudness(
    /** Integrated loudness of the song as it comes from YouTube / the file, in LUFS. */
    val lufs: Float,
    /** How many seconds of it were measured. */
    val seconds: Float,
    /** 1 = the whole file was measured; less = part of a listen. */
    val confidence: Float,
)

/** What the main player's normaliser is doing right now (published ~10 times a second). */
data class LiveLoudness(
    val songId: String?,
    /** Gain being applied, in dB. */
    val gainDb: Float,
    /** Loudness measured so far (LUFS), or NaN before anything audible was heard. */
    val measuredLufs: Float,
    /** Seconds of the song measured on this listen. */
    val seconds: Float,
    /** Seconds of it that were louder than silence. */
    val audibleSeconds: Float,
    /** True when the gain comes from a saved measurement and stays put. */
    val fromSaved: Boolean,
)

/**
 * What every player's normaliser shares: the loudness of songs measured before
 * (loaded from the database at start, then kept up to date), a typical value for
 * songs never heard, and the main player's live state (the crossfade helper reads
 * it, so the song fading out keeps the gain it had).
 *
 * Safe to use from any thread.
 */
class LoudnessBook {
    private val known = ConcurrentHashMap<String, KnownLoudness>()

    fun known(songId: String?): KnownLoudness? = songId?.let(known::get)

    fun put(songId: String, value: KnownLoudness) {
        known[songId] = value
        refreshTypical()
    }

    fun putAll(values: Map<String, KnownLoudness>) {
        known.putAll(values)
        refreshTypical()
    }

    /**
     * The usual loudness of the owner's songs (the middle value of those measured),
     * used as the starting point for a song never heard before. Until 5 songs are
     * known: −9 LUFS, typical of current pop masters on YouTube.
     */
    @Volatile var typicalLufs: Float = DefaultTypicalLufs
        private set

    /** The main player's normaliser, right now. */
    @Volatile var live: LiveLoudness? = null

    /**
     * Last measurements of songs the main player has moved on from. The audio thread
     * is up to a second ahead of what you hear, so by the time the screen says "next
     * song" [live] already belongs to it; this keeps the finished song's result for saving.
     */
    val finished = ConcurrentLinkedQueue<LiveLoudness>()

    private fun refreshTypical() {
        val values = known.values.map { it.lufs }.sorted()
        typicalLufs = if (values.size < 5) DefaultTypicalLufs else values[values.size / 2]
    }

    companion object {
        const val DefaultTypicalLufs = -9f
    }
}
