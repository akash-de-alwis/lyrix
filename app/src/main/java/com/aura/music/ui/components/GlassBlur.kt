package com.aura.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.ui.theme.GlassRecipe
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

// ─────────────────────────────────────────────────────────────────────────────
// LYRIX's own live blur (Android 12+): the content behind glass panels is recorded once
// into a GraphicsLayer as it is drawn (no extra drawing), and each live panel draws that
// recording, moved to its own place, into a small layer with the platform blur + frost
// shader (RenderEffect) at half resolution, then scales it back up.
//
// Why not a library: Haze 2.3.0 was evaluated first. Its blur worked for a lone panel in
// a test, but on this project's screens most panels came out empty (no blur, just the
// content behind), depending on where they sat. A few dozen lines on the same platform
// blur behave the same everywhere and keep the cost visible.
// ─────────────────────────────────────────────────────────────────────────────

/** What live glass panels blur: the recorded content behind them. */
@Stable
class GlassBackdrop {
    internal var layer: GraphicsLayer? by mutableStateOf(null)
    internal var coordinates: LayoutCoordinates? = null

    /** Bumped after the window draws something new, so the panels re-blur with it. */
    internal var frame by mutableIntStateOf(0)

    /** Live panels showing this backdrop right now (no panel: no extra work at all). */
    internal var panels = 0
}

/**
 * Why the panels are told about every new frame: Android re-renders a blurred offscreen
 * picture only when that picture's own drawing changes. A panel shows the page through a
 * second route (a reference to the page's recording), so when only something inside the
 * page changes (covers loading, a list scrolling) the blurred copy would never hear of it
 * and keep showing the old frame. After each frame the window draws, the panels record
 * their blur again (a tiny list of drawing steps), which makes Android redo the blur.
 *
 * Loop guard: the frame that only re-blurs ([ours]) does not start another one. A real
 * change hidden inside such a frame is caught once, [TRAILING_MS] later.
 */
@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val backdrop = remember { GlassBackdrop() }
    val view = LocalView.current
    DisposableEffect(view, backdrop) {
        val handler = Handler(Looper.getMainLooper())
        var ours = false
        var trailingAllowed = false
        val bump = Runnable { ours = true; backdrop.frame++ }
        val listener = ViewTreeObserver.OnDrawListener {
            if (backdrop.panels == 0) return@OnDrawListener
            if (ours) {
                ours = false
                if (trailingAllowed) {
                    trailingAllowed = false
                    handler.removeCallbacks(bump)
                    handler.postDelayed(bump, TRAILING_MS)
                }
            } else {
                trailingAllowed = true
                handler.removeCallbacks(bump)
                handler.post(bump)
            }
        }
        view.viewTreeObserver.addOnDrawListener(listener)
        onDispose {
            handler.removeCallbacks(bump)
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(listener)
        }
    }
    return backdrop
}

private const val TRAILING_MS = 90L

/** Records [background] + this content for [backdrop]'s panels while drawing both as usual. */
@Composable
internal fun Modifier.recordBackdrop(backdrop: GlassBackdrop, background: DrawScope.() -> Unit): Modifier {
    val layer = rememberGraphicsLayer()
    DisposableEffect(backdrop, layer) {
        backdrop.layer = layer
        onDispose { if (backdrop.layer === layer) backdrop.layer = null }
    }
    return this
        .onPlaced { backdrop.coordinates = it }
        .drawWithContent {
            layer.record {
                background()
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        }
}

/** Half resolution: a 16–24 dp blur hides the difference and it costs a quarter of the work. */
private const val BLUR_SCALE = 0.5f

/**
 * The frost, per pixel, after the blur (Android 13+): saturation ×1.2, its own colour a little
 * brighter (+ a touch of white), and only pixels brighter than the limit are scaled down (hue kept), so white text
 * stays readable over a white cover while colourful areas stay rich. Same maths as
 * [GlassRecipe.livePanel], which the contrast tests check.
 */
private const val FROST_AGSL = """
uniform shader content;
uniform float saturation;
uniform float lift;
uniform float frostWhite;
uniform float maxLum;
uniform float gamma;
half4 main(float2 p) {
    half4 c = content.eval(p);
    float3 rgb = float3(c.rgb);
    float l = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = clamp(l + (rgb - l) * saturation, 0.0, 1.0);
    rgb = min(rgb * (1.0 + lift), 1.0);
    rgb = rgb + (1.0 - rgb) * frostWhite;
    float3 lin = pow(rgb, float3(gamma));
    float y = dot(lin, float3(0.2126, 0.7152, 0.0722));
    if (y > maxLum) {
        rgb = rgb * pow(maxLum / y, 1.0 / gamma);
    }
    return half4(half3(rgb), c.a);
}
"""

/** The blur + frost for one panel; rebuilt only when the blur radius changes. */
private class FrostEffect(private val intensity: GlassIntensity) {
    private var radius = -1f
    var effect: androidx.compose.ui.graphics.RenderEffect? = null
        private set
    var filter: ColorFilter? = null
        private set

    fun update(blurPx: Float) {
        if (blurPx == radius) return
        radius = blurPx
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader(FROST_AGSL).apply {
                setFloatUniform("saturation", GlassRecipe.SATURATION)
                setFloatUniform("lift", GlassRecipe.lift(intensity))
                setFloatUniform("frostWhite", GlassRecipe.FROST_WHITE)
                setFloatUniform("maxLum", GlassRecipe.LIVE_MAX_LUMINANCE)
                setFloatUniform("gamma", GlassRecipe.GAMMA)
            }
            val blur = android.graphics.RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
            effect = android.graphics.RenderEffect.createChainEffect(
                android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
                blur,
            ).asComposeRenderEffect()
            filter = null
        } else {
            // Android 12: no per-pixel shader. Saturation + lift, then everything scaled so white lands on the limit.
            effect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
            filter = ColorFilter.colorMatrix(uniformFrostMatrix(intensity))
        }
    }
}

/** Android 12's frost as one colour matrix: cap · (white + (1 − white) · (1 + lift) · saturate(c)). */
private fun uniformFrostMatrix(i: GlassIntensity): ColorMatrix {
    val s = GlassRecipe.SATURATION
    val lift = GlassRecipe.lift(i)
    val k = GlassRecipe.UNIFORM_CAP
    val w = GlassRecipe.FROST_WHITE
    val m = k * (1f - w) * (1f + lift)
    val off = k * w * 255f
    val r = 0.2126f
    val g = 0.7152f
    val b = 0.0722f
    return ColorMatrix(
        floatArrayOf(
            m * (r + s * (1 - r)), m * (g - s * g), m * (b - s * b), 0f, off,
            m * (r - s * r), m * (g + s * (1 - g)), m * (b - s * b), 0f, off,
            m * (r - s * r), m * (g - s * g), m * (b + s * (1 - b)), 0f, off,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/**
 * Draws [backdrop]'s content (on a solid [fill]) blurred by [radius] and frosted for [intensity]
 * behind this panel. The panel must not be inside the recorded content itself.
 */
@Composable
internal fun Modifier.liveBlur(backdrop: GlassBackdrop, radius: Dp, intensity: GlassIntensity, fill: () -> Color): Modifier {
    val blurLayer = rememberGraphicsLayer()
    val frost = remember(intensity) { FrostEffect(intensity) }
    DisposableEffect(backdrop) {
        backdrop.panels++
        onDispose { backdrop.panels-- }
    }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return this
        .onPlaced { coords[0] = it }
        .drawWithContent {
            backdrop.frame // read: redraw whenever the content behind changes
            val source = backdrop.layer
            val from = backdrop.coordinates
            val me = coords[0]
            if (source != null && from != null && me != null && from.isAttached && me.isAttached) {
                // Where this panel sits in the recorded content (works through scaled previews too).
                val at = from.localPositionOf(me, Offset.Zero)
                val r = radius.toPx() * BLUR_SCALE
                val pad = radius.toPx() // extra edge so the blur near the rim has real content
                val w = ceil((size.width + pad * 2) * BLUR_SCALE).toInt().coerceAtLeast(1)
                val h = ceil((size.height + pad * 2) * BLUR_SCALE).toInt().coerceAtLeast(1)
                frost.update(r)
                blurLayer.renderEffect = frost.effect
                blurLayer.colorFilter = frost.filter
                blurLayer.record(IntSize(w, h)) {
                    // Solid first: parts of the page that cut holes in what is under them (the
                    // faded ends of scrolling titles) would otherwise let the sharp page show through.
                    drawRect(fill())
                    scale(BLUR_SCALE, pivot = Offset.Zero) {
                        translate(pad - at.x, pad - at.y) { drawLayer(source) }
                    }
                }
                translate(-pad, -pad) {
                    scale(1f / BLUR_SCALE, pivot = Offset.Zero) { drawLayer(blurLayer) }
                }
            }
            drawContent()
        }
}
