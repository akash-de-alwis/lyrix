package com.aura.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.components.rememberGlassBackdrop

/** Height of the pages' top bars (back arrow + title). */
val TopBarHeight: Dp = 56.dp

/**
 * A page with a top bar over its content.
 *
 * Classic: exactly the old layout: the bar, then the content below it ([content] gets 0 dp).
 *
 * Glass: the content fills the page and scrolls under the bar ([content] gets the bar's
 * height to leave at the top of its list). Once anything has scrolled under it, the bar
 * frosts over (live blur of this page's content), fading in over the first 24 dp.
 *
 * @param scrolled how far the content has scrolled, if the page knows it exactly (otherwise
 * it is counted from the scroll gestures inside).
 */
@Composable
fun TopBarColumn(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrolled: (() -> Float)? = null,
    content: @Composable ColumnScope.(topInset: Dp) -> Unit,
) {
    val look = LocalGlass.current
    if (!look.isGlass) {
        Column(modifier) {
            topBar()
            content(0.dp)
        }
        return
    }
    val counted = remember { mutableFloatStateOf(0f) }
    val watcher = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                counted.floatValue = (counted.floatValue - consumed.y).coerceAtLeast(0f)
                return Offset.Zero
            }
        }
    }
    val distance = scrolled ?: { counted.floatValue }
    val frosted by remember { derivedStateOf { distance() > 0.5f } }
    val pageBackdrop = rememberGlassBackdrop()
    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .glassSource(pageBackdrop)
                .nestedScroll(watcher),
        ) {
            content(TopBarHeight)
        }
        Box(Modifier.fillMaxWidth().height(TopBarHeight)) {
            // Only there while something is under the bar: an unscrolled page costs no blur.
            if (frosted) {
                CompositionLocalProvider(LocalGlassSource provides pageBackdrop) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = (distance() / 24.dp.toPx()).coerceIn(0f, 1f) }
                            .glassSurface(GlassTopBarShape, GlassTier.Live, shadow = 0.dp, highlight = false),
                    )
                }
            }
            topBar()
        }
    }
}

/** Glass top bars run edge to edge (rounded only at the bottom, so they read as a pane). */
private val GlassTopBarShape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
