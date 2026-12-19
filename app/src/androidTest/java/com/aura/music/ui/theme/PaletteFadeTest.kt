package com.aura.music.ui.theme

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A new palette fades in over 300 ms, or at once with "Reduce animations". */
@RunWith(AndroidJUnit4::class)
class PaletteFadeTest {
    @get:Rule
    val rule = createComposeRule()

    private val amber = AuraPalettes.fixed.first { it.id == "amber" }

    /** Switches LYRIX → Amber and returns the accent on screen after [times] ms each. */
    private fun accentsAfterSwitch(reduce: Boolean, times: List<Long>): List<Color> {
        val palette = mutableStateOf(AuraPalettes.Aura)
        lateinit var colors: AuraColors
        rule.setContent { AuraTheme(palette.value, reduceMotion = reduce) { colors = AuraTheme.colors } }
        rule.waitForIdle()
        assertEquals(AuraPalettes.Aura.accent, colors.accent)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { palette.value = amber }
        var now = 0L
        return times.map { t ->
            rule.mainClock.advanceTimeBy(t - now)
            now = t
            colors.accent
        }
    }

    @Test
    fun fadesInThreeHundredMs() {
        val (half, done) = accentsAfterSwitch(reduce = false, times = listOf(150, 400))
        assertNotEquals(AuraPalettes.Aura.accent, half)
        assertNotEquals(amber.accent, half)
        assertEquals(amber.accent, done)
    }

    @Test
    fun instantWithReduceAnimations() {
        assertEquals(amber.accent, accentsAfterSwitch(reduce = true, times = listOf(64)).single())
    }
}
