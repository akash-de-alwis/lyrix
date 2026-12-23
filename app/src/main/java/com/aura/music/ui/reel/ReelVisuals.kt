package com.aura.music.ui.reel

import android.net.Uri
import kotlin.math.abs
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.BoxScope
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.domain.reel.CropOffset
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.domain.reel.formatReelTimeTenths
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.components.auraSurface
import com.aura.music.ui.components.glassSurface
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The picture as the reel will show it: a box with the reel's shape ([aspectW]:[aspectH]), as
 * big as fits in the space given, with the photo or video inside it, either filling it (cropped;
 * held and dragged with [onOffset]) or fitted with plain black around it. Uses the same sums as
 * the export ([ReelGeometry]), so what you see is what you get. [onTap] = play / pause.
 */
@Composable
internal fun ReelFrame(
    mediaWidth: Int,
    mediaHeight: Int,
    aspectW: Int,
    aspectH: Int,
    fill: Boolean,
    modifier: Modifier = Modifier,
    offset: CropOffset = CropOffset(),
    corner: Dp = 16.dp,
    onOffset: ((CropOffset) -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    picture: @Composable () -> Unit,
) {
    val ratio = aspectW.toFloat() / aspectH.coerceAtLeast(1)
    val haptics = rememberHaptics()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // As big as fits, keeping the reel's exact shape.
        val fitW = min(maxWidth.value, maxHeight.value * ratio)
        Box(
            Modifier
                .size(fitW.dp, (fitW / ratio).dp)
                .clip(RoundedCornerShape(corner))
                .background(Color.Black),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val boxW = constraints.maxWidth.toFloat()
                val boxH = constraints.maxHeight.toFloat()
                val mw = mediaWidth.toFloat().coerceAtLeast(1f)
                val mh = mediaHeight.toFloat().coerceAtLeast(1f)
                val scale = if (fill) max(boxW / mw, boxH / mh) else min(boxW / mw, boxH / mh)
                val dw = mw * scale
                val dh = mh * scale
                val freeX = dw - boxW
                val freeY = dh - boxH
                val left = if (fill) -freeX * (1f + offset.x) / 2f else (boxW - dw) / 2f
                val top = if (fill) -freeY * (1f + offset.y) / 2f else (boxH - dh) / 2f
                val currentOffset by rememberUpdatedState(offset)
                val drag = onOffset?.takeIf { fill && (freeX > 1f || freeY > 1f) }
                val tap by rememberUpdatedState(onTap)
                // Placed exactly: the picture at its full scaled size, its top-left at (left, top).
                // (An oversize child would otherwise be centred by Compose on top of this offset.)
                Box(
                    Modifier.layout { measurable, constraints ->
                        val placeable = measurable.measure(Constraints.fixed(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)))
                        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(left.roundToInt(), top.roundToInt()) }
                    },
                ) { picture() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { tap?.invoke() } }
                        .then(
                            if (drag != null) {
                                // Hold, then drag: moves the picture under the frame (the crop stays still; no animation).
                                Modifier.pointerInput(freeX, freeY) {
                                    detectDragGesturesAfterLongPress(onDragStart = { haptics.longPress() }) { change, amount ->
                                        change.consume()
                                        val o = currentOffset
                                        val nx = if (freeX > 1f) o.x - 2f * amount.x / freeX else o.x
                                        val ny = if (freeY > 1f) o.y - 2f * amount.y / freeY else o.y
                                        drag(CropOffset(nx.coerceIn(-1f, 1f), ny.coerceIn(-1f, 1f)))
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
                )
            }
            overlay()
        }
    }
}

/** The chosen photo or the preview's video, for [ReelFrame]. */
@Composable
internal fun ReelLivePicture(vm: ReelViewModel, media: ReelMedia) {
    if (media.isVideo) {
        ReelVideoSurface(vm.preview)
    } else {
        AsyncImage(
            model = Uri.parse(media.uri),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** A small dark pill over a picture (time, hints): dark in Classic, frosted in Glass. */
@Composable
internal fun OverlayPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .then(
                if (LocalGlass.current.isGlass) Modifier.glassSurface(PillShape, GlassTier.Floating, shadow = 0.dp)
                else Modifier.clip(PillShape).background(Color.Black.copy(alpha = 0.6f)),
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
    }
}

/** The preview's video, drawn into a TextureView (moves and clips with Compose like any view). */
@Composable
internal fun ReelVideoSurface(preview: ReelPreview, modifier: Modifier = Modifier) {
    val view = remember { mutableStateOf<TextureView?>(null) }
    AndroidView(
        factory = { ctx -> TextureView(ctx).also { view.value = it; preview.attach(it) } },
        modifier = modifier.fillMaxSize(),
    )
    DisposableEffect(Unit) {
        onDispose { view.value?.let(preview::detach) }
    }
}

/** A round Play/Pause button floating over a picture: dark in Classic, frosted in Glass. */
@Composable
internal fun PlayBubble(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val label = stringResource(if (playing) R.string.player_pause else R.string.player_play)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(56.dp)
            .bouncyClickable(pressedScale = 0.9f) {
                haptics.tap()
                onClick()
            }
            .then(
                // Floats over the picture: frosted round button in Glass, dark round button in Classic.
                if (LocalGlass.current.isGlass) Modifier.glassSurface(CircleShape, GlassTier.Floating, shadow = 8.dp)
                else Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
            )
            .semantics { contentDescription = label },
    ) {
        Icon(if (playing) AuraIcons.Pause else AuraIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Large))
    }
}

/**
 * A video's trim bar: thumbnails across, the kept part bright between two handles, the rest
 * dimmed. Drag a handle to move that end; drag the middle to slide the whole part.
 * Never shorter than 0.3 s nor longer than 3 minutes.
 */
@Composable
internal fun TrimBar(
    durationUs: Long,
    startUs: Long,
    endUs: Long,
    thumbs: List<ImageBitmap>,
    onChange: (Long, Long) -> Unit,
    progress: StateFlow<Float>,
    modifier: Modifier = Modifier,
    /** The longest part allowed (3 minutes, or less when the song is shorter). */
    maxSpanUs: Long = ReelTiming.MAX_LENGTH_US,
) {
    val accent = AuraTheme.colors.accentLine
    val haptics = rememberHaptics()
    val maxLen by rememberUpdatedState(maxSpanUs.coerceAtLeast(300_000L))
    val start by rememberUpdatedState(startUs)
    val end by rememberUpdatedState(endUs)
    val playhead by progress.collectAsStateWithLifecycle()
    val trimDescription = stringResource(R.string.reel_trim_description, formatReelTimeTenths(startUs), formatReelTimeTenths(endUs))
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .semantics { stateDescription = trimDescription },
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val handlePx = with(LocalDensity.current) { 16.dp.toPx() }
        val usable = widthPx - handlePx * 2
        fun xOf(us: Long) = handlePx + usable * us / durationUs.coerceAtLeast(1)
        fun usOf(dx: Float) = (dx / usable * durationUs).toLong()
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp).clip(RoundedCornerShape(6.dp))) {
            if (thumbs.isEmpty()) {
                Box(Modifier.fillMaxSize().background(AuraTheme.colors.surfaceHigh))
            } else {
                thumbs.forEach { t ->
                    Image(t, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxSize())
                }
            }
        }
        var dragging by remember { mutableStateOf<Char?>(null) } // 's'tart, 'e'nd, 'm'iddle
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(durationUs) {
                    detectHorizontalDragGestures(
                        onDragStart = { at ->
                            val sx = xOf(start)
                            val ex = xOf(end)
                            dragging = when {
                                kotlin.math.abs(at.x - sx) < handlePx * 1.8f -> 's'
                                kotlin.math.abs(at.x - ex) < handlePx * 1.8f -> 'e'
                                at.x in sx..ex -> 'm'
                                else -> null
                            }
                            if (dragging != null) haptics.tap()
                        },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, dx ->
                        change.consume()
                        val d = usOf(dx)
                        val minLen = 300_000L
                        when (dragging) {
                            's' -> {
                                val s = (start + d).coerceIn(maxOf(0L, end - maxLen), end - minLen)
                                onChange(s, end)
                            }
                            'e' -> {
                                val e = (end + d).coerceIn(start + minLen, minOf(durationUs, start + maxLen))
                                onChange(start, e)
                            }
                            'm' -> {
                                val len = end - start
                                val s = (start + d).coerceIn(0L, durationUs - len)
                                onChange(s, s + len)
                            }
                        }
                    }
                },
        ) {
            val sx = xOf(start)
            val ex = xOf(end)
            val dim = Color.Black.copy(alpha = 0.6f)
            drawRect(dim, topLeft = Offset(handlePx, 0f), size = Size((sx - handlePx).coerceAtLeast(0f), size.height))
            drawRect(dim, topLeft = Offset(ex, 0f), size = Size((size.width - handlePx - ex).coerceAtLeast(0f), size.height))
            // Frame around the kept part, with fat handles at both ends.
            drawRoundRect(accent, topLeft = Offset(sx - handlePx, 0f), size = Size(handlePx, size.height), cornerRadius = CornerRadius(6.dp.toPx()))
            drawRoundRect(accent, topLeft = Offset(ex, 0f), size = Size(handlePx, size.height), cornerRadius = CornerRadius(6.dp.toPx()))
            drawRect(accent, topLeft = Offset(sx, 0f), size = Size(ex - sx, size.height), style = Stroke(3.dp.toPx()))
            val grip = Color.Black.copy(alpha = 0.55f)
            drawRoundRect(grip, topLeft = Offset(sx - handlePx / 2 - 1.5.dp.toPx(), size.height * 0.35f), size = Size(3.dp.toPx(), size.height * 0.3f), cornerRadius = CornerRadius(2.dp.toPx()))
            drawRoundRect(grip, topLeft = Offset(ex + handlePx / 2 - 1.5.dp.toPx(), size.height * 0.35f), size = Size(3.dp.toPx(), size.height * 0.3f), cornerRadius = CornerRadius(2.dp.toPx()))
            // Where the preview is.
            if (playhead > 0f) {
                val px = sx + (ex - sx) * playhead
                drawRect(Color.White, topLeft = Offset(px - 1.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height))
            }
        }
    }
}

/**
 * The song's waveform with the clip marked on it. Drag (or tap) to move where the clip starts;
 * its width is how much SONG the reel uses (shorter when slowed, longer with Nightcore).
 */
@Composable
internal fun ClipWaveform(
    peaks: FloatArray,
    songUs: Long,
    clipStartUs: Long,
    sourceSpanUs: Long,
    onStart: (Long) -> Unit,
    progress: StateFlow<Float>,
    modifier: Modifier = Modifier,
) {
    val accent = AuraTheme.colors.accentLine
    val start by rememberUpdatedState(clipStartUs)
    val span by rememberUpdatedState(sourceSpanUs)
    val playhead by progress.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    Canvas(
        modifier
            .fillMaxWidth()
            .height(96.dp)
            .pointerInput(songUs) {
                detectTapGestures { at ->
                    haptics.tap()
                    val centre = (at.x / size.width * songUs).toLong()
                    onStart((centre - span / 2).coerceIn(0L, (songUs - span).coerceAtLeast(0L)))
                }
            }
            .pointerInput(songUs) {
                detectHorizontalDragGestures { change, dx ->
                    change.consume()
                    val d = (dx / size.width * songUs).toLong()
                    onStart((start + d).coerceIn(0L, (songUs - span).coerceAtLeast(0L)))
                }
            },
    ) {
        if (peaks.isEmpty() || songUs <= 0) return@Canvas
        // About one bar per 4 dp (3 dp bar + 1 dp gap); each bar is the average of its slices.
        val n = (size.width / 4.dp.toPx()).toInt().coerceIn(16, peaks.size)
        val barW = size.width / n
        val sx = size.width * start / songUs
        val ex = size.width * (start + span).coerceAtMost(songUs) / songUs
        drawRoundRect(accent.copy(alpha = 0.16f), topLeft = Offset(sx, 0f), size = Size(ex - sx, size.height), cornerRadius = CornerRadius(6.dp.toPx()))
        val mid = size.height / 2
        val gap = 1.dp.toPx()
        for (i in 0 until n) {
            val from = i * peaks.size / n
            val to = ((i + 1) * peaks.size / n).coerceAtLeast(from + 1)
            var sum = 0f
            for (j in from until to) sum += peaks[j]
            val level = sum / (to - from)
            val x = i * barW
            val inside = x + barW / 2 in sx..ex
            val h = (level.coerceIn(0f, 1f) * (size.height * 0.84f)).coerceAtLeast(2f)
            val w = (barW - gap).coerceAtLeast(1f)
            drawRoundRect(
                if (inside) accent else Color.White.copy(alpha = 0.28f),
                topLeft = Offset(x + gap / 2, mid - h / 2),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2),
            )
        }
        drawRoundRect(accent, topLeft = Offset(sx, 0f), size = Size(ex - sx, size.height), cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx()))
        if (playhead > 0f) {
            val px = sx + (ex - sx) * playhead
            drawRect(Color.White, topLeft = Offset(px - 1.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height))
        }
    }
}

/**
 * A photo's track on the timeline: one rounded block as long as the reel, on a scale up to
 * [limitUs]. Drag its end handle (or anywhere near the end) to make the reel longer or shorter.
 */
@Composable
internal fun PhotoBlock(
    lengthUs: Long,
    limitUs: Long,
    label: String,
    onLength: (Long) -> Unit,
    progress: StateFlow<Float>,
    modifier: Modifier = Modifier,
) {
    val accent = AuraTheme.colors.accentLine
    val fill = AuraTheme.colors.surfaceHigh
    val haptics = rememberHaptics()
    val length by rememberUpdatedState(lengthUs)
    val limit by rememberUpdatedState(limitUs.coerceAtLeast(ReelTiming.MIN_LENGTH_US))
    val playhead by progress.collectAsStateWithLifecycle()
    val lengthDescription = stringResource(R.string.reel_studio_length_description, formatReelTimeTenths(lengthUs), formatReelTimeTenths(limitUs))
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .semantics {
                stateDescription = lengthDescription
                progressBarRangeInfo = ProgressBarRangeInfo(lengthUs.toFloat(), ReelTiming.MIN_LENGTH_US.toFloat()..limitUs.toFloat().coerceAtLeast(ReelTiming.MIN_LENGTH_US + 1f))
                setProgress { target ->
                    onLength(target.toLong().coerceIn(ReelTiming.MIN_LENGTH_US, limit))
                    true
                }
            },
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val handlePx = with(LocalDensity.current) { 16.dp.toPx() }
        val usable = widthPx - handlePx
        val endX = handlePx / 2 + usable * (lengthUs.toFloat() / limit).coerceIn(0f, 1f)
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var grabbed = false
                    detectHorizontalDragGestures(
                        onDragStart = { at ->
                            val ex = handlePx / 2 + usable * (length.toFloat() / limit).coerceIn(0f, 1f)
                            grabbed = abs(at.x - ex) < handlePx * 2.5f
                            if (grabbed) haptics.tap()
                        },
                        onDragEnd = { grabbed = false },
                        onDragCancel = { grabbed = false },
                    ) { change, dx ->
                        if (!grabbed) return@detectHorizontalDragGestures
                        change.consume()
                        val d = (dx / usable * limit).toLong()
                        onLength((length + d).coerceIn(ReelTiming.MIN_LENGTH_US, limit))
                    }
                },
        ) {
            val r = CornerRadius(8.dp.toPx())
            // The rest of the scale, faint: how much longer it could be.
            drawRoundRect(Color.White.copy(alpha = 0.06f), cornerRadius = r)
            drawRoundRect(fill, size = Size(endX, size.height), cornerRadius = r)
            drawRoundRect(accent, size = Size(endX, size.height), cornerRadius = r, style = Stroke(2.dp.toPx()))
            // The end handle.
            drawRoundRect(accent, topLeft = Offset(endX - handlePx / 2, 0f), size = Size(handlePx, size.height), cornerRadius = CornerRadius(6.dp.toPx()))
            drawRoundRect(
                Color.Black.copy(alpha = 0.55f),
                topLeft = Offset(endX - 1.5.dp.toPx(), size.height * 0.35f),
                size = Size(3.dp.toPx(), size.height * 0.3f),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            if (playhead > 0f) {
                val px = (endX - handlePx / 2) * playhead
                drawRect(Color.White, topLeft = Offset(px - 1.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height))
            }
        }
        // "Photo · 0:30" inside the block, or just after its handle when the block is too short for it.
        val density = LocalDensity.current
        val style = MaterialTheme.typography.labelMedium
        val measurer = rememberTextMeasurer()
        val textPx = remember(label, style, density) { measurer.measure(label, style).size.width }
        val neededPx = with(density) { (12.dp + 16.dp + 6.dp + 8.dp).toPx() } + textPx
        val inside = endX - handlePx >= neededPx
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .then(
                    if (inside) Modifier.padding(start = 12.dp)
                    else Modifier.padding(start = with(density) { (endX + handlePx / 2).toDp() } + 10.dp),
                ),
        ) {
            val tint = if (inside) Color.White else AuraTheme.colors.textSecondary
            Icon(AuraIcons.Photo, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = style, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
