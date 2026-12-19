package com.aura.music.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** How long a palette change takes to fade in. */
const val PALETTE_FADE_MS = 300

// Material's standard colour slots, filled from our palette (only its own small parts still read these).
private fun AuraPalette.toColorScheme(): ColorScheme = darkColorScheme(
    primary = accentOnDark,
    onPrimary = bestTextOn(accentOnDark),
    primaryContainer = accent,
    onPrimaryContainer = onAccent,
    secondary = accentOnDark,
    onSecondary = bestTextOn(accentOnDark),
    background = background,
    onBackground = AuraTones.TextPrimary,
    surface = surface1,
    onSurface = AuraTones.TextPrimary,
    surfaceVariant = surface2,
    onSurfaceVariant = AuraTones.TextSecondary,
    surfaceContainer = surface2,
    surfaceContainerHigh = surface3,
    outline = outline,
    outlineVariant = outline,
    error = AuraTones.Error,
    onError = Color.Black,
)

private val AuraSelectionColors = TextSelectionColors(handleColor = Color.White, backgroundColor = Color.White.copy(alpha = 0.3f))

/**
 * The colours on screen right now. While a palette change fades in, each of these glides from
 * the old colour to the new one. There is only ever one of these objects: code that reads a
 * colour while drawing is simply re-painted during the fade, nothing is rebuilt.
 */
@Stable
class AuraColors internal constructor(
    private val live: List<State<Color>>,
    /** The two grey text levels: 70% / 50% on content (both styles); brighter on glass panels ([GlassPanelText]). */
    private val text: List<State<Color>> = listOf(mutableStateOf(AuraTones.TextSecondary), mutableStateOf(AuraTones.TextTertiary)),
) {
    val accent: Color get() = live[0].value
    val accentOnDark: Color get() = live[1].value
    val onAccent: Color get() = live[2].value
    val accentSecondary: Color get() = live[3].value
    val background: Color get() = live[4].value
    val surface1: Color get() = live[5].value
    /** Cards, dialogs and sheets. */
    val surfaceRaised: Color get() = live[6].value
    /** Text fields and raised controls. */
    val surfaceHigh: Color get() = live[7].value
    val accentLine: Color get() = live[8].value
    val accentWash: Color get() = live[9].value
    val accentDeep: Color get() = live[10].value
    val glowDeep: Color get() = live[11].value
    val homeGlow: Color get() = live[12].value
    val panelBase: Color get() = live[13].value
    val outline: Color get() = live[14].value
    val snackbar: Color get() = live[15].value
    val shimmerBase: Color get() = live[16].value
    val shimmerHighlight: Color get() = live[17].value

    val textSecondary: Color get() = text[0].value
    val textTertiary: Color get() = text[1].value

    internal companion object {
        /** The palette's colours, in the order the properties above read them. */
        fun inOrder(p: AuraPalette): List<Color> = listOf(
            p.accent, p.accentOnDark, p.onAccent, p.accentSecondary,
            p.background, p.surface1, p.surface2, p.surface3,
            p.accentLine, p.accentWash, p.accentDeep, p.glowDeep, p.homeGlow, p.panelBase,
            p.outline, p.snackbar, p.shimmerBase, p.shimmerHighlight,
        )

        /** Colours that never move (tests and previews without a theme). */
        fun still(p: AuraPalette) = AuraColors(inOrder(p).map { mutableStateOf(it) })
    }
}

private val LocalAuraColors = staticCompositionLocalOf { AuraColors.still(AuraPalettes.Aura) }
private val LocalGlassPanelColors = staticCompositionLocalOf<AuraColors?> { null }
private val LocalAuraSpacing = staticCompositionLocalOf { AuraSpacing() }

/** The chosen palette (the goal of a running fade, not the in-between colours). */
val LocalAuraPalette = compositionLocalOf { AuraPalettes.Aura }

/**
 * The app-wide look. Wrap every screen in this. A new [palette] fades in over 300 ms
 * (at once with [reduceMotion]); nothing restarts, so the music just keeps playing.
 */
@Composable
fun AuraTheme(
    palette: AuraPalette = AuraPalettes.Aura,
    reduceMotion: Boolean = false,
    /** Classic or Glass (Phase 12): every shared component reads it from [LocalGlass]. */
    glass: GlassLook = GlassLook.Classic,
    content: @Composable () -> Unit,
) {
    val fade: AnimationSpec<Color> = if (reduceMotion) snap() else tween(PALETTE_FADE_MS)
    // Always the same number of colours in the same order, so each keeps its own animation.
    val live = AuraColors.inOrder(palette).map { animateColorAsState(it, fade, label = "palette") }
    // Content text is the same in both styles (Phase 12B). Glass panels swap in brighter greys.
    val colors = remember { AuraColors(live) }
    val panelColors = remember {
        AuraColors(
            live,
            listOf(
                mutableStateOf(Color.White.copy(alpha = GlassRecipe.TEXT_SECONDARY_ALPHA)),
                mutableStateOf(Color.White.copy(alpha = GlassRecipe.TEXT_TERTIARY_ALPHA)),
            ),
        )
    }
    val scheme = remember(palette) { palette.toColorScheme() }
    CompositionLocalProvider(
        LocalAuraPalette provides palette,
        LocalGlass provides glass,
        LocalAuraColors provides colors,
        LocalGlassPanelColors provides panelColors,
        LocalAuraSpacing provides AuraSpacing(),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AuraTypography,
            shapes = AuraShapes,
        ) {
            // Default colour for all text and icons: white on our dark background. Selected text
            // and its handles are white too (Material would paint them in the accent).
            CompositionLocalProvider(
                LocalContentColor provides AuraTones.TextPrimary,
                LocalTextSelectionColors provides AuraSelectionColors,
                content = content,
            )
        }
    }
}

/** Shortcut to our theme values: `AuraTheme.colors.accent`, `AuraTheme.spacing.lg`. */
object AuraTheme {
    val colors: AuraColors
        @Composable @ReadOnlyComposable get() = LocalAuraColors.current
    val spacing: AuraSpacing
        @Composable @ReadOnlyComposable get() = LocalAuraSpacing.current
}

/**
 * Wrap the inside of a glass panel (sheet, dialog, snackbar, bar, mini-player) in this: in
 * Glass its grey text uses the brighter glass greys (84% / 74%), which stay ≥ 4.5:1 on any
 * glass ([GlassRecipe]). Classic, or Glass drawn solid: unchanged.
 */
@Composable
fun GlassPanelText(content: @Composable () -> Unit) {
    val look = LocalGlass.current
    val panel = LocalGlassPanelColors.current
    if (look.isGlass && look.mode != GlassMode.Opaque && panel != null) {
        CompositionLocalProvider(LocalAuraColors provides panel, content = content)
    } else {
        content()
    }
}
