package com.aura.music.player.effects

/**
 * A "Freeverb" style reverb (the well-known public-domain design by Jezar at Dreampoint).
 *
 * How it works, in plain words: the sound is fed into 8 short echo loops per ear
 * ("comb filters"). Each loop has a slightly different length, so their echoes
 * pile up into a dense wash instead of a clear "echo, echo". Every trip around a
 * loop the echo gets a little quieter (room size) and a little duller (damping),
 * just like sound bouncing around a real room. Then 4 "all-pass" filters per ear
 * smear the result further, so it sounds smooth rather than metallic.
 * The right ear's loops are a few samples longer than the left's, which makes it wide.
 *
 * Everything is allocated in the constructor; [process] never creates objects,
 * so it is safe to run in the audio thread.
 */
class Freeverb(sampleRate: Int) {

    private val scale = sampleRate / 44_100.0
    private fun scaled(samples: Int) = (samples * scale).toInt().coerceAtLeast(1)

    private val combsL = CombTunings.map { Comb(scaled(it)) }.toTypedArray()
    private val combsR = CombTunings.map { Comb(scaled(it + StereoSpread)) }.toTypedArray()
    private val allPassL = AllPassTunings.map { AllPass(scaled(it)) }.toTypedArray()
    private val allPassR = AllPassTunings.map { AllPass(scaled(it + StereoSpread)) }.toTypedArray()

    private var feedback = 0.84f
    private var damp1 = 0.2f
    private var damp2 = 0.8f

    /** The left/right echo from the last [process] call (read straight after calling it). */
    var outL = 0f
        private set
    var outR = 0f
        private set

    /** 0…1. Bigger = each echo loses less energy per bounce = longer tail. */
    fun setRoomSize(roomSize: Float) {
        feedback = roomSize.coerceIn(0f, 1f) * ScaleRoom + OffsetRoom
    }

    /** 0…1. Bigger = the echo loses its treble faster = softer, darker tail. */
    fun setDamping(damping: Float) {
        damp1 = damping.coerceIn(0f, 1f) * ScaleDamp
        damp2 = 1f - damp1
    }

    /** Feeds one sample (the left + right sum) in; the result lands in [outL]/[outR]. */
    fun process(input: Float) {
        val x = input * FixedGain
        var l = 0f
        var r = 0f
        for (i in combsL.indices) {
            l += combsL[i].process(x, feedback, damp1, damp2)
            r += combsR[i].process(x, feedback, damp1, damp2)
        }
        for (i in allPassL.indices) {
            l = allPassL[i].process(l)
            r = allPassR[i].process(r)
        }
        outL = l
        outR = r
    }

    /** Forgets the echo completely (silence from the next sample). */
    fun clear() {
        combsL.forEach { it.clear() }
        combsR.forEach { it.clear() }
        allPassL.forEach { it.clear() }
        allPassR.forEach { it.clear() }
        outL = 0f
        outR = 0f
    }

    /** An echo loop that gets a little quieter and duller every time around. */
    private class Comb(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var store = 0f

        fun process(input: Float, feedback: Float, damp1: Float, damp2: Float): Float {
            val output = buffer[index]
            var s = output * damp2 + store * damp1
            // Tiny leftovers become "denormal" numbers that are slow on some CPUs: snap them to zero.
            if (s < Denormal && s > -Denormal) s = 0f
            store = s
            buffer[index] = input + s * feedback
            if (++index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            store = 0f
            index = 0
        }
    }

    /** Passes every pitch at the same loudness but scatters it in time (diffusion). */
    private class AllPass(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float): Float {
            val buffered = buffer[index]
            var stored = input + buffered * AllPassFeedback
            if (stored < Denormal && stored > -Denormal) stored = 0f
            buffer[index] = stored
            if (++index >= buffer.size) index = 0
            return buffered - input
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
        }
    }

    private companion object {
        // Freeverb's original tunings (in samples at 44.1 kHz). Not round numbers on purpose,
        // so the loops never line up and ring at one pitch.
        val CombTunings = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val AllPassTunings = intArrayOf(556, 441, 341, 225)
        const val StereoSpread = 23
        const val FixedGain = 0.015f
        const val ScaleDamp = 0.4f
        const val ScaleRoom = 0.28f
        const val OffsetRoom = 0.7f
        const val AllPassFeedback = 0.5f
        const val Denormal = 1e-18f
    }
}
