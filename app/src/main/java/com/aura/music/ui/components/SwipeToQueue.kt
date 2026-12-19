package com.aura.music.ui.components

import com.aura.music.ui.theme.AuraTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Swipe a row to the right to add it to the queue. The row slides with the
 * finger and uncovers a violet strip with a "queue" icon; past the line (with a
 * little tick of vibration) letting go adds the song, and the row springs back.
 * Not far enough: it just springs back, nothing happens.
 *
 * Screen readers get the same thing as a custom action named [label].
 */
fun Modifier.swipeToQueue(label: String, enabled: Boolean = true, onQueue: () -> Unit): Modifier = composed {
    if (!enabled) return@composed this
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val colors = AuraTheme.colors
    val scope = rememberCoroutineScope()
    val latestOnQueue by rememberUpdatedState(onQueue)
    val offset = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    val icon = rememberVectorPainter(AuraIcons.QueueAdd)
    val thresholdDp = 96.dp
    val thresholdPx = with(LocalDensity.current) { thresholdDp.toPx() }

    val dragState = rememberDraggableState { delta ->
        val threshold = thresholdPx
        scope.launch {
            val now = offset.value
            // Past the line, the row gets heavier (it moves at a third of the finger's speed).
            val step = if (now + delta > threshold && delta > 0) delta * 0.35f else delta
            offset.snapTo((now + step).coerceAtLeast(0f))
            val past = offset.value >= threshold
            if (past != armed) {
                armed = past
                if (past) haptics.threshold() else haptics.tick()
            }
        }
    }

    this
        .semantics {
            customActions = listOf(CustomAccessibilityAction(label) { latestOnQueue(); true })
        }
        .graphicsLayer() // while swiping, only this row is repainted
        .drawBehind {
            val x = offset.value
            if (x <= 0.5f) return@drawBehind
            val threshold = thresholdDp.toPx()
            val p = (x / threshold).coerceIn(0f, 1f)
            // The uncovered strip: deepens as it nears the line, full colour once past it.
            drawRect(
                Brush.horizontalGradient(
                    listOf(colors.accentWash.copy(alpha = 0.25f + 0.55f * p), colors.accentWash.copy(alpha = 0.15f + 0.5f * p)),
                    endX = x,
                ),
                size = Size(x, size.height),
            )
            val iconPx = 24.dp.toPx()
            val left = (x / 2f - iconPx / 2f).coerceAtMost(x - iconPx - 8.dp.toPx()).coerceAtLeast(16.dp.toPx())
            translate(left = left, top = (size.height - iconPx) / 2f) {
                with(icon) {
                    draw(
                        Size(iconPx, iconPx),
                        alpha = p,
                        colorFilter = ColorFilter.tint(if (p >= 1f) Color.White else Color.White.copy(alpha = 0.8f)),
                    )
                }
            }
        }
        .offset { IntOffset(offset.value.roundToInt(), 0) }
        .draggable(
            state = dragState,
            orientation = Orientation.Horizontal,
            onDragStopped = {
                val queued = armed
                armed = false
                if (queued) {
                    haptics.confirm()
                    latestOnQueue()
                }
                offset.animateTo(0f, if (reduce) tween(150) else spring(dampingRatio = 0.6f, stiffness = 500f))
            },
        )
}
