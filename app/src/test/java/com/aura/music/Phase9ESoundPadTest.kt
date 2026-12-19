package com.aura.music

import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EffectSettings
import com.aura.music.ui.player.SoundPadMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9E: the Sound effects pad (speed across, reverb up) and the Speed slider's click points. */
class Phase9ESoundPadTest {

    @Test
    fun `pad edges are the speed and reverb limits`() {
        assertEquals(0f, SoundPadMath.xOf(0.5f), 1e-6f)
        assertEquals(1f, SoundPadMath.xOf(1.25f), 1e-6f)
        assertEquals(0.5f, SoundPadMath.speedAt(0f), 1e-6f)
        assertEquals(1.25f, SoundPadMath.speedAt(1f), 1e-6f)
        // Reverb: top of the pad = 100%, bottom = 0%.
        assertEquals(1f, SoundPadMath.reverbAt(0f), 1e-6f)
        assertEquals(0f, SoundPadMath.reverbAt(1f), 1e-6f)
        // A finger dragged past the edge stays at the limit.
        assertEquals(1.25f, SoundPadMath.speedAt(1.4f), 1e-6f)
        assertEquals(0f, SoundPadMath.reverbAt(-0.3f).let { 1f - it }, 1e-6f)
    }

    @Test
    fun `values survive a round trip through a pad position`() {
        for (preset in SoundPadMath.PadPresets) {
            val s = EffectPresets.sound(preset)
            assertEquals(s.speed, SoundPadMath.speedAt(SoundPadMath.xOf(s.speed)), 1e-6f)
            assertEquals(s.reverb, SoundPadMath.reverbAt(SoundPadMath.yOf(s.reverb)), 1e-6f)
        }
    }

    @Test
    fun `pad values are tidy steps`() {
        val speed = SoundPadMath.speedAt(0.4137f)
        assertEquals(speed, SoundPadMath.roundToHundredth(speed), 1e-6f)
        val reverb = SoundPadMath.reverbAt(0.3333f)
        assertEquals(0.67f, reverb, 1e-6f)
    }

    @Test
    fun `finger near a preset dot snaps onto it, far away does not`() {
        val w = 1000f
        val h = 500f
        val slowed = EffectPresets.sound(EffectPreset.SlowedReverb)
        val x = SoundPadMath.xOf(slowed.speed)
        val y = SoundPadMath.yOf(slowed.reverb)
        assertEquals(EffectPreset.SlowedReverb, SoundPadMath.snapTarget(x + 0.01f, y, w, h, reachPx = 50f))
        assertNull(SoundPadMath.snapTarget(x + 0.2f, y, w, h, reachPx = 50f))
        // Every dot can be reached.
        for (preset in SoundPadMath.PadPresets) {
            val s = EffectPresets.sound(preset)
            assertEquals(preset, SoundPadMath.snapTarget(SoundPadMath.xOf(s.speed), SoundPadMath.yOf(s.reverb), w, h, 50f))
        }
    }

    @Test
    fun `speed slider clicks into the marked speeds only when close`() {
        assertEquals(0.85f, SoundPadMath.snapSpeed(0.86f), 1e-6f)
        assertEquals(1f, SoundPadMath.snapSpeed(0.992f), 1e-6f)
        assertEquals(0.75f, SoundPadMath.snapSpeed(0.7551f), 1e-6f)
        // Between click points it moves in 0.01 steps.
        assertEquals(0.92f, SoundPadMath.snapSpeed(0.9213f), 1e-6f)
        assertTrue(SoundPadMath.SpeedDetents.containsAll(listOf(0.5f, 0.75f, 0.85f, 1f, 1.25f)))
    }

    @Test
    fun `moving the orb gives custom settings, a preset dot gives the preset back`() {
        val start = EffectSettings().withPreset(EffectPreset.SlowedReverb)
        val moved = start.withSliders(speed = SoundPadMath.speedAt(0.2f), reverb = SoundPadMath.reverbAt(0.1f))
        assertEquals(EffectPreset.Custom, moved.preset)
        assertEquals(0.65f, moved.speed, 1e-6f)
        assertEquals(0.9f, moved.reverb, 1e-6f)
        val back = moved.withPreset(EffectPreset.Nightcore)
        assertEquals(EffectPresets.sound(EffectPreset.Nightcore).speed, back.speed, 1e-6f)
    }
}
