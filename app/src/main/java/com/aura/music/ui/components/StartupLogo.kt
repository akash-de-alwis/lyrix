package com.aura.music.ui.components

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraLogoPaths
import com.aura.music.ui.theme.AuraTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Who is still loading the first screen at a cold start. A screen calls [HoldStartupWhile]; the
 * startup logo stays only while someone holds it (and never longer than [StartupLogo]'s limit).
 */
@Stable
class StartupGate {
    // A plain StateFlow (not Compose state): holds change inside composition effects, and the
    // startup logo waits for them from a coroutine.
    private val holds = MutableStateFlow(0)
    val busy: Boolean get() = holds.value > 0
    internal fun hold() { holds.update { it + 1 } }
    internal fun release() { holds.update { (it - 1).coerceAtLeast(0) } }
    internal suspend fun awaitIdle() { holds.first { it == 0 } }
}

/** Only set at a cold start (AuraActivity, no saved state). */
val LocalStartupGate = staticCompositionLocalOf<StartupGate?> { null }

/** Tells the startup logo this screen is still reading what it shows first. */
@Composable
fun HoldStartupWhile(loading: Boolean) {
    val gate = LocalStartupGate.current ?: return
    DisposableEffect(gate, loading) {
        if (loading) gate.hold()
        onDispose { if (loading) gate.release() }
    }
}

/**
 * The system splash's hand-over: its icon's measured width ([iconPx]), and whether it has finished
 * fading away ([gone]). Filled by AuraActivity's splash exit listener.
 */
data class SplashHandover(val iconPx: Int?, val gone: Boolean = false)

/**
 * What comes right after the system splash at a cold start: the same logo in the same place, on
 * the page background, in the palette's colours with its two pieces gently moving.
 *
 * It is already there, under the splash, so the splash fading away ([SPLASH_FADE_MS]) is what
 * shows the off-white logo turning into the palette-coloured one. Only once the splash is really
 * gone does this logo's own time start: it stays only while the first screen is still loading,
 * and is completely gone [MAX_VISIBLE_MS] later at the latest. It never delays anything: Home is
 * built underneath the whole time.
 *
 * [handover] = filled by the splash's exit listener (null until then; if no splash comes, the
 * first frame counts as the start); [onGone] removes this from the screen.
 */
@Composable
fun StartupLogo(gate: StartupGate, handover: StateFlow<SplashHandover?>, reduceMotion: Boolean, onGone: () -> Unit) {
    val alpha = remember { Animatable(1f) }
    var touchable by remember { mutableStateOf(true) }
    val splash by handover.collectAsState()

    LaunchedEffect(Unit) {
        withFrameNanos { }
        // Wait until the splash has faded away (it is on top until then). Safety net: no splash at all.
        val hadSplash = withTimeoutOrNull(NO_SPLASH_WAIT_MS) { handover.first { it?.gone == true } } != null
        val start = SystemClock.uptimeMillis()
        val fadeOut = if (reduceMotion) 120L else FADE_OUT_MS.toLong()
        // The logo stays only while the first screen is still loading, within the limit.
        // (The main thread may be busy building the first screen now, so the limit can fire late,
        // together with "ready": the check below tells which one it really was.)
        val ready = withTimeoutOrNull((MAX_VISIBLE_MS - fadeOut).coerceAtLeast(0)) { gate.awaitIdle() } != null || !gate.busy
        touchable = false
        alpha.animateTo(0f, tween(fadeOut.toInt()))
        // One line per cold start (logcat AuraStartup): how long the logo stayed after the splash.
        Log.i(
            "AuraStartup",
            "logo visible ${SystemClock.uptimeMillis() - start} ms after the ${if (hadSplash) "splash faded" else "first frame (no splash)"}, " +
                "first screen ${if (ready) "ready" else "still loading (limit)"}, splash icon ${handover.value?.iconPx} px",
        )
        onGone()
    }

    val density = LocalDensity.current
    val iconPx = splash?.iconPx
    // The splash drawable is 108 units wide with the logo 50.75 units wide in its middle. Android 12+
    // reports the icon's 192 dp circle but draws the drawable 288 dp wide (1.5x) behind that circle.
    val logoSize = with(density) {
        if (iconPx != null && iconPx > 0) (iconPx * SPLASH_DRAW_SCALE * AuraLogoPaths.IN_108_ORIGINAL / 108f).toDp() else DEFAULT_LOGO
    }
    val background = AuraTheme.colors.background
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .background(background)
            // Taps during this moment would land on a page nobody can see yet.
            .then(
                if (touchable) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        // Palette colours from the start: the splash fading on top is what shows the change.
        AuraLogoWorking(logoSize)
    }
}

/** The startup logo is completely gone this long after the splash handed over, at the latest. */
const val STARTUP_LOGO_MAX_MS = 700L
private const val MAX_VISIBLE_MS = STARTUP_LOGO_MAX_MS
private const val FADE_OUT_MS = 220

/** How the splash hands over (AuraActivity's exit listener uses these). */
const val SPLASH_HANDOFF_DELAY_MS = 32L
const val SPLASH_FADE_MS = 200L

/**
 * Android 12+ shows its splash for every fresh start of the screen, so a handover normally comes.
 * This is only a safety net in case it doesn't. It has to be generous: the splash only fades once
 * the first screen is built, which took over 2 s on the test emulator.
 */
private const val NO_SPLASH_WAIT_MS = 5_000L

/** How much bigger than its measured view the splash draws its icon (checked on the emulator, Android 17). */
private val SPLASH_DRAW_SCALE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1.5f else 1f

/** Used only until the splash icon is measured (Android 12+: a 192 dp view, drawn 288 dp wide). */
private val DEFAULT_LOGO = (192f * SPLASH_DRAW_SCALE * AuraLogoPaths.IN_108_ORIGINAL / 108f).dp
