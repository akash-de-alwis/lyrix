package com.aura.music.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.aura.music.domain.model.Song
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.rememberHaptics
import kotlin.math.abs

/** How far (as a share of the cover's width) a swipe must go before letting go skips the song. */
private const val SwipeThreshold = 0.25f

/**
 * The big cover art. Swipe it left for the next song, right for the previous one:
 * the cover follows the finger and the neighbour slides in beside it. When the
 * song changes some other way (buttons, song ended, queue), it slides too.
 *
 * @param cornerRadiusPx / [shadowElevationPx] are read every frame, so the
 *   opening/closing animation can change them without redrawing anything else.
 */
@Composable
fun ArtworkSwitcher(
    current: Song,
    previous: Song?,
    next: Song?,
    swipeEnabled: Boolean,
    cornerRadiusPx: () -> Float,
    shadowElevationPx: () -> Float,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val gapPx = with(density) { 28.dp.toPx() }
    val flingVelocity = with(density) { 900.dp.toPx() }
    var widthPx by remember { mutableFloatStateOf(0f) }
    val step = widthPx + gapPx // distance between neighbouring covers

    val slide = remember { Animatable(0f) } // animated part of the sideways offset
    var drag by remember { mutableFloatStateOf(0f) } // finger part of the offset
    var shown by remember { mutableStateOf(current) } // the cover in the middle
    var outgoingLeft by remember { mutableStateOf<Song?>(null) } // old cover while sliding out
    var outgoingRight by remember { mutableStateOf<Song?>(null) }
    var incoming by remember { mutableStateOf<Song?>(null) } // the song a swipe is sliding in (frozen at release)
    var busy by remember { mutableStateOf(false) } // an automatic slide is running
    var swipedTo by remember { mutableStateOf<String?>(null) } // song a swipe just asked for
    var pastThreshold by remember { mutableStateOf(false) }

    val latestPrevious by rememberUpdatedState(previous)
    val latestNext by rememberUpdatedState(next)

    // The song changed without a swipe: slide the new cover in from the matching side.
    LaunchedEffect(current.id) {
        if (current.id == shown.id || current.id == swipedTo) {
            if (current.id == shown.id) shown = current
            return@LaunchedEffect
        }
        val old = shown
        val wentBack = latestNext?.id == old.id && latestPrevious?.id != old.id
        busy = true
        try {
            shown = current
            drag = 0f
            if (wentBack) {
                outgoingRight = old
                slide.snapTo(-step)
            } else {
                outgoingLeft = old
                slide.snapTo(step)
            }
            slide.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 320f))
        } finally {
            outgoingLeft = null
            outgoingRight = null
            busy = false
        }
    }

    val dragState = rememberDraggableState { delta ->
        val total = slide.value + drag + delta
        val target = if (total < 0) latestNext else latestPrevious
        // Nothing that way: the cover still moves, but stiffly, and springs back.
        drag += if (target != null) delta else delta * 0.3f
        val past = target != null && abs(slide.value + drag) > widthPx * SwipeThreshold
        if (past != pastThreshold) {
            pastThreshold = past
            if (past) haptics.threshold()
        }
    }

    Box(
        modifier
            .onSizeChanged { widthPx = it.width.toFloat() }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = swipeEnabled && !busy,
                onDragStarted = { slide.stop() },
                onDragStopped = { velocity ->
                    val start = slide.value + drag
                    drag = 0f
                    pastThreshold = false
                    busy = true
                    try {
                        slide.snapTo(start)
                        val wantsNext = (start < -widthPx * SwipeThreshold || velocity < -flingVelocity) && velocity <= flingVelocity
                        val wantsPrevious = (start > widthPx * SwipeThreshold || velocity > flingVelocity) && velocity >= -flingVelocity
                        val target = when {
                            wantsNext -> latestNext
                            wantsPrevious -> latestPrevious
                            else -> null
                        }
                        if (target == null) {
                            slide.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 500f), initialVelocity = velocity)
                        } else {
                            // Ask the player to switch now (so the music starts loading), then finish the slide.
                            swipedTo = target.id
                            incoming = target
                            if (wantsNext) onSwipeNext() else onSwipePrevious()
                            val end = if (wantsNext) -step else step
                            slide.animateTo(end, spring(dampingRatio = 1f, stiffness = 520f), initialVelocity = velocity)
                            shown = target
                            slide.snapTo(0f)
                        }
                    } finally {
                        busy = false
                        swipedTo = null
                        incoming = null
                    }
                },
            ),
    ) {
        val offset = { slide.value + drag }
        // Beside the middle cover: the old one sliding away, the one a swipe is bringing in,
        // or (when idle) the previous / next songs, ready to peek in under the finger.
        val swipingIn = incoming
        val left = outgoingLeft ?: swipingIn ?: latestPrevious.takeIf { !busy }
        val right = outgoingRight ?: swipingIn ?: latestNext.takeIf { !busy }
        Cover(shown, { offset() }, { true }, cornerRadiusPx, shadowElevationPx)
        if (left != null) Cover(left, { offset() - step }, { offset() > 0.5f }, cornerRadiusPx, shadowElevationPx)
        if (right != null) Cover(right, { offset() + step }, { offset() < -0.5f }, cornerRadiusPx, shadowElevationPx)
    }
}

@Composable
private fun Cover(
    song: Song,
    offsetX: () -> Float,
    visible: () -> Boolean,
    cornerRadiusPx: () -> Float,
    shadowElevationPx: () -> Float,
) {
    SongArtwork(
        url = song.artworkUrl,
        seed = song.id,
        shape = RectangleShape, // rounded below, so the corners can change every frame
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = offsetX()
                alpha = if (visible()) 1f else 0f
                shape = RoundedCornerShape(cornerRadiusPx())
                clip = true
                shadowElevation = shadowElevationPx()
                spotShadowColor = Color.Black
                ambientShadowColor = Color.Black.copy(alpha = 0.6f)
            },
    )
}
