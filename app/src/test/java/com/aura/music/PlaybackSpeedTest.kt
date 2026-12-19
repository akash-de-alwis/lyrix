package com.aura.music

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.aura.music.data.SoundEffectsRepository
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * "Songs play too fast" investigation (2026-12-05): with slowed + reverb OFF the player's
 * speed and pitch must be exactly 1.0, whatever was done in the effects sheet before.
 * [EffectSettings.playbackSpeedFor] is the one number the player uses for speed and pitch.
 */
class PlaybackSpeedTest {

    private val songs = listOf("a", "b", null)

    @Test
    fun freshStartIsOffAndPlaysAtExactlyNormalSpeed() {
        val fresh = SoundEffectsRepository.fromPreferences(emptyPreferences())
        assertFalse(fresh.enabled)
        songs.forEach { assertEquals(1f, fresh.playbackSpeedFor(it), 0f) }
        assertEquals(1f, EffectSettings().playbackSpeedFor("a"), 0f)
    }

    @Test
    fun aSavedSlowOrFastSliderIsIgnoredWhileOff() {
        for (preset in EffectPreset.entries) {
            val saved = mutablePreferencesOf(
                booleanPreferencesKey("enabled") to false,
                stringPreferencesKey("preset") to preset.name,
                floatPreferencesKey("speed") to 1.25f,
            )
            val settings = SoundEffectsRepository.fromPreferences(saved)
            assertEquals(1.25f, settings.speed, 0f) // remembered for next time…
            songs.forEach { assertEquals("$preset off", 1f, settings.playbackSpeedFor(it), 0f) } // …but not used
        }
    }

    @Test
    fun everySheetActionWhileOffKeepsNormalSpeed() {
        val off = EffectSettings()
        val changed = EffectPreset.entries.map { off.withPreset(it) } +
            off.reset() +
            listOf(0.5f, 0.85f, 1.1f, 1.25f).map { off.withSliders(speed = it) } +
            off.withPreset(EffectPreset.Nightcore).withSliders(reverb = 0.1f, damping = 0.9f, width = 0.2f) +
            EffectScope.entries.map { off.withScope(it, "a") }
        for (s in changed) {
            assertFalse(s.enabled)
            songs.forEach { assertEquals("$s", 1f, s.playbackSpeedFor(it), 0f) }
        }
    }

    @Test
    fun turningOffFromAnyPresetGoesBackToNormalSpeed() {
        for (preset in EffectPreset.entries) {
            val on = EffectSettings().withPreset(preset).withEnabled(true, "a")
            assertEquals(on.sound().speed, on.playbackSpeedFor("a"), 0f)
            if (preset != EffectPreset.EightD) assertNotEquals(1f, on.playbackSpeedFor("a"))
            assertEquals("$preset toggled off", 1f, on.toggledFor("a").playbackSpeedFor("a"), 0f)
            assertEquals("$preset switched off", 1f, on.withEnabled(false, "a").playbackSpeedFor("a"), 0f)
            // A Reset after switching off doesn't switch it back on.
            assertEquals(1f, on.withEnabled(false, "a").reset().playbackSpeedFor("a"), 0f)
        }
    }

    @Test
    fun onlyThisSongGoesBackToNormalSpeedWhenTheSongChanges() {
        val nightcoreForA = EffectSettings(scope = EffectScope.ThisSong)
            .withPreset(EffectPreset.Nightcore)
            .withEnabled(true, "a")
        assertEquals(1.25f, nightcoreForA.playbackSpeedFor("a"), 0f)
        assertEquals(1f, nightcoreForA.playbackSpeedFor("b"), 0f)
        assertEquals(1f, nightcoreForA.playbackSpeedFor(null), 0f)
        // Switching back to "All songs" while on applies it everywhere; off again means 1.0 everywhere.
        val all = nightcoreForA.withScope(EffectScope.AllSongs, "a")
        assertEquals(1.25f, all.playbackSpeedFor("b"), 0f)
        songs.forEach { assertEquals(1f, all.toggledFor("a").playbackSpeedFor(it), 0f) }
    }
}
