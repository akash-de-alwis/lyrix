package com.aura.music.ui.player

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.aura.music.ui.components.artColorsFor
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.bestTextOn
import com.aura.music.ui.theme.contrastBetween
import com.aura.music.ui.theme.darkenedForWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The two colours the player background is painted with, taken from the song's
 * cover art. [top] is the brighter one (top of the screen), [bottom] the deeper one.
 * Both are kept dark enough that white text on top always stays readable.
 */
@Immutable
data class PlayerColors(
    val top: Color,
    val bottom: Color,
    /** The colour the [accent] is made from; null = the cover has no vibrant colour, so use the palette's accent. */
    val accentFrom: Color? = top,
    /** The chosen palette's accent, for covers without a vibrant colour of their own. */
    val fallbackAccent: Color = AuraPalettes.Aura.accent,
    /** True when all of these come from the palette instead of the cover. */
    val fromPalette: Boolean = false,
) {
    /**
     * A brighter, livelier shade of the cover's vibrant colour (the palette's accent when there is none):
     * the slowed + reverb pill's fill, the glow behind the cover and the Sound effects sheet.
     */
    val accent: Color = shade(accentFrom ?: fallbackAccent, saturation = 0.45f..0.85f, lightness = 0.46f..0.50f)

    /**
     * Text and icons on top of [accent]. White on cover colours; on a palette accent (which can be
     * as light as amber) black or white, whichever is easier to read.
     */
    val onAccent: Color = if (fromPalette || accentFrom == null) bestTextOn(accent) else Color.White

    /** The Lyrics card: a strong colour that still keeps white words readable. */
    val lyricsCard: Color = shade(top, saturation = 0.40f..0.75f, lightness = 0.30f..0.34f)
        .let { if (fromPalette) darkenedForWhite(it, 4.6f) else it }

    /**
     * The floating mini-player card: a solid, darkened shade of the cover. Held to a narrow
     * lightness band, so bold white titles and the grey artist line always stay readable,
     * and even a black cover gives a dark grey card that stands out from the page.
     */
    val mini: Color = keepWhiteReadable(shade(top, saturation = 0.12f..0.60f, lightness = 0.20f..0.24f))

    /** The quieter cards (Up next, About the artist). */
    val card: Color = shade(top, saturation = 0.10f..0.45f, lightness = 0.15f..0.18f)

    companion object {
        private fun shade(color: Color, saturation: ClosedFloatingPointRange<Float>, lightness: ClosedFloatingPointRange<Float>): Color {
            val hsl = argbToHsl(color.toArgb())
            // Greys have no real hue: keep them grey instead of turning them red (hue 0).
            if (hsl[1] > 0.04f) hsl[1] = hsl[1].coerceIn(saturation)
            hsl[2] = hsl[2].coerceIn(lightness)
            return Color(hslToArgb(hsl))
        }

        /**
         * Bright hues (yellow, green, cyan) look lighter than others at the same lightness:
         * darken those a little until white words reach 7.5:1 (so the 70% grey artist line stays above 4.5:1).
         */
        private fun keepWhiteReadable(color: Color): Color {
            val hsl = argbToHsl(color.toArgb())
            var c = color
            while ((1.05f / (c.luminance() + 0.05f)) < 7.5f && hsl[2] > 0.05f) {
                hsl[2] -= 0.01f
                c = Color(hslToArgb(hsl))
            }
            return c
        }

        /** "Use palette colour in the player": the whole player in shades of the palette's accent. */
        fun fromPalette(accent: Color): PlayerColors = fromArgb(accent.toArgb(), accent.toArgb()).let {
            it.copy(top = darkenedForWhite(it.top, 5f), accentFrom = accent, fromPalette = true)
        }

        /** Used before the cover's colours are known, or if it has none: the placeholder art's colours. */
        fun fallbackFor(songId: String): PlayerColors {
            val (start, end) = artColorsFor(songId)
            return fromArgb(start.toArgb(), end.toArgb()).copy(accentFrom = null)
        }

        /**
         * Turns raw picture colours into player colours: the main colour is held
         * to a medium-dark shade, the second one to a deep shade.
         */
        fun fromArgb(main: Int, second: Int): PlayerColors = PlayerColors(
            top = Color(adjust(main, minLightness = 0.26f, maxLightness = 0.40f)),
            bottom = Color(adjust(second, minLightness = 0.10f, maxLightness = 0.19f)),
        )

        /** Picks which picture colours to use. Vibrant ones look best; dull ones are the backup. */
        fun fromSwatches(vibrant: Int?, dominant: Int?, muted: Int?, darkVibrant: Int?, darkMuted: Int?): PlayerColors? {
            val main = vibrant ?: dominant ?: muted ?: darkVibrant ?: darkMuted ?: return null
            val second = darkVibrant ?: darkMuted ?: dominant ?: main
            // No vibrant colour in the picture (dark or grey covers): the accent falls back to the palette's.
            return fromArgb(main, second).let { if (vibrant == null) it.copy(accentFrom = null) else it }
        }

        private fun adjust(argb: Int, minLightness: Float, maxLightness: Float): Int {
            val hsl = argbToHsl(argb)
            hsl[1] = hsl[1].coerceAtMost(0.78f) // tame neon colours a little
            hsl[2] = hsl[2].coerceIn(minLightness, maxLightness)
            return hslToArgb(hsl)
        }
    }
}

/** How far apart two colours are in brightness (WCAG contrast ratio, 1 to 21). */
internal fun contrastRatio(a: Color, b: Color): Float = contrastBetween(a, b)

/**
 * This colour, lightened towards white just enough to stand out on [background]
 * (3:1, the usual rule for icons). Used for the liked heart on the cover-coloured mini-player.
 */
fun Color.liftedAgainst(background: Color, minContrast: Float = 3f): Color {
    var c = this
    var steps = 0
    while (contrastRatio(c, background) < minContrast && steps < 12) {
        c = androidx.compose.ui.graphics.lerp(c, Color.White, 0.1f)
        steps++
    }
    return c
}

/** The colours the full player's cards and pill are painted with (fading ones while the song changes). */
@Immutable
data class PlayerShades(
    val accent: Color,
    val lyricsCard: Color,
    val card: Color,
    /** The cover's own colour (the top of the background): Glass tints its frosted cards and buttons with it. */
    val cover: Color = card,
    /** The background's deeper colour and the page colour (where the gradient ends). */
    val backgroundBottom: Color = card,
    val base: Color = card,
) {
    /** The player's background colour at height [p] of the screen (0 = top, 1 = bottom). */
    fun backgroundAt(p: Float): Color = playerBackgroundAt(cover, backgroundBottom, base, p)
}

/** The colour of text and icons that sit on the player's accent ([PlayerColors.onAccent]). */
val LocalOnPlayerAccent = staticCompositionLocalOf<() -> Color> { { Color.White } }

/** Colour maths (written out here so it works in plain unit tests too). Returns [hue 0–360, saturation, lightness]. */
internal fun argbToHsl(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val lightness = (max + min) / 2f
    val delta = max - min
    if (delta == 0f) return floatArrayOf(0f, 0f, lightness)
    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val hue = when (max) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return floatArrayOf(hue, saturation.coerceIn(0f, 1f), lightness)
}

internal fun hslToArgb(hsl: FloatArray): Int {
    val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/**
 * Reads the colours out of cover art. Results are remembered, so going back
 * to a song (or opening the player again) is instant.
 */
class ArtworkColorLoader(private val context: Context) {
    private val cache = LruCache<String, PlayerColors>(80)

    fun cached(url: String): PlayerColors? = cache.get(url)

    suspend fun load(url: String): PlayerColors? {
        cache.get(url)?.let { return it }
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(192) // a small copy is plenty for picking colours, and fast
            .allowHardware(false) // Palette needs to read the pixels
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        val colors = withContext(Dispatchers.Default) {
            val bitmap = result.image.toBitmap()
            // Video thumbnails are wide; only look at the middle square that the player shows.
            val side = minOf(bitmap.width, bitmap.height)
            val left = (bitmap.width - side) / 2
            val top = (bitmap.height - side) / 2
            val palette = Palette.from(bitmap)
                .maximumColorCount(16)
                .setRegion(left, top, left + side, top + side)
                .generate()
            PlayerColors.fromSwatches(
                vibrant = palette.vibrantSwatch?.rgb,
                dominant = palette.dominantSwatch?.rgb,
                muted = palette.mutedSwatch?.rgb,
                darkVibrant = palette.darkVibrantSwatch?.rgb,
                darkMuted = palette.darkMutedSwatch?.rgb,
            )
        } ?: return null
        cache.put(url, colors)
        return colors
    }
}
