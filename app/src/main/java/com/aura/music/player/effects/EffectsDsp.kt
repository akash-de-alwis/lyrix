package com.aura.music.player.effects

import com.aura.music.domain.model.EffectSound
import com.aura.music.player.loudness.Biquad
import com.aura.music.player.loudness.KWeighting
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the sound chain should do right now. Swapped as a whole (never edited),
 * so the audio thread always sees a complete, consistent set of numbers.
 */
data class DspParams(
    /** On = cross-fade into the effect; off = cross-fade back to the untouched song. */
    val on: Boolean,
    val reverb: Float,
    val roomSize: Float,
    val damping: Float,
    val width: Float,
    val bassBoostDb: Float,
    val panDepth: Float,
    val panPeriodSeconds: Float,
) {
    companion object {
        val Off = DspParams(false, 0f, 0.5f, 0.5f, 1f, 0f, 0f, 10f)

        fun of(sound: EffectSound, on: Boolean) = DspParams(
            on = on,
            reverb = sound.reverb.coerceIn(0f, 1f),
            roomSize = sound.roomSize.coerceIn(0f, 1f),
            damping = sound.damping.coerceIn(0f, 1f),
            width = sound.width.coerceIn(0f, 1f),
            bassBoostDb = sound.bassBoostDb.coerceIn(0f, 12f),
            panDepth = sound.panDepth.coerceIn(0f, 1f),
            panPeriodSeconds = sound.panPeriodSeconds.coerceIn(2f, 60f),
        )
    }
}

/**
 * The whole effect, one stereo sample at a time:
 *
 *   song ─┬─ (+ extra bass) ──────────────────────────── dry ─┐
 *         └─ remove deep bass → short pre-delay → reverb ─ wet ┼─ 8D panning → limiter → out
 *
 * - Turning on/off never jumps: a "mix" value glides 0 → 1 (or back) over [CrossfadeSeconds].
 * - Slider changes glide too ([SmoothSeconds]), so dragging never clicks.
 * - The limiter keeps the result below full scale (no harsh digital clipping).
 * - With [matchLoudness] on (volume normalising is on), the effect keeps the song's
 *   loudness: it compares the K-weighted loudness going in with what comes out (over
 *   a few seconds) and slowly evens them up, so reverb or extra bass never make a
 *   song noticeably louder or quieter than without the effect.
 * - When fully off and quiet, it skips all the maths and copies the sound straight through.
 *
 * [params] may be set from any thread. [prepare] allocates; everything else is
 * allocation-free and must be called from the audio thread only.
 */
class EffectsDsp {

    @Volatile
    var params: DspParams = DspParams.Off

    /** Keep the effect's output as loud as its input (set while volume normalising is on). */
    @Volatile
    var matchLoudness: Boolean = false

    private var sampleRate = 0
    private var reverb: Freeverb? = null
    private var preDelay = FloatArray(1)
    private var preDelayIndex = 0

    // Gliding values (what's heard now, moving towards the targets).
    private var mix = 0f
    private var wet = 0f
    private var dry = 1f
    private var bass = 0f
    private var pan = 0f
    private var tailFade = 1f
    private var tailClearRequested = false

    // Filter memories.
    private var bassL1 = 0f
    private var bassL2 = 0f
    private var bassR1 = 0f
    private var bassR2 = 0f
    private var sendLow = 0f

    // 8D "circle" position, kept as a point on a circle so it costs no sin/cos per sample.
    private var lfoSin = 0.0
    private var lfoCos = 1.0

    // Limiter.
    private var envelope = 0f

    // Per-sample step sizes, worked out in [prepare].
    private var mixStep = 0f
    private var smoothK = 0f
    private var bassK = 0f
    private var sendK = 0f
    private var releaseK = 0f
    private var tailFadeStep = 0f

    private var bypassed = true

    // Loudness matching: K-weighting for what goes in and what comes out, and their averages.
    private var kInL = Array(2) { KWeighting.highPass(48_000) }
    private var kInR = Array(2) { KWeighting.highPass(48_000) }
    private var kOutL = Array(2) { KWeighting.highPass(48_000) }
    private var kOutR = Array(2) { KWeighting.highPass(48_000) }
    private var avgIn = -1.0
    private var avgOut = -1.0

    /** The loudness correction in use (1 = none). */
    var loudnessCorrection = 1f
        private set

    val isPrepared: Boolean get() = sampleRate > 0

    /** True while the sound is passed through untouched (effect fully off). */
    val isBypassed: Boolean get() = bypassed

    /** Sets up for a sample rate. Allocates memory, so call it when the format changes, not while playing. */
    fun prepare(sampleRate: Int) {
        if (sampleRate == this.sampleRate) return
        this.sampleRate = sampleRate
        val rate = sampleRate.toFloat()
        reverb = Freeverb(sampleRate)
        preDelay = FloatArray((PreDelaySeconds * rate).toInt().coerceAtLeast(1))
        mixStep = 1f / (CrossfadeSeconds * rate)
        smoothK = onePole(1f / SmoothSeconds, rate, isTimeConstant = true)
        bassK = onePole(BassCutoffHz, rate)
        sendK = onePole(SendHighPassHz, rate)
        releaseK = exp(-1f / (LimiterReleaseSeconds * rate))
        tailFadeStep = 1f / (TailFadeSeconds * rate)
        kInL = arrayOf(KWeighting.shelf(sampleRate), KWeighting.highPass(sampleRate))
        kInR = arrayOf(KWeighting.shelf(sampleRate), KWeighting.highPass(sampleRate))
        kOutL = arrayOf(KWeighting.shelf(sampleRate), KWeighting.highPass(sampleRate))
        kOutR = arrayOf(KWeighting.shelf(sampleRate), KWeighting.highPass(sampleRate))
        reset()
    }

    /** Back to silence and "off", instantly (used when playback is reset). */
    fun reset() {
        reverb?.clear()
        preDelay.fill(0f)
        preDelayIndex = 0
        mix = if (params.on) 1f else 0f
        wet = targetWet(params)
        dry = targetDry(params)
        bass = targetBass(params)
        pan = params.panDepth
        clearFilters()
        tailFade = 1f
        tailClearRequested = false
        bypassed = !params.on
    }

    /**
     * The song jumped (seek, new song): fade the old echo out over a few milliseconds
     * and forget it, so the previous song's reverb never rings over the next one.
     */
    fun clearTail() {
        if (!bypassed) tailClearRequested = true
    }

    /**
     * Processes [frames] stereo samples from [inL]/[inR] into [outL]/[outR]
     * (values are -1…1). The arrays may be the same.
     */
    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, frames: Int) {
        val rv = reverb
        if (rv == null) {
            copy(inL, inR, outL, outR, frames)
            return
        }
        val p = params
        val targetMix = if (p.on) 1f else 0f

        // Fully off and quiet: pass the sound through untouched (and cheaply).
        if (targetMix == 0f && mix == 0f) {
            if (!bypassed) enterBypass(rv)
            wet = targetWet(p); dry = targetDry(p); bass = targetBass(p); pan = p.panDepth
            copy(inL, inR, outL, outR, frames)
            return
        }
        bypassed = false

        rv.setRoomSize(p.roomSize)
        rv.setDamping(p.damping)
        val wetT = targetWet(p)
        val dryT = targetDry(p)
        val bassT = targetBass(p)
        val panT = p.panDepth
        val wet1 = p.width / 2f + 0.5f
        val wet2 = (1f - p.width) / 2f
        val lfoStep = 2.0 * PI / (p.panPeriodSeconds * sampleRate)
        val stepCos = cos(lfoStep)
        val stepSin = sin(lfoStep)

        // Loudness matching: the correction moves from where it is towards in ÷ out.
        val match = matchLoudness
        val correctionTarget = if (match && avgIn > 0.0 && avgOut > 0.0) {
            sqrt(avgIn / avgOut).toFloat().coerceIn(MinCorrection, MaxCorrection)
        } else {
            1f
        }
        val correctionFrom = loudnessCorrection
        val correctionTo = correctionFrom + (correctionTarget - correctionFrom) * (1f - exp(-frames / (CorrectionSeconds * sampleRate)))
        val correctionStep = (correctionTo - correctionFrom) / frames
        var correction = correctionFrom
        var energyIn = 0.0
        var energyOut = 0.0

        for (i in 0 until frames) {
            // Glide everything towards its target.
            if (mix < targetMix) mix = minOf(targetMix, mix + mixStep) else if (mix > targetMix) mix = maxOf(targetMix, mix - mixStep)
            wet += (wetT - wet) * smoothK
            dry += (dryT - dry) * smoothK
            bass += (bassT - bass) * smoothK
            pan += (panT - pan) * smoothK

            val l = inL[i]
            val r = inR[i]

            // Extra bass: add back a low-passed copy (two gentle filters ≈ everything under ~110 Hz).
            bassL1 += bassK * (l - bassL1); bassL2 += bassK * (bassL1 - bassL2)
            bassR1 += bassK * (r - bassR1); bassR2 += bassK * (bassR1 - bassR2)
            val bassAmount = mix * bass
            val dl = l + bassL2 * bassAmount
            val dr = r + bassR2 * bassAmount

            // Reverb send: without the deepest bass (a booming echo sounds muddy), slightly delayed.
            val mono = dl + dr
            sendLow += sendK * (mono - sendLow)
            val delayed = preDelay[preDelayIndex]
            preDelay[preDelayIndex] = mono - sendLow
            if (++preDelayIndex >= preDelay.size) preDelayIndex = 0
            rv.process(delayed)

            // Old echo fading out after a jump; once silent, forget it.
            if (tailClearRequested) {
                tailFade -= tailFadeStep
                if (tailFade <= 0f) {
                    rv.clear()
                    preDelay.fill(0f)
                    tailFade = 1f
                    tailClearRequested = false
                }
            }

            val wetAmount = mix * wet * (if (tailClearRequested) tailFade else 1f)
            val dryAmount = 1f + mix * (dry - 1f)
            var oL = dl * dryAmount + (rv.outL * wet1 + rv.outR * wet2) * wetAmount
            var oR = dr * dryAmount + (rv.outR * wet1 + rv.outL * wet2) * wetAmount

            // 8D: swing the whole sound slowly around the head (equal-loudness panning).
            val s = lfoSin * stepCos + lfoCos * stepSin
            lfoCos = lfoCos * stepCos - lfoSin * stepSin
            lfoSin = s
            val depth = mix * pan
            if (depth > 0.0005f) {
                val position = s.toFloat()
                val middle = (oL + oR) * 0.5f
                val gainL = sqrt((1f - position).coerceAtLeast(0f))
                val gainR = sqrt((1f + position).coerceAtLeast(0f))
                oL += depth * (middle * gainL - oL)
                oR += depth * (middle * gainR - oR)
            }

            if (match) {
                energyIn += kWeighted(kInL, l) + kWeighted(kInR, r)
                energyOut += kWeighted(kOutL, oL) + kWeighted(kOutR, oR)
            }
            correction += correctionStep
            // Fades in and out with the effect, so the untouched song (mix 0) is never changed.
            val corrected = 1f + mix * (correction - 1f)
            oL *= corrected
            oR *= corrected

            // Limiter: if a peak would go over the threshold, turn the whole sound down
            // just enough, then let it come back up gently.
            val peak = maxOf(abs(oL), abs(oR))
            envelope = if (peak > envelope) peak else envelope * releaseK
            // It fades in with the mix, so the untouched song (mix 0) is never limited.
            if (envelope > LimitThreshold) {
                val gain = 1f + mix * (LimitThreshold / envelope - 1f)
                oL *= gain
                oR *= gain
            }
            outL[i] = oL.coerceIn(-1f, 1f)
            outR[i] = oR.coerceIn(-1f, 1f)
        }
        // Keep the circle exactly round (tiny rounding errors would build up over hours).
        val norm = 1.0 / sqrt(lfoSin * lfoSin + lfoCos * lfoCos)
        lfoSin *= norm
        lfoCos *= norm
        if (envelope < Silence) envelope = 0f
        loudnessCorrection = correctionTo
        if (match) {
            // Averages over a few seconds; silence (and near-silence) leaves them alone.
            val meanIn = energyIn / frames
            if (meanIn > SilentEnergy) {
                val keep = exp(-frames / (AverageSeconds * sampleRate)).toDouble()
                val meanOut = energyOut / frames
                avgIn = if (avgIn < 0.0) meanIn else avgIn * keep + meanIn * (1.0 - keep)
                avgOut = if (avgOut < 0.0) meanOut else avgOut * keep + meanOut * (1.0 - keep)
            }
        } else {
            avgIn = -1.0
            avgOut = -1.0
        }
    }

    private fun kWeighted(filters: Array<Biquad>, x: Float): Double {
        val y = filters[1].process(filters[0].process(x.toDouble()))
        return y * y
    }

    private fun enterBypass(rv: Freeverb) {
        avgIn = -1.0
        avgOut = -1.0
        loudnessCorrection = 1f
        for (f in kInL + kInR + kOutL + kOutR) f.reset()
        rv.clear()
        preDelay.fill(0f)
        clearFilters()
        envelope = 0f
        tailFade = 1f
        tailClearRequested = false
        bypassed = true
    }

    private fun clearFilters() {
        bassL1 = 0f; bassL2 = 0f; bassR1 = 0f; bassR2 = 0f
        sendLow = 0f
        envelope = 0f
    }

    private fun copy(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, frames: Int) {
        if (inL !== outL) System.arraycopy(inL, 0, outL, 0, frames)
        if (inR !== outR) System.arraycopy(inR, 0, outR, 0, frames)
    }

    private fun targetWet(p: DspParams) = p.reverb * WetScale
    private fun targetDry(p: DspParams) = 1f - p.reverb * DryDip
    private fun targetBass(p: DspParams) = 10f.pow(p.bassBoostDb / 20f) - 1f

    companion object {
        // ── Tuning. These shape the overall character; the per-preset numbers live in EffectPresets. ──
        /** How long switching the effect on/off takes. */
        const val CrossfadeSeconds = 0.2f
        /** How quickly slider changes are followed. */
        const val SmoothSeconds = 0.06f
        /** Gap before the echo starts; makes the room sound bigger and keeps vocals clear. */
        const val PreDelaySeconds = 0.02f
        /** Reverb amount 1.0 = this much echo (Freeverb's own "wet" scale is 3× its knob). */
        const val WetScale = 1.35f
        /** Reverb amount 1.0 = the original sound is turned down this much, to make room for the echo. */
        const val DryDip = 0.35f
        const val BassCutoffHz = 110f
        const val SendHighPassHz = 160f
        /** Peaks are held just under full scale (1.0). */
        const val LimitThreshold = 0.94f
        const val LimiterReleaseSeconds = 0.15f
        /** How fast the old echo fades when the song jumps. */
        const val TailFadeSeconds = 0.03f
        private const val Silence = 1e-6f

        /** Loudness matching: how long the in/out loudness is averaged over, and how fast the correction follows. */
        const val AverageSeconds = 4f
        const val CorrectionSeconds = 1.5f
        /** The correction stays within −9…+6 dB. */
        const val MinCorrection = 0.355f
        const val MaxCorrection = 2f
        /** Below about −60 dB the input counts as silence for the averages. */
        private const val SilentEnergy = 1e-6

        /** Step size for a simple one-pole filter or glide. */
        private fun onePole(hzOrRate: Float, sampleRate: Float, isTimeConstant: Boolean = false): Float {
            val w = if (isTimeConstant) hzOrRate / sampleRate else 2f * PI.toFloat() * hzOrRate / sampleRate
            return 1f - exp(-w)
        }
    }
}
