package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.lerp
import com.aura.music.R
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * The heart (Phosphor outline → fill). Liking it: the heart squashes and pops back past
 * its size, fills with the cover's [accent] colour from the bottom up, and a ring plus a
 * tiny burst of particles fly outwards. Unliking: the colour drains out downwards while a faint ring folds
 * inwards, and the heart gives a small shrink.
 */
@Composable
fun LikeButton(
    liked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    accent: () -> Color = AuraTheme.colors.let { { it.accentOnDark } },
    iconSize: Dp = AuraIconSize.Large,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val scale = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) } // 0 → 1 while the dots fly; 1 = nothing showing
    val fold = remember { Animatable(1f) } // 0 → 1 while the unlike ring folds in
    val fill = remember { Animatable(if (liked) 1f else 0f) } // how much of the heart is coloured
    // Only celebrate when the owner taps it, not when moving to a song that was liked before.
    var tappedTo by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(liked) {
        if (tappedTo != liked) {
            fill.snapTo(if (liked) 1f else 0f)
            return@LaunchedEffect
        }
        tappedTo = null
        if (reduce) {
            fill.animateTo(if (liked) 1f else 0f, tween(120))
            return@LaunchedEffect
        }
        coroutineScope {
            if (liked) {
                launch {
                    scale.animateTo(0.72f, tween(90))
                    scale.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = Spring.StiffnessMediumLow))
                }
                launch { fill.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
                launch {
                    burst.snapTo(0f)
                    burst.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
                }
            } else {
                launch {
                    scale.animateTo(0.82f, tween(110))
                    scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow))
                }
                launch { fill.animateTo(0f, tween(340, easing = FastOutSlowInEasing)) }
                launch {
                    fold.snapTo(0f)
                    fold.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    val description = stringResource(if (liked) R.string.player_unlike else R.string.player_like)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .bouncyClickable(pressedScale = 0.85f, onClickLabel = description) {
                tappedTo = !liked
                haptics.toggle(on = !liked)
                onToggle()
            }
            .drawBehind {
                val radius = size.minDimension / 2f
                val f = fold.value
                if (f < 1f) {
                    // Unlike: a soft ring shrinking into the heart.
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - f) * 0.35f),
                        radius = lerp(radius * 1.15f, radius * 0.4f, f),
                        style = Stroke(width = lerp(0.5f, radius * 0.18f, f)),
                    )
                }
                val t = burst.value
                if (t >= 1f) return@drawBehind
                val lit = lerp(accent(), Color.White, 0.25f)
                // Expanding ring that thins out and fades.
                drawCircle(
                    color = lit.copy(alpha = (1f - t) * 0.8f),
                    radius = lerp(radius * 0.35f, radius * 1.15f, t),
                    style = Stroke(width = lerp(radius * 0.32f, 0.5f, t)),
                )
                // A tiny particle burst: eight accent dots flying out, and eight smaller white
                // ones in between that fly a little further and fade faster.
                for (i in 0 until 16) {
                    val inner = i % 2 == 0
                    val angle = Math.toRadians(i * 22.5 - 90.0)
                    val life = if (inner) t else (t * 1.25f).coerceAtMost(1f)
                    val distance = lerp(radius * 0.55f, radius * (if (inner) 1.35f else 1.55f), life)
                    drawCircle(
                        color = (if (inner) lit else Color.White).copy(alpha = 1f - life),
                        radius = lerp(radius * (if (inner) 0.12f else 0.07f), 0f, life),
                        center = center + Offset((cos(angle) * distance).toFloat(), (sin(angle) * distance).toFloat()),
                    )
                }
            },
    ) {
        val iconModifier = Modifier
            .size(iconSize)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
        // The outline is always there; the coloured heart sits on top, shown up to the fill line.
        Icon(
            imageVector = AuraIcons.HeartOutline,
            contentDescription = description,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = iconModifier.graphicsLayer { alpha = 1f - fill.value * fill.value },
        )
        Icon(
            imageVector = AuraIcons.Heart,
            contentDescription = null,
            tint = Color.White,
            modifier = iconModifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    val level = fill.value
                    if (level <= 0f) return@drawWithContent
                    clipRect(top = size.height * (1f - level)) {
                        this@drawWithContent.drawContent()
                        // Painted in the cover's accent (a touch lighter at the top).
                        val a = accent()
                        drawRect(Brush.verticalGradient(listOf(lerp(a, Color.White, 0.35f), lerp(a, Color.White, 0.12f))), blendMode = BlendMode.SrcIn)
                    }
                },
        )
    }
}
