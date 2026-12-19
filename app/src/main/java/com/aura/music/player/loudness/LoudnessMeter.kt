package com.aura.music.player.loudness

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * One second-order filter section ("biquad"), worked out in double precision:
 * the 38 Hz filter below sits so close to its limit that 32-bit numbers drift.
 */
class Biquad(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    /** The five numbers, for tests. */
    val coefficients: DoubleArray get() = doubleArrayOf(b0, b1, b2, a1, a2)
}

/**
 * The "K-weighting" of ITU-R BS.1770: roughly how sensitive our ears are to each
 * pitch. A gentle treble lift (the head's effect) and a cut of the deepest bass.
 * The formulas are the ones used by libebur128 (the reference loudness meter): at
 * 48 kHz they give exactly the coefficients printed in BS.1770, and they work for
 * any other sample rate too (44.1 kHz…).
 */
object KWeighting {
    fun shelf(sampleRate: Int): Biquad {
        val f0 = 1681.974450955533
        val gainDb = 3.999843853973347
        val q = 0.7071752369554196
        val k = tan(PI * f0 / sampleRate)
        val vh = 10.0.pow(gainDb / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1.0 + k / q + k * k
        return Biquad(
            b0 = (vh + vb * k / q + k * k) / a0,
            b1 = 2.0 * (k * k - vh) / a0,
            b2 = (vh - vb * k / q + k * k) / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0,
        )
    }

    fun highPass(sampleRate: Int): Biquad {
        val f0 = 38.13547087602444
        val q = 0.5003270373238773
        val k = tan(PI * f0 / sampleRate)
        val a0 = 1.0 + k / q + k * k
        return Biquad(
            b0 = 1.0, b1 = -2.0, b2 = 1.0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0,
        )
    }
}

/**
 * A loudness meter following ITU-R BS.1770-4 / EBU R128.
 *
 * In plain words: the sound is K-weighted (see [KWeighting]), its energy is taken
 * over 400 ms windows that move on every 100 ms (75% overlap), and:
 *  - [momentaryLufs] is the latest 400 ms window (how loud it is right now);
 *  - [integratedLufs] is the whole song so far, ignoring silence (windows below
 *    −70 LUFS) and the quiet parts (windows more than 10 LU below the average of
 *    the rest), so a quiet intro or a pause doesn't make the song look quieter.
 *
 * Every window's result is kept in a fine histogram (0.02 LU steps) instead of a
 * growing list, so it never allocates memory while music plays, however long the song.
 *
 * Mono is counted as if it plays on both speakers (which is what you hear), so the
 * same music in mono or in stereo measures the same.
 *
 * Not thread-safe: feed it from one thread (the audio thread, or a scan job).
 */
class LoudnessMeter(val sampleRate: Int, val channels: Int) {
    init {
        require(sampleRate > 0) { "sample rate" }
        require(channels in 1..2) { "1 or 2 channels" }
    }

    private val shelfL = KWeighting.shelf(sampleRate)
    private val highL = KWeighting.highPass(sampleRate)
    private val shelfR = KWeighting.shelf(sampleRate)
    private val highR = KWeighting.highPass(sampleRate)

    /** 100 ms in frames: the step between windows. */
    private val hopFrames = (sampleRate / 10.0).roundToInt()
    private var hopEnergy = 0.0
    private var hopFill = 0
    private val hops = DoubleArray(HopsPerBlock)
    private var hopIndex = 0
    private var hopsSeen = 0

    private val binCount = IntArray(Bins)
    private val binPower = DoubleArray(Bins)

    // The last [RecentBlocks] windows' power (−1 = silence), for [recentLufs].
    private val recent = DoubleArray(RecentBlocks) { -1.0 }
    private var recentIndex = 0
    private var recentFilled = 0

    /** Loudness of the latest 400 ms window (−∞ until the first one is complete). */
    var momentaryLufs: Double = Double.NEGATIVE_INFINITY
        private set

    /** Frames fed in so far. */
    var frames: Long = 0
        private set

    /** Windows louder than −70 LUFS (the ones that count). */
    var blocksCounted: Int = 0
        private set

    /** Seconds of music measured (silence included). */
    val seconds: Double get() = frames.toDouble() / sampleRate

    /** Roughly how many seconds of non-silent music were measured. */
    val audibleSeconds: Double get() = blocksCounted * HopSeconds

    /** Adds one frame (left, right; for mono pass the same value twice or anything as [right]). */
    fun add(left: Float, right: Float) {
        val yl = highL.process(shelfL.process(left.toDouble()))
        val energy = if (channels == 2) {
            val yr = highR.process(shelfR.process(right.toDouble()))
            yl * yl + yr * yr
        } else {
            2.0 * yl * yl // dual mono: the same sound on both speakers
        }
        hopEnergy += energy
        frames++
        if (++hopFill == hopFrames) endHop()
    }

    /** Adds [count] frames from separate left/right arrays. */
    fun add(left: FloatArray, right: FloatArray, count: Int) {
        for (i in 0 until count) add(left[i], right[i])
    }

    private fun endHop() {
        hops[hopIndex] = hopEnergy
        hopIndex = (hopIndex + 1) % HopsPerBlock
        hopEnergy = 0.0
        hopFill = 0
        if (++hopsSeen < HopsPerBlock) return
        var sum = 0.0
        for (h in hops) sum += h
        val power = sum / (HopsPerBlock * hopFrames)
        val lufs = lufsOf(power)
        momentaryLufs = lufs
        recent[recentIndex] = if (lufs > AbsoluteGate) power else -1.0
        recentIndex = (recentIndex + 1) % RecentBlocks
        if (recentFilled < RecentBlocks) recentFilled++
        if (lufs <= AbsoluteGate) return
        val bin = binOf(lufs)
        binCount[bin]++
        binPower[bin] += power
        blocksCounted++
    }

    /**
     * The song's loudness so far (gated, as BS.1770 integrated loudness), or −∞ if
     * nothing above silence has been heard yet. Costs a few thousand additions.
     */
    fun integratedLufs(): Double {
        var n = 0L
        var sum = 0.0
        for (i in 0 until Bins) {
            n += binCount[i]
            sum += binPower[i]
        }
        if (n == 0L) return Double.NEGATIVE_INFINITY
        val relativeGate = lufsOf(sum / n) + RelativeGate
        // Windows in bins at or above the gate count (bins are 0.02 LU wide).
        val first = binOf(relativeGate).let { if (binLow(it) < relativeGate) it + 1 else it }
        var gn = 0L
        var gsum = 0.0
        for (i in first.coerceAtLeast(0) until Bins) {
            gn += binCount[i]
            gsum += binPower[i]
        }
        if (gn == 0L) return lufsOf(sum / n)
        return lufsOf(gsum / gn)
    }

    /**
     * Gated loudness of only the last [RecentSeconds] seconds (same gates as [integratedLufs]),
     * or −∞ until that much has been heard. Costs a few hundred additions.
     */
    fun recentLufs(): Double {
        if (recentFilled < RecentBlocks) return Double.NEGATIVE_INFINITY
        var n = 0
        var sum = 0.0
        for (p in recent) if (p >= 0.0) { n++; sum += p }
        if (n == 0) return Double.NEGATIVE_INFINITY
        val gate = lufsOf(sum / n) + RelativeGate
        var gn = 0
        var gsum = 0.0
        for (p in recent) if (p >= 0.0 && lufsOf(p) >= gate) { gn++; gsum += p }
        return lufsOf(gsum / gn)
    }

    fun reset() {
        recent.fill(-1.0)
        recentIndex = 0
        recentFilled = 0
        shelfL.reset(); highL.reset(); shelfR.reset(); highR.reset()
        hopEnergy = 0.0
        hopFill = 0
        hops.fill(0.0)
        hopIndex = 0
        hopsSeen = 0
        binCount.fill(0)
        binPower.fill(0.0)
        momentaryLufs = Double.NEGATIVE_INFINITY
        frames = 0
        blocksCounted = 0
    }

    companion object {
        const val AbsoluteGate = -70.0
        const val RelativeGate = -10.0
        /** How far back [recentLufs] looks. */
        const val RecentSeconds = 30
        private const val RecentBlocks = RecentSeconds * 10
        private const val HopsPerBlock = 4
        private const val HopSeconds = 0.1
        private const val MinLufs = -70.0
        private const val MaxLufs = 10.0
        private const val BinWidth = 0.02
        private val Bins = ((MaxLufs - MinLufs) / BinWidth).toInt() + 1

        fun lufsOf(meanSquare: Double): Double =
            if (meanSquare <= 0.0) Double.NEGATIVE_INFINITY else -0.691 + 10.0 * log10(meanSquare)

        private fun binOf(lufs: Double): Int = ((lufs - MinLufs) / BinWidth).toInt().coerceIn(0, Bins - 1)
        private fun binLow(bin: Int): Double = MinLufs + bin * BinWidth
    }
}
