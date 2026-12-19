package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraIconSize
import android.os.SystemClock
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.aura.music.R
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraSheetState
import com.aura.music.ui.components.nestedScrollConnection
import com.aura.music.ui.components.rememberAuraSheetState
import com.aura.music.ui.components.sheetDrag
import com.aura.music.ui.components.sheetFingerWatcher
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.errorMessage
import com.aura.music.ui.components.errorTitle
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmer
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch

private val PanelSpring = spring<Float>(dampingRatio = 0.9f, stiffness = 420f)

/** The panel's top corners while it is lifted off the player. */
private val PanelCorner = 20.dp

/** Lines light up this much early, so the highlight lands as the singer starts, not after. */
private const val LYRIC_LEAD_MS = 150L

/** After the owner scrolls the lyrics by hand, wait this long before following the song again. */
private const val FOLLOW_PAUSE_MS = 3_000L

/**
 * How far the lyrics panel is pulled up over the full player: 0 = hidden, 1 = covering it.
 * It is the shared [AuraSheetState]: exactly two resting places (hidden, open), every drag
 * step applied at once, every release / arrow / Back going through one animation that always
 * lands on a stop, and a 400 ms safety net.
 */
typealias LyricsPanelState = AuraSheetState

@Composable
fun rememberLyricsPanelState(): LyricsPanelState {
    val panel = rememberAuraSheetState(tag = "LyricsSheet", spring = PanelSpring)
    // Its own Back, switched on the instant it starts opening and placed above the player's
    // (so Back closes the lyrics first, even while the panel is still moving).
    val backOwner = LocalOnBackPressedDispatcherOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(panel, backOwner, lifecycleOwner) {
        backOwner?.onBackPressedDispatcher?.let { panel.attachBack(it, lifecycleOwner) }
        onDispose { panel.detachBack() }
    }
    return panel
}

/**
 * Which synced line is being sung now. It wakes up exactly when the next line is
 * due (worked out with the current playback speed, so slowed + reverb stays in
 * sync), instead of checking every frame.
 */
@Composable
fun rememberCurrentLyricLine(lyrics: Lyrics?, progress: StateFlow<PlaybackProgress>, running: Boolean): State<Int> {
    val index = remember(lyrics) { mutableIntStateOf(-1) }
    LaunchedEffect(lyrics, running) {
        if (lyrics == null || !lyrics.isSynced) return@LaunchedEffect
        index.intValue = lyrics.lineIndexAt(progress.value.positionAt(System.nanoTime()) + LYRIC_LEAD_MS)
        if (!running) return@LaunchedEffect
        progress.collectLatest { p ->
            while (true) {
                val position = p.positionAt(System.nanoTime()) + LYRIC_LEAD_MS
                val i = lyrics.lineIndexAt(position)
                index.intValue = i
                if (!p.isAdvancing) break
                val next = lyrics.lines.getOrNull(i + 1) ?: break
                val waitMs = ((next.timeMs - position) / p.speed.coerceAtLeast(0.1f)).toLong()
                delay(waitMs.coerceIn(16, 10_000))
            }
        }
    }
    return index
}

/**
 * The lyrics panel: slides up over the full player. Synced lyrics highlight the
 * line being sung and scroll to keep it in view; tap a line to jump there.
 * Scrolling by hand pauses the following for a few seconds. Pull down (or press
 * back, or tap the arrow) to close it.
 */
@Composable
fun LyricsPanel(
    panel: LyricsPanelState,
    lyrics: LyricsUiState,
    song: Song,
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    topColor: () -> Color,
    bottomColor: () -> Color,
    actions: PlayerActions,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible by remember { derivedStateOf { panel.fraction > 0f } }
    val colors = AuraTheme.colors
    BoxWithConstraints(modifier.fillMaxSize()) {
        val heightPx = constraints.maxHeight.toFloat()
        panel.travelPx = heightPx
        if (!visible) return@BoxWithConstraints

        // The lyrics list scrolls first; the panel only moves once the list is at its top.
        val nested = remember(panel) { panel.nestedScrollConnection(flingIntoSheet = true) }

        // The player behind darkens as the panel rises (drawn from the one panel value).
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.6f * panel.fraction) },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = panel.fraction
                    translationY = (1f - f) * heightPx
                    // Rounded top corners while it is lifted off, square once it covers the player.
                    shape = RoundedCornerShape(topStart = PanelCorner * (1f - f), topEnd = PanelCorner * (1f - f))
                    clip = true
                }
                .drawBehind {
                    // The same in Classic and Glass (Phase 12B).
                    drawRect(
                        Brush.verticalGradient(
                            listOf(lerp(topColor(), colors.background, 0.2f), lerp(bottomColor(), colors.background, 0.6f)),
                        ),
                    )
                }
                .sheetFingerWatcher(panel)
                // Taps on empty space must not fall through to the player underneath.
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(nested),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                PanelHeader(panel = panel, song = song)
                Box(Modifier.weight(1f)) {
                    LyricsBody(
                        panel = panel,
                        lyrics = lyrics,
                        progress = progress,
                        running = panel.isOpen,
                        onSeek = actions.seekTo,
                        onRetry = onRetry,
                    )
                }
                // Play/pause and the seek bar, so the panel can stay open while listening.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
                ) {
                    PlayPauseButton(
                        isPlaying = state.isPlaying,
                        isLoading = state.isLoading,
                        onClick = actions.togglePlayPause,
                        size = 52.dp,
                        filled = true,
                    )
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.weight(1f)) {
                        LiveSeekBar(progress = progress, durationMs = state.durationMs, running = panel.isOpen, onSeek = actions.seekTo)
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(panel: LyricsPanelState, song: Song) {
    val haptics = rememberHaptics()
    // The handle, the arrow and the song name always drag the panel directly.
    Column(
        Modifier
            .fillMaxWidth()
            .sheetDrag(panel),
    ) {
        Box(
            Modifier
                .padding(top = 8.dp)
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 4.dp)
                .clip(PillShape)
                .background(Color.White.copy(alpha = 0.35f)),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.82f) {
                        haptics.tap()
                        panel.close()
                    },
            ) {
                Icon(AuraIcons.ChevronDown, contentDescription = stringResource(R.string.lyrics_close), tint = Color.White, modifier = Modifier.size(AuraIconSize.Large))
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LyricsBody(
    panel: LyricsPanelState,
    lyrics: LyricsUiState,
    progress: StateFlow<PlaybackProgress>,
    running: Boolean,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    val mode = when (lyrics) {
        LyricsUiState.None, LyricsUiState.Loading -> 0
        is LyricsUiState.Error -> 1
        LyricsUiState.NotFound -> 2
        is LyricsUiState.Found -> when {
            lyrics.lyrics.isSynced -> 3
            lyrics.lyrics.instrumental -> 5
            else -> 4
        }
    }
    AnimatedContent(
        targetState = mode,
        transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(160)) },
        label = "lyricsBody",
        modifier = Modifier.fillMaxSize(),
    ) { shown ->
        when (shown) {
            0 -> LyricsLoading()
            1 -> {
                val kind = (lyrics as? LyricsUiState.Error)?.kind ?: ErrorKind.Unknown
                LyricsMessage(
                    title = errorTitle(kind),
                    message = errorMessage(kind),
                    actionLabel = stringResource(R.string.action_try_again),
                    onAction = onRetry,
                )
            }
            2 -> LyricsMessage(
                title = stringResource(R.string.lyrics_none_title),
                message = stringResource(R.string.lyrics_none_message),
            )
            5 -> LyricsMessage(
                title = stringResource(R.string.lyrics_instrumental_title),
                message = stringResource(R.string.lyrics_instrumental_message),
            )
            else -> {
                val found = (lyrics as? LyricsUiState.Found)?.lyrics ?: return@AnimatedContent
                if (shown == 3) SyncedLyrics(panel, found, progress, running, onSeek) else PlainLyrics(found.plain.orEmpty())
            }
        }
    }
}

@Composable
private fun SyncedLyrics(panel: LyricsPanelState, lyrics: Lyrics, progress: StateFlow<PlaybackProgress>, running: Boolean, onSeek: (Long) -> Unit) {
    val haptics = rememberHaptics()
    val current by rememberCurrentLyricLine(lyrics, progress, running)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // When to start following the song again (Long.MAX_VALUE while a finger is on the panel).
    var followFrom by remember { mutableLongStateOf(0L) }
    var placed by remember(lyrics) { mutableStateOf(false) }

    // A finger anywhere on the panel (the list, the header, the seek bar) pauses following;
    // it starts again 3 s after the finger lifts. (A tap on a line sets it back to "now" itself.)
    LaunchedEffect(panel) {
        var touched = false
        snapshotFlow { panel.fingerDown }.collect { down ->
            if (down) {
                touched = true
                followFrom = Long.MAX_VALUE
            } else if (touched) {
                touched = false
                if (followFrom == Long.MAX_VALUE) followFrom = SystemClock.uptimeMillis() + FOLLOW_PAUSE_MS
            }
        }
    }
    // Following also waits while the panel is moving (being dragged, settling, opening or closing).
    val panelSteady by remember(panel) { derivedStateOf { panel.isOpen && panel.isAtRest } }
    LaunchedEffect(current, followFrom, lyrics, panelSteady) {
        if (placed && (followFrom == Long.MAX_VALUE || !panelSteady)) return@LaunchedEffect
        val wait = followFrom - SystemClock.uptimeMillis()
        if (placed && wait > 0) delay(wait)
        // The very first jump (to where the song is) is instant and happens even while the
        // panel slides in, so it never opens on an empty or scrolling list.
        listState.bringLineToAnchor(current.coerceAtLeast(0), animated = placed)
        placed = true
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val anchorPad = maxHeight * 0.3f
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = anchorPad, bottom = maxHeight * 0.55f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxSize()
                // Hidden until it has jumped to the current line, so opening never shows a scroll.
                .graphicsLayer { alpha = if (placed) 1f else 0f },
        ) {
            itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
                val emphasis by animateFloatAsState(if (i == current) 1f else 0f, tween(420, easing = FastOutSlowInEasing), label = "lyricLine")
                val passed = i < current
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = lerp(if (passed) 0.5f else 0.32f, 1f, emphasis)
                            // Fade each drawing step instead of the whole line as one picture:
                            // that picture would be cut off at the line's edges and clip the glow.
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            val scale = lerp(0.94f, 1f, emphasis)
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .clickable(
                            interactionSource = press,
                            indication = null,
                            onClickLabel = stringResource(R.string.lyrics_seek_here),
                        ) {
                            haptics.tap()
                            onSeek(line.timeMs)
                            followFrom = 0L
                            scope.launch { listState.bringLineToAnchor(i, animated = true) }
                        },
                ) {
                    // The rounded press highlight sits behind the words; the words (and their glow) aren't clipped.
                    Box(
                        Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .indication(press, ripple()),
                    )
                    Text(
                        text = line.text.ifEmpty { "♪" },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            // Long lines wrap into two even halves (mixed Sinhala + English
                            // lines otherwise leave one word dangling on the second line).
                            lineBreak = LineBreak.Heading,
                            shadow = Shadow(Color.White.copy(alpha = 0.35f * emphasis), blurRadius = 28f * emphasis),
                        ),
                        color = Color.White,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

/** Scrolls so line [index] sits about a third of the way down the panel. */
private suspend fun LazyListState.bringLineToAnchor(index: Int, animated: Boolean) {
    fun target(): Float? {
        val info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        val anchor = layoutInfo.viewportSize.height * 0.3f
        // Item offsets start after the top padding; the visible top is at viewportStartOffset.
        return (info.offset - layoutInfo.viewportStartOffset) - anchor
    }
    // The very first time, wait until the list has been measured.
    if (layoutInfo.totalItemsCount == 0) snapshotFlow { layoutInfo.totalItemsCount }.first { it > 0 }
    var delta = target()
    if (delta == null) {
        if (index >= layoutInfo.totalItemsCount) return
        scrollToItem(index)
        delta = target() ?: return
    }
    if (kotlin.math.abs(delta) < 1f) return // already there: nothing to start (or to cancel)
    if (animated) animateScrollBy(delta, tween(650, easing = FastOutSlowInEasing)) else scrollBy(delta)
}

@Composable
private fun PlainLyrics(text: String) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Text(
            stringResource(R.string.lyrics_not_synced),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
                .clip(PillShape)
                .background(Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text.trim(),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White.copy(alpha = 0.92f),
        )
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun LyricsLoading() {
    val widths = listOf(0.82f, 0.6f, 0.9f, 0.5f, 0.74f, 0.66f, 0.85f)
    Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 40.dp),
    ) {
        widths.forEach { w ->
            Box(
                Modifier
                    .fillMaxWidth(w)
                    .height(24.dp)
                    .shimmer(RoundedCornerShape(8.dp)),
            )
        }
    }
}

/** A friendly centred message (no lyrics, instrumental, or an error with "Try again"). */
@Composable
private fun LyricsMessage(title: String, message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp)
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 24.dp.toPx()
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f)),
        ) {
            Icon(AuraIcons.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.XLarge))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            AuraButton(text = actionLabel, onClick = onAction)
        }
    }
}
