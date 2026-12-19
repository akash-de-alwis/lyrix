package com.aura.music

import androidx.compose.ui.graphics.toArgb
import com.aura.music.data.backup.BackupRepository
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.argbToHsl
import com.aura.music.ui.theme.AuraPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9D: the redesigned Sound effects sheet (Fine-tune sliders, Reset, accent colour). */
class Phase9DEffectsSheetTest {

    @Test
    fun dampingAndWidthAreHeardAndBecomeCustom() {
        val s = EffectSettings().withSliders(damping = 0.2f, width = 0.4f)
        assertEquals(EffectPreset.Custom, s.preset)
        assertEquals(EffectPreset.SlowedReverb, s.basePreset)
        assertEquals(0.2f, s.sound().damping)
        assertEquals(0.4f, s.sound().width)
        // Out-of-range values are held inside 0…1.
        val clamped = s.withSliders(damping = 3f, width = -1f)
        assertEquals(1f, clamped.damping)
        assertEquals(0f, clamped.width)
    }

    @Test
    fun presetsCopyTheirDampingAndWidth() {
        val deep = EffectSettings().withPreset(EffectPreset.DeepBass)
        assertEquals(EffectPresets.DeepBass.damping, deep.damping)
        assertEquals(EffectPresets.DeepBass.width, deep.width)
        assertEquals(EffectPresets.DeepBass.bassBoostDb, deep.sound().bassBoostDb)
        // Custom built on Deep bass keeps the bass, but uses the moved slider.
        val custom = deep.withSliders(width = 0.5f)
        assertEquals(EffectPresets.DeepBass.bassBoostDb, custom.sound().bassBoostDb)
        assertEquals(0.5f, custom.sound().width)
    }

    @Test
    fun resetGoesBackToSlowedReverbButKeepsOnOffAndScope() {
        val moved = EffectSettings(enabled = true, scope = EffectScope.ThisSong, songId = "abc")
            .withPreset(EffectPreset.Nightcore)
            .withSliders(speed = 1.1f, damping = 0.1f)
        assertFalse(moved.isDefault)
        val reset = moved.reset()
        assertTrue(reset.isDefault)
        assertEquals(EffectPreset.SlowedReverb, reset.preset)
        assertEquals(EffectPresets.SlowedReverb.speed, reset.speed)
        assertEquals(EffectPresets.SlowedReverb.reverb, reset.reverb)
        assertEquals(EffectPresets.SlowedReverb.roomSize, reset.roomSize)
        assertEquals(EffectPresets.SlowedReverb.damping, reset.damping)
        assertEquals(EffectPresets.SlowedReverb.width, reset.width)
        assertTrue(reset.enabled)
        assertEquals(EffectScope.ThisSong, reset.scope)
        assertEquals("abc", reset.songId)
        assertTrue(EffectSettings().isDefault)
    }

    @Test
    fun oldBackupsWithoutTheNewSlidersStillLoad() {
        val json = """{"app":"aura-music-backup","createdAt":1,"soundEffects":{"enabled":true,"preset":"Nightcore","speed":1.25}}"""
        val backup = BackupRepository.parse(json)
        val fx = backup.effects!!
        assertEquals(EffectPreset.Nightcore, fx.preset)
        assertEquals(EffectPresets.SlowedReverb.damping, fx.damping)
        assertEquals(EffectPresets.SlowedReverb.width, fx.width)
    }

    @Test
    fun accentComesFromTheVibrantColourOrFallsBackToAura() {
        val green = 0xFF1DB954.toInt()
        val withVibrant = PlayerColors.fromSwatches(vibrant = green, dominant = null, muted = null, darkVibrant = null, darkMuted = null)!!
        val hue = argbToHsl(withVibrant.accent.toArgb())[0]
        assertTrue("green cover → green accent (hue $hue)", hue in 120f..160f)

        // A dark cover with no vibrant colour: LYRIX's own accent (a violet hue), never a muddy grey.
        val dark = PlayerColors.fromSwatches(vibrant = null, dominant = 0xFF1A1A1A.toInt(), muted = null, darkVibrant = null, darkMuted = 0xFF0D0D0D.toInt())!!
        val auraHue = argbToHsl(AuraPalettes.Aura.accent.toArgb())[0]
        val darkAccent = argbToHsl(dark.accent.toArgb())
        assertEquals(auraHue, darkAccent[0], 2f)
        assertTrue(darkAccent[2] in 0.45f..0.51f)

        // No cover at all: also LYRIX's accent.
        assertEquals(dark.accent, PlayerColors.fallbackFor("someSong").accent)
        assertNotEquals(withVibrant.accent, dark.accent)
    }
}
