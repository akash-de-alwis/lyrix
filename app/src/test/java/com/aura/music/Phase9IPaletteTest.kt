package com.aura.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.aura.music.domain.model.AppSettings
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.hslToArgb
import com.aura.music.ui.settings.withDefaultLook
import com.aura.music.ui.theme.AuraPalette
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.contrastBetween
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every palette must stay readable (WCAG contrast), and the default one must never change. */
class Phase9IPaletteTest {

    /** Material You with wallpapers of every hue, from grey to loud, at the tones Android uses. */
    private val wallpapers: List<AuraPalette> = (0 until 360 step 30).flatMap { hue ->
        listOf(0f, 0.4f, 1f).map { saturation ->
            fun tone(l: Float) = Color(hslToArgb(floatArrayOf(hue.toFloat(), saturation, l)))
            AuraPalettes.fromWallpaper(tone(0.8f), tone(0.75f), tone(0.06f), tone(0.09f), tone(0.12f), tone(0.17f))
        }
    }
    private val everyPalette = (AuraPalettes.fixed + wallpapers).flatMap { listOf(it, it.pureBlack()) }

    private fun check(palette: AuraPalette, what: String, a: Color, b: Color, min: Float, failures: MutableList<String>) {
        val c = contrastBetween(a, b)
        if (c < min) failures += "${palette.name}: $what is ${"%.2f".format(c)}, needs $min"
    }

    @Test
    fun textIsReadableOnEverySurface() {
        val failures = mutableListOf<String>()
        for (p in everyPalette) for ((i, s) in (p.surfaces + p.snackbar).withIndex()) {
            check(p, "white on surface $i", AuraTones.TextPrimary, s, 4.5f, failures)
            check(p, "white 70% on surface $i", AuraTones.TextSecondary.compositeOver(s), s, 4.5f, failures)
            check(p, "white 50% on surface $i", AuraTones.TextTertiary.compositeOver(s), s, 4.5f, failures)
            check(p, "error text on surface $i", AuraTones.Error, s, 4.5f, failures)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun accentTextAndIconsAreReadableOnEverySurface() {
        val failures = mutableListOf<String>()
        for (p in everyPalette) for ((i, s) in p.surfaces.withIndex()) {
            // The default palette's accent words only appear on the page, cards and dialogs
            // (surfaces 0-2); on the lightest surface it is icons only.
            val min = if (p.id == AuraPalettes.Aura.id && i == 3) 3f else 4.5f
            check(p, "accentOnDark on surface $i", p.accentOnDark, s, min, failures)
            if (i < 3) check(p, "accentLine on surface $i", p.accentLine, s, 3f, failures)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun textOnAccentFillsIsReadable() {
        val failures = mutableListOf<String>()
        for (p in everyPalette) {
            // The one exception: the default palette keeps its white-on-violet buttons (3.7:1), because
            // the owner asked for it to look exactly as before. Every other palette meets 4.5:1.
            val min = if (p.id == AuraPalettes.Aura.id) 3.69f else 4.5f
            check(p, "onAccent on accent", p.onAccent, p.accent, min, failures)
            check(p, "white on accentWash", Color.White, p.accentWash, 3.69f, failures)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun playerInPaletteColoursIsReadable() {
        val failures = mutableListOf<String>()
        for (p in everyPalette) {
            val player = PlayerColors.fromPalette(p.accent)
            check(p, "white on player top", Color.White, player.top, 4.5f, failures)
            check(p, "white on lyrics card", Color.White, player.lyricsCard, 4.5f, failures)
            check(p, "white on mini-player", Color.White, player.mini, 7.5f, failures)
            check(p, "text on the Slowed chip", player.onAccent, player.accent, 4.5f, failures)
            // A cover with no colour of its own: the chip uses the palette's accent.
            val fallback = PlayerColors.fallbackFor("song").copy(fallbackAccent = p.accent)
            check(p, "text on the fallback chip", fallback.onAccent, fallback.accent, 4.5f, failures)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun coverColoursIgnoreThePalette() {
        val cover = PlayerColors.fromArgb(0xFF2E8B57.toInt(), 0xFF123524.toInt())
        for (p in AuraPalettes.fixed) {
            val shown = cover.copy(fallbackAccent = p.accent)
            assertEquals(cover.accent, shown.accent)
            assertEquals(cover.mini, shown.mini)
            assertEquals(Color.White, shown.onAccent)
        }
    }

    @Test
    fun defaultPaletteIsExactlyTheOldLook() {
        val p = AuraPalettes.Aura
        assertEquals(Color(0xFF8D6BFF), p.accent)
        for (same in listOf(p.accentOnDark, p.accentLine, p.accentWash)) assertEquals(p.accent, same)
        assertEquals(Color.White, p.onAccent)
        assertEquals(listOf(0xFF0A0A0A, 0xFF121212, 0xFF1E1E1E, 0xFF2A2A2A).map { Color(it) }, p.surfaces)
        assertEquals(listOf(0xFF333333, 0xFF2E2E2E, 0xFF171717, 0xFF2A2A2A).map { Color(it) }, listOf(p.outline, p.snackbar, p.shimmerBase, p.shimmerHighlight))
        // The player's fallback chip keeps its white words.
        assertEquals(Color.White, PlayerColors.fallbackFor("song").onAccent)
    }

    @Test
    fun pureBlackAndReset() {
        for (p in AuraPalettes.fixed) {
            assertEquals(Color.Black, p.pureBlack().background)
            assertEquals(Color(0xFF0A0A0A), p.pureBlack().surface1)
            assertEquals(p.accent, p.pureBlack().accent)
        }
        val changed = AppSettings(paletteId = "ocean", pureBlack = true, paletteInPlayer = true, reduceAnimations = true, crossfadeSeconds = 5)
        assertEquals(AppSettings(reduceAnimations = true, crossfadeSeconds = 5), changed.withDefaultLook())
    }

    @Test
    fun idsAreUniqueAndAuraComesFirst() {
        assertEquals(AppSettings.DEFAULT_PALETTE, AuraPalettes.fixed.first().id)
        assertEquals(9, AuraPalettes.fixed.map { it.id }.toSet().size)
        assertFalse(AuraPalettes.fixed.any { it.id == AuraPalettes.MATERIAL_YOU })
    }
}
