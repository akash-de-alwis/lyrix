package com.aura.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import com.aura.music.ui.theme.GlassLook

/** How long switching between Classic and Glass takes. */
const val STYLE_FADE_MS = 300

/**
 * Switches the app style with a cross-fade: a picture of the screen in the old style is laid
 * over the screen already redrawn in the new style, and fades out over [STYLE_FADE_MS].
 * The two styles have different shapes (the plain bar becomes a floating capsule), so a
 * picture fade is the only way they can blend smoothly. Reduce animations: instant.
 *
 * Nothing is rebuilt by the fade itself and the music is never touched.
 */
@Composable
fun StyleCrossfade(target: GlassLook, reduceMotion: Boolean, content: @Composable (GlassLook) -> Unit) {
    var shown by remember { mutableStateOf(target) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    val layer = rememberGraphicsLayer()

    LaunchedEffect(target) {
        if (target == shown) return@LaunchedEffect
        if (reduceMotion || layer.size == IntSize.Zero) {
            shown = target
            return@LaunchedEffect
        }
        // The old style, as it is on screen now (the screen is drawn through [layer]).
        picture = runCatching { layer.toImageBitmap() }.getOrNull()
        shown = target
        fade.snapTo(1f)
        try {
            fade.animateTo(0f, tween(STYLE_FADE_MS, easing = FastOutSlowInEasing))
        } finally {
            picture = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent {
                // Record the screen into the layer and show it; recording costs no extra drawing.
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            },
    ) {
        content(shown)
    }
    picture?.let { old ->
        Canvas(Modifier.fillMaxSize()) { drawImage(old, alpha = fade.value) }
    }
}
