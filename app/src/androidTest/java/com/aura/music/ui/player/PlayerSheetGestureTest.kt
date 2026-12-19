package com.aura.music.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bug: the player could stop half-open (small cover, see-through panel, tab bar half
 * gone) and never finish. These tests drive the real [PlayerSheetState] and the real drag
 * wiring with the kinds of touches that caused it, and check the player always ends up
 * exactly closed (0) or exactly open (1).
 */
@RunWith(AndroidJUnit4::class)
class PlayerSheetGestureTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var sheet: PlayerSheetState
    private var travelPx = 0f

    /** A stand-in for the app: the whole screen is the sheet, tapping it opens it. */
    private fun setUp() {
        rule.setContent {
            sheet = rememberPlayerSheetState()
            Harness(sheet)
        }
        rule.waitForIdle()
    }

    @Composable
    private fun Harness(sheet: PlayerSheetState) {
        val scroll = rememberScrollState()
        Box(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    travelPx = constraints.maxHeight * 0.85f
                    sheet.travelPx = travelPx
                    val p = measurable.measure(constraints)
                    layout(p.width, p.height) { p.place(0, 0) }
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("sheet")
                    .clickable { sheet.expand() }
                    .then(rememberPlayerSheetDrag(sheet, scroll)),
            )
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(48.dp)
                    .testTag("collapse")
                    .clickable { sheet.close() },
            )
        }
    }

    private fun settledFraction(): Float {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Give any "safety net" a chance too, then read the final value.
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        return rule.runOnIdle {
            // The gesture itself must have finished the move, not the safety net.
            assertEquals("safety net had to rescue the player", 0, sheet.rescues)
            sheet.fraction
        }
    }

    private fun assertAtAnEnd(f: Float) =
        assertTrue("player stopped in between at $f", f == 0f || f == 1f)

    /** Drags up by [share] of the travel slowly (many small steps), then lets go. */
    private fun slowDragUp(share: Float, steps: Int = 60) {
        rule.onNodeWithTag("sheet").performTouchInput {
            down(center)
            val step = travelPx * share / steps
            repeat(steps) { moveBy(androidx.compose.ui.geometry.Offset(0f, -step), delayMillis = 16) }
            up()
        }
    }

    @Test
    fun quickDoubleTap_endsFullyOpen() {
        setUp()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sheet").performClick()
        rule.mainClock.advanceTimeBy(60)
        rule.onNodeWithTag("sheet").performClick()
        assertEquals(1f, settledFraction())
    }

    @Test
    fun tapThenBackRightAway_endsClosed_andKeepsTheApp() {
        setUp()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sheet").performClick()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(0f, settledFraction())
        assertFalse("Back closed the app instead of the player", rule.activity.isFinishing)
    }

    @Test
    fun tapThenCollapseWhileOpening_endsClosed() {
        setUp()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sheet").performClick()
        rule.mainClock.advanceTimeBy(120)
        rule.onNodeWithTag("collapse").performClick()
        assertEquals(0f, settledFraction())
    }

    @Test
    fun slowDragTo30Percent_closesAgain() {
        setUp()
        slowDragUp(0.30f)
        assertEquals(0f, settledFraction())
    }

    @Test
    fun slowDragTo50Percent_endsAtAnEnd() {
        setUp()
        slowDragUp(0.50f)
        assertAtAnEnd(settledFraction())
    }

    @Test
    fun slowDragTo70Percent_opens() {
        setUp()
        slowDragUp(0.70f, steps = 120)
        assertEquals(1f, settledFraction())
    }

    @Test
    fun tinyDrag_closesAgain() {
        setUp()
        rule.onNodeWithTag("sheet").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -40f))
            up()
        }
        assertEquals(0f, settledFraction())
    }

    @Test
    fun grabAgainWhileSettling_endsAtAnEnd() {
        setUp()
        slowDragUp(0.65f)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(80)
        rule.onNodeWithTag("sheet").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(0f, 120f), delayMillis = 16)
            moveBy(androidx.compose.ui.geometry.Offset(0f, 120f), delayMillis = 16)
            up()
        }
        assertAtAnEnd(settledFraction())
    }

    @Test
    fun safetyNet_leftInBetweenWithNothingMovingIt_snapsToNearestEnd() {
        setUp()
        rule.mainClock.autoAdvance = false
        // Move it to 62% the way a drag step would, but with no finger and no "let go".
        rule.runOnUiThread { sheet.dragBy(-travelPx * 0.62f) }
        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle { assertEquals(0.62f, sheet.fraction, 0.01f) } // not yet: give it the 400 ms
        rule.mainClock.advanceTimeBy(400)
        rule.runOnIdle {
            assertEquals(1f, sheet.fraction)
            assertEquals(1, sheet.rescues)
        }
    }

    @Test
    fun backWhileClosingOrOpening_alwaysWorks() {
        setUp()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sheet").performClick()
        rule.mainClock.advanceTimeBy(90)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(40)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(0f, settledFraction())
        assertFalse("Back closed the app instead of the player", rule.activity.isFinishing)
    }
}
