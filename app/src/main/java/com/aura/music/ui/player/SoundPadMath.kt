package com.aura.music.ui.player

import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The numbers behind the Sound effects pad, kept apart from the drawing so they can be tested.
 *
 * The pad is a square-ish area: left → right is Speed (0.50× → 1.25×), bottom → top is
 * Reverb amount (0% → 100%). Positions are fractions 0..1 with y = 0 at the TOP.
 */
object SoundPadMath {
    /** The presets that have a dot on the pad (Custom is wherever the orb is). */
    val PadPresets = listOf(EffectPreset.SlowedReverb, EffectPreset.Nightcore, EffectPreset.DeepBass, EffectPreset.EightD)

    /** Speeds the Speed slider gently clicks into. */
    val SpeedDetents = listOf(0.5f, 0.75f, 0.85f, 1f, 1.25f)
    private const val DetentReach = 0.012f

    private val speedSpan = EffectPresets.MAX_SPEED - EffectPresets.MIN_SPEED

    fun xOf(speed: Float): Float = ((speed - EffectPresets.MIN_SPEED) / speedSpan).coerceIn(0f, 1f)

    fun yOf(reverb: Float): Float = (1f - reverb).coerceIn(0f, 1f)

    /** Speed at a position: in 0.01 steps. */
    fun speedAt(x: Float): Float = roundToHundredth(EffectPresets.MIN_SPEED + x.coerceIn(0f, 1f) * speedSpan)
        .coerceIn(EffectPresets.MIN_SPEED, EffectPresets.MAX_SPEED)

    /** Reverb at a position: whole percents. */
    fun reverbAt(y: Float): Float = ((1f - y.coerceIn(0f, 1f)) * 100f).roundToInt() / 100f

    /**
     * The preset dot the finger is close enough to "snap" onto, or null.
     *
     * @param x finger position (0..1) across, [y] down
     * @param width pad width and [height] pad height in pixels (so "close" is a real distance)
     * @param reachPx how close counts, in pixels
     */
    fun snapTarget(x: Float, y: Float, width: Float, height: Float, reachPx: Float): EffectPreset? =
        PadPresets
            .map { p ->
                val s = EffectPresets.sound(p)
                p to hypot((xOf(s.speed) - x) * width, (yOf(s.reverb) - y) * height)
            }
            .filter { it.second <= reachPx }
            .minByOrNull { it.second }
            ?.first

    /** The Speed slider's value: whole hundredths, pulled onto a detent when within ±0.012. */
    fun snapSpeed(raw: Float): Float {
        val near = SpeedDetents.minBy { abs(it - raw) }
        return if (abs(near - raw) <= DetentReach) near else roundToHundredth(raw)
    }

    fun roundToHundredth(v: Float): Float = (v * 100f).roundToInt() / 100f
}
