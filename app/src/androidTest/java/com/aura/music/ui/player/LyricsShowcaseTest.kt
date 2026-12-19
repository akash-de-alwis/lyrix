package com.aura.music.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.domain.model.LyricLine
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.ui.theme.AuraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Before/after picture of the real lyrics panel with Sinhala, English and mixed lines
 * (including a long mixed line that has to wrap). Saved to /sdcard/Download/text-showcase.
 */
@RunWith(AndroidJUnit4::class)
class LyricsShowcaseTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun mixedLyrics() {
        val song = Song("a", "මගේම රාධා (Magema Radha)", "Imesh Sandeepa", 240_000)
        val lines = listOf(
            "මගේම රාධා ඔබයි",
            "Snapback බැන්ඩනා දාගෙන",
            "I keep on dancing tonight",
            "ඔබ නැති මේ ලෝකේ මට හරිම හුදෙකලයි, but I still believe in us",
            "ගම්මානේ Costa with the crew",
            "සඳ එළියේ ඔබ හා මා",
            "Hold me close, කවදත් මා ළඟින්",
            "ප්‍රේමයේ ගීතය",
        )
        val lyrics = Lyrics(lines = lines.mapIndexed { i, t -> LyricLine(timeMs = 10_000L + i * 4_000L, text = t) })
        rule.setContent {
            AuraTheme {
                val panel = rememberLyricsPanelState()
                Box(Modifier.fillMaxSize()) {
                    LyricsPanel(
                        panel = panel,
                        lyrics = LyricsUiState.Found(lyrics),
                        song = song,
                        state = PlaybackState(current = song, durationMs = 240_000),
                        progress = MutableStateFlow(PlaybackProgress(positionMs = 15_000, durationMs = 240_000)),
                        topColor = { Color(0xFF3A4A1E) },
                        bottomColor = { Color(0xFF101408) },
                        actions = NoActions,
                        onRetry = {},
                    )
                }
                androidx.compose.runtime.LaunchedEffect(Unit) { panel.open() }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        ui.executeShellCommand("mkdir -p /sdcard/Download/text-showcase").close()
        ui.executeShellCommand("screencap -p /sdcard/Download/text-showcase/lyrics.png").close()
        Thread.sleep(600)
    }

    private companion object {
        val NoActions = PlayerActions(
            togglePlayPause = {}, next = {}, previous = {}, swipeNext = {}, swipePrevious = {}, seekTo = {},
            toggleShuffle = {}, cycleRepeat = {}, toggleLike = {}, playQueueItem = {}, moveInQueue = { _, _ -> },
            removeFromQueue = {}, clearQueue = {}, retry = {}, dismissError = {},
        )
    }
}
