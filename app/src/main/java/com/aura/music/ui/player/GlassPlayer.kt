package com.aura.music.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Shape
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.components.glassSurface
import com.aura.music.ui.theme.GlassMode
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.LocalGlass

/** The Glass mini-player's corners (the Classic card keeps 8 dp). */
internal val GlassMiniCorner = 16.dp

/**
 * The clear glass card behind the Glass mini-player: live blur of the page behind it, its
 * colours kept (see GlassRecipe). The open player itself looks exactly like Classic (Phase 12B:
 * the blurred-cover background and the big control panel were removed).
 *
 * No light that follows the phone's tilt (tried in Phase 12): it kept the motion sensor running
 * whenever Glass was on screen, and every move repainted the window, which made every live
 * panel blur again: constant work and battery for a small effect.
 */
@Composable
internal fun GlassMiniCard(corner: Dp, modifier: Modifier = Modifier) {
    Box(modifier.glassSurface(RoundedCornerShape(corner), GlassTier.Live, shadow = 0.dp))
}

/** True when the player's floating buttons get their small glass shapes (Glass, not drawn solid). */
@Composable
internal fun playerGlassOn(): Boolean = LocalGlass.current.let { it.isGlass && it.mode != GlassMode.Opaque }

/**
 * Glass: a light frosted shape in the player, tinted with the cover colour + 15% white at about
 * 28% (Subtle) over the player's own background, a faint top highlight line, no outline. Darker
 * underneath only when the cover colour is very bright (so its text keeps ≥ 4.5:1).
 * Classic: nothing. Solid Glass (Reduce transparency…): [classic] if given (the Classic card colour).
 */
@Composable
internal fun Modifier.playerFrost(shape: Shape, cover: () -> Color, classic: (() -> Color)? = null): Modifier {
    val look = LocalGlass.current
    if (!look.isGlass) return this
    if (look.mode == GlassMode.Opaque && classic == null) return this
    val backgroundAt = LocalPlayerBackground.current
    // Where this shape's top edge is on the screen (0 = top, 1 = bottom): the background is
    // brightest there (the gradient darkens downwards). Read while drawing: scrolling only repaints.
    val top = remember { mutableFloatStateOf(0f) }
    return this
        .onPlaced { c ->
            val rootHeight = c.findRootCoordinates().size.height
            if (rootHeight > 0) top.floatValue = c.positionInRoot().y / rootHeight
        }
        .glassSurface(
            shape,
            GlassTier.Card,
            tint = cover,
            classic = classic,
            // Local: only when the background right behind is bright enough to need it.
            darken = { GlassRecipe.cardDarkening(cover(), backgroundAt?.invoke(top.floatValue) ?: cover(), look.intensity) },
        )
}

/** The player's background colour at a height of the screen (0 = top, 1 = bottom); provided by the player sheet. */
internal val LocalPlayerBackground = staticCompositionLocalOf<((Float) -> Color)?> { null }
