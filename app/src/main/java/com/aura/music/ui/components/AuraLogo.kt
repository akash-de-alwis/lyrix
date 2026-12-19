package com.aura.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.ui.theme.AuraLogoPaths
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalAuraPalette
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.LogoColors
import com.aura.music.ui.theme.PALETTE_FADE_MS
import kotlinx.coroutines.delay

/** The two pieces as drawable shapes, built once (100 x 100 box). */
private object LogoShapes {
    val pieceA: Path by lazy { PathParser().parsePathString(AuraLogoPaths.PIECE_A).toPath() }
    val pieceB: Path by lazy { PathParser().parsePathString(AuraLogoPaths.PIECE_B).toPath() }
}

/**
 * The logo's colours for the current palette, on the current page background. They cross-fade in
 * 300 ms when the palette changes (instantly with Reduce animations).
 */
@Composable
fun rememberLogoColors(): () -> LogoColors {
    val target = LogoColors.forPalette(LocalAuraPalette.current, AuraTheme.colors.background)
    val spec = if (LocalReduceMotion.current) snap<Color>() else tween(PALETTE_FADE_MS)
    val a by animateColorAsState(target.a, spec, label = "logoA")
    val b by animateColorAsState(target.b, spec, label = "logoB")
    return { LogoColors(a, b) }
}

/**
 * Draws the logo filling the box ([apart] = 0..1 slides the two pieces apart along their diagonal,
 * by at most 6% of the logo's width). Everything is read while drawing, so colour fades and the
 * loader loop only repaint.
 */
private fun DrawScope.drawLogo(colors: LogoColors, apart: Float) {
    val k = size.minDimension / AuraLogoPaths.VIEWPORT
    // Centred in the box. Piece A moves up-left, piece B down-right.
    val shift = apart * SLIDE_SHARE * AuraLogoPaths.VIEWPORT / 1.4142f
    translate((size.width - size.minDimension) / 2f, (size.height - size.minDimension) / 2f) {
        scale(k, k, pivot = Offset.Zero) {
            translate(-shift, -shift) { drawPath(LogoShapes.pieceA, colors.a) }
            translate(shift, shift) { drawPath(LogoShapes.pieceB, colors.b) }
        }
    }
}

/**
 * The LYRIX logo in the palette's colours (see [LogoColors.forPalette]). [description] is read out
 * by TalkBack; leave it null where the name is already written next to it.
 */
@Composable
fun AuraLogo(size: Dp, modifier: Modifier = Modifier, description: String? = null) {
    val colors = rememberLogoColors()
    Box(
        modifier
            .size(size)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .drawBehind { drawLogo(colors(), 0f) },
    )
}

/** The logo with its two pieces gently sliding apart and back: LYRIX is working on something. */
@Composable
fun AuraLogoWorking(size: Dp, modifier: Modifier = Modifier, colors: () -> LogoColors = rememberLogoColors()) {
    val reduce = LocalReduceMotion.current
    val apart = if (reduce) null else rememberInfiniteTransition(label = "logoLoop").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(LOOP_HALF_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "logoApart",
    )
    // Its own layer: it repaints every frame while looping (see CLAUDE.md, Phase 9).
    Box(
        modifier
            .size(size)
            .graphicsLayer()
            .drawBehind { drawLogo(colors(), apart?.value ?: 0f) },
    )
}

/**
 * A loading indicator for work that takes a while (building mixes, importing playlists). It only
 * appears once [working] has been true for [afterMs] (one second), so quick jobs never flash it.
 * With Reduce animations the logo stands still.
 */
@Composable
fun AuraLogoLoader(working: Boolean, size: Dp = 40.dp, modifier: Modifier = Modifier, afterMs: Long = 1_000) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(working) {
        if (!working) {
            shown = false
        } else {
            delay(afterMs)
            shown = true
        }
    }
    val label = stringResource(R.string.logo_working)
    val alpha by animateFloatAsState(
        if (shown) 1f else 0f,
        if (LocalReduceMotion.current) snap() else tween(250),
        label = "loaderAlpha",
    )
    Box(
        modifier
            .size(size)
            .graphicsLayer { this.alpha = alpha }
            .then(
                if (shown) {
                    Modifier.semantics {
                        contentDescription = label
                        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (alpha > 0f) AuraLogoWorking(size)
    }
}

/** How far each piece slides at most, as a share of the logo's width (6% ≈ 3 dp on a 48 dp logo). */
private const val SLIDE_SHARE = 0.06f

/** One slide out (or back) takes this long: a calm ~1.8 s loop. */
private const val LOOP_HALF_MS = 900

/**
 * About's hero logo: the two pieces start apart and spring together when the page opens
 * (and again on [replay] changes). Still with Reduce animations.
 */
@Composable
fun AuraLogoAssemble(size: Dp, modifier: Modifier = Modifier, replay: Int = 0, description: String? = null) {
    val colors = rememberLogoColors()
    val reduce = LocalReduceMotion.current
    val apart = remember { androidx.compose.animation.core.Animatable(if (reduce) 0f else 1.6f) }
    LaunchedEffect(replay, reduce) {
        if (reduce) { apart.snapTo(0f); return@LaunchedEffect }
        if (replay > 0) apart.snapTo(1.6f)
        apart.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 120f))
    }
    Box(
        modifier
            .size(size)
            .graphicsLayer()
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .drawBehind { drawLogo(colors(), apart.value) },
    )
}
