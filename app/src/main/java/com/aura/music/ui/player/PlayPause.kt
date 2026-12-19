package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraTones
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.aura.music.R
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.TransportStroke

/**
 * A play/pause icon that morphs: the two pause bars slide together and fold
 * into the play triangle (and back), with a little springy settle.
 */
@Composable
fun PlayPauseIcon(isPlaying: Boolean, color: Color, modifier: Modifier = Modifier) {
    // 0 = play triangle, 1 = pause bars.
    val morph by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "playPauseMorph",
    )
    val left = remember { Path() }
    val right = remember { Path() }
    Canvas(modifier) {
        val t = morph.coerceIn(0f, 1f)
        val unit = size.minDimension / 24f // the shapes are drawn on a 24×24 grid
        val origin = Offset((size.width - 24f * unit) / 2f, (size.height - 24f * unit) / 2f)
        fun point(play: Offset, pause: Offset) = origin + Offset(lerp(play.x, pause.x, t), lerp(play.y, pause.y, t)) * unit

        // Each half has 4 corners: top-left, top-right, bottom-right, bottom-left.
        // Play: the triangle cut down the middle. Pause: two rounded bars.
        fun Path.shape(play: List<Offset>, pause: List<Offset>) {
            rewind()
            point(play[0], pause[0]).let { moveTo(it.x, it.y) }
            for (i in 1..3) point(play[i], pause[i]).let { lineTo(it.x, it.y) }
            close()
        }
        left.shape(PlayLeft, PauseLeft)
        right.shape(PlayRight, PauseRight)

        // Filling plus a round-cornered outline gives the shapes soft corners.
        val outline = Stroke(width = TransportStroke * unit, join = StrokeJoin.Round)
        for (path in listOf(left, right)) {
            drawPath(path, color, style = Fill)
            drawPath(path, color, style = outline)
        }
    }
}

// The same shapes as AuraIcons.Play / AuraIcons.Pause (filled + a round-joined outline = soft corners).
// Play triangle (points right), split at x = 13.6 so it lines up with the two bars.
private val PlayLeft = listOf(Offset(8.4f, 6.4f), Offset(13.6f, 9.37f), Offset(13.6f, 14.63f), Offset(8.4f, 17.6f))
private val PlayRight = listOf(Offset(13.6f, 9.37f), Offset(18.2f, 12f), Offset(18.2f, 12f), Offset(13.6f, 14.63f))
private val PauseLeft = listOf(Offset(7f, 6.4f), Offset(9.2f, 6.4f), Offset(9.2f, 17.6f), Offset(7f, 17.6f))
private val PauseRight = listOf(Offset(14.8f, 6.4f), Offset(17f, 6.4f), Offset(17f, 17.6f), Offset(14.8f, 17.6f))

/**
 * The play/pause button. While the song is loading, a thin ring spins around
 * it (the icon stays, so the button never "jumps").
 *
 * @param filled true for the big white circle in the full player; false for the
 *   plain icon in the mini-player.
 */
@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    size: Dp,
    filled: Boolean,
    modifier: Modifier = Modifier,
    iconColor: Color = if (filled) AuraTones.Ink else Color.White,
) {
    val haptics = rememberHaptics()
    val description = stringResource(
        when {
            isLoading -> R.string.player_loading
            isPlaying -> R.string.player_pause
            else -> R.string.player_play
        },
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
            .bouncyClickable(pressedScale = 0.86f) {
                haptics.tap()
                onClick()
            },
    ) {
        if (filled) {
            Box(
                Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
        // While loading the song is "on its way to playing", so show pause (tapping it cancels).
        PlayPauseIcon(isPlaying = isPlaying || isLoading, color = iconColor, modifier = Modifier.size(size * if (filled) 0.46f else 0.56f))
        AnimatedVisibility(
            visible = isLoading,
            enter = fadeIn() + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
        ) {
            CircularProgressIndicator(
                color = if (filled) Color.White.copy(alpha = 0.9f) else Color.White,
                strokeWidth = if (filled) 2.5.dp else 2.dp,
                trackColor = Color.Transparent,
                // requiredSize lets the ring sit just outside the button instead of being squeezed onto its edge.
                modifier = Modifier.requiredSize(if (filled) size + 12.dp else size * 0.78f),
            )
        }
    }
}
