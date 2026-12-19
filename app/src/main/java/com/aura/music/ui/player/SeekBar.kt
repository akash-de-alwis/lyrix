package com.aura.music.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.player.PlaybackProgress
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.util.formatDuration
import kotlinx.coroutines.delay

/**
 * The song position, worked out fresh for every screen frame while music plays,
 * so progress bars glide instead of jumping. Only things that read it inside
 * drawing code redraw; nothing else on screen is disturbed.
 *
 * @param running pass false while the bar is off screen to save battery.
 * @param barWidthPx how wide the bar drawing this is. The position is only updated
 *   as often as needed to move it by half a pixel (a 4-minute song on a phone-wide bar
 *   moves ~4 pixels a second), which looks exactly as smooth but redraws far less.
 */
@Composable
fun rememberLivePosition(progress: PlaybackProgress, running: Boolean, barWidthPx: Int): State<Long> {
    val position = remember { mutableLongStateOf(progress.positionMs) }
    LaunchedEffect(progress, running, barWidthPx) {
        position.longValue = progress.positionAt(System.nanoTime())
        if (running && progress.isAdvancing) {
            val halfPixelMs = if (barWidthPx > 0 && progress.durationMs > 0) progress.durationMs / barWidthPx / 2 else 0
            while (true) {
                if (halfPixelMs > 20) delay(halfPixelMs.coerceAtMost(500)) else withFrameNanos { }
                position.longValue = progress.positionAt(System.nanoTime())
            }
        }
    }
    return position
}

/**
 * The full player's seek bar with elapsed / total time underneath.
 * Drag the bar (or tap anywhere on it) to jump; the knob grows while held.
 */
@Composable
fun SeekBar(
    progress: PlaybackProgress,
    durationMs: Long,
    running: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    var barWidth by remember { mutableIntStateOf(0) }
    val live = rememberLivePosition(progress, running, barWidth)
    val duration by rememberUpdatedState(durationMs)

    // While the finger is down, the bar shows where it is instead of the song position.
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    // After letting go, hold the chosen spot until the player reports the new position.
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(progress) { if (pendingSeekMs != null) pendingSeekMs = null }
    LaunchedEffect(pendingSeekMs) {
        if (pendingSeekMs != null) {
            delay(2_000)
            pendingSeekMs = null
        }
    }

    val shownFraction by remember {
        derivedStateOf {
            val d = duration
            when {
                dragFraction != null -> dragFraction!!
                d <= 0 -> 0f
                else -> ((pendingSeekMs ?: live.value).toFloat() / d).coerceIn(0f, 1f)
            }
        }
    }
    val held = dragFraction != null
    val knob by animateFloatAsState(if (held) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "seekKnob")
    fun commit(fraction: Float) {
        val target = (fraction * duration).toLong()
        pendingSeekMs = target
        onSeek(target)
    }

    val seekDescription = stringResource(R.string.player_seek)
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { barWidth = it.width }
                .semantics {
                    contentDescription = seekDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(shownFraction, 0f..1f)
                    setProgress { value ->
                        commit(value.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (duration > 0) {
                            haptics.tap()
                            commit((offset.x / size.width).coerceIn(0f, 1f))
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (duration > 0) {
                                haptics.tick()
                                dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            dragFraction?.let(::commit)
                            dragFraction = null
                            haptics.release()
                        },
                        onDragCancel = { dragFraction = null },
                        onHorizontalDrag = { change, amount ->
                            val current = dragFraction ?: return@detectHorizontalDragGestures
                            change.consume()
                            dragFraction = (current + amount / size.width).coerceIn(0f, 1f)
                        },
                    )
                }
                .drawBehind {
                    val trackHeight = 4.dp.toPx() + 2.dp.toPx() * knob
                    val y = size.height / 2f
                    val radius = CornerRadius(trackHeight / 2f)
                    val filled = size.width * shownFraction
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.22f),
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(size.width, trackHeight),
                        cornerRadius = radius,
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(filled.coerceAtLeast(trackHeight), trackHeight),
                        cornerRadius = radius,
                    )
                    // The knob, plus a soft halo while it's held.
                    val knobRadius = 6.dp.toPx() + 3.dp.toPx() * knob
                    if (knob > 0.01f) {
                        drawCircle(Color.White.copy(alpha = 0.18f * knob), radius = knobRadius * 2.1f, center = Offset(filled, y))
                    }
                    drawCircle(Color.White, radius = knobRadius, center = Offset(filled, y))
                },
        )
        TimeLabels(
            elapsedMs = { (shownFraction * duration).toLong() },
            durationMs = durationMs,
            highlight = held,
        )
    }
}

@Composable
private fun TimeLabels(elapsedMs: () -> Long, durationMs: Long, highlight: Boolean) {
    // Only re-draw the text when the shown second actually changes.
    val elapsedSeconds by remember { derivedStateOf { elapsedMs() / 1000 } }
    val style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum") // digits all the same width
    Row(Modifier.fillMaxWidth()) {
        Text(
            formatDuration(elapsedSeconds * 1000),
            style = style,
            color = Color.White.copy(alpha = if (highlight) 1f else 0.7f),
            modifier = Modifier.weight(1f),
        )
        // Time left ("−1:18"), like the reference player.
        Text(
            if (durationMs > 0) "−" + formatDuration(((durationMs / 1000) - elapsedSeconds).coerceAtLeast(0) * 1000) else "–:––",
            style = style,
            color = Color.White.copy(alpha = 0.7f),
        )
    }
}
