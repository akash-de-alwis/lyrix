package com.aura.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.argbToHsl
import com.aura.music.ui.player.liftedAgainst
import com.aura.music.ui.player.hslToArgb
import com.aura.music.ui.theme.AuraPalettes
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9F: the floating mini-player card's colour must keep its words readable for any cover. */
class Phase9FMiniPlayerTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    /** Every hue, from grey to neon, from almost black to almost white. */
    private val covers: List<Int> = buildList {
        for (hue in 0 until 360 step 10) {
            for (sat in listOf(0f, 0.3f, 0.7f, 1f)) {
                for (light in listOf(0.02f, 0.2f, 0.5f, 0.8f, 0.98f)) add(hslToArgb(floatArrayOf(hue.toFloat(), sat, light)))
            }
        }
    }

    @Test
    fun titleAndArtistAreReadableOnEveryCover() {
        for (argb in covers) {
            val card = PlayerColors.fromArgb(argb, argb).mini
            // Bold white title: well above the 4.5:1 rule for normal text.
            val title = contrast(Color.White, card)
            assertTrue("title on ${Integer.toHexString(argb)} → ${Integer.toHexString(card.toArgb())}: $title", title >= 7f)
            // Grey artist line (white at 70% over the card): still at least 4.5:1.
            val artist = contrast(Color.White.copy(alpha = 0.7f).compositeOver(card), card)
            assertTrue("artist on ${Integer.toHexString(argb)}: $artist", artist >= 4.5f)
        }
    }

    @Test
    fun cardStandsOutFromTheBlackPageEvenForBlackCovers() {
        // Black, grey and white covers give a grey card: it must be clearly lighter than the page.
        for (light in listOf(0f, 0.02f, 0.2f, 0.5f, 0.98f, 1f)) {
            val grey = hslToArgb(floatArrayOf(0f, 0f, light))
            val card = PlayerColors.fromArgb(grey, grey).mini
            assertTrue("grey $light → ${Integer.toHexString(card.toArgb())}", contrast(card, AuraPalettes.Aura.background) >= 1.5f)
        }
        // Coloured cards stand out by their colour: never darker than a deep shade of it.
        for (argb in covers) {
            val hsl = argbToHsl(PlayerColors.fromArgb(argb, argb).mini.toArgb())
            assertTrue("${Integer.toHexString(argb)} → lightness ${hsl[2]}", hsl[2] >= 0.15f)
        }
    }

    @Test
    fun likedHeartShowsOnTheCard() {
        for (argb in covers) {
            for (colors in listOf(PlayerColors.fromArgb(argb, argb), PlayerColors.fromArgb(argb, argb).copy(accentFrom = null))) {
                val heart = colors.accent.liftedAgainst(colors.mini)
                assertTrue("${Integer.toHexString(argb)}: ${contrast(heart, colors.mini)}", contrast(heart, colors.mini) >= 3f)
            }
        }
    }
}
