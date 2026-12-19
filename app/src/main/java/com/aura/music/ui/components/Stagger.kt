package com.aura.music.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay

/**
 * Lets the items of a list "cascade" in: each fades up a moment after the one
 * above it, the first time the list appears.
 *
 * Tricky part: lazy lists rebuild rows as they scroll back into view, and a page
 * is rebuilt when you come back to it. To avoid replaying the entrance each time,
 * only rows built during the first second play it, and that "already played"
 * mark is saved with the screen.
 */
@Stable
class StaggerState internal constructor(private val played: MutableState<Boolean>) {
    private val startedAt = SystemClock.uptimeMillis()

    /** Should a row built right now still do its entrance? */
    internal fun shouldPlay(): Boolean =
        !played.value && SystemClock.uptimeMillis() - startedAt < WindowMs

    internal fun markPlayed() {
        played.value = true
    }

    internal companion object {
        const val WindowMs = 900L
    }
}

/** A fresh cascade every time any of [keys] changes (e.g. new search results). */
@Composable
fun rememberStagger(vararg keys: Any?): StaggerState {
    val played = rememberSaveable(*keys) { mutableStateOf(false) }
    val state = remember(played) { StaggerState(played) }
    if (!played.value) {
        LaunchedEffect(state) {
            delay(StaggerState.WindowMs)
            state.markPlayed()
        }
    }
    return state
}

/**
 * Fade-and-rise entrance for item number [index] of a list using [stagger].
 * Does nothing when "Reduce animations" is on. Drawn with a graphics layer only,
 * so it never re-measures the list.
 */
fun Modifier.staggeredAppear(index: Int, stagger: StaggerState): Modifier {
    // Once the entrance is over (the usual case while scrolling), add nothing at all, so
    // rows built later cost exactly what they did before.
    if (!stagger.shouldPlay()) return this
    return this.then(staggerEntrance(index, stagger))
}

private fun staggerEntrance(index: Int, stagger: StaggerState): Modifier = Modifier.composed {
    val reduce = LocalReduceMotion.current
    val play = remember { !reduce && stagger.shouldPlay() }
    if (!play) return@composed this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(StepMs * index.coerceIn(0, MaxSteps))
        progress.animateTo(1f, tween(DurationMs, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 18.dp.toPx()
    }
}


private const val StepMs = 45L
private const val MaxSteps = 10
private const val DurationMs = 380
