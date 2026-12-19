package com.aura.music.ui.components

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared modal sheet (every menu, the queue, the Sound effects panel): it may only ever
 * rest on one of its stops, a half drag springs back or goes, quick open/close always ends
 * where it was last asked, and Back works even while it moves.
 */
@RunWith(AndroidJUnit4::class)
class AuraSheetGestureTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var state: AuraSheetState
    private var showing by mutableStateOf(true)
    private var dismissed by mutableIntStateOf(0)
    private val sheetHeightPx get() = state.travelPx

    private fun setUp(hasHalf: Boolean = false) {
        rule.setContent {
            if (showing) {
                state = rememberAuraSheetState(hasHalf = hasHalf, tag = "TestSheet")
                AuraSheetHost(
                    state = state,
                    onDismiss = {
                        dismissed++
                        showing = false
                    },
                    halfHeight = if (hasHalf) ({ screen -> screen * 0.4f }) else null,
                    surface = Modifier.testTag("sheet"),
                ) {
                    Column {
                        Text("Handle", Modifier.fillMaxWidth().height(56.dp).testTag("handle"))
                        LazyColumn(Modifier.fillMaxWidth().height(if (hasHalf) 900.dp else 420.dp).testTag("list")) {
                            items(40) { Text("Row $it", Modifier.padding(16.dp)) }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    /** Lets everything finish (and the safety net, if it were needed), then checks it rests on a stop. */
    private fun settled(): Float {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        return rule.runOnIdle {
            assertEquals("safety net had to rescue the sheet", 0, state.rescues)
            state.fraction
        }
    }

    private fun dragHandle(byPx: Float, steps: Int = 50) {
        rule.onNodeWithTag("handle").performTouchInput {
            down(center)
            repeat(steps) { moveBy(Offset(0f, byPx / steps), delayMillis = 16) }
            up()
        }
    }

    @Test
    fun opensFully() {
        setUp()
        assertEquals(1f, settled())
    }

    @Test
    fun halfDrag30_springsBackOpen() {
        setUp()
        settled()
        dragHandle(sheetHeightPx * 0.30f)
        assertEquals(1f, settled())
        assertEquals(0, dismissed)
    }

    @Test
    fun halfDrag45_springsBack_then58_closes() {
        setUp()
        settled()
        dragHandle(sheetHeightPx * 0.45f)
        assertEquals(1f, settled())
        dragHandle(sheetHeightPx * 0.58f)
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun listAtTop_dragDownMovesSheet_andSettles() {
        setUp()
        settled()
        rule.onNodeWithTag("list").performTouchInput {
            down(Offset(centerX, 40f))
            repeat(40) { moveBy(Offset(0f, sheetHeightPx * 0.7f / 40), delayMillis = 16) }
            up()
        }
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun quickOpenAndClose20Times_endsWhereLastAsked() {
        setUp()
        rule.mainClock.autoAdvance = false
        repeat(20) {
            rule.runOnUiThread { state.close() }
            rule.mainClock.advanceTimeBy(32)
            rule.runOnUiThread { state.open() }
            rule.mainClock.advanceTimeBy(32)
        }
        assertEquals(1f, settled())
        assertEquals(0, dismissed)
    }

    @Test
    fun backWhileOpening_closes() {
        setUp()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(64)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun halfSheet_opensAtHalf_dragUpPartway_endsOnAStop() {
        setUp(hasHalf = true)
        val half = settled()
        assertTrue("should open at half height, was $half", half > 0.05f && half < 0.95f)
        dragHandle(-sheetHeightPx * 0.15f, steps = 30)
        val f = settled()
        assertTrue("half sheet stopped in between at $f", f == 1f || kotlin.math.abs(f - half) < 0.001f)
    }

    @Test
    fun halfSheet_flickUp_expands_flickDown_backToHalf() {
        setUp(hasHalf = true)
        val half = settled()
        rule.onNodeWithTag("handle").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, -70f), delayMillis = 8) }
            up()
        }
        assertEquals(1f, settled())
        rule.onNodeWithTag("handle").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 70f), delayMillis = 8) }
            up()
        }
        assertEquals(half, settled(), 0.001f)
    }
}
