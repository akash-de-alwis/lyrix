package com.aura.music.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * One colour palette (Settings → Look and feel). Text is always white at 100 / 70 / 50 percent;
 * a palette only changes the accent, the glows and the dark backgrounds.
 *
 * The first block is the palette itself. The second block follows from it automatically;
 * only the default palette sets those by hand, so it looks exactly as it always did.
 */
@Immutable
data class AuraPalette(
    val id: String,
    val name: String,
    /** Fills: primary buttons, switches, selected tiles. */
    val accent: Color,
    /** A lighter tint of the accent for text, icons and thin lines on the dark backgrounds. */
    val accentOnDark: Color = accent,
    /** Text and icons on top of an accent fill: black or white, whichever is easier to read. */
    val onAccent: Color = bestTextOn(accent),
    /** Glows, gradients and highlights. */
    val accentSecondary: Color,
    val background: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,

    /** Progress bars and slider lines: the accent, or its lighter tint if the accent is too dark to see. */
    val accentLine: Color = if (contrastBetween(accent, surface2) >= 3f) accent else accentOnDark,
    /** The accent held dark enough for WHITE words and icons on top (page washes, the Liked cover). */
    val accentWash: Color = darkenedForWhite(accent, WASH_CONTRAST),
    /** The deep end of accent gradients. */
    val accentDeep: Color = mix(accentWash, Color.Black, 0.55f),
    /** The colour that flashes over the cover when slowed + reverb turns on. */
    val glowDeep: Color = accent,
    /** The faint light at the top of Home (already see-through). */
    val homeGlow: Color = accentSecondary.copy(alpha = 0.13f),
    /** What the Sound effects glass panel is built on. */
    val panelBase: Color = background,
) {
    val surfaces: List<Color> get() = listOf(background, surface1, surface2, surface3)

    // Small steps off the surfaces (for the default palette: exactly the old #333333, #2E2E2E, #171717).
    val outline: Color get() = mix(surface3, Color.White, 9f / 213f)
    val snackbar: Color get() = mix(surface3, Color.White, 4f / 213f)
    val shimmerBase: Color get() = mix(surface1, surface2, 5f / 12f)
    val shimmerHighlight: Color get() = surface3

    /** "Pure black background": for OLED screens, where black pixels are switched off. */
    fun pureBlack(): AuraPalette = copy(background = Color.Black, surface1 = Color(0xFF0A0A0A), panelBase = Color.Black)

    private companion object {
        /** What white on the default violet gives (3.7:1), so that palette is left as it is. */
        const val WASH_CONTRAST = 3.69f
    }
}

/** Every palette the owner can choose. */
object AuraPalettes {
    /** The default. These are the colours the app had before palettes existed: do not change them. */
    val Aura = AuraPalette(
        id = "aura",
        name = "LYRIX",
        accent = Color(0xFF8D6BFF),
        onAccent = Color.White, // black would measure higher, but white is how the app has always looked
        accentSecondary = Color(0xFFE25CFF),
        background = Color(0xFF0A0A0A),
        surface1 = Color(0xFF121212),
        surface2 = Color(0xFF1E1E1E),
        surface3 = Color(0xFF2A2A2A),
        accentDeep = Color(0xFF3B2A8C),
        glowDeep = Color(0xFF6A47FF),
        homeGlow = Color.White.copy(alpha = 0.07f),
        panelBase = Color(0xFF0B0B10),
    )

    private val Emerald = AuraPalette(
        id = "emerald",
        name = "Emerald",
        accent = Color(0xFF1DB954),
        accentSecondary = Color(0xFFB9F6CA),
        background = Color(0xFF0E0E0E),
        surface1 = Color(0xFF191414),
        surface2 = Color(0xFF231D1D),
        surface3 = Color(0xFF2E2727),
    )

    private val Crimson = AuraPalette(
        id = "crimson",
        name = "Crimson",
        accent = Color(0xFFE50914),
        accentOnDark = Color(0xFFFF555C),
        accentSecondary = Color(0xFFFF8A80),
        background = Color(0xFF080808),
        surface1 = Color(0xFF141414),
        surface2 = Color(0xFF1F1F1F),
        surface3 = Color(0xFF2A2A2A),
    )

    private val Cobalt = AuraPalette(
        id = "cobalt",
        name = "Cobalt",
        accent = Color(0xFF1428A0),
        accentOnDark = Color(0xFF6F8BFF),
        accentSecondary = Color.White,
        background = Color(0xFF05060F),
        surface1 = Color(0xFF0E1022),
        surface2 = Color(0xFF171A31),
        surface3 = Color(0xFF212540),
    )

    private val NeonPop = AuraPalette(
        id = "neon_pop",
        name = "Neon Pop",
        accent = Color(0xFFEC1F52),
        accentOnDark = Color(0xFFFF5C82),
        accentSecondary = Color(0xFF69C7D0),
        background = Color.Black,
        surface1 = Color(0xFF121212),
        surface2 = Color(0xFF1E1E1E),
        surface3 = Color(0xFF2A2A2A),
    )

    private val Sunset = AuraPalette(
        id = "sunset",
        name = "Sunset",
        accent = Color(0xFFFF7A18),
        accentSecondary = Color(0xFFFF3D81),
        background = Color(0xFF120A08),
        surface1 = Color(0xFF1E1210),
        surface2 = Color(0xFF2A1B18),
        surface3 = Color(0xFF362521),
    )

    private val Ocean = AuraPalette(
        id = "ocean",
        name = "Ocean",
        accent = Color(0xFF1FB6D5),
        accentSecondary = Color(0xFF3DDC97),
        background = Color(0xFF07131B),
        surface1 = Color(0xFF0E2230),
        surface2 = Color(0xFF122938),
        surface3 = Color(0xFF152F3E),
    )

    private val Amber = AuraPalette(
        id = "amber",
        name = "Amber",
        accent = Color(0xFFFFB300),
        accentSecondary = Color(0xFFFFD54F),
        background = Color(0xFF0F0C05),
        surface1 = Color(0xFF1C1708),
        surface2 = Color(0xFF27200E),
        surface3 = Color(0xFF322A15),
    )

    private val Rose = AuraPalette(
        id = "rose",
        name = "Rose",
        accent = Color(0xFFF472B6),
        accentSecondary = Color(0xFFFBCFE8),
        background = Color(0xFF12080D),
        surface1 = Color(0xFF1F1118),
        surface2 = Color(0xFF2B1922),
        surface3 = Color(0xFF37222D),
    )

    /** The nine fixed palettes, in the order they are shown. Material You comes after them. */
    val fixed: List<AuraPalette> = listOf(Aura, Emerald, Crimson, Cobalt, NeonPop, Sunset, Ocean, Amber, Rose)

    const val MATERIAL_YOU = "material_you"

    /** Everything this phone can show: Material You needs Android 12 or newer. */
    fun available(context: Context): List<AuraPalette> = fixed + listOfNotNull(materialYou(context))

    /** The palette with this id (the default one if it is unknown or this phone can't show it). */
    fun byId(id: String, context: Context): AuraPalette =
        (if (id == MATERIAL_YOU) materialYou(context) else fixed.firstOrNull { it.id == id }) ?: Aura

    private fun materialYou(context: Context): AuraPalette? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val scheme = dynamicDarkColorScheme(context)
        return fromWallpaper(
            accent = scheme.primary,
            secondary = scheme.tertiary,
            background = scheme.background,
            surface1 = scheme.surfaceContainerLow,
            surface2 = scheme.surfaceContainer,
            surface3 = scheme.surfaceContainerHigh,
        )
    }

    /** Wallpaper colours can be anything, so they are nudged until all text on them is readable. */
    internal fun fromWallpaper(accent: Color, secondary: Color, background: Color, surface1: Color, surface2: Color, surface3: Color): AuraPalette {
        fun safe(surface: Color): Color {
            var c = surface
            while (contrastBetween(AuraTones.TextTertiary.compositeOver(c), c) < 4.75f) c = mix(c, Color.Black, 0.06f)
            return c
        }
        val top = safe(surface3)
        var onDark = accent
        while (contrastBetween(onDark, top) < 4.6f) onDark = mix(onDark, Color.White, 0.06f)
        return AuraPalette(
            id = MATERIAL_YOU,
            name = "Material You",
            accent = accent,
            accentOnDark = onDark,
            accentSecondary = secondary,
            background = safe(background),
            surface1 = safe(surface1),
            surface2 = safe(surface2),
            surface3 = top,
        )
    }
}

// ─────────────────────────── colour maths ───────────────────────────

/** How far apart two solid colours are in brightness (WCAG contrast ratio, 1 to 21). */
fun contrastBetween(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** Black or white, whichever is easier to read on [fill]. */
fun bestTextOn(fill: Color): Color =
    if (contrastBetween(Color.White, fill) >= contrastBetween(Color.Black, fill)) Color.White else Color.Black

/** [color], darkened just enough for white text on it to reach [contrast]. */
fun darkenedForWhite(color: Color, contrast: Float): Color {
    var c = color
    while (contrastBetween(Color.White, c) < contrast) c = mix(c, Color.Black, 0.03f)
    return c
}

/** A plain blend of two solid colours ([t] = how much of [b]). */
fun mix(a: Color, b: Color, t: Float): Color =
    Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)
