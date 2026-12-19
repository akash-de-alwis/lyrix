package com.aura.music.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import com.aura.music.player.effects.BassMeter
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.hypot

/**
 * The bass level as the screen shows it, 0..1: follows [BassMeter.level] (the real
 * sound), rising quickly on a kick and settling gently. Updated once per frame
 * while running; read [level] only in drawing / graphicsLayer code, so the music
 * moving re-paints the glow and re-scales the cover without rebuilding the screen.
 */
@Stable
class LiveBass {
    var level by mutableFloatStateOf(0f)
        internal set
}

/**
 * Keeps [LiveBass] following the music while [running] (full player open, music
 * playing, animations allowed). When it stops, the level eases back to 0 and the
 * frame loop ends.
 */
@Composable
fun rememberLiveBass(running: Boolean): LiveBass {
    val bass = remember { LiveBass() }
    LaunchedEffect(running) {
        var target = 0f
        if (running) launch { BassMeter.level.collect { target = it } }
        var last = 0L
        while (running || bass.level > 0.002f) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0.001f, 0.1f)
                last = now
                val goal = if (running) target else 0f
                val v = bass.level
                // Up fast (a kick lands at once), down slowly (a soft glow, not a flicker).
                val speed = if (goal > v) 28f else 6f
                bass.level = v + (goal - v) * (1f - exp(-dt * speed))
            }
        }
        if (!running) bass.level = 0f
    }
    return bass
}

/** How much the cover grows on a full-strength bass hit (1.00 → 1.02). */
const val ArtworkBreath = 0.02f

/**
 * The soft glow behind the big cover: a blurred pool of the cover's accent colour
 * that grows and brightens with the bass. Drawn from a box with the cover's exact
 * size and position (in its own layer, so only the glow re-paints each frame).
 *
 * @param open 0..1 how open the player is (the glow only shows in the full player).
 * @param ripple 0..1 progress of the slowed + reverb "shock wave" (1 = none).
 */
fun DrawScope.drawArtworkHalo(level: Float, accent: Color, open: Float, cornerPx: Float, ripple: Float, highlight: Color) {
    if (open <= 0.01f) return
    val shown = open * open * open
    // Low and wide: a gentle pool that is strongest under the cover and dies away smoothly,
    // with no flat steps in between (the old few-stop gradient showed as rings).
    val strength = (0.42f + 0.25f * level) * shown
    val radius = size.minDimension * (1.05f + 0.12f * level)
    val argb = accent.toArgb() and 0x00FFFFFF
    for (i in HaloStops.indices) {
        val a = (HaloFalloff[i] * strength * 255f).roundToInt().coerceIn(0, 255)
        haloColors[i] = (a shl 24) or argb
    }
    // A dithered paint: the GPU mixes neighbouring shades instead of drawing 8-bit steps.
    haloPaint.shader = android.graphics.RadialGradient(
        center.x, center.y, radius, haloColors, HaloStops, android.graphics.Shader.TileMode.CLAMP,
    )
    drawIntoCanvas { it.nativeCanvas.drawCircle(center.x, center.y, radius, haloPaint) }
    // Slowed + reverb switched on: three wide rings roll slowly outwards from the cover.
    if (ripple < 1f) {
        for (i in 0 until 3) {
            val t = ((ripple - i * 0.14f) / 0.72f).coerceIn(0f, 1f)
            if (t <= 0f || t >= 1f) continue
            val grow = 4.dp.toPx() + t * 54.dp.toPx()
            drawRoundRect(
                color = if (i == 1) highlight else accent,
                topLeft = Offset(-grow, -grow),
                size = Size(size.width + 2 * grow, size.height + 2 * grow),
                cornerRadius = CornerRadius(cornerPx + grow),
                style = Stroke((1f - t) * 8.dp.toPx() + 1f),
                alpha = (1f - t) * 0.5f * shown,
            )
        }
    }
}

/**
 * The ripple ON the cover when slowed + reverb turns on: light rings spreading
 * slowly from the middle, like a drop falling into water in slow motion, with a
 * [wash] of the palette's glow colour that fades away. Clipped to the cover's rounded corners.
 */
fun DrawScope.drawArtworkRipple(ripple: Float, cornerPx: Float, wash: Color) {
    if (ripple <= 0f || ripple >= 1f) return
    val clip = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(cornerPx)))
    }
    clipPath(clip) {
        val reach = hypot(size.width, size.height) / 2f
        drawRect(wash, alpha = 0.22f * (1f - ripple))
        for (i in 0 until 4) {
            val t = ((ripple - i * 0.12f) / 0.64f).coerceIn(0f, 1f)
            if (t <= 0f || t >= 1f) continue
            drawCircle(
                color = Color.White,
                radius = t * reach,
                center = center,
                style = Stroke((1f - t) * 14.dp.toPx() + 1f),
                alpha = (1f - t) * 0.45f,
            )
        }
    }
}

/** Plays the slow-motion ripple once: a long, unhurried 2.4 s ease, like slowed-down audio. */
suspend fun Animatable<Float, *>.playRipple() {
    snapTo(0f)
    animateTo(1f, tween(2_400, easing = CubicBezierEasing(0.3f, 0.25f, 0.3f, 1f)))
}

// ── The cover glow's shape: 16 stops of a smooth fall-off, worked out once. ──
private const val HaloSteps = 16

/** Where each colour stop sits (0 = middle, 1 = edge). */
private val HaloStops = FloatArray(HaloSteps) { it / (HaloSteps - 1f) }

/**
 * How bright the glow is at each stop: full under the cover (up to 45% of the radius, which
 * the cover hides), then a soft bell-shaped fade that reaches exactly 0 at the edge.
 */
private val HaloFalloff = FloatArray(HaloSteps) { i ->
    val u = HaloStops[i]
    if (u <= 0.45f) {
        1f
    } else {
        val t = (u - 0.45f) / 0.55f
        exp(-3.6f * t * t) * (1f - t)
    }
}

private val haloColors = IntArray(HaloSteps)
private val haloPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { isDither = true }

/**
 * The full player's background: cover colour at the top → its deeper colour → the app's
 * dark base at the bottom. Each step is eased (smoothstep), so the two colour ramps meet
 * without a bend; a plain 3-stop gradient showed a visible "seam" where they joined.
 */
/** The colour of [playerBackgroundBrush] at height [p] (0 = top of the screen, 1 = bottom): the same maths. */
fun playerBackgroundAt(top: Color, bottom: Color, base: Color, p: Float): Color {
    fun ease(t: Float) = t * t * (3f - 2f * t)
    val q = p.coerceIn(0f, 1f)
    return if (q <= 0.5f) {
        androidx.compose.ui.graphics.lerp(top, bottom, ease(q / 0.5f))
    } else {
        androidx.compose.ui.graphics.lerp(bottom, base, ease((q - 0.5f) / 0.5f))
    }
}

fun playerBackgroundBrush(top: Color, bottom: Color, base: Color): Brush {
    fun ease(t: Float) = t * t * (3f - 2f * t)
    val stops = Array(13) { i ->
        val p = i / 12f
        val c = if (p <= 0.5f) {
            androidx.compose.ui.graphics.lerp(top, bottom, ease(p / 0.5f))
        } else {
            androidx.compose.ui.graphics.lerp(bottom, base, ease((p - 0.5f) / 0.5f))
        }
        p to c
    }
    return Brush.verticalGradient(*stops)
}
