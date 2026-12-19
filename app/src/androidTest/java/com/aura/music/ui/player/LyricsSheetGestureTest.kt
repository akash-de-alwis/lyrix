package com.aura.music.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aura.music.domain.model.LyricLine
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TestName
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bug: the lyrics panel could stop part-way down (its header floating mid-screen over
 * the player) and never finish. These tests drive the REAL [LyricsPanel] with the kinds of
 * touches that caused it — slow half drags of the header and of the lyrics list, flicks,
 * quick open/close, Back/arrow while it moves, a song change while it moves — and check it
 * always ends exactly closed (0) or exactly open (1).
 */
@RunWith(AndroidJUnit4::class)
class LyricsSheetGestureTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private lateinit var panel: AuraSheetStateUnderTest
    private var lyricsState by mutableStateOf<LyricsUiState>(LyricsUiState.Found(sampleLyrics()))
    private var song by mutableStateOf(Song("a", "Test song", "Test artist", 240_000))
    private val progress = MutableStateFlow(PlaybackProgress(positionMs = 30_000, durationMs = 240_000))
    private var heightPx = 0f

    private fun setUp(startOpen: Boolean = true) {
        rule.setContent {
            panel = rememberPanelUnderTest()
            Box(Modifier.fillMaxSize()) {
                LyricsPanel(
                    panel = panel,
                    lyrics = lyricsState,
                    song = song,
                    state = PlaybackState(current = song, durationMs = 240_000),
                    progress = progress,
                    topColor = { Color.DarkGray },
                    bottomColor = { Color.Black },
                    actions = NoActions,
                    onRetry = {},
                )
            }
        }
        rule.waitForIdle()
        heightPx = rule.onRoot().fetchSemanticsNode().size.height.toFloat()
        if (startOpen) {
            rule.runOnUiThread { panel.openPanel() }
            assertEquals(1f, settled())
        }
    }

    /** Lets everything finish (including a safety net, if any), then reads where the panel rests. */
    private fun settled(): Float {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        saveScreenshot()
        return rule.runOnIdle {
            assertEquals("safety net had to rescue the panel", 0, panel.rescueCount)
            panel.fraction
        }
    }

    /** A picture of where the panel ended up, for the bug report (adb pull /sdcard/Download/lyrics-tests). */
    private fun saveScreenshot() {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        ui.executeShellCommand("mkdir -p /sdcard/Download/lyrics-tests").close()
        ui.executeShellCommand("screencap -p /sdcard/Download/lyrics-tests/${testName.methodName}.png").close()
        Thread.sleep(400)
    }

    private fun assertAtAnEnd(f: Float) = assertTrue("lyrics panel stopped in between at $f", f == 0f || f == 1f)

    /** Slowly drags the header (the song name) down by [share] of the screen, then lets go. */
    private fun dragHeaderDown(share: Float, steps: Int = 60, stepMs: Long = 16) {
        rule.onNodeWithText("Test song").performTouchInput {
            down(center)
            val step = heightPx * share / steps
            repeat(steps) { moveBy(Offset(0f, step), delayMillis = stepMs) }
            up()
        }
    }

    /** The same on the lyrics list itself (it is at its top, so the panel follows). */
    private fun dragListDown(share: Float, steps: Int = 60) {
        rule.onNodeWithText("Line 2").performTouchInput {
            down(center)
            val step = heightPx * share / steps
            repeat(steps) { moveBy(Offset(0f, step), delayMillis = 16) }
            up()
        }
    }

    @Test
    fun headerSlowDrag20_springsBackOpen() {
        setUp()
        dragHeaderDown(0.20f)
        assertEquals(1f, settled())
    }

    @Test
    fun headerSlowDrag40_springsBackOpen() {
        setUp()
        dragHeaderDown(0.40f)
        assertEquals(1f, settled())
    }

    @Test
    fun headerSlowDrag60_closes() {
        setUp()
        dragHeaderDown(0.60f, steps = 90)
        assertEquals(0f, settled())
    }

    @Test
    fun headerSlowDrag80_closes() {
        setUp()
        dragHeaderDown(0.80f, steps = 120)
        assertEquals(0f, settled())
    }

    @Test
    fun headerFlickDown_closes() {
        setUp()
        rule.onNodeWithText("Test song").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 60f), delayMillis = 8) }
            up()
        }
        assertEquals(0f, settled())
    }

    @Test
    fun listSlowDragHalfway_endsAtAnEnd() {
        setUp()
        // The list starts at its top only before it has followed the song: put the song at 0.
        dragListDown(0.50f)
        assertAtAnEnd(settled())
    }

    @Test
    fun listSlowDrag70_closes() {
        setUp()
        dragListDown(0.70f)
        assertEquals(0f, settled())
    }

    @Test
    fun quickOpenAndClose20Times_endsWhereLastAsked() {
        setUp(startOpen = false)
        rule.mainClock.autoAdvance = false
        repeat(20) {
            rule.runOnUiThread { panel.openPanel() }
            rule.mainClock.advanceTimeBy(32)
            rule.runOnUiThread { panel.closePanel() }
            rule.mainClock.advanceTimeBy(32)
        }
        rule.runOnUiThread { panel.openPanel() }
        assertEquals(1f, settled())
    }

    @Test
    fun arrowWhileSettling_closes() {
        setUp()
        dragHeaderDown(0.35f, steps = 30)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(48)
        rule.onNodeWithContentDescription("Hide lyrics").performClick()
        assertEquals(0f, settled())
    }

    @Test
    fun backWhileSettling_closes_andKeepsTheApp() {
        setUp()
        dragHeaderDown(0.35f, steps = 30)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(48)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(0f, settled())
        assertFalse("Back closed the app instead of the lyrics", rule.activity.isFinishing)
    }

    @Test
    fun songChangesWhileSettling_endsAtAnEnd() {
        setUp()
        dragListDown(0.40f, steps = 30)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(32)
        // Next song: its lyrics are still loading, so the list is swapped for the loading view.
        song = Song("b", "Next song", "Other artist", 200_000)
        lyricsState = LyricsUiState.Loading
        assertAtAnEnd(settled())
    }

    @Test
    fun grabAgainWhileSettling_endsAtAnEnd() {
        setUp()
        dragListDown(0.55f, steps = 40)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(64)
        rule.onRoot().performTouchInput {
            down(Offset(centerX, height * 0.6f))
            moveBy(Offset(0f, 30f), delayMillis = 16)
            moveBy(Offset(0f, 30f), delayMillis = 16)
            up()
        }
        assertAtAnEnd(settled())
    }

    @Test
    fun dragWhileTheLineKeepsChanging_endsAtAnEnd() {
        // Lines every 120 ms and the song playing: the list keeps wanting to follow during the drag.
        lyricsState = LyricsUiState.Found(Lyrics(lines = List(400) { i -> LyricLine(timeMs = i * 120L, text = "Line $i") }))
        progress.value = PlaybackProgress(positionMs = 6_000, durationMs = 240_000, isAdvancing = true, measuredAtNanos = System.nanoTime())
        setUp()
        rule.onNodeWithText("Test song").performTouchInput {
            down(center)
            repeat(50) { moveBy(Offset(0f, heightPx * 0.6f / 50), delayMillis = 16) }
            up()
        }
        assertEquals(0f, settled())
        rule.runOnIdle { rule.onNodeWithText("Test song").assertDoesNotExist() }
    }

    private companion object {
        fun sampleLyrics() = Lyrics(lines = List(60) { i -> LyricLine(timeMs = 60_000L + i * 3_000L, text = "Line $i") })

        val NoActions = PlayerActions(
            togglePlayPause = {}, next = {}, previous = {}, swipeNext = {}, swipePrevious = {}, seekTo = {},
            toggleShuffle = {}, cycleRepeat = {}, toggleLike = {}, playQueueItem = {}, moveInQueue = { _, _ -> },
            removeFromQueue = {}, clearQueue = {}, retry = {}, dismissError = {},
        )
    }
}
