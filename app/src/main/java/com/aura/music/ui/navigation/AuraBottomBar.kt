package com.aura.music.ui.navigation

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.music.R
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraFontFamily
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.LocalGlass

/** Unselected icons and labels: light grey (white at 65%). */
private val Idle = Color.White.copy(alpha = 0.65f)

/**
 * The bottom navigation: Home, Search, Your Library and Create, side by side.
 *
 * Deliberately plain: no pill, no coloured indicator, no accent. The chosen tab simply
 * shows its filled (or bold) icon and a white label; the others are outline icons with
 * grey labels. The background (and the soft fade above it) is drawn by the app frame.
 *
 * @param onCreate the "+" item: it opens the Create sheet and never stays selected.
 */
@Composable
fun AuraBottomBar(
    current: AuraTab,
    onSelect: (AuraTab) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    /** Offline: Home and Search need the internet, so they're shown greyed out (still tappable). */
    offline: Boolean = false,
) {
    if (LocalGlass.current.isGlass) {
        GlassBottomBar(current, onSelect, onCreate, modifier, offline)
        return
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .height(AuraSizes.bottomBarHeight),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        AuraTab.entries.forEach { tab ->
            BarItem(
                label = stringResource(tab.label),
                selected = tab == current,
                icon = tab::icon,
                onClick = { onSelect(tab) },
                dimmed = offline && tab != AuraTab.Library,
                modifier = Modifier.weight(1f),
            )
        }
        BarItem(
            label = stringResource(R.string.tab_create),
            selected = false,
            icon = { AuraIcons.Create },
            onClick = onCreate,
            role = Role.Button,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * One item: a 24 dp icon over a 10 sp label. Pressing squeezes it to 90% on a spring (with a
 * light haptic tick); selecting swaps the outline icon for the filled one in a quick 120 ms
 * cross-fade and turns the label white.
 */
@Composable
internal fun BarItem(
    label: String,
    selected: Boolean,
    icon: (selected: Boolean) -> ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    role: Role = Role.Tab,
    /** Colour of the items that are not chosen (Glass uses the brighter glass grey). */
    idle: Color = Idle,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val dim by animateFloatAsState(if (dimmed) 0.4f else 1f, tween(300), label = "tabDim")
    val color by animateColorAsState(if (selected) Color.White else idle, tween(120), label = "tabColor")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxHeight()
            .graphicsLayer { alpha = dim }
            .bouncyClickable(pressedScale = 0.9f, role = role) {
                haptics.tick()
                onClick()
            }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (role == Role.Tab) this.selected = selected
            },
    ) {
        Crossfade(targetState = selected, animationSpec = tween(if (reduce) 0 else 120), label = "tabIcon") { sel ->
            Box(Modifier.size(AuraIconSize.Medium), contentAlignment = Alignment.Center) {
                Icon(icon(sel), contentDescription = null, tint = if (sel) Color.White else idle, modifier = Modifier.size(AuraIconSize.Medium))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            maxLines = 1,
            color = color,
            style = TextStyle(fontFamily = AuraFontFamily, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp),
        )
    }
}
