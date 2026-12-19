package com.aura.music.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/**
 * Three little bars bouncing like a music equaliser. They dance while music
 * plays and sink down and rest while paused.
 */
@Composable
fun EqualizerIcon(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val bars = remember { List(3) { Animatable(0.3f) } }
    bars.forEachIndexed { i, bar ->
        LaunchedEffect(playing) {
            if (playing) {
                // Each bar has its own rhythm so they never move in step.
                val (duration, peaks) = BarRhythms[i]
                bar.animateTo(
                    targetValue = peaks.last(),
                    animationSpec = infiniteRepeatable(
                        animation = keyframes {
                            durationMillis = duration
                            peaks.forEachIndexed { k, value -> value at (duration * k / (peaks.size - 1)) using LinearEasing }
                        },
                        repeatMode = RepeatMode.Restart,
                    ),
                )
            } else {
                bar.animateTo(0.22f, tween(300))
            }
        }
    }
    Canvas(modifier) {
        val gap = size.width * 0.16f
        val barWidth = (size.width - gap * 2) / 3f
        bars.forEachIndexed { i, bar ->
            val height = size.height * bar.value.coerceIn(0.1f, 1f)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

private val BarRhythms = listOf(
    760 to listOf(0.35f, 0.95f, 0.5f, 0.8f, 0.35f),
    620 to listOf(0.9f, 0.4f, 1f, 0.55f, 0.9f),
    840 to listOf(0.55f, 0.75f, 0.3f, 1f, 0.55f),
)
