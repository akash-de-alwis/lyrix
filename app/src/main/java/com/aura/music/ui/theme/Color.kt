package com.aura.music.ui.theme

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────────────────────
// Colours that are the same in every palette. Everything that changes with the
// palette (accent, backgrounds, glows) is in Palettes.kt; screens read those from
// AuraTheme.colors.
// ─────────────────────────────────────────────────────────────────────────────
object AuraTones {
    // Text: white at 100 / 70 / 50 percent.
    val TextPrimary = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.70f)
    val TextTertiary = Color.White.copy(alpha = 0.50f)

    /** Soft red for error text and outlines on the dark background. */
    val Error = Color(0xFFFF6B6B)

    /** Solid red behind white text (Delete buttons): ≥ 4.5:1 with white. */
    val Destructive = Color(0xFFD23B47)

    /** The dim layer behind every dialog and sheet. */
    val Scrim = Color.Black.copy(alpha = 0.6f)

    /** Near-black for icons on white buttons and light badges. */
    val Ink = Color(0xFF0E0E12)
}

/** The built-in collection covers: two shades of one colour each. (Liked Songs uses the palette's accent.) */
object CollectionCoverColors {
    val History = Color(0xFF1F3B57) to Color(0xFF0F766E)
    val Downloads = Color(0xFF0F766E) to Color(0xFF0B3B4F)
}

// Colour pairs for placeholder artwork. Each item picks one pair based on its name,
// so the same song always gets the same colours. Deep and calm (no purple → pink).
val ArtworkGradients: List<Pair<Color, Color>> = listOf(
    Color(0xFF3B3486) to Color(0xFF15132E), // indigo
    Color(0xFF8A3B32) to Color(0xFF2A1210), // brick
    Color(0xFF0F6B5E) to Color(0xFF0A2522), // teal
    Color(0xFF1F4E8C) to Color(0xFF0D1B33), // ocean
    Color(0xFF7A5A12) to Color(0xFF261C07), // amber
    Color(0xFF6B2D5C) to Color(0xFF220F1E), // plum
    Color(0xFF2E6B2F) to Color(0xFF0E220F), // forest
    Color(0xFF4A4F5A) to Color(0xFF16181C), // slate
    Color(0xFF8C4A1F) to Color(0xFF2B160A), // rust
    Color(0xFF225F78) to Color(0xFF0B1F28), // petrol
)
