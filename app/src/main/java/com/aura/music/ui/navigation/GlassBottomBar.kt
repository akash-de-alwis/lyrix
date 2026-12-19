package com.aura.music.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.components.glassSurface
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.LocalReduceMotion

/** The Glass bar's capsule (taller than the Classic bar, which has no frame of its own). */
internal val GlassBarHeight = 64.dp

/** Gap around the capsule: from the screen sides and above the phone's navigation bar. */
internal val GlassBarMargin = 8.dp

private val CapsuleShape = RoundedCornerShape(percent = 50)

/** Items that are not chosen: the glass grey (≥ 4.5:1 on any glass, see GlassRecipe). */
private val GlassIdle = Color.White.copy(alpha = GlassRecipe.TEXT_SECONDARY_ALPHA)

/**
 * The Glass style's bottom navigation: a floating capsule of clear glass (live blur of the
 * page behind it, its colours kept: see GlassRecipe), 8 dp from the edges, with the same four
 * items as the Classic bar. No outline: a faint top highlight and a very soft shadow. The
 * chosen tab sits in a slightly brighter capsule that springs across to a newly chosen tab
 * (Create opens its sheet and is never chosen).
 */
@Composable
internal fun GlassBottomBar(
    current: AuraTab,
    onSelect: (AuraTab) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
) {
    val reduce = LocalReduceMotion.current
    val items = AuraTab.entries.size + 1 // + Create
    var widthPx by remember { mutableIntStateOf(0) }
    val index = AuraTab.entries.indexOf(current)
    // Where the highlight is, in item widths (0 = Home). It springs; with Reduce animations it jumps.
    val position = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index, reduce) {
        if (reduce) position.snapTo(index.toFloat())
        else position.animateTo(index.toFloat(), spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
    }

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = GlassBarMargin, end = GlassBarMargin, bottom = GlassBarMargin)
            .height(GlassBarHeight)
            .onSizeChanged { widthPx = it.width }
            .glassSurface(CapsuleShape, GlassTier.Live, shadow = 16.dp),
    ) {
        // Its own layer: the sliding highlight repaints without re-blurring the glass.
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer()
                .drawBehind {
                // The chosen tab's brighter capsule.
                if (widthPx > 0) {
                    val inset = 5.dp.toPx()
                    val item = size.width / items
                    val left = position.value * item + inset
                    val h = size.height - inset * 2
                    val radius = CornerRadius(h / 2f)
                    val box = Size(item - inset * 2, h)
                    val topLeft = Offset(left, inset)
                    drawRoundRect(Color.White, topLeft, box, radius, alpha = GlassRecipe.SELECTED_CAPSULE_ALPHA)
                }
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(vertical = 4.dp)) {
            AuraTab.entries.forEach { tab ->
                BarItem(
                    label = stringResource(tab.label),
                    selected = tab == current,
                    icon = tab::icon,
                    onClick = { onSelect(tab) },
                    dimmed = offline && tab != AuraTab.Library,
                    idle = GlassIdle,
                    modifier = Modifier.weight(1f),
                )
            }
            BarItem(
                label = stringResource(R.string.tab_create),
                selected = false,
                icon = { AuraIcons.Create },
                onClick = onCreate,
                role = Role.Button,
                idle = GlassIdle,
                modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
            )
        }
    }
}
