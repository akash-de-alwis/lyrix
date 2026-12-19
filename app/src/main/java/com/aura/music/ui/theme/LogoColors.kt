package com.aura.music.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** The two colours of the LYRIX logo: [a] = piece A (left block + top bar), [b] = piece B. */
@Immutable
data class LogoColors(val a: Color, val b: Color) {
    companion object {
        /** The owner's original off-white. The default palette uses it for both pieces. */
        val OffWhite = Color(0xFFF2F2F2)

        /** The owner's original icon background (near-black). */
        val IconBlack = Color(0xFF050503)

        /** A piece must stand out at least this much from what it sits on. */
        const val MIN_CONTRAST = 3f

        val Original = LogoColors(OffWhite, OffWhite)

        /**
         * The logo's colours for [palette] on [background] (in the app: the page behind it; on the
         * launcher: the palette's own background).
         *
         * - The default palette (id "aura", shown as LYRIX) keeps the original off-white for both pieces.
         * - Piece A = the palette's TRUE accent, piece B = its TRUE secondary colour, each only when it
         *   reaches 3:1 against the background. Otherwise that piece uses the lighter accent tint
         *   (accentOnDark), e.g. Cobalt's dark blue becomes its light blue.
         * - Material You works the same way: its accent is the wallpaper's primary colour and its
         *   secondary the wallpaper's tertiary colour.
         */
        fun forPalette(palette: AuraPalette, background: Color = palette.background): LogoColors {
            if (palette.id == AuraPalettes.Aura.id) return Original
            val tint = palette.accentOnDark
            val a = if (contrastBetween(palette.accent, background) >= MIN_CONTRAST) palette.accent else tint
            val b = if (contrastBetween(palette.accentSecondary, background) >= MIN_CONTRAST) palette.accentSecondary else tint
            return LogoColors(a, b)
        }
    }
}
