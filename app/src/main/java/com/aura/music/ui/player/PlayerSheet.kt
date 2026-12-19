package com.aura.music.ui.player

import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaySource
import com.aura.music.player.PlaybackFailure
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.ui.components.AuraSheetState
import com.aura.music.ui.components.SheetStop
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.nestedScrollConnection
import com.aura.music.ui.components.rememberAuraSheetState
import com.aura.music.ui.components.sheetFingerWatcher
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.components.drawGrain
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.LocalAuraPalette
import com.aura.music.ui.theme.PALETTE_FADE_MS
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import com.aura.music.ui.components.glassTint
import com.aura.music.ui.theme.LocalGlass
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** The player's own glide between mini and full (a little softer than the other sheets). */
private val PlayerSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 360f)

/**
 * How open the player is: 0 = mini-player, 1 = full screen. It is the shared
 * [AuraSheetState] (the same single-source-of-truth mechanism as the lyrics panel and
 * every sheet), so it can only rest at exactly 0 or 1: drags move it synchronously,
 * every release/tap/Back goes through one animation that always lands on an end, and a
 * 400 ms safety net catches anything else.
 */
typealias PlayerSheetState = AuraSheetState

@Composable
fun rememberPlayerSheetState(): PlayerSheetState {
    val sheet = rememberAuraSheetState(tag = "PlayerSheet", spring = PlayerSpring)
    val backOwner = LocalOnBackPressedDispatcherOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(sheet, backOwner, lifecycleOwner) {
        backOwner?.onBackPressedDispatcher?.let { sheet.attachBack(it, lifecycleOwner) }
        onDispose { sheet.detachBack() }
    }
    return sheet
}

/** Strength of the anti-banding grain on the player background (about ±1–3 brightness steps). */
private const val PlayerGrain = 0.014f

/** The full player's content is ≥ 30% visible from here on, so its buttons may take touches. */
private const val ContentTouchableFrom = 0.58f

/** Positions (in pixels, measured from the screen's top-left) that the animation moves between. */
@Immutable
private class SheetGeometry(
    /** The mini-player card's left and right gaps: 8 dp, plus any side navigation buttons or camera cut-out (landscape). */
    val miniLeft: Float,
    val miniRight: Float,
    val miniHeight: Float,
    val miniArt: Float,
    val miniArtInset: Float,
    val miniCorner: Float,
    val miniArtCorner: Float,
    val artLeft: Float,
    val artTop: Float,
    val artSize: Float,
    val artSizeDp: Dp,
    val artTopGapDp: Dp,
    val artCorner: Float,
    val artShadow: Float,
    /** Height of the first screenful of the full player (the cards start below it). */
    val mainHeightDp: Dp,
) {
    companion object {
        /**
         * Room the first screenful needs for everything except the artwork: header 56,
         * gap 18, title 56, seek bar 44, buttons 72, icon row 48, spacing, and the peek
         * of the first card.
         */
        private const val OtherContentDp = 384f

        /** At most this much of any spare height goes above the cover (the rest sits below it). */
        private const val MaxExtraTopGapDp = 60f

        fun compute(
            widthPx: Float,
            heightPx: Float,
            statusTopPx: Int,
            navBottomPx: Int,
            sideLeftPx: Int,
            sideRightPx: Int,
            density: Density,
            glass: Boolean = false,
        ): SheetGeometry =
            with(density) {
                val availableDp = (heightPx - statusTopPx - navBottomPx).toDp().value
                // The same layout in Classic and Glass (Phase 12B): only the mini-player's corners differ.
                val other = OtherContentDp
                val artDp = minOf(widthPx.toDp().value - 2 * ScreenSidePadding.value, availableDp - other).coerceAtLeast(140f)
                // On tall phones the cover sits a little lower, so the screen feels balanced.
                val spare = (availableDp - other - artDp).coerceAtLeast(0f)
                val gapDp = ArtworkTopGap.value + minOf(spare * 0.5f, MaxExtraTopGapDp)
                val artPx = artDp.dp.toPx()
                SheetGeometry(
                    miniLeft = 8.dp.toPx() + sideLeftPx,
                    miniRight = 8.dp.toPx() + sideRightPx,
                    miniHeight = AuraSizes.miniPlayerHeight.toPx(),
                    miniArt = AuraSizes.miniPlayerArtwork.toPx(),
                    miniArtInset = MiniArtworkInset.toPx(),
                    // Glass: a rounder floating card.
                    miniCorner = (if (glass) GlassMiniCorner else 8.dp).toPx(),
                    miniArtCorner = 4.dp.toPx(),
                    artLeft = (widthPx - artPx) / 2f,
                    artTop = statusTopPx + (HeaderHeight.value + gapDp).dp.toPx(),
                    artSize = artPx,
                    artSizeDp = artDp.dp,
                    artTopGapDp = gapDp.dp,
                    artCorner = 12.dp.toPx(),
                    artShadow = 22.dp.toPx(),
                    mainHeightDp = (heightPx - navBottomPx).toDp() - CardPeek,
                )
            }
    }
}

/**
 * The player: a mini-player above the bottom bar that grows into the full-screen
 * player. Tap or swipe it up to open; swipe down (or press back) to close. It
 * follows the finger, and the cover art flies between its small and big spots.
 *
 * Everything that moves is worked out from [PlayerSheetState.fraction] (and the
 * page's scroll position) inside layout/drawing code, so animating never re-builds
 * the screen (that's what keeps it smooth).
 *
 * @param collapsedTop where the mini-player's top edge sits, in pixels from the screen top.
 * @param appear 0 → 1 as the mini-player first slides in.
 */
@Composable
fun PlayerSheet(
    sheet: PlayerSheetState,
    song: Song,
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    error: PlaybackFailure?,
    liked: Boolean,
    effects: EffectsUiState,
    lyrics: LyricsUiState,
    source: PlaySource?,
    artistAbout: ArtistAboutUiState,
    onRetryLyrics: () -> Unit,
    actions: PlayerActions,
    collapsedTop: () -> Float,
    appear: () -> Float,
    modifier: Modifier = Modifier,
    /** "Use palette colour in the player": the palette's accent instead of the cover's colours. */
    usePaletteColors: Boolean = false,
) {
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val colorLoader = LocalContext.current.appGraph.artworkColors

    // Background colours from the cover art; they cross-fade when the song changes.
    var coverColors by remember {
        mutableStateOf(song.artworkUrl?.let(colorLoader::cached) ?: PlayerColors.fallbackFor(song.id))
    }
    LaunchedEffect(song.id, song.artworkUrl) {
        coverColors = song.artworkUrl?.let { colorLoader.load(it) } ?: PlayerColors.fallbackFor(song.id)
    }
    // Get the next song's colours ready so the fade starts the instant it plays.
    LaunchedEffect(state.nextSong?.artworkUrl) { state.nextSong?.artworkUrl?.let { colorLoader.load(it) } }
    // The palette only steps in for covers without a vibrant colour, or when the owner chose
    // "Use palette colour in the player".
    val theme = AuraTheme.colors
    val paletteAccent = LocalAuraPalette.current.accent
    val colors = remember(coverColors, paletteAccent, usePaletteColors) {
        if (usePaletteColors) PlayerColors.fromPalette(paletteAccent) else coverColors.copy(fallbackAccent = paletteAccent)
    }
    // A new song fades slowly; a new palette fades as fast as the rest of the app.
    val lastCover = remember { arrayOf(coverColors) }
    val songChanged = remember(colors) { (lastCover[0] != coverColors).also { lastCover[0] = coverColors } }
    val paletteFade = if (LocalReduceMotion.current) 0 else PALETTE_FADE_MS
    val fade = tween<Color>(if (songChanged) 900 else paletteFade)
    val top by animateColorAsState(colors.top, fade, label = "playerTop")
    val bottom by animateColorAsState(colors.bottom, fade, label = "playerBottom")
    val accent by animateColorAsState(colors.accent, fade, label = "playerAccent")
    val onAccent by animateColorAsState(colors.onAccent, fade, label = "playerOnAccent")
    val lyricsCard by animateColorAsState(colors.lyricsCard, fade, label = "playerLyricsCard")
    val card by animateColorAsState(colors.card, fade, label = "playerCard")
    val miniColor by animateColorAsState(colors.mini, tween(if (songChanged) 600 else paletteFade), label = "playerMini")
    // The cards read the fading colours while drawing (no rebuild while they fade).
    val liveColors = remember {
        { PlayerShades(accent, lyricsCard, card, top, bottom, theme.background) }
    }

    val fullyOpen by remember { derivedStateOf { sheet.fraction >= 1f } }
    val closed by remember { derivedStateOf { sheet.fraction <= 0f } }
    val showMini by remember { derivedStateOf { sheet.fraction < 0.22f } }
    // The full player's buttons only take touches once it is clearly visible (see the touch guard below).
    val contentTouchable by remember { derivedStateOf { sheet.fraction > ContentTouchableFrom } }
    var queueOpen by remember { mutableStateOf(false) }
    var effectsOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }
    var equalizerOpen by remember { mutableStateOf(false) }
    val lyricsPanel = rememberLyricsPanelState()
    val reduce = LocalReduceMotion.current
    sheet.reduced = reduce
        val scroll = rememberScrollState()
    // The bass, live from the music: drives the glow behind the cover and its gentle "breathing".
    // (Paused under the Sound effects sheet: it is hidden behind blurred glass, so no need to repaint it.)
    val bass = rememberLiveBass(running = fullyOpen && state.isPlaying && !reduce && !lyricsPanel.isOpen && !effectsOpen)
    // Slowed + reverb switched on: a slow-motion ripple across the cover (1 = not showing).
    val ripple = remember { Animatable(1f) }
    var effectWasOn by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(effects.isOn) {
        val before = effectWasOn
        effectWasOn = effects.isOn
        if (before == false && effects.isOn && !reduce) ripple.playRipple()
    }
    // Closing the player also tucks the lyrics away and goes back to the top of the page.
    LaunchedEffect(sheet.isOpen) { if (!sheet.isOpen) lyricsPanel.snapTo(SheetStop.Hidden) }
    LaunchedEffect(closed) { if (closed) scroll.scrollTo(0) }

    // The short "Slowed + reverb on" note after the pill is tapped.
    var snack by remember { mutableStateOf<String?>(null) }
    var snackCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(snackCount) {
        if (snack != null) {
            delay(1_800)
            snack = null
        }
    }
    val presetName = presetLabel(effects.settings?.preset ?: EffectPreset.SlowedReverb)
    val snackOn = stringResource(R.string.effects_snack_on, presetName)
    val snackOff = stringResource(R.string.effects_snack_off, presetName)
    val toggleEffect = {
        snack = if (effects.isOn) snackOff else snackOn
        snackCount++
        actions.effects.toggle()
    }

    // Back: the lyrics panel closes first (it has its own Back, above the player's), then the player.
    // The check here is only a backstop in case the player's Back was registered later.
    DisposableEffect(sheet, lyricsPanel) {
        sheet.backInterceptor = { if (lyricsPanel.isOpen) { lyricsPanel.close(); true } else false }
        onDispose { sheet.backInterceptor = null }
    }
    val contentActions = remember(actions, onRetryLyrics) { actions.copy(retryLyrics = onRetryLyrics) }

    // Pulling the page down from its very top closes the player (it follows the finger),
    // and pushing back up re-opens it. (A fling that reaches the top does not close it.)
    val pullToClose = remember(sheet) { sheet.nestedScrollConnection(flingIntoSheet = false) }

    val liveOnAccent = remember { { onAccent } }
    val backgroundAt = remember { { p: Float -> liveColors().backgroundAt(p) } }
    CompositionLocalProvider(LocalOnPlayerAccent provides liveOnAccent, LocalPlayerBackground provides backgroundAt) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val statusTop = WindowInsets.statusBars.getTop(density)
            val navBottom = WindowInsets.navigationBars.getBottom(density)
            // Side navigation buttons / camera cut-out (landscape): the mini-player card keeps clear of them.
            val sides = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
            val layoutDirection = LocalLayoutDirection.current
            val sideLeft = sides.getLeft(density, layoutDirection)
            val sideRight = sides.getRight(density, layoutDirection)
            val glass = LocalGlass.current
            val g = remember(widthPx, heightPx, statusTop, navBottom, sideLeft, sideRight, density, glass.isGlass) {
                SheetGeometry.compute(widthPx, heightPx, statusTop, navBottom, sideLeft, sideRight, density, glass.isGlass)
            }
            val sheetDrag = rememberPlayerSheetDrag(sheet, scroll)
            val openLabel = stringResource(R.string.player_expand)

            // The sheet itself: its size and position slide from the mini-player's box to the whole screen.
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val f = sheet.fraction
                        val collapsed = collapsedTop()
                        sheet.travelPx = collapsed.coerceAtLeast(1f)
                        val left = lerp(g.miniLeft, 0f, f)
                        val right = lerp(g.miniRight, 0f, f)
                        val top = lerp(collapsed, 0f, f)
                        val width = (widthPx - left - right).roundToInt().coerceAtLeast(1)
                        val height = lerp(g.miniHeight, heightPx, f).roundToInt().coerceAtLeast(1)
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(left.roundToInt(), top.roundToInt())
                        }
                    }
                    .graphicsLayer {
                        // Mini-player entrance: fade in and rise slightly.
                        val a = appear()
                        alpha = a
                        translationY = (1f - a) * 24.dp.toPx()
                    }
                    .bouncyClickable(pressedScale = 0.98f, enabled = !sheet.isOpen, onClickLabel = openLabel) {
                        haptics.tap()
                        sheet.expand()
                    }
                    .graphicsLayer {
                        val f = sheet.fraction
                        clip = true
                        shape = RoundedCornerShape(lerp(g.miniCorner, 0f, f * f))
                    }
                    .drawBehind {
                        // The mini-player card: one solid, darkened cover colour, fading out as the sheet opens.
                        // (Glass: the frosted card below instead.)
                        val alpha = (1f - sheet.fraction * 3f).coerceIn(0f, 1f)
                        if (alpha > 0f && !glass.isGlass) drawRect(miniColor, alpha = alpha)
                    }
                    .then(sheetDrag),
            ) {
                // Glass: the mini-player is a frosted card (live blur of the page behind), fading out
                // as the sheet opens. Only there while the mini-player shows, so the open player never blurs.
                if (glass.isGlass && showMini) {
                    GlassMiniCard(
                        corner = GlassMiniCorner,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = (1f - sheet.fraction * 3f).coerceIn(0f, 1f) },
                    )
                }
                // A full-screen-sized layer, shifted so it stays put on screen while the sheet's
                // edges move: opening the sheet "uncovers" the full player rather than stretching it.
                Box(
                    Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(Constraints.fixed(widthPx.roundToInt(), heightPx.roundToInt()))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                val f = sheet.fraction
                                if (f > 0f) {
                                    placeable.place(-lerp(g.miniLeft, 0f, f).roundToInt(), -lerp(collapsedTop(), 0f, f).roundToInt())
                                }
                            }
                        }
                        .drawBehind {
                            // The same background in Classic and Glass (Phase 12B).
                            val alpha = (sheet.fraction / 0.3f).coerceIn(0f, 1f)
                            drawRect(
                                playerBackgroundBrush(top, bottom, theme.background),
                                alpha = alpha,
                            )
                            // Fine grain hides the 8-bit steps of this long, slow gradient. Kept faint: on
                            // the near-black bottom of the page a stronger grain shows as single bright dots.
                            drawGrain(PlayerGrain * alpha)
                        },
                ) {
                    FullPlayerContent(
                        state = state,
                        progress = progress,
                        liked = liked,
                        effects = effects,
                        lyrics = lyrics,
                        lyricsPanel = lyricsPanel,
                        source = source,
                        artistAbout = artistAbout,
                        colors = liveColors,
                        active = fullyOpen,
                        visible = !closed,
                        scroll = scroll,
                        mainHeight = g.mainHeightDp,
                        artworkTopGap = g.artTopGapDp,
                        artworkSize = g.artSizeDp,
                        actions = contentActions,
                        onCollapse = sheet::close,
                        onOpenQueue = { queueOpen = true },
                        onOpenEffects = { effectsOpen = true },
                        onToggleEffect = toggleEffect,
                        onOpenSleepTimer = { sleepOpen = true },
                        onOpenEqualizer = { equalizerOpen = true },
                        modifier = Modifier
                            .nestedScroll(pullToClose)
                            .graphicsLayer {
                                val shown = ((sheet.fraction - 0.4f) / 0.6f).coerceIn(0f, 1f)
                                alpha = shown
                                translationY = (1f - shown) * 40.dp.toPx()
                            },
                    )

                    // The cover art. Laid out at its full-player size and spot, then shrunk and
                    // moved with cheap graphics transforms to sit exactly on the mini-player's cover.
                    // It scrolls up with the page.
                    val artScale = {
                        lerp(g.miniArt, g.artSize, sheet.fraction) / g.artSize
                    }
                    val artCorner = { lerp(g.miniArtCorner, g.artCorner, sheet.fraction) / artScale() }
                    // The same spot and movement for the glow behind the cover, the cover and the ripple on it.
                    val artPlacement = Modifier
                        .offset { IntOffset(g.artLeft.roundToInt(), g.artTop.roundToInt()) }
                        .size(g.artSizeDp)
                        .graphicsLayer {
                            val f = sheet.fraction
                            val miniLeft = g.miniLeft + g.miniArtInset
                            val miniTop = collapsedTop() + (g.miniHeight - g.miniArt) / 2f
                            transformOrigin = TransformOrigin(0f, 0f)
                            val scale = artScale()
                            // While the ripple plays, the cover sinks a touch and floats back, slowly.
                            val r = ripple.value
                            val dip = if (r < 1f) 1f - 0.035f * sin(PI.toFloat() * r) else 1f
                            // …and it "breathes" with the bass: 1.00 → 1.02 on a strong kick.
                            val breathe = 1f + ArtworkBreath * bass.level * f
                            val grow = dip * breathe
                            scaleX = scale * grow
                            scaleY = scale * grow
                            val centre = g.artSize * scale * (1f - grow) / 2f
                            translationX = lerp(miniLeft, g.artLeft, f) - g.artLeft + centre
                            translationY = lerp(miniTop, g.artTop - scroll.value, f) - g.artTop + centre
                            alpha = if (f > 0f) 1f else 0f
                        }
                    Box(
                        artPlacement.drawBehind {
                            drawArtworkHalo(bass.level, accent, sheet.fraction, artCorner(), ripple.value, theme.accentSecondary)
                        },
                    )
                    ArtworkSwitcher(
                        current = song,
                        previous = state.previousSong,
                        next = state.nextSong,
                        swipeEnabled = fullyOpen,
                        cornerRadiusPx = artCorner,
                        shadowElevationPx = { g.artShadow * sheet.fraction * sheet.fraction },
                        onSwipeNext = actions.swipeNext,
                        onSwipePrevious = actions.swipePrevious,
                        modifier = artPlacement,
                    )
                    Box(artPlacement.drawBehind { drawArtworkRipple(ripple.value, artCorner(), theme.glowDeep) })

                    // "Couldn't play …" floats over the bottom of the cover, so the screen never jumps.
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .offset { IntOffset(g.artLeft.roundToInt(), (g.artTop - scroll.value).roundToInt()) }
                            .size(g.artSizeDp)
                            .graphicsLayer { alpha = ((sheet.fraction - 0.6f) / 0.4f).coerceIn(0f, 1f) },
                    ) {
                        AnimatedVisibility(
                            visible = error != null && !closed,
                            enter = fadeIn() + slideInVertically { it / 3 },
                            exit = fadeOut(),
                        ) {
                            var shown by remember { mutableStateOf(error) }
                            error?.let { shown = it }
                            shown?.let {
                                PlaybackErrorBanner(
                                    failure = it,
                                    onRetry = actions.retry,
                                    onDismiss = actions.dismissError,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                        }
                    }

                    // Touch guard: while the full player is still (nearly) see-through, its buttons
                    // (⌄, "Playing from", ⋮, …) sit invisibly under the finger. Until it is clearly
                    // visible, every touch here goes to the sheet itself instead: tap = open, drag = move.
                    if (!contentTouchable) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                        )
                    }
                }

                // Once the page is scrolled, a soft band of the cover colour behind the status bar
                // keeps the clock and icons readable over the cards.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { (statusTop + 24.dp.roundToPx()).toDp() })
                        .graphicsLayer { alpha = (scroll.value / 64.dp.toPx()).coerceIn(0f, 1f) * (sheet.fraction - 0.6f).coerceAtLeast(0f) / 0.4f }
                        .drawBehind { drawRect(Brush.verticalGradient(0f to top, 0.6f to top.copy(alpha = 0.85f), 1f to top.copy(alpha = 0f))) },
                )

                // Lyrics slide up over everything in the full player (including the cover).
                LyricsPanel(
                    panel = lyricsPanel,
                    lyrics = lyrics,
                    song = song,
                    state = state,
                    progress = progress,
                    topColor = { top },
                    bottomColor = { bottom },
                    actions = actions,
                    onRetry = onRetryLyrics,
                )

                if (showMini) {
                    MiniPlayerContent(
                        song = song,
                        state = state,
                        progress = progress,
                        liked = liked,
                        onToggleLike = actions.toggleLike,
                        effectOn = effects.isOn,
                        effectAccent = { accent },
                        likeAccent = { accent.liftedAgainst(if (glass.isGlass) theme.glassTint() else miniColor) },
                        showArtwork = { sheet.fraction <= 0f },
                        progressRunning = closed,
                        onTogglePlay = actions.togglePlayPause,
                        modifier = Modifier.graphicsLayer {
                            alpha = (1f - sheet.fraction / 0.2f).coerceIn(0f, 1f)
                        },
                    )
                }

                // The short note after switching slowed + reverb.
                EffectSnackbar(
                    text = snack.takeIf { !closed },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 4.dp),
                )
            }
        }

        if (queueOpen) {
            QueueSheet(
                state = state,
                tint = colors.top,
                onDismiss = { queueOpen = false },
                onPlay = actions.playQueueItem,
                onMove = actions.moveInQueue,
                onRemove = actions.removeFromQueue,
                onClear = actions.clearQueue,
                controls = { PlayerControls(state = state, actions = actions, compact = true, accent = { accent }) },
            )
        }

        if (effectsOpen) {
            SoundEffectsSheet(
                effects = effects,
                accent = { accent },
                actions = actions.effects,
                onDismiss = { effectsOpen = false },
                playing = state.isPlaying,
            )
        }

        if (sleepOpen) {
            SleepTimerSheet(tint = colors.top, hasSong = true, onDismiss = { sleepOpen = false })
        }

        if (equalizerOpen) {
            EqualizerSheet(tint = colors.top, onDismiss = { equalizerOpen = false })
        }
    }
}

/**
 * Dragging the mini-player or the cover: when the player is fully open, an upward
 * drag (or a downward one while scrolled) moves the page; otherwise it moves the sheet.
 */
@Composable
internal fun rememberPlayerSheetDrag(sheet: PlayerSheetState, scroll: ScrollState): Modifier {
    val dragState = rememberDraggableState { delta ->
        if (sheet.fraction >= 1f && (delta < 0f || scroll.value > 0)) {
            val scrolled = scroll.dispatchRawDelta(-delta)
            val rest = delta + scrolled
            if (rest > 0f) sheet.dragBy(rest)
        } else {
            sheet.dragBy(delta)
        }
    }
    val pageFling = ScrollableDefaults.flingBehavior()
    return Modifier
        // Watches every finger on the player (before any button sees it), for the safety net.
        .sheetFingerWatcher(sheet)
        .draggable(
            state = dragState,
            orientation = Orientation.Vertical,
            onDragStopped = { velocity ->
                if (sheet.fraction < 1f) {
                    // The on-screen speed: the sheet moves with the finger, so the drag's own speed reads ~0.
                    sheet.settleAfterRelease(velocity)
                } else if (scroll.value > 0) {
                    scroll.scroll { with(pageFling) { performFling(-velocity) } }
                }
            },
        )
}

/** A message near the bottom in the LYRIX snackbar style: "Slowed + reverb on". Read out by screen readers too. */
@Composable
private fun EffectSnackbar(text: String?, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(text) }
    if (text != null) shown = text
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 },
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .background(AuraTheme.colors.snackbar, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Icon(AuraIcons.SlowedReverbOn, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
            Spacer(Modifier.width(8.dp))
            Text(shown.orEmpty(), style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}
