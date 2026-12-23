package com.aura.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraMotion
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion

/**
 * LYRIX's slider: a thin 3 dp line (white 18% / the accent), a 12 dp white thumb that grows
 * while dragged, optional small marks with a light tick when passing them. Sideways drags move
 * it; up/down moves are left to the page or sheet around it (scroll / close). Glides to a new
 * value set from outside (a preset, Reset). Screen readers can set it directly.
 *
 * Used by the Sound effects sheet's Fine-tune, the equaliser, the reel Studio and Settings'
 * crossfade. Do not use
 * Material's Slider (its tall thumb doesn't match).
 */
@Composable
fun AuraSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    /** What screen readers call it. */
    label: String,
    /** What screen readers say for a value ("0.85×", "65%"). */
    valueText: (Float) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    marks: List<Float> = emptyList(),
    snap: (Float) -> Float = { it },
    accent: (() -> Color)? = null,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val colors = AuraTheme.colors
    val accentColor = accent ?: { colors.accentLine }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val shown = remember { Animatable(value) }
    LaunchedEffect(value) {
        if (dragValue != null) shown.snapTo(value)
        else shown.animateTo(value, AuraMotion.gentleSpring(reduce, stiffness = 240f, damping = 0.9f))
    }
    val current = (dragValue ?: shown.value).coerceIn(range)
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val thumbRadius = animateDpAsState(
        if (dragging) 9.dp else 6.dp,
        if (reduce) tween(80) else spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "thumbRadius",
    )
    val span = range.endInclusive - range.start

    fun moveTo(raw: Float) {
        val v = snap(raw).coerceIn(range)
        val old = dragValue ?: latestValue
        if (v == old) return
        if (marks.any { m -> (old < m && v >= m) || (old > m && v <= m) }) haptics.tick()
        dragValue = v
        latestOnChange(v)
    }

    val shownState = rememberUpdatedState(current)
    Box(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = label
                stateDescription = valueText(current)
                progressBarRangeInfo = ProgressBarRangeInfo(current, range)
                if (enabled) {
                    setProgress { target ->
                        moveTo(target)
                        dragValue = null
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                val inset = 10.dp.toPx()
                fun valueAt(x: Float): Float {
                    val f = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                    return range.start + f * span
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Sideways = drag the thumb; up/down is left to the panel (scroll / close).
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (start != null) {
                        dragging = true
                        moveTo(valueAt(start.position.x))
                        horizontalDrag(start.id) { change ->
                            change.consume()
                            moveTo(valueAt(change.position.x))
                        }
                        dragging = false
                    } else {
                        val up = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (up != null && !up.pressed && !up.isConsumed) moveTo(valueAt(up.position.x))
                    }
                    dragValue = null
                }
            }
            .drawBehind {
                val inset = 10.dp.toPx()
                val stroke = 3.dp.toPx()
                val y = size.height / 2f
                val left = inset
                val right = size.width - inset
                fun xOf(v: Float) = left + (right - left) * (if (span > 0f) ((v - range.start) / span).coerceIn(0f, 1f) else 0f)
                val x = xOf(shownState.value)
                val a = accentColor()
                drawLine(Color.White.copy(alpha = 0.18f), Offset(left, y), Offset(right, y), stroke, StrokeCap.Round)
                drawLine(lerp(a, Color.White, 0.2f), Offset(left, y), Offset(x, y), stroke, StrokeCap.Round)
                // Small marks above the line at the detents / a preset's value.
                marks.forEach { m ->
                    val mx = xOf(m)
                    drawLine(
                        Color.White.copy(alpha = 0.35f),
                        Offset(mx, y - 7.dp.toPx()),
                        Offset(mx, y - 4.dp.toPx()),
                        1.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
                val r = thumbRadius.value.toPx()
                drawCircle(Color.Black.copy(alpha = 0.25f), radius = r + 1.dp.toPx(), center = Offset(x, y + 0.5.dp.toPx()))
                drawCircle(Color.White, radius = r, center = Offset(x, y))
            },
    )
}
