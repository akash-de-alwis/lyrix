package com.aura.music.ui.components

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One line of text that slowly scrolls sideways when it is too long to fit
 * (like a shop sign), with its edges softly faded. Short text just sits still.
 *
 * @param animate turn scrolling off while the text isn't on screen, to save battery.
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    var boxWidth by remember { mutableIntStateOf(0) }
    var textWidth by remember(text) { mutableIntStateOf(0) }
    val overflows = boxWidth > 0 && textWidth > boxWidth
    Box(
        modifier
            .onSizeChanged { boxWidth = it.width }
            .then(if (overflows && animate) Modifier.fadedEdges() else Modifier),
    ) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = if (animate) TextOverflow.Clip else TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                // Measured at full length inside the marquee; otherwise check if it got cut.
                textWidth = if (layout.hasVisualOverflow) Int.MAX_VALUE else layout.size.width
            },
            modifier = if (animate) {
                Modifier.basicMarquee(
                    iterations = Int.MAX_VALUE,
                    initialDelayMillis = 1_800,
                    repeatDelayMillis = 2_200,
                    spacing = MarqueeSpacing.fractionOfContainer(0.28f),
                    velocity = 32.dp,
                )
            } else {
                Modifier
            },
        )
    }
}

/** Fades the left and right edges to transparent. */
private fun Modifier.fadedEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = 14.dp.toPx() / size.width
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                edge to Color.Black,
                1f - edge to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
