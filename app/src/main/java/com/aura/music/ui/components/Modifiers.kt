package com.aura.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.collectLatest

/**
 * Makes something tappable with a soft "squish" when pressed, which springs
 * back on release. Used on cards, tiles, rows and player buttons instead of a flat ripple.
 *
 * Even a very quick tap gets the full squish-and-bounce, so every press feels answered.
 */
fun Modifier.bouncyClickable(
    pressedScale: Float = 0.96f,
    role: Role = Role.Button,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val scale = remember { Animatable(1f) }
    // "Reduce animations": a much smaller press, and no bounce on release.
    val reduce = LocalReduceMotion.current
    val target = if (reduce) 1f - (1f - pressedScale) * 0.3f else pressedScale
    LaunchedEffect(interaction, target, reduce) {
        interaction.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> scale.animateTo(target, spring(stiffness = Spring.StiffnessHigh))
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    // A fast tap lifts before the squish shows; finish squishing first, then bounce back.
                    if (scale.value > target + (1f - target) * 0.4f) {
                        scale.animateTo(target, tween(durationMillis = 70))
                    }
                    scale.animateTo(1f, spring(dampingRatio = if (reduce) 1f else 0.42f, stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
    }
    this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .then(
            if (onLongClick == null) {
                Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    onClickLabel = onClickLabel,
                    role = role,
                    onClick = onClick,
                )
            } else {
                // Long-press opens a menu (songs); a normal tap still works the same.
                Modifier.combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    onClickLabel = onClickLabel,
                    role = role,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
            },
        )
}

/**
 * For the inside of a bottom sheet: as the sheet opens, its content rises the last
 * few steps on a soft spring and fades in, so the sheet lands with a gentle bounce
 * instead of stopping flat. (Plain fade when "Reduce animations" is on.)
 */
fun Modifier.sheetContentSpring(): Modifier = composed {
    val reduce = LocalReduceMotion.current
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        rise.animateTo(1f, if (reduce) tween(150) else spring(dampingRatio = 0.62f, stiffness = 260f))
    }
    graphicsLayer {
        val p = rise.value
        alpha = p.coerceIn(0f, 1f)
        if (!reduce) translationY = (1f - p) * 56.dp.toPx()
    }
}
