package com.aura.music.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion

/**
 * Grey placeholder with a soft light sweeping across it while content loads.
 *
 * Tricky part: the light band is positioned relative to the whole screen, not
 * to each box, so every placeholder on screen shines in one smooth wave.
 */
fun Modifier.shimmer(shape: Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    val colors = AuraTheme.colors
    // "Reduce animations": plain grey placeholders, no sweeping light.
    if (LocalReduceMotion.current) return@composed clip(shape).drawBehind { drawRect(colors.shimmerBase) }
    val screenWidth = LocalWindowInfo.current.containerSize.width.toFloat().coerceAtLeast(1f)
    val progress = rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    val positionX = remember { floatArrayOf(0f) }
    this
        .onGloballyPositioned { positionX[0] = it.positionInRoot().x }
        .clip(shape)
        .drawBehind {
            drawRect(colors.shimmerBase)
            val band = screenWidth * 0.6f
            val x = -band + (screenWidth + 2 * band) * progress.value - positionX[0]
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.Transparent, colors.shimmerHighlight, Color.Transparent),
                    start = Offset(x, 0f),
                    end = Offset(x + band, size.height * 0.4f),
                ),
            )
        }
}

@Composable
fun ShimmerBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    Box(modifier.shimmer(shape))
}

/** Loading placeholder for one horizontal row of cards (Home screen). */
@Composable
fun ShimmerCardRow(cardSize: Dp = AuraSizes.cardMedium, modifier: Modifier = Modifier) {
    val spacing = AuraTheme.spacing
    Column(modifier.padding(vertical = spacing.md)) {
        ShimmerBox(Modifier.padding(horizontal = spacing.screen).width(150.dp).height(20.dp))
        Spacer(Modifier.height(spacing.md))
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            modifier = Modifier.padding(horizontal = spacing.screen),
        ) {
            repeat(4) {
                Column {
                    ShimmerBox(Modifier.size(cardSize), MaterialTheme.shapes.medium)
                    Spacer(Modifier.height(spacing.sm))
                    ShimmerBox(Modifier.width(cardSize * 0.8f).height(12.dp))
                    Spacer(Modifier.height(6.dp))
                    ShimmerBox(Modifier.width(cardSize * 0.5f).height(10.dp))
                }
            }
        }
    }
}

/** Loading placeholder for one list row (Library, search results). */
@Composable
fun ShimmerListRow(modifier: Modifier = Modifier, circle: Boolean = false) {
    val spacing = AuraTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.screen, vertical = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        ShimmerBox(
            Modifier.size(AuraSizes.listArtwork),
            if (circle) CircleShape else MaterialTheme.shapes.small,
        )
        Column(Modifier.padding(top = 10.dp)) {
            ShimmerBox(Modifier.width(170.dp).height(14.dp))
            Spacer(Modifier.height(8.dp))
            ShimmerBox(Modifier.width(110.dp).height(11.dp))
        }
    }
}
