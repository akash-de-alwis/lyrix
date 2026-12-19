package com.aura.music

import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.player.argbToHsl
import com.aura.music.ui.player.hslToArgb
import com.aura.music.ui.theme.AuraPalette
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.GlassLimit
import com.aura.music.ui.theme.GlassLook
import com.aura.music.ui.theme.GlassMode
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.contrastBetween
import com.aura.music.ui.theme.mix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 12 / 12B: the Glass style must keep every text readable (≥ 4.5:1) whatever shows through
 * the glass: white and yellow covers, loud colours, dark pages; in every palette, with pure
 * black, at every intensity, and in every fallback (Android 11, Reduce transparency).
 *
 * A blur of a solid area is that same colour, so testing solid backdrops covers the worst
 * case of a real blurred picture (its brightest area under the text).
 */
class Phase12GlassTest {

    private val wallpapers: List<AuraPalette> = (0 until 360 step 30).flatMap { hue ->
        listOf(0f, 0.4f, 1f).map { saturation ->
            fun tone(l: Float) = Color(hslToArgb(floatArrayOf(hue.toFloat(), saturation, l)))
            AuraPalettes.fromWallpaper(tone(0.8f), tone(0.75f), tone(0.06f), tone(0.09f), tone(0.12f), tone(0.17f))
        }
    }
    private val everyPalette = (AuraPalettes.fixed + wallpapers).flatMap { listOf(it, it.pureBlack()) }

    /** Very bright, very colourful and very dark things that can sit behind glass. */
    private val backdrops: List<Pair<String, Color>> = listOf(
        "white" to Color.White,
        "light grey" to Color(0xFFD8D8D8),
        "yellow" to Color(0xFFFFEB3B),
        "pure yellow" to Color(0xFFFFFF00),
        "cyan" to Color(0xFF00FFFF),
        "lime" to Color(0xFF76FF03),
        "pure green" to Color(0xFF00FF00),
        "orange" to Color(0xFFFF9800),
        "pink" to Color(0xFFFF4FD8),
        "red" to Color(0xFFFF1744),
        "blue" to Color(0xFF2962FF),
        "violet" to Color(0xFF8D6BFF),
        "mid grey" to Color(0xFF808080),
        "dark" to Color(0xFF1E1E1E),
        "black" to Color.Black,
    )

    /** Text on sheets, dialogs, snackbars: white and the two glass greys. */
    private val panelTexts = listOf(
        "white" to AuraTones.TextPrimary,
        "secondary grey" to Color.White.copy(alpha = GlassRecipe.TEXT_SECONDARY_ALPHA),
        "tertiary grey" to Color.White.copy(alpha = GlassRecipe.TEXT_TERTIARY_ALPHA),
    )

    /** Text on the live bars and the mini-player: white and the glass grey (they use no third level). */
    private val liveTexts = panelTexts.take(2)

    private fun checkText(where: String, surface: Color, failures: MutableList<String>, texts: List<Pair<String, Color>> = panelTexts) {
        for ((name, text) in texts) {
            val c = contrastBetween(text.compositeOver(surface), surface)
            if (c < 4.5f) failures += "$where: $name text is ${"%.2f".format(c)}"
        }
    }

    /** Covers as the player really colours them (every hue, dull to vivid, darkest to brightest allowed). */
    private val coverColors: List<Color> = (0 until 360 step 20).flatMap { hue ->
        listOf(0f, 0.5f, 1f).flatMap { sat ->
            listOf(0.1f, 0.5f, 0.95f).map { l ->
                PlayerColors.fromArgb(hslToArgb(floatArrayOf(hue.toFloat(), sat, l)), hslToArgb(floatArrayOf(hue.toFloat(), sat, l * 0.5f))).top
            }
        }
    }

    @Test
    fun liveGlassBarsStayReadableOverAnything() {
        // Bottom bar, mini-player and top bars blur whatever scrolls under them. Android 13+
        // darkens only the bright spots (per pixel); Android 12 scales the whole blur.
        val failures = mutableListOf<String>()
        val under = backdrops + everyPalette.map { "${it.name} page" to it.background }
        for (i in GlassIntensity.entries) for ((bName, b) in under) for (perPixel in listOf(true, false)) {
            val panel = GlassRecipe.livePanel(b, i, perPixel)
            checkText("$i live (perPixel=$perPixel) over $bName", panel, failures, liveTexts)
            // The chosen tab's brighter capsule under its white label.
            val chosen = GlassRecipe.over(Color.White, GlassRecipe.SELECTED_CAPSULE_ALPHA, panel)
            val c = contrastBetween(Color.White, chosen)
            if (c < 4.5f) failures += "$i chosen tab over $bName: white is ${"%.2f".format(c)}"
        }
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun liveGlassKeepsColoursRichAndNeverGrey() {
        // The new recipe: no global grey/black tint. Darker colours come out a little LIGHTER
        // (the frost) with their hue and at least their saturation; only very bright ones are darkened.
        for (i in GlassIntensity.entries) {
            for (c in listOf(Color(0xFF8E1B1B), Color(0xFF1B3F8E), Color(0xFF145A32), Color(0xFF4A148C), Color(0xFF7A3B00))) {
                val panel = GlassRecipe.livePanel(c, i)
                assertTrue("$i ${c.toHsl()} → ${panel.toHsl()} must not get darker", panel.luminance() >= c.luminance())
                assertTrue("$i saturation of $c kept", panel.toHsl()[1] >= c.toHsl()[1] * 0.8f)
                assertEquals("$i hue of $c kept", c.toHsl()[0], panel.toHsl()[0], 6f)
            }
            // A near-black page stays near-black: the bar never turns into a grey slab.
            val page = GlassRecipe.livePanel(Color(0xFF121212), i)
            assertTrue("$i over #121212 stays dark (${page.luminance()})", page.luminance() < 0.03f)
            // White is darkened only as far as needed (to the brightness limit, not to black).
            val white = GlassRecipe.livePanel(Color.White, i)
            assertEquals(GlassRecipe.LIVE_MAX_LUMINANCE, white.luminanceApprox(), 0.01f)
        }
    }

    @Test
    fun fallbacksStayReadableOverAnything() {
        // No blur: Android 11 and lower, snackbars and the error card (translucent), and
        // Reduce transparency / battery saver (opaque).
        val failures = mutableListOf<String>()
        for (p in everyPalette) for ((bName, b) in backdrops) {
            val tint = GlassRecipe.panelTint(p.background, p.accent)
            checkText("${p.name} translucent over $bName", GlassRecipe.over(tint, GlassRecipe.TRANSLUCENT_ALPHA, b), failures)
            checkText("${p.name} opaque over $bName", GlassRecipe.over(tint, GlassRecipe.OPAQUE_ALPHA, b), failures)
        }
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun panelTintIsTintedNotGrey() {
        // Glass panels take the palette's own colour, never flat grey (except the neutral default palette).
        for (p in AuraPalettes.fixed.filter { it.id != AuraPalettes.Aura.id }) {
            val t = GlassRecipe.panelTint(p.background, p.accent)
            assertTrue("${p.name} tint ${t.toHsl()} has colour", t.toHsl()[1] > 0.05f)
        }
    }

    @Test
    fun sheetsAndDialogsStayReadableOverAnything() {
        // Their own window: the app behind is dimmed by the scrim and (Android 12+) blurred.
        val failures = mutableListOf<String>()
        for (p in everyPalette) for (i in GlassIntensity.entries) for ((bName, b) in backdrops) {
            val tint = GlassRecipe.panelTint(p.background, p.accent)
            for (windowBlur in listOf(true, false)) {
                val behind = GlassRecipe.over(Color.Black, GlassRecipe.scrimAlpha(windowBlur), b)
                val panel = GlassRecipe.over(tint, GlassRecipe.sheetTintAlpha(i, windowBlur), behind)
                checkText("${p.name} $i sheet (blur=$windowBlur) over $bName", panel, failures)
            }
        }
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun soundEffectsPanelStaysReadable() {
        // The Sound effects panel is tinted with the cover's accent instead of the palette's.
        val failures = mutableListOf<String>()
        for (p in everyPalette.take(20)) for (cover in coverColors) for (i in GlassIntensity.entries) for ((bName, b) in backdrops) {
            val accent = PlayerColors(top = cover, bottom = cover).accent
            val tint = mix(p.panelBase, accent, 0.22f)
            val behind = GlassRecipe.over(Color.Black, GlassRecipe.scrimAlpha(true), b)
            val panel = GlassRecipe.over(tint, GlassRecipe.sheetTintAlpha(i, true), behind)
            checkText("${p.name} $i effects panel (accent ${accent.toHsl().toList()}) over $bName", panel, failures, liveTexts)
        }
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun playerCardsStayReadableWithLocalDarkening() {
        // Lyrics, Up next, About the artist: cover colour + 15% white at ~28% over the player's
        // background (whose brightest point is the cover colour itself). Darkened only when needed.
        val failures = mutableListOf<String>()
        var darkened = 0
        var darkOverDarkPage = 0
        for (i in GlassIntensity.entries) for (cover in coverColors + PlayerColors.fromPalette(Color(0xFFFFC107)).top) {
            for (behind in listOf(cover, Color(0xFF121212), mix(cover, Color(0xFF121212), 0.5f))) {
                val d = GlassRecipe.cardDarkening(cover, behind, i)
                if (d > 0f) darkened++
                val card = GlassRecipe.frostedCard(cover, behind, i, d)
                for (a in GlassRecipe.CARD_TEXT_ALPHAS) {
                    val c = contrastBetween(Color.White.copy(alpha = a).compositeOver(card), card)
                    if (c < 4.5f) failures += "$i card cover ${cover.toHsl().toList()}: ${(a * 100).toInt()}% text ${"%.2f".format(c)}"
                }
            }
            // It is local, not a global tint: over a dark part of the background only bright covers
            // (yellows, limes, cyans: luminance above 0.1) need any, for the small 55% grey label.
            if (GlassRecipe.cardDarkening(cover, Color(0xFF121212), i) > 0f) {
                darkOverDarkPage++
                assertTrue("$i cover ${cover.toHsl().toList()} (luminance ${cover.luminance()}) darkened over a dark page", cover.luminance() > 0.1f)
            }
        }
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
        println("player cards: $darkOverDarkPage bright covers darkened over a dark page; $darkened of ${GlassIntensity.entries.size * (coverColors.size + 1) * 3} cases needed local darkening")
    }

    @Test
    fun styleDefaultsAndFallbacks() {
        val s = AppSettings()
        assertEquals(AppStyle.Classic, s.appStyle)
        assertEquals(GlassIntensity.Subtle, s.glassIntensity)
        assertEquals(GlassIntensity.Subtle, GlassLook().intensity)
        assertEquals(false, s.reduceTransparency)

        fun resolve(reduce: Boolean = false, sdk: Int = 35, battery: Boolean = false, anim: Boolean = false, style: AppStyle = AppStyle.Glass) =
            GlassLook.resolve(style, GlassIntensity.Medium, reduce, false, sdk, battery, anim)

        assertEquals(GlassMode.Off, resolve(style = AppStyle.Classic).mode)
        assertEquals(GlassMode.Off, resolve(style = AppStyle.Classic, reduce = true, sdk = 26).mode)
        assertEquals(GlassMode.Blur, resolve().mode)
        assertEquals(GlassMode.Translucent, resolve(sdk = Build.VERSION_CODES.R).mode)
        assertEquals(GlassLimit.OldAndroid, resolve(sdk = Build.VERSION_CODES.R).limit)
        assertEquals(GlassMode.Opaque, resolve(reduce = true).mode)
        assertEquals(GlassMode.Opaque, resolve(battery = true).mode)
        assertEquals(GlassLimit.BatterySaver, resolve(battery = true).limit)
        assertEquals(GlassMode.Opaque, resolve(anim = true).mode)
        // Reduce transparency wins over an old phone (the owner asked for it).
        assertEquals(GlassLimit.ReduceTransparency, resolve(reduce = true, sdk = 26).limit)
    }

    @Test
    fun recipeStaysInsideTheBrief() {
        for (i in GlassIntensity.entries) {
            val r = GlassRecipe.blurRadius(i).value
            assertTrue("blur $r dp", r in 16f..24f)
            assertTrue(GlassRecipe.cardAlpha(i) in 0.25f..0.40f)
        }
        assertEquals(0.28f, GlassRecipe.cardAlpha(GlassIntensity.Subtle), 0.001f)
        assertEquals(0.15f, GlassRecipe.CARD_WHITE, 0.001f)
        assertEquals(1.2f, GlassRecipe.SATURATION, 0.001f)
        // Strong frosts more than Subtle, but stays light (no grey haze).
        assertTrue(GlassRecipe.lift(GlassIntensity.Strong) > GlassRecipe.lift(GlassIntensity.Subtle))
        assertTrue(GlassRecipe.lift(GlassIntensity.Strong) <= 0.25f)
    }

    private fun Color.toHsl(): FloatArray = argbToHsl(toArgb())

    /** Luminance with the recipe's own 2.2 gamma (what the brightness limit is measured in). */
    private fun Color.luminanceApprox(): Float {
        fun l(v: Float) = Math.pow(v.toDouble(), 2.2).toFloat()
        return 0.2126f * l(red) + 0.7152f * l(green) + 0.0722f * l(blue)
    }
}
