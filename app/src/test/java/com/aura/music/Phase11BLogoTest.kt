package com.aura.music

import androidx.compose.ui.graphics.Color
import com.aura.music.ui.player.hslToArgb
import com.aura.music.ui.theme.AuraLogoPaths
import com.aura.music.ui.theme.AuraPalette
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.LogoColors
import com.aura.music.ui.theme.contrastBetween
import com.aura.music.util.LauncherIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 11B: the logo's colour rule and that every copy of the logo is the same traced shape. */
class Phase11BLogoTest {

    private val main = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
    private fun palette(id: String) = AuraPalettes.fixed.first { it.id == id }

    @Test
    fun defaultPaletteKeepsTheOriginalOffWhite() {
        val c = LogoColors.forPalette(AuraPalettes.Aura)
        assertEquals(Color(0xFFF2F2F2), c.a)
        assertEquals(Color(0xFFF2F2F2), c.b)
        // Also on pure black.
        assertEquals(LogoColors.Original, LogoColors.forPalette(AuraPalettes.Aura.pureBlack()))
    }

    @Test
    fun trueAccentIsUsedWhenItStandsOut() {
        // The owner's examples: Crimson's real red, Neon Pop's real pink with its cyan.
        assertEquals(LogoColors(Color(0xFFE50914), Color(0xFFFF8A80)), LogoColors.forPalette(palette("crimson")))
        assertEquals(LogoColors(Color(0xFFEC1F52), Color(0xFF69C7D0)), LogoColors.forPalette(palette("neon_pop")))
        assertEquals(LogoColors(Color(0xFF1DB954), Color(0xFFB9F6CA)), LogoColors.forPalette(palette("emerald")))
    }

    @Test
    fun tooDarkAccentFallsBackToTheLighterTint() {
        // Cobalt's #1428A0 is 1.8:1 on its background: piece A takes the light blue.
        assertEquals(LogoColors(Color(0xFF6F8BFF), Color.White), LogoColors.forPalette(palette("cobalt")))
    }

    /** Both pieces reach 3:1 in every palette, on its normal and pure-black background, and with any wallpaper. */
    @Test
    fun bothPiecesAreAlwaysVisible() {
        val wallpapers: List<AuraPalette> = (0 until 360 step 30).flatMap { hue ->
            listOf(0f, 0.4f, 1f).flatMap { sat ->
                fun tone(l: Float) = Color(hslToArgb(floatArrayOf(hue.toFloat(), sat, l)))
                // Normal Material You tones, plus a too-dark primary/tertiary to hit the fallback.
                listOf(
                    AuraPalettes.fromWallpaper(tone(0.8f), tone(0.75f), tone(0.06f), tone(0.09f), tone(0.12f), tone(0.17f)),
                    AuraPalettes.fromWallpaper(tone(0.2f), tone(0.15f), tone(0.06f), tone(0.09f), tone(0.12f), tone(0.17f)),
                )
            }
        }
        val failures = mutableListOf<String>()
        for (p in (AuraPalettes.fixed + wallpapers).flatMap { listOf(it, it.pureBlack()) }) {
            val c = LogoColors.forPalette(p)
            val ca = contrastBetween(c.a, p.background)
            val cb = contrastBetween(c.b, p.background)
            if (ca < 3f || cb < 3f) failures += "${p.name}: A ${"%.2f".format(ca)}, B ${"%.2f".format(cb)}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** The Android drawables carry exactly the traced paths that Compose draws. */
    @Test
    fun drawablesUseTheTracedShape() {
        val logo = File(main, "res/drawable/aura_logo.xml").readText()
        assertTrue(logo.contains(AuraLogoPaths.PIECE_A) && logo.contains(AuraLogoPaths.PIECE_B))
        for (name in listOf("aura_logo_silhouette", "splash_logo", "ic_notification")) {
            val text = File(main, "res/drawable/$name.xml").readText()
            assertTrue("$name has piece A", text.contains(AuraLogoPaths.PIECE_A))
            assertTrue("$name has piece B", text.contains(AuraLogoPaths.PIECE_B))
        }
        // The splash keeps the original look: off-white only.
        val splash = File(main, "res/drawable/splash_logo.xml").readText()
        assertEquals(listOf("#FFF2F2F2"), Regex("fillColor=\"(#\\w+)\"").findAll(splash).map { it.groupValues[1] }.distinct().toList())
    }

    @Test
    fun pieceBIsPieceATurnedAround() {
        // The end point of every command (M, L, A), and every arc radius.
        fun read(path: String): Pair<List<Pair<Double, Double>>, List<Double>> {
            val points = mutableListOf<Pair<Double, Double>>()
            val radii = mutableListOf<Double>()
            Regex("([MLA])([^MLAZ]*)").findAll(path).forEach { m ->
                val n = m.groupValues[2].split(',').filter { it.isNotBlank() }.map { it.toDouble() }
                points += n[n.size - 2] to n[n.size - 1]
                if (m.groupValues[1] == "A") radii += n[0]
            }
            return points to radii
        }
        val (a, ra) = read(AuraLogoPaths.PIECE_A)
        val (b, rb) = read(AuraLogoPaths.PIECE_B)
        assertEquals(a.size, b.size)
        assertEquals(ra, rb)
        // Turned 180 degrees about the logo's centre: x -> W - x, y -> H - y.
        val w = (a + b).maxOf { it.first } - (a + b).minOf { it.first }
        val sumX = a[0].first + b[0].first
        val sumY = a[0].second + b[0].second
        for (i in a.indices) {
            assertEquals("x of point $i", sumX, a[i].first + b[i].first, 0.002)
            assertEquals("y of point $i", sumY, a[i].second + b[i].second, 0.002)
        }
        // And the logo fills its 100-wide box.
        assertEquals(100.0, w, 0.01)
    }

    // ------------------------------------------------------------------ launcher icons

    @Test
    fun switchingEnablesTheNewIconBeforeDisablingTheOld() {
        val plan = LauncherIcons.switchPlan(setOf("MainActivity"), "LauncherEmerald")
        assertEquals(
            listOf(LauncherIcons.Step("LauncherEmerald", true), LauncherIcons.Step("MainActivity", false)),
            plan,
        )
        // Already right: nothing to do.
        assertTrue(LauncherIcons.switchPlan(setOf("LauncherRose"), "LauncherRose").isEmpty())
        // Back to the default from a palette icon.
        assertEquals(
            listOf(LauncherIcons.Step("MainActivity", true), LauncherIcons.Step("LauncherRose", false)),
            LauncherIcons.switchPlan(setOf("LauncherRose"), "MainActivity"),
        )
    }

    @Test
    fun aBrokenStateIsRepairedToTheDefaultIcon() {
        // None enabled: the default comes back.
        assertEquals(listOf(LauncherIcons.Step("MainActivity", true)), LauncherIcons.repairPlan(emptySet()))
        // Two enabled: default on (already), the extra one off.
        assertEquals(listOf(LauncherIcons.Step("LauncherCobalt", false)), LauncherIcons.repairPlan(setOf("MainActivity", "LauncherCobalt")))
        // Two palette icons: default first, then both off.
        val plan = LauncherIcons.repairPlan(setOf("LauncherAmber", "LauncherOcean"))
        assertEquals(LauncherIcons.Step("MainActivity", true), plan.first())
        assertEquals(setOf("LauncherAmber", "LauncherOcean"), plan.drop(1).filter { !it.enable }.map { it.alias }.toSet())
        // Exactly one (any): left alone.
        for (alias in LauncherIcons.all) assertTrue(LauncherIcons.repairPlan(setOf(alias)).isEmpty())
    }

    @Test
    fun whichIconForWhichSettings() {
        assertEquals("MainActivity", LauncherIcons.aliasFor("crimson", matchPalette = false))
        assertEquals("LauncherCrimson", LauncherIcons.aliasFor("crimson", matchPalette = true))
        assertEquals("MainActivity", LauncherIcons.aliasFor("aura", matchPalette = true))
        // Material You: the default icon; Android's themed icons colour it from the wallpaper.
        assertEquals("MainActivity", LauncherIcons.aliasFor(AuraPalettes.MATERIAL_YOU, matchPalette = true))
        assertEquals("MainActivity", LauncherIcons.aliasFor("no-such-palette", matchPalette = true))
        // Every fixed palette except the default has its own icon.
        assertEquals(AuraPalettes.fixed.map { it.id }.filter { it != "aura" }.toSet(), LauncherIcons.aliasByPalette.keys)
    }

    @Test
    fun manifestHasExactlyOneIconSwitchedOnAndAllPointToTheApp() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        val aliases = Regex("<activity-alias(.*?)</activity-alias>", RegexOption.DOT_MATCHES_ALL).findAll(manifest).map { it.groupValues[1] }.toList()
        fun attr(block: String, name: String) = Regex("android:$name=\"([^\"]+)\"").find(block)!!.groupValues[1]
        assertEquals(LauncherIcons.all.map { ".$it" }.toSet(), aliases.map { attr(it, "name") }.toSet())
        assertEquals(listOf(".MainActivity"), aliases.filter { attr(it, "enabled") == "true" }.map { attr(it, "name") })
        for (a in aliases) {
            assertEquals(".AuraActivity", attr(a, "targetActivity"))
            assertTrue(a.contains("android.intent.category.LAUNCHER"))
        }
        // Each palette alias shows that palette's icon.
        for ((palette, alias) in LauncherIcons.aliasByPalette) {
            val block = aliases.first { attr(it, "name") == ".$alias" }
            assertEquals("@mipmap/ic_launcher_$palette", attr(block, "icon"))
        }
        // The real activity has no launcher filter of its own (only the aliases do).
        val activity = Regex("<activity\\s[^>]*android:name=\"\\.AuraActivity\"[^>]*/>").find(manifest)
        assertTrue("AuraActivity is declared without a filter", activity != null)
    }

    /** The launcher icon files carry exactly the colours the in-app logo uses for each palette. */
    @Test
    fun launcherIconColoursFollowTheLogoRule() {
        val colours = File(main, "res/values/launcher_colors.xml").readText()
        fun hex(c: Color) = "#%08X".format(c.value.toLong().ushr(32).toInt())
        for (p in AuraPalettes.fixed) {
            val suffix = if (p.id == "aura") "" else "_${p.id}"
            val bg = Regex("name=\"ic_launcher_background$suffix\">(#\\w+)<").find(colours)!!.groupValues[1]
            val expectedBg = if (p.id == "aura") Color(0xFF050503) else p.background
            assertEquals("${p.id} background", hex(expectedBg), bg)
            val fg = File(main, "res/drawable/ic_launcher_foreground$suffix.xml").readText()
            val fills = Regex("fillColor=\"(#\\w+)\"").findAll(fg).map { it.groupValues[1] }.toList()
            val logo = LogoColors.forPalette(p)
            assertEquals("${p.id} pieces", listOf(hex(logo.a), hex(logo.b)), fills)
            assertTrue(fg.contains(AuraLogoPaths.PIECE_A) && fg.contains(AuraLogoPaths.PIECE_B))
        }
        val mono = File(main, "res/drawable/ic_launcher_monochrome.xml").readText()
        assertTrue(mono.contains(AuraLogoPaths.PIECE_A + AuraLogoPaths.PIECE_B))
    }
}
