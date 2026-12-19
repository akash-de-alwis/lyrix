package com.aura.music.player.loudness

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.tanh

/**
 * The last safety net at the very end of the app's sound chain (after the reverb,
 * bass, 8D and the speed changer): a soft limiter with no delay.
 *
 * It follows the peaks (instantly up, gently down over [releaseSeconds]). While they
 * stay under the "knee" (3 dB below the ceiling) nothing happens; above it the level
 * is bent smoothly towards the ceiling, never past it. So the output can never go
 * over the ceiling, and moderate overshoots are rounded off instead of chopped.
 */
class SoftLimiter(sampleRate: Int, releaseSeconds: Float = 0.08f) {
    private val release = exp(-1f / (releaseSeconds * sampleRate))
    private var envelope = 0f
    private var ceiling = 1f
    private var knee = 1f

    init {
        setCeilingDb(-1f)
    }

    fun setCeilingDb(db: Float) {
        ceiling = 10f.pow(db / 20f)
        knee = ceiling * KneeFactor
    }

    fun reset() {
        envelope = 0f
    }

    /** In place: [left]/[right] are turned down where needed. */
    fun process(left: FloatArray, right: FloatArray, count: Int) {
        val c = ceiling
        val k = knee
        val span = c - k
        for (i in 0 until count) {
            val peak = maxOf(abs(left[i]), abs(right[i]))
            envelope = if (peak > envelope) peak else envelope * release
            if (envelope > k) {
                // Level above the knee is squeezed into the last 3 dB, approaching the ceiling.
                val shaped = k + span * tanh((envelope - k) / span)
                val g = shaped / envelope
                left[i] *= g
                right[i] *= g
            }
            // Never past the ceiling, whatever rounding does.
            left[i] = left[i].coerceIn(-c, c)
            right[i] = right[i].coerceIn(-c, c)
        }
        if (envelope < 1e-6f) envelope = 0f
    }

    private companion object {
        /** The knee: 3 dB under the ceiling. */
        val KneeFactor = 10f.pow(-3f / 20f)
    }
}
