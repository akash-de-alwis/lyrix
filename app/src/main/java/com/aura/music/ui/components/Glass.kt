package com.aura.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraColors
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.GlassLook
import com.aura.music.ui.theme.GlassMode
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.mix

// ─────────────────────────────────────────────────────────────────────────────
// The Glass style's building blocks (Phase 12B).
//
// THE PRINCIPLE: glass is only for layers that float above content. Content (pages,
// rows, tiles, cards in lists, buttons, fields, the player's layout) looks exactly like
// Classic in both styles. Glass panels: the bottom bar and mini-player, top bars while
// content scrolls under them, sheets, dialogs, menus, snackbars, the error card, and the
// player's small floating buttons and its cards (Lyrics, Up next, About the artist).
//
// Live blur is spent only where content really moves behind a panel: the bottom bar, the
// mini-player and top bars (at most three on screen).
// ─────────────────────────────────────────────────────────────────────────────

/**
 * What live glass panels blur: the recorded content behind them. The app frame
 * provides it for the bottom bar and the mini-player; a page with a glass top bar provides
 * its own for that bar.
 */
val LocalGlassSource = staticCompositionLocalOf<GlassBackdrop?> { null }

/** How a glass panel gets its frosting. */
enum class GlassTier {
    /** Real live blur of [LocalGlassSource] (bars, mini-player, top bars). */
    Live,

    /** The player's frosted cards and small floating buttons: the cover colour + 15% white, see-through, over a smooth background. */
    Card,

    /** Floats over sharp content without blur (the snackbar, the error card). */
    Floating,

    /** A sheet or dialog in its own window: over the system's window blur, or solid without it. */
    Window,
}

/** How strongly a no-blur panel of this [tier] covers what is behind it right now (0–1). */
fun GlassLook.tintAlpha(tier: GlassTier, windowBlur: Boolean = true): Float = when {
    mode == GlassMode.Off -> 0f
    mode == GlassMode.Opaque -> GlassRecipe.OPAQUE_ALPHA
    tier == GlassTier.Window -> GlassRecipe.sheetTintAlpha(intensity, windowBlur && mode == GlassMode.Blur)
    tier == GlassTier.Card -> GlassRecipe.cardAlpha(intensity)
    else -> GlassRecipe.TRANSLUCENT_ALPHA
}

/** The tint of panels that cannot show a blur (read while drawing, so a palette change only repaints). */
fun AuraColors.glassTint(): Color = GlassRecipe.panelTint(background, accent)

/**
 * Marks [state]'s content as what live glass panels blur. Does nothing in Classic or
 * when this phone draws Glass without blur (then nothing is recorded at all).
 *
 * The page background is painted underneath the content INSIDE the recording: a blur of
 * content on a see-through background is itself mostly see-through, and the sharp page
 * under a panel would show straight through it.
 */
@Composable
fun Modifier.glassSource(state: GlassBackdrop): Modifier {
    val look = LocalGlass.current
    if (!look.blurs) return this
    val colors = AuraTheme.colors
    return this.recordBackdrop(state) { drawRect(colors.background) }
}

/**
 * A pane of glass for a floating layer: the frosting for its [tier], a faint highlight line
 * on the top edge and (for floating tiers) a very soft shadow. No outline. Classic: nothing.
 *
 * @param tint Card: the cover colour (mixed with 15% white); Window: the sheet's colour.
 * @param classic Card: the colour drawn instead when Glass is solid (Reduce transparency…), i.e. Classic's.
 * @param darken Card: extra black under the frost, only when the backdrop is very bright.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape,
    tier: GlassTier = GlassTier.Card,
    shadow: Dp = if (tier == GlassTier.Card) 0.dp else 16.dp,
    tint: (() -> Color)? = null,
    classic: (() -> Color)? = null,
    darken: (() -> Float)? = null,
    highlight: Boolean = true,
    source: GlassBackdrop? = LocalGlassSource.current,
): Modifier {
    val look = LocalGlass.current
    if (!look.isGlass) return this
    val colors = AuraTheme.colors
    val live = tier == GlassTier.Live && look.blurs && source != null
    val windowBlur = LocalWindowBlur.current
    val alpha = look.tintAlpha(tier, windowBlur)
    val intensity = look.intensity
    val solid = look.mode == GlassMode.Opaque
    return this
        .then(
            if (shadow > 0.dp) {
                Modifier.dropShadow(shape) {
                    radius = shadow.toPx()
                    offset = Offset(0f, 3.dp.toPx())
                    color = Color.Black
                    this.alpha = GlassRecipe.SHADOW_ALPHA
                }
            } else {
                Modifier
            },
        )
        .clip(shape)
        .then(if (live) Modifier.liveBlur(source!!, look.blurRadius, intensity) { colors.background } else Modifier)
        .drawBehind {
            when {
                live -> Unit // the frost is inside the blur (see GlassBlur.kt)
                tier == GlassTier.Card -> {
                    if (solid && classic != null) {
                        drawRect(classic())
                    } else {
                        drawRect(mix(tint?.invoke() ?: colors.accent, Color.White, GlassRecipe.CARD_WHITE), alpha = alpha)
                        // Only over a very bright cover colour: just enough black for the text (see GlassRecipe.cardDarkening).
                        darken?.invoke()?.takeIf { it > 0f }?.let { drawRect(Color.Black, alpha = it) }
                    }
                }
                else -> drawRect(tint?.invoke() ?: colors.glassTint(), alpha = alpha)
            }
            if (highlight) drawGlassHighlight()
        }
}

/**
 * Content surfaces (rows, cards in lists, fields, buttons) look the same in both styles: clip +
 * solid [classic] colour. Only the floating error card ([GlassTier.Floating]) turns to glass.
 */
@Composable
fun Modifier.auraSurface(
    shape: Shape,
    classic: Color,
    tier: GlassTier = GlassTier.Card,
): Modifier = if (LocalGlass.current.isGlass && tier == GlassTier.Floating) {
    glassSurface(GlassCardShape, tier)
} else {
    clip(shape).background(classic)
}

/** The faint highlight line along the top edge (0.5 dp; the panel's clip rounds its ends). */
fun DrawScope.drawGlassHighlight(strength: Float = 1f) {
    drawRect(Color.White, size = Size(size.width, 0.5.dp.toPx().coerceAtLeast(1f)), alpha = GlassRecipe.HIGHLIGHT_ALPHA * strength)
}

/** Large glass corners (sheets, cards). */
val GlassCardShape = RoundedCornerShape(24.dp)

/** A full page's background: the palette's colour, in both styles (Glass content looks like Classic). */
@Composable
fun Modifier.pageBackground(): Modifier {
    val colors = AuraTheme.colors
    return drawBehind { drawRect(colors.background) }
}

/** The app frame's background: the palette's colour in both styles. */
@Suppress("UNUSED_PARAMETER")
fun DrawScope.drawFrameBackground(colors: AuraColors, look: GlassLook) {
    drawRect(colors.background)
}

