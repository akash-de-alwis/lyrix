package com.aura.music.player.effects

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log10

/**
 * How loud the bass is right now (0 = none, 1 = a big kick), read from the real
 * sound coming out of the player. The full player uses it to make the glow behind
 * the cover pulse and the cover "breathe" with the music.
 *
 * How it works:
 *  - [SoundEffectsProcessor] (the player's own sound-effects step) hands every
 *    processed piece of audio to [feed], on the audio thread.
 *  - We keep only the low notes (two gentle low-pass filters at 150 Hz) and follow
 *    their loudness: it rises in ~8 ms on a kick and falls over ~150 ms.
 *  - Every ~5 ms of audio we save that loudness with the time it was made.
 *  - Audio is prepared a little before you hear it (the phone's sound buffer), so
 *    [level] shows the value from [LatencyNanos] ago: the glow moves with what you
 *    hear, not slightly ahead of it.
 *
 * No microphone and no Android Visualizer: it only looks at our own audio.
 * Work is only done while someone collects [level]; otherwise [feed] returns at once.
 * Nothing here allocates on the audio thread.
 */
object BassMeter {
    /** Roughly how long audio waits in the phone's sound buffer before it's heard. */
    const val LatencyNanos = 230_000_000L

    /** A saved value older than this (paused, stopped) counts as silence. */
    private const val StaleNanos = 150_000_000L

    private const val Hop = 256
    private const val History = 256
    private const val CutoffHz = 150.0
    private const val AttackSeconds = 0.008
    private const val ReleaseSeconds = 0.15

    /** Loudness range mapped to 0..1: −32 dB (quiet bass) … −6 dB (a strong kick). */
    private const val FloorDb = -32f
    private const val RangeDb = 26f

    /** How often [level] is refreshed while it is being watched (about once a frame). */
    private const val PublishEveryMs = 16L

    @Volatile
    private var listening = false

    @Volatile
    private var testListening = false

    // Audio-thread state.
    private var rate = 0
    private var lowPass = 0f
    private var attack = 0f
    private var release = 0f
    private var z1 = 0f
    private var z2 = 0f
    private var envelope = 0f
    private var sinceLast = 0

    // Saved values shared with the publisher (guarded by [lock]).
    private val lock = Any()
    private val values = FloatArray(History)
    private val times = LongArray(History)
    private var newest = -1

    private val _level = MutableStateFlow(0f)

    /**
     * The bass level as you hear it, 0..1, refreshed about 60 times a second while
     * collected; 0 when nothing is playing.
     */
    val level: StateFlow<Float> = _level.asStateFlow()

    init {
        // Only measure (and refresh [level]) while a screen is actually watching.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            _level.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watched ->
                listening = watched
                if (!watched) {
                    _level.value = 0f
                    return@collectLatest
                }
                while (true) {
                    _level.value = levelAt(System.nanoTime())
                    delay(PublishEveryMs)
                }
            }
        }
    }

    /** Called by the audio processor with each processed block (any sample rate, stereo). */
    fun feed(left: FloatArray, right: FloatArray, count: Int, sampleRate: Int) {
        if (!(listening || testListening) || sampleRate <= 0) return
        if (sampleRate != rate) prepare(sampleRate)
        for (i in 0 until count) {
            val mono = (left[i] + right[i]) * 0.5f
            // Two one-pole low-pass filters in a row: only the bass gets through.
            z1 += lowPass * (mono - z1)
            z2 += lowPass * (z1 - z2)
            val size = if (z2 < 0f) -z2 else z2
            envelope += (if (size > envelope) attack else release) * (size - envelope)
            if (++sinceLast >= Hop) {
                sinceLast = 0
                save(envelope)
            }
        }
        // Keep silence from leaving tiny "denormal" numbers that slow the CPU down.
        if (envelope < 1e-9f) envelope = 0f
        if (z1 < 1e-9f && z1 > -1e-9f) z1 = 0f
        if (z2 < 1e-9f && z2 > -1e-9f) z2 = 0f
    }

    private fun prepare(sampleRate: Int) {
        rate = sampleRate
        lowPass = (1.0 - exp(-2.0 * PI * CutoffHz / sampleRate)).toFloat()
        attack = (1.0 - exp(-1.0 / (AttackSeconds * sampleRate))).toFloat()
        release = (1.0 - exp(-1.0 / (ReleaseSeconds * sampleRate))).toFloat()
        z1 = 0f
        z2 = 0f
        envelope = 0f
        sinceLast = 0
    }

    private fun save(envelope: Float) {
        val value = toLevel(envelope)
        synchronized(lock) {
            val slot = (newest + 1) % History
            values[slot] = value
            times[slot] = System.nanoTime()
            newest = slot
        }
    }

    /** Bass loudness (peak amplitude) → 0..1 on a decibel scale. */
    fun toLevel(amplitude: Float): Float {
        if (amplitude <= 1e-6f) return 0f
        val db = 20f * log10(amplitude)
        return ((db - FloorDb) / RangeDb).coerceIn(0f, 1f)
    }

    /** The level heard at [nowNanos] (made [LatencyNanos] earlier), or 0 if there's nothing fresh. */
    fun levelAt(nowNanos: Long): Float {
        val wanted = nowNanos - LatencyNanos
        synchronized(lock) {
            if (newest < 0) return 0f
            var i = newest
            repeat(History) {
                if (times[i] <= wanted) {
                    return if (wanted - times[i] > StaleNanos) 0f else values[i]
                }
                i = (i - 1 + History) % History
            }
            return 0f
        }
    }

    /** For tests: measure even though nobody is collecting [level]. */
    internal fun listenForTest(on: Boolean) {
        testListening = on
        if (!on) synchronized(lock) { newest = -1 }
    }
}
