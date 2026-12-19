package com.aura.music.player.loudness

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Finds "true peaks": the highest point the sound wave reaches BETWEEN two samples
 * once a speaker turns the numbers back into a smooth wave. That point can be higher
 * than any sample (and then distorts), so we rebuild three in-between points per
 * sample (4× oversampling, as BS.1770 describes) with a short windowed-sinc filter.
 */
object TruePeak {
    /** Samples of history on each side of the interval that the filter uses. */
    const val Taps = 12

    /** The in-between points' filters: [phase][tap], tap 0 = 5 samples before the interval. */
    val phases: Array<FloatArray> = Array(3) { p ->
        val t = (p + 1) / 4.0
        val taps = DoubleArray(Taps) { i ->
            val k = i - 5 // the interval runs from sample 0 to sample 1
            val x = k - t
            val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
            val u = x / 6.5
            val blackman = 0.42 + 0.5 * cos(PI * u) + 0.08 * cos(2 * PI * u)
            sinc * blackman
        }
        val sum = taps.sum()
        FloatArray(Taps) { (taps[it] / sum).toFloat() }
    }

    /**
     * The true peak of a whole signal (for tests and the file scan): the largest of
     * every sample and every rebuilt in-between point.
     */
    fun of(samples: FloatArray): Float {
        var peak = 0f
        for (i in samples.indices) {
            peak = maxOf(peak, abs(samples[i]))
            for (phase in phases) {
                var y = 0f
                for (j in 0 until Taps) {
                    val idx = i - 5 + j
                    if (idx in samples.indices) y += samples[idx] * phase[j]
                }
                peak = maxOf(peak, abs(y))
            }
        }
        return peak
    }
}

/**
 * A look-ahead true-peak limiter: it sees peaks [latencyFrames] samples before they
 * are played, so it can turn the volume down smoothly BEFORE a peak instead of
 * chopping it (which would crackle). Used right after the volume normaliser, so a
 * quiet song that gets boosted never goes over [ceilingDb].
 *
 * How the gain is found, per sample:
 *  1. how much this sample (and the rebuilt points next to it) must be turned down
 *     to stay under the ceiling;
 *  2. the strongest such need over the look-ahead window ("hold");
 *  3. a gentle recovery afterwards (the "release": no fast up-down "pumping");
 *  4. an average over the window, which turns step changes into smooth slopes and
 *     still always reaches the needed amount by the time the peak is played.
 *
 * The sound comes out [latencyFrames] later. Every sample that goes in comes out
 * (the caller drops the first [latencyFrames] silent ones and collects the last ones
 * with [drain]), so nothing is lost or added. Allocation-free after construction.
 */
class TruePeakLimiter(
    sampleRate: Int,
    ceilingDb: Float = DefaultCeilingDb,
    lookaheadSeconds: Float = 0.003f,
    releaseSeconds: Float = 0.2f,
) {
    private val ceiling = 10f.pow(ceilingDb / 20f)
    private val window = (lookaheadSeconds * sampleRate).roundToInt().coerceAtLeast(8)
    private val release = 1f - exp(-1f / (releaseSeconds * sampleRate))

    /** How late the sound comes out, in frames. */
    val latencyFrames: Int = DetectDelay + window - 1

    // Recent input for the peak finder (ring of 16 ≥ 12 taps).
    private val histL = FloatArray(16)
    private val histR = FloatArray(16)
    private var histPos = 0
    private var lastIntervalPeak = 0f

    // Sliding minimum of the needed gain ("hold"), as a ring of candidates.
    private val holdValue = FloatArray(window + 1)
    private val holdIndex = LongArray(window + 1)
    private var holdHead = 0
    private var holdSize = 0
    private var sampleIndex = 0L

    private var released = 1f

    // Moving average of the held gain.
    private val box = FloatArray(window)
    private var boxPos = 0
    private var boxSum = 0.0

    // The sound waiting to be played (the look-ahead).
    private val delayL = FloatArray(latencyFrames)
    private val delayR = FloatArray(latencyFrames)
    private var delayPos = 0

    /** Smallest gain used since the last check (for logs), 1 = untouched. */
    var minGain = 1f

    init {
        reset()
    }

    fun reset() {
        histL.fill(0f); histR.fill(0f); histPos = 0
        lastIntervalPeak = 0f
        holdHead = 0; holdSize = 0; sampleIndex = 0
        released = 1f
        box.fill(1f); boxPos = 0; boxSum = window.toDouble()
        delayL.fill(0f); delayR.fill(0f); delayPos = 0
    }

    /** Processes [count] frames; [outL]/[outR] get the sound from [latencyFrames] earlier. Arrays must differ. */
    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, count: Int) {
        for (i in 0 until count) {
            val g = gainFor(inL[i], inR[i])
            // Swap the new sample into the delay line and take out the one that's due.
            val dl = delayL[delayPos]
            val dr = delayR[delayPos]
            delayL[delayPos] = inL[i]
            delayR[delayPos] = inR[i]
            if (++delayPos == latencyFrames) delayPos = 0
            outL[i] = clamp(dl * g)
            outR[i] = clamp(dr * g)
            if (g < minGain) minGain = g
        }
    }

    /** Pushes silence through to collect the last [latencyFrames] frames (end of the stream). */
    fun drain(outL: FloatArray, outR: FloatArray, count: Int) {
        for (i in 0 until count) {
            val g = gainFor(0f, 0f)
            val dl = delayL[delayPos]
            val dr = delayR[delayPos]
            delayL[delayPos] = 0f
            delayR[delayPos] = 0f
            if (++delayPos == latencyFrames) delayPos = 0
            outL[i] = clamp(dl * g)
            outR[i] = clamp(dr * g)
        }
    }

    /** Takes in one new frame; returns the gain for the frame [latencyFrames] older. */
    private fun gainFor(l: Float, r: Float): Float {
        // 1) Peak around the sample DetectDelay ago, using up to 6 samples after it.
        histL[histPos] = l
        histR[histPos] = r
        histPos = (histPos + 1) and 15
        // Oldest of the 12 is at histPos - 12; the interval is between taps 5 and 6.
        var interval = 0f
        for (phase in TruePeak.phases) {
            var yl = 0f
            var yr = 0f
            for (j in 0 until TruePeak.Taps) {
                val idx = (histPos - TruePeak.Taps + j) and 15
                yl += histL[idx] * phase[j]
                yr += histR[idx] * phase[j]
            }
            interval = maxOf(interval, abs(yl), abs(yr))
        }
        val center = (histPos - TruePeak.Taps + 5) and 15
        val next = (center + 1) and 15
        val samplePeak = maxOf(abs(histL[center]), abs(histR[center]), abs(histL[next]), abs(histR[next]))
        // The sample is next to two in-between stretches: the one before and the one after.
        val peak = maxOf(samplePeak, interval, lastIntervalPeak)
        lastIntervalPeak = interval
        val need = if (peak > ceiling) ceiling / peak else 1f

        // 2) Hold: the smallest "need" in the last [window] samples (sliding minimum).
        val idx = sampleIndex++
        while (holdSize > 0 && holdValue[(holdHead + holdSize - 1) % holdValue.size] >= need) holdSize--
        val tail = (holdHead + holdSize) % holdValue.size
        holdValue[tail] = need
        holdIndex[tail] = idx
        holdSize++
        while (holdIndex[holdHead] <= idx - window) {
            holdHead = (holdHead + 1) % holdValue.size
            holdSize--
        }
        val held = holdValue[holdHead]

        // 3) Release: drop at once, come back up gently.
        released = if (held < released) held else released + (held - released) * release

        // 4) Smooth with a moving average over the same window.
        boxSum += released - box[boxPos]
        box[boxPos] = released
        if (++boxPos == window) {
            boxPos = 0
            // Re-add from scratch now and then, so rounding errors never build up.
            var s = 0.0
            for (v in box) s += v
            boxSum = s
        }
        return (boxSum / window).toFloat().coerceAtMost(1f)
    }

    private fun clamp(x: Float): Float = x.coerceIn(-ceiling, ceiling)

    companion object {
        /** −1 dBFS true peak, with a 0.1 dB safety margin for rounding and the filter's own error. */
        const val DefaultCeilingDb = -1.1f

        /** How many samples after a sample the peak finder needs to see. */
        private const val DetectDelay = 6
    }
}
