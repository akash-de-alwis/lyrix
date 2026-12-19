package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.rememberAuraSheetState
import com.aura.music.ui.components.AuraNotices
import com.aura.music.ui.components.AuraSnackbarHost
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.sheetContentSpring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.player.PlaybackState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.util.formatDuration
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.RectangleShape
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The row being dragged: which one, and where it started (in play order). */
private data class DragStart(val key: String, val from: Int)

/**
 * The queue, as a sheet that slides up over the player. Rows are in the order
 * they'll play. Drag the ≡ handle to reorder, swipe a row
 * sideways to remove it, tap one to play it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    state: PlaybackState,
    tint: Color,
    onDismiss: () -> Unit,
    onPlay: (index: Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (index: Int) -> Unit,
    onClear: () -> Unit,
    /** The small shuffle / previous / play / next / repeat row along the bottom. */
    controls: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val clearedMessage = stringResource(R.string.queue_cleared)
    val background = lerp(AuraTheme.colors.background, tint, 0.12f)

    // The list keeps its own copy so drags and removals show instantly;
    // it is refreshed from the player whenever nothing is being dragged.
    val fromPlayer = remember(state.queue, state.playOrder, state.currentIndex) { queueEntries(state) }
    var entries by remember { mutableStateOf(fromPlayer) }
    var dragStart by remember { mutableStateOf<DragStart?>(null) }
    LaunchedEffect(fromPlayer) { if (dragStart == null) entries = fromPlayer }

    val listState = rememberLazyListState()
    // The list also holds section titles, so moves are worked out by key, and a song
    // dragged over a title simply waits until it reaches the next song.
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val f = entries.indexOfFirst { it.key == from.key }
        val t = entries.indexOfFirst { it.key == to.key }
        if (f >= 0 && t >= 0) {
            entries = entries.toMutableList().apply { add(t, removeAt(f)) }
            haptics.tick()
        }
    }
    // Sections, as in the reference: what already played (dimmed), Now playing, Next up.
    // Worked out from the list's own order, so they follow a drag straight away.
    val currentAt = entries.indexOfFirst { it.isCurrent }
    val played = if (currentAt > 0) entries.subList(0, currentAt) else emptyList()
    val current = entries.getOrNull(currentAt)
    val upcoming = if (currentAt >= 0) entries.drop(currentAt + 1) else entries
    // Open with "Now playing" at the top (played songs are above it, a scroll away).
    LaunchedEffect(Unit) {
        if (played.isNotEmpty()) listState.scrollToItem(played.size + 1)
    }
    // Messages shown inside the sheet (the app's own message bar is underneath it).
    val notices = remember { AuraNotices() }

    // One queue line: drag it by its ≡ handle, swipe it away, or tap it to play.
    val queueItem: @Composable LazyItemScope.(QueueEntry) -> Unit = { entry ->
        ReorderableItem(reorderState, key = entry.key) { isDragging ->
            QueueRow(
                entry = entry,
                isDragging = isDragging,
                isPlaying = state.isPlaying,
                background = background,
                onClick = {
                    haptics.tap()
                    onPlay(entry.index)
                },
                onRemove = {
                    entries = entries.filterNot { it.key == entry.key }
                    onRemove(entry.index)
                },
                onDragStarted = {
                    dragStart = DragStart(entry.key, entries.indexOfFirst { it.key == entry.key })
                    haptics.threshold()
                },
                onDragStopped = {
                    val start = dragStart
                    dragStart = null
                    haptics.release()
                    val to = entries.indexOfFirst { it.key == start?.key }
                    if (start != null && to >= 0 && to != start.from) onMove(start.from, to)
                },
            )
        }
    }

    // Full screen, like the reference's queue: ✕ top-left, the title centred, the list in
    // sections and the play controls along the bottom.
    AuraBottomSheet(
        onDismiss = onDismiss,
        state = rememberAuraSheetState(tag = "QueueSheet"),
        containerColor = background,
        fullScreen = true,
    ) { sheet ->
        Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            QueueHeader(
                count = entries.size,
                canClear = entries.size > 1,
                onClose = {
                    haptics.tap()
                    sheet.close()
                },
                onClear = {
                    haptics.confirm()
                    onClear()
                    notices.show(clearedMessage)
                },
            )
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                fun section(key: String, title: Int) = item(key = key) {
                    Text(
                        stringResource(title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 6.dp),
                    )
                }
                if (played.isNotEmpty()) section("section-played", R.string.queue_section_played)
                items(played, key = { it.key }) { entry -> queueItem(entry) }
                if (current != null) {
                    section("section-now", R.string.player_now_playing)
                    item(key = current.key) { queueItem(current) }
                }
                if (upcoming.isNotEmpty()) section("section-next", R.string.player_up_next)
                items(upcoming, key = { it.key }) { entry -> queueItem(entry) }
                if (entries.size <= 1) {
                    item(key = "empty") {
                        EmptyState(
                            icon = AuraIcons.Queue,
                            title = stringResource(R.string.queue_empty_title),
                            message = stringResource(R.string.queue_empty_message),
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }
            Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) { controls() }
        }
        AuraSnackbarHost(
            notices,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
        )
        }
    }
}

@Composable
private fun QueueHeader(count: Int, canClear: Boolean, onClose: () -> Unit, onClear: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .bouncyClickable(onClickLabel = stringResource(R.string.action_close), onClick = onClose),
        ) {
            Icon(AuraIcons.Close, contentDescription = stringResource(R.string.action_close), modifier = Modifier.size(AuraIconSize.Large))
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleMedium)
            Text(
                pluralStringResource(R.plurals.queue_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
            )
        }
        AuraTextAction(
            text = stringResource(R.string.queue_clear),
            onClick = onClear,
            enabled = canClear,
            icon = AuraIcons.ClearAll,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun ReorderableCollectionItemScope.QueueRow(
    entry: QueueEntry,
    isDragging: Boolean,
    isPlaying: Boolean,
    background: Color,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onDragStarted: () -> Unit,
    onDragStopped: () -> Unit,
) {
    val haptics = rememberHaptics()
    // Swiping a bit over a third of the way across is enough to remove a song.
    val dismissState = rememberSwipeToDismissBoxState(positionalThreshold = { width -> width * 0.35f })
    // A little buzz the moment a swipe has gone far enough to remove the song.
    LaunchedEffect(dismissState.targetValue) {
        if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) haptics.threshold()
    }
    val elevation by animateDpAsState(if (isDragging) 10.dp else 0.dp, label = "queueLift")
    val rowColor by animateColorAsState(
        when {
            isDragging -> lerp(background, Color.White, 0.08f)
            entry.isCurrent -> lerp(background, AuraTheme.colors.accent, 0.16f)
            else -> background
        },
        label = "queueRowColor",
    )
    val description = stringResource(R.string.queue_drag, entry.song.title)

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = { RemoveBackground(dismissState) },
        gesturesEnabled = !entry.isCurrent && !isDragging, // the playing song stays (skip it instead)
        onDismiss = { onRemove() },
    ) {
        Surface(
            color = rowColor,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = elevation,
            modifier = Modifier.graphicsLayer { scaleX = if (isDragging) 1.02f else 1f; scaleY = scaleX },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClickable(pressedScale = 0.98f, onClick = onClick)
                    .padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
            ) {
                Row(Modifier.weight(1f).alpha(if (entry.isPlayed && !isDragging) 0.55f else 1f), verticalAlignment = Alignment.CenterVertically) {
                    SongArtwork(
                        url = entry.song.artworkUrl,
                        seed = entry.song.id,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            entry.song.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (entry.isCurrent) AuraTheme.colors.accentOnDark else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (entry.song.durationMs > 0) {
                                stringResource(R.string.search_result_subtitle, entry.song.artist, formatDuration(entry.song.durationMs))
                            } else {
                                entry.song.artist
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AuraTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (entry.isCurrent) {
                        Spacer(Modifier.width(8.dp))
                        EqualizerIcon(playing = isPlaying, color = AuraTheme.colors.accentOnDark, modifier = Modifier.size(16.dp))
                    }
                }
                // The ≡ handle: drag straight away, no long-press needed.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .draggableHandle(onDragStarted = { onDragStarted() }, onDragStopped = onDragStopped),
                ) {
                    Icon(AuraIcons.DragHandle, contentDescription = description, tint = AuraTheme.colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun RemoveBackground(state: SwipeToDismissBoxState) {
    val direction = state.dismissDirection
    val strength = if (direction == SwipeToDismissBoxValue.Settled) 0f else 1f
    Box(
        contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = Modifier
            .fillMaxSize()
            .background(AuraTones.Error.copy(alpha = 0.85f * strength), RoundedCornerShape(12.dp))
            .padding(horizontal = 24.dp),
    ) {
        Icon(
            AuraIcons.Delete,
            contentDescription = stringResource(R.string.queue_remove),
            tint = Color.White.copy(alpha = strength),
        )
    }
}
