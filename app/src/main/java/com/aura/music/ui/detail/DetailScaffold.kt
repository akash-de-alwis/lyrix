package com.aura.music.ui.detail

import com.aura.music.ui.theme.AuraIconSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.drawGrain
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.LaunchedEffect
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme

/**
 * The frame of every "page" (artist, album, playlist, Liked Songs, history):
 * a plain, smooth colour wash taken from the cover at the top, a floating back button,
 * and the page's name sliding into the top bar once the header scrolls away.
 */
@Composable
fun DetailScaffold(
    title: String,
    listState: LazyListState,
    contentPadding: PaddingValues,
    colorUrl: String?,
    colorSeed: String,
    modifier: Modifier = Modifier,
    /** The colour to tint with when there is no cover (an empty playlist uses the accent). */
    fallbackTint: Color? = null,
    /** How strongly the wash shows the colour at the very top (category pages use their full flat colour). */
    washStrength: Float = 0.62f,
    content: LazyListScope.() -> Unit,
) {
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val (coverTint, _) = rememberArtworkColors(colorUrl, colorSeed)
    val tint by animateColorAsState(if (colorUrl == null && fallbackTint != null) fallbackTint else coverTint, tween(700), label = "pageTint")
    val background = AuraTheme.colors.background
    val density = LocalDensity.current
    val reduce = LocalReduceMotion.current
    // How far the header has scrolled away (0 = fully visible, 1 = gone), for the top bar.
    val scrolled by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / with(density) { 220.dp.toPx() }).coerceIn(0f, 1f)
            }
        }
    }
    // Pixels the header has moved up (read only in drawing code, so scrolling never rebuilds it).
    val headerScroll: () -> Float = remember(listState) {
        { if (listState.firstVisibleItemIndex > 0) Float.MAX_VALUE else listState.firstVisibleItemScrollOffset.toFloat() }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val washHeight = maxHeight * 0.6f
        // One smooth, plain wash: a dark shade of the cover colour at the top, near-black by
        // 60% of the screen. Many small eased steps plus a fine grain, so it never shows bands.
        // It scrolls up with the header (a little slower, for depth).
        Box(
            Modifier
                .fillMaxWidth()
                .height(washHeight)
                .graphicsLayer {
                    val s = headerScroll()
                    translationY = if (s == Float.MAX_VALUE) -size.height else -s * if (reduce) 1f else 0.8f
                }
                .drawBehind {
                    drawRect(pageWash(lerpColor(background, tint, washStrength), background, size.height))
                    drawGrain(0.03f)
                },
        )
        CompositionLocalProvider(LocalHeaderScroll provides headerScroll) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
                modifier = Modifier.fillMaxSize(),
                content = content,
            )
        }

        // Top bar: back button, plus the page name once the big title has scrolled away.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind { drawRect(lerpColor(background.copy(alpha = 0f), tint.darken(), scrolled)) }
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
        ) {
            // A plain arrow, 48 dp to touch.
            Box(
                Modifier
                    .size(48.dp)
                    .bouncyClickable(onClickLabel = stringResource(R.string.action_back)) {
                        haptics.tap()
                        navigator.back()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(AuraIcons.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        alpha = ((scrolled - 0.6f) / 0.4f).coerceIn(0f, 1f)
                        translationY = (1f - alpha) * 12.dp.toPx()
                    },
            )
        }
    }
}

/** How far a page's header has scrolled up, in pixels (huge once it's off screen). */
private val LocalHeaderScroll = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * The big page header, laid out like the reference: the cover centred, then the name and
 * details left-aligned under it, then one row with the small action icons on the left
 * (download, more, shuffle) and the big Play button on the right.
 */
@Composable
fun DetailHeader(
    title: String,
    subtitle: String?,
    /** The big cover; null = no cover (a category page: just the colour and a big title). */
    art: (@Composable () -> Unit)?,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onSubtitleClick: (() -> Unit)? = null,
    extraButtons: @Composable RowScope.() -> Unit = {},
    /** Show Play and Shuffle greyed out (instead of hidden) when there is nothing to play. */
    showDisabledActions: Boolean = false,
    /** A second small line under the details ("By you"). */
    byline: String? = null,
    /** 28 sp title (pages without a cover). */
    largeTitle: Boolean = false,
) {
    val spacing = AuraTheme.spacing
    val headerScroll = LocalHeaderScroll.current
    val reduce = LocalReduceMotion.current
    Column(
        horizontalAlignment = Alignment.Start,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 56.dp, start = spacing.screen, end = spacing.screen),
    ) {
        // Parallax: as the page scrolls, the cover drifts down at half speed, shrinks a
        // little and fades, so it seems to sink behind the list instead of sliding off.
        if (art != null) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).graphicsLayer {
                    if (reduce) return@graphicsLayer
                    val h = size.height.coerceAtLeast(1f)
                    val s = headerScroll().coerceAtMost(h * 2f)
                    val p = (s / h).coerceIn(0f, 1f)
                    translationY = s * 0.4f
                    val scale = 1f - 0.2f * p
                    scaleX = scale
                    scaleY = scale
                    // Gone before it reaches the title, so the two never blur together.
                    alpha = (1f - p * 1.7f).coerceIn(0f, 1f)
                },
            ) { art() }
            Spacer(Modifier.height(spacing.xl))
        } else {
            Spacer(Modifier.height(72.dp))
        }
        Text(
            title,
            style = if (largeTitle) {
                MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, lineHeight = 34.sp)
            },
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(spacing.sm))
            Text(
                subtitle,
                style = MaterialTheme.typography.titleSmall,
                color = if (onSubtitleClick != null) Color.White else AuraTheme.colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onSubtitleClick != null) Modifier.bouncyClickable(onClick = onSubtitleClick) else Modifier,
            )
        }
        if (!byline.isNullOrBlank()) {
            Spacer(Modifier.height(spacing.xs))
            Text(byline, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(spacing.xs))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
        Spacer(Modifier.height(spacing.xs))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // The 48 dp touch areas already leave room around each icon; nudge the first one
            // left so its icon (not its touch area) lines up with the title.
            modifier = Modifier.fillMaxWidth().offset(x = (-12).dp),
        ) {
            extraButtons()
            Spacer(Modifier.weight(1f))
            // Shuffle sits next to Play on the right. Pages that always show their buttons
            // (a playlist, even when empty) grey them out instead of hiding them.
            if (onShuffle != null || showDisabledActions) {
                CircleAction(AuraIcons.Shuffle, stringResource(R.string.action_shuffle), enabled = onShuffle != null) { onShuffle?.invoke() }
            }
            if (onPlay != null || showDisabledActions) {
                Box(Modifier.offset(x = 12.dp).padding(start = 4.dp)) { PlayAllButton(onClick = { onPlay?.invoke() }, enabled = onPlay != null) }
            }
        }
        Spacer(Modifier.height(spacing.sm))
    }
}

/** Corners of a page's big cover. */
val PageCoverShape = RoundedCornerShape(8.dp)

/**
 * A page's big square cover: 60% of the width, 8 dp corners and a soft shadow under it.
 * [content] draws the picture with the modifier it is given.
 */
@Composable
fun PageCover(content: @Composable (Modifier) -> Unit) {
    content(
        Modifier
            .fillMaxWidth(0.6f)
            .aspectRatio(1f)
            .dropShadow(PageCoverShape) {
                radius = 32.dp.toPx()
                color = Color.Black
                alpha = 0.55f
            },
    )
}

/** The big round Play button of a page: solid accent; greyed (and not tappable) when [enabled] is false. */
@Composable
fun PlayAllButton(onClick: () -> Unit, enabled: Boolean = true) {
    val haptics = rememberHaptics()
    Box(
        Modifier
            .size(56.dp)
            .bouncyClickable(pressedScale = 0.9f, enabled = enabled, onClickLabel = stringResource(R.string.action_play_all)) {
                haptics.tap()
                onClick()
            }
            .clip(CircleShape)
            .background(if (enabled) AuraTheme.colors.accent else Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            AuraIcons.Play,
            contentDescription = stringResource(R.string.action_play_all),
            tint = if (enabled) AuraTheme.colors.onAccent else Color.White.copy(alpha = 0.38f),
            modifier = Modifier.size(AuraIconSize.Large),
        )
    }
}

/** A small plain icon button in a page's action row (48 dp to touch); greyed when not [enabled]. */
@Composable
fun CircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    size: Dp = 48.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val haptics = rememberHaptics()
    Box(
        Modifier
            .size(size)
            .bouncyClickable(pressedScale = 0.88f, enabled = enabled, onClickLabel = description) {
                haptics.tap()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) AuraTheme.colors.textSecondary else Color.White.copy(alpha = 0.25f),
            modifier = Modifier.size(AuraIconSize.Large),
        )
    }
}

/** The two main colours of a cover (read with Palette, remembered), fading in when ready. */
@Composable
fun rememberArtworkColors(url: String?, seed: String): Pair<Color, Color> {
    val loader = LocalContext.current.appGraph.artworkColors
    var colors by remember(url, seed) { mutableStateOf(url?.let(loader::cached) ?: PlayerColors.fallbackFor(seed)) }
    LaunchedEffect(url) {
        if (url != null) loader.load(url)?.let { colors = it }
    }
    val tint by animateColorAsState(colors.top, tween(700), label = "artTint")
    val second by animateColorAsState(colors.bottom, tween(700), label = "artTint2")
    return tint to second
}

/**
 * The page wash: [top] at the very top easing into [background] by the bottom of [height],
 * in 16 smoothstep steps (a 2-3 stop gradient shows a visible seam on dark colours).
 */
private fun pageWash(top: Color, background: Color, height: Float): Brush {
    val steps = 16
    val stops = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val e = t * t * (3f - 2f * t)
        t to lerpColor(top, background, e)
    }
    return Brush.verticalGradient(*stops, startY = 0f, endY = height)
}

private fun Color.darken(): Color = Color(red * 0.45f, green * 0.45f, blue * 0.45f, 1f)

private fun lerpColor(a: Color, b: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(a, b, t)
