package com.aura.music.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity

// ─────────────────────────────────────────────────────────────────────────────
// The app style (Phase 12): Classic (the original solid look) or Glass.
//
// Every shared component reads LocalGlass and draws itself either way, so a screen built
// from the shared parts needs no code of its own. How to make a new part glass-ready:
// see CLAUDE.md ("Style system").
// ─────────────────────────────────────────────────────────────────────────────

/** How Glass panels are drawn right now. */
enum class GlassMode {
    /** Classic style: no glass anywhere. */
    Off,

    /** Real backdrop blur (Android 12+). */
    Blur,

    /** Same layout, a tinted see-through panel without blur (Android 11 and lower). */
    Translucent,

    /** Solid panels without blur: Reduce transparency, battery saver or system animations off. */
    Opaque,
}

/** Why the phone draws Glass without blur (shown as a note in Settings and setup). */
enum class GlassLimit { None, OldAndroid, ReduceTransparency, BatterySaver, AnimationsOff }

/**
 * Everything a component needs to draw itself in the current style. One object for the
 * whole app ([LocalGlass]); the setup and Settings previews provide their own.
 */
@Immutable
data class GlassLook(
    val style: AppStyle = AppStyle.Classic,
    val intensity: GlassIntensity = GlassIntensity.Subtle,
    val mode: GlassMode = GlassMode.Off,
    val limit: GlassLimit = GlassLimit.None,
    /** Pure black background: the glass backdrop is near-black with only the album's tint. */
    val pureBlack: Boolean = false,
) {
    /** True for the Glass style, whatever the phone can do. */
    val isGlass: Boolean get() = style == AppStyle.Glass
    val blurs: Boolean get() = mode == GlassMode.Blur

    /** Live blur radius of bars, the mini-player and top bars. */
    val blurRadius: Dp get() = GlassRecipe.blurRadius(intensity)

    companion object {
        val Classic = GlassLook()

        /**
         * Works out the mode from the owner's choices and what the phone allows right now.
         * Battery saver and "Remove animations" (animator scale 0) count as Reduce transparency.
         */
        fun resolve(
            style: AppStyle,
            intensity: GlassIntensity,
            reduceTransparency: Boolean,
            pureBlack: Boolean,
            sdk: Int,
            batterySaver: Boolean,
            animationsOff: Boolean,
        ): GlassLook {
            if (style == AppStyle.Classic) return GlassLook(style, intensity, GlassMode.Off, GlassLimit.None, pureBlack)
            val limit = when {
                reduceTransparency -> GlassLimit.ReduceTransparency
                batterySaver -> GlassLimit.BatterySaver
                animationsOff -> GlassLimit.AnimationsOff
                sdk < Build.VERSION_CODES.S -> GlassLimit.OldAndroid
                else -> GlassLimit.None
            }
            val mode = when (limit) {
                GlassLimit.None -> GlassMode.Blur
                GlassLimit.OldAndroid -> GlassMode.Translucent
                else -> GlassMode.Opaque
            }
            return GlassLook(style, intensity, mode, limit, pureBlack)
        }
    }
}

/** The style on screen. Classic unless the owner chose Glass. */
val LocalGlass = staticCompositionLocalOf { GlassLook.Classic }

/**
 * The numbers of the glass recipe (Phase 12B), in one place, as plain maths so unit tests can
 * check contrast for every palette, intensity and backdrop without a phone.
 *
 * The principle: glass is only for layers that FLOAT over content (bars, the mini-player, top
 * bars while something scrolls under them, sheets, dialogs, menus, snackbars, the player's small
 * floating buttons and its cards). Content itself looks exactly like Classic.
 *
 * A live glass panel = the blurred backdrop, a little more colourful ([SATURATION]), lifted a
 * touch ([lift]: the backdrop's own colour, lighter; never a grey or black layer),
 * and darkened ONLY where it is very bright (a white cover), so white text stays readable:
 * every spot brighter than [LIVE_MAX_LUMINANCE] is scaled down to it, per pixel. No rim outline:
 * a faint highlight line on the top edge and a very soft shadow.
 */
object GlassRecipe {
    fun blurRadius(i: GlassIntensity): Dp = when (i) {
        GlassIntensity.Subtle -> 16.dp
        GlassIntensity.Medium -> 20.dp
        GlassIntensity.Strong -> 24.dp
    }

    /** Saturation boost of the blurred backdrop, so colours stay rich behind glass. */
    const val SATURATION = 1.2f

    /**
     * How much the blurred backdrop is brightened (the frost): its own colour, lighter, so the hue
     * and saturation stay (a mix with white would wash colours out towards grey).
     */
    fun lift(i: GlassIntensity): Float = when (i) {
        GlassIntensity.Subtle -> 0.10f
        GlassIntensity.Medium -> 0.16f
        GlassIntensity.Strong -> 0.22f
    }

    /** A touch of white on top of that, so glass over a black page still reads as a pane. */
    const val FROST_WHITE = 0.02f

    /**
     * The brightest a live panel may get (relative luminance). White text has ≥ 6:1 and the
     * glass grey (84%) ≥ 4.5:1 on it, and the chosen tab's brighter capsule still leaves white ≥ 4.5:1.
     */
    const val LIVE_MAX_LUMINANCE = 0.12f

    /** The gamma used for the brightness limit (the same number in the shader). */
    const val GAMMA = 2.2f

    /**
     * Android 12 has no per-pixel shader: there the whole blur is scaled so white lands on
     * [LIVE_MAX_LUMINANCE] (darker overall; Android 13+ only darkens the bright spots).
     */
    val UNIFORM_CAP: Float = Math.pow(LIVE_MAX_LUMINANCE.toDouble(), 1.0 / GAMMA).toFloat()

    /** The selected tab's capsule in the Glass bar: a little white on the glass. */
    const val SELECTED_CAPSULE_ALPHA = 0.10f

    /** Saturation boost alone (Rec. 709 luma, on the stored sRGB values, like the shader). */
    fun saturated(c: Color): Color {
        val l = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        fun ch(v: Float) = (l + SATURATION * (v - l)).coerceIn(0f, 1f)
        return Color(ch(c.red), ch(c.green), ch(c.blue))
    }

    /** Scales [c] down (keeping its hue) so its luminance is at most [max]; darker colours are untouched. */
    fun limited(c: Color, max: Float = LIVE_MAX_LUMINANCE): Color {
        fun lin(v: Float) = Math.pow(v.toDouble(), GAMMA.toDouble()).toFloat()
        val y = 0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)
        if (y <= max) return c
        val k = Math.pow((max / y).toDouble(), 1.0 / GAMMA).toFloat()
        return Color(c.red * k, c.green * k, c.blue * k)
    }

    /**
     * What a live panel shows over one backdrop colour (a blur of a solid area is that colour),
     * exactly as the shader does it: saturate → lift → limit the brightest spots.
     * [perPixel] = false: Android 12's uniform scale instead of the per-pixel limit.
     */
    fun livePanel(backdrop: Color, i: GlassIntensity, perPixel: Boolean = true): Color {
        val s = saturated(backdrop)
        val k = 1f + lift(i)
        val lifted = over(Color.White, FROST_WHITE, Color((s.red * k).coerceAtMost(1f), (s.green * k).coerceAtMost(1f), (s.blue * k).coerceAtMost(1f)))
        return if (perPixel) limited(lifted) else Color(lifted.red * UNIFORM_CAP, lifted.green * UNIFORM_CAP, lifted.blue * UNIFORM_CAP)
    }

    /**
     * Colour of panels that cannot show a blur (Android 11 bars, snackbars, the error card,
     * sheets without window blur): the palette's background with a hint of its accent, lifted a
     * little. A tinted near-black, never grey; kept dark enough for white (≥ [PANEL_MIN_WHITE_CONTRAST]).
     */
    fun panelTint(background: Color, accent: Color): Color =
        darkenedForWhite(over(Color.White, 0.05f, mix(background, accent, 0.08f)), PANEL_MIN_WHITE_CONTRAST)

    const val PANEL_MIN_WHITE_CONTRAST = 15f

    /** [panelTint] over sharp content, without blur (Android 11 and lower, snackbars, the error card). */
    const val TRANSLUCENT_ALPHA = 0.82f

    /** Reduce transparency, battery saver, animations off: solid. */
    const val OPAQUE_ALPHA = 1f

    /** Sheets and dialogs (their own window): [panelTint] over the window blur; solid without it. */
    fun sheetTintAlpha(i: GlassIntensity, windowBlur: Boolean): Float =
        if (!windowBlur) 1f else when (i) {
            GlassIntensity.Subtle -> 0.64f
            GlassIntensity.Medium -> 0.60f
            GlassIntensity.Strong -> 0.58f
        }

    /** The scrim behind sheets and dialogs: lighter when the window behind is blurred. */
    fun scrimAlpha(windowBlur: Boolean): Float = if (windowBlur) 0.35f else 0.6f

    /** Window blur-behind radius for sheets and dialogs. */
    fun windowBlurRadius(i: GlassIntensity): Dp = blurRadius(i)

    /** The player's frosted cards and small floating buttons: the cover colour + 15% white ... */
    const val CARD_WHITE = 0.15f

    /** ... at this opacity over the player's own background. */
    fun cardAlpha(i: GlassIntensity): Float = when (i) {
        GlassIntensity.Subtle -> 0.28f
        GlassIntensity.Medium -> 0.32f
        GlassIntensity.Strong -> 0.36f
    }

    /** A frosted card's colour over [backdrop], with [darken] black over the frost (0 almost always). */
    fun frostedCard(cover: Color, backdrop: Color, i: GlassIntensity, darken: Float = 0f): Color =
        over(Color.Black, darken, over(mix(cover, Color.White, CARD_WHITE), cardAlpha(i), backdrop))

    /**
     * Local darkening behind a card's text: 0 normally; only when the backdrop is very bright,
     * the least extra black that keeps every one of [textAlphas] (white at that opacity) ≥ 4.5:1.
     */
    fun cardDarkening(cover: Color, backdrop: Color, i: GlassIntensity, textAlphas: List<Float> = CARD_TEXT_ALPHAS): Float {
        var d = 0f
        while (d < 1f) {
            val card = frostedCard(cover, backdrop, i, d)
            if (textAlphas.all { contrastBetween(Color.White.copy(alpha = it).compositeOver(card), card) >= 4.5f }) return d
            d += 0.02f
        }
        return 1f
    }

    /** Text levels used on the player cards (white, the lyric/next-line grey, the small grey). */
    val CARD_TEXT_ALPHAS = listOf(1f, 0.7f, 0.55f)

    /** The faint highlight line along a panel's top edge (0.5 dp; no outline elsewhere). */
    const val HIGHLIGHT_ALPHA = 0.14f

    /** The very soft shadow under floating glass. */
    const val SHADOW_ALPHA = 0.18f

    /**
     * Grey text ON glass panels (sheets, dialogs, snackbars, bars). Content keeps Classic's
     * 70% / 50%; glass panels let colour through, so their greys are a little brighter.
     */
    const val TEXT_SECONDARY_ALPHA = 0.84f
    const val TEXT_TERTIARY_ALPHA = 0.74f

    /** Colour [top] at [alpha] over [bottom] (both solid). */
    fun over(top: Color, alpha: Float, bottom: Color): Color = mix(bottom, top, alpha)
}

// ───────────────────────────── what the phone allows ─────────────────────────────

/** Battery saver and "Remove animations", followed live while the app is open. */
class SystemGlassBlockers(val batterySaver: Boolean, val animationsOff: Boolean)

@Composable
fun rememberSystemGlassBlockers(): SystemGlassBlockers {
    val context = LocalContext.current.applicationContext
    var batterySaver by remember { mutableStateOf(isPowerSave(context)) }
    var animationsOff by remember { mutableStateOf(animatorScale(context) == 0f) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                batterySaver = isPowerSave(context)
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animationsOff = animatorScale(context) == 0f
            }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose {
            context.unregisterReceiver(receiver)
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
    return remember(batterySaver, animationsOff) { SystemGlassBlockers(batterySaver, animationsOff) }
}

private fun isPowerSave(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true

private fun animatorScale(context: Context): Float =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
