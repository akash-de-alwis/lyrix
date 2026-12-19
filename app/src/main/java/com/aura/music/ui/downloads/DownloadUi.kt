package com.aura.music.ui.downloads

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraMenuRow
import com.aura.music.ui.components.AuraSheetScope
import com.aura.music.ui.components.LocalNotices

import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.CollectionDownloadState
import com.aura.music.domain.model.Download
import com.aura.music.domain.model.DownloadProblem
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.domain.model.Song
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme

/**
 * Downloads and the connection, for every screen. Provided once by the app frame.
 * The values are live; rows read only their own song (see [rememberDownload]) so a
 * progress tick on one song doesn't redraw every row.
 */
@Stable
class DownloadsUi(
    private val map: State<Map<String, Download>>,
    private val onlineState: State<Boolean>,
    private val waitingForWifiState: State<Boolean>,
    /** Adds songs to the download queue (asks for the notification permission first if needed). */
    val download: (List<Song>) -> Unit,
    /** Cancels or deletes downloads. */
    val remove: (Collection<String>) -> Unit,
    val pause: (String) -> Unit,
    val resume: (String) -> Unit,
    val pauseAll: () -> Unit,
    val resumeAll: () -> Unit,
) {
    val all: Map<String, Download> get() = map.value
    val online: Boolean get() = onlineState.value

    /** "Download on Wi-Fi only" is on and the phone is on mobile data. */
    val waitingForWifi: Boolean get() = waitingForWifiState.value

    fun of(songId: String): Download? = map.value[songId]

    fun isDownloaded(songId: String): Boolean = map.value[songId]?.isDone == true

    /** Can this song play right now? (Online: always. Offline: only if downloaded.) */
    fun canPlay(songId: String): Boolean = online || isDownloaded(songId)

    companion object {
        /** For previews and tests: nothing downloaded, online. */
        val Empty = DownloadsUi(
            mutableStateOf(emptyMap()), mutableStateOf(true), mutableStateOf(false),
            {}, {}, {}, {}, {}, {},
        )
    }
}

val LocalDownloads = staticCompositionLocalOf { DownloadsUi.Empty }

/** This song's download (or null). Only changes when this song's download changes. */
@Composable
fun rememberDownload(songId: String): Download? {
    val downloads = LocalDownloads.current
    val state = remember(songId, downloads) { derivedStateOf { downloads.of(songId) } }
    return state.value
}

/** Whether we're online. */
@Composable
fun rememberOnline(): Boolean {
    val downloads = LocalDownloads.current
    val state = remember(downloads) { derivedStateOf { downloads.online } }
    return state.value
}

/** The state of a whole list's download (for "Download all" buttons). */
@Composable
fun rememberCollectionDownload(songIds: List<String>): CollectionDownloadState {
    val downloads = LocalDownloads.current
    val state = remember(songIds, downloads) { derivedStateOf { CollectionDownloadState.of(songIds, downloads.all) } }
    return state.value
}

/** A thin ring that fills clockwise. Used around covers and on download buttons. */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    stroke: Dp = 2.5.dp,
    color: Color = AuraTheme.colors.accentOnDark,
    track: Color = Color.White.copy(alpha = 0.18f),
) {
    // Glides to each new value instead of jumping.
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = 120f), label = "ring")
    Canvas(modifier) {
        val width = stroke.toPx()
        val inset = width / 2
        val arcSize = Size(size.width - width, size.height - width)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(width))
        if (shown > 0f) {
            drawArc(
                color,
                -90f,
                360f * shown,
                false,
                Offset(inset, inset),
                arcSize,
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * The small mark next to a song's artist: a filled arrow when it's saved on the
 * phone, a tiny filling ring while it downloads, a warning if it failed.
 */
@Composable
fun DownloadMark(download: Download?, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    AnimatedContent(
        targetState = download?.let { markKind(it) },
        transitionSpec = { (scaleIn(spring(dampingRatio = 0.5f)) + fadeIn()) togetherWith (scaleOut() + fadeOut(tween(120))) },
        label = "downloadMark",
        modifier = modifier,
    ) { kind ->
        when (kind) {
            null -> Unit
            MarkKind.Done -> Icon(
                AuraIcons.DownloadDone,
                contentDescription = stringResource(R.string.download_done_section),
                tint = AuraTheme.colors.accentOnDark,
                modifier = Modifier.padding(end = 5.dp).size(size),
            )
            MarkKind.Moving -> ProgressRing(download?.progress ?: 0f, Modifier.padding(end = 5.dp).size(size - 2.dp), stroke = 2.dp)
            MarkKind.Paused -> Icon(AuraIcons.Pause, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.padding(end = 4.dp).size(size))
            MarkKind.Failed -> Icon(AuraIcons.Warning, contentDescription = null, tint = AuraTones.Error, modifier = Modifier.padding(end = 4.dp).size(size))
        }
    }
}

private enum class MarkKind { Done, Moving, Paused, Failed }

private fun markKind(d: Download): MarkKind = when (d.status) {
    DownloadStatus.Completed -> MarkKind.Done
    DownloadStatus.Queued, DownloadStatus.Downloading -> MarkKind.Moving
    DownloadStatus.Paused -> MarkKind.Paused
    DownloadStatus.Failed -> MarkKind.Failed
}

/**
 * The "Download all" button on album, playlist and Liked Songs pages: a small circled arrow
 * (48 dp to touch). Downloading: the circle fills up as a ring. All saved: a filled accent
 * circle with a tick-arrow (tap to remove, after asking).
 */
@Composable
fun DownloadAllButton(songs: List<Song>, size: Dp = 48.dp, enabled: Boolean = true) {
    val downloads = LocalDownloads.current
    val haptics = rememberHaptics()
    val ids = remember(songs) { songs.map { it.id } }
    val state = rememberCollectionDownload(ids)
    var confirmRemove by remember { mutableStateOf(false) }
    val description = stringResource(if (state == CollectionDownloadState.Done) R.string.download_remove else R.string.download_all)
    val context = LocalContext.current
    val notices = LocalNotices.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .bouncyClickable(pressedScale = 0.88f, enabled = enabled, onClickLabel = description) {
                haptics.tap()
                when (state) {
                    CollectionDownloadState.Done -> confirmRemove = true
                    is CollectionDownloadState.InProgress -> Unit // already on its way
                    else -> {
                        downloads.download(songs)
                        val missing = songs.count { !downloads.isDownloaded(it.id) }
                        notices.show(context.resources.getQuantityString(R.plurals.download_started_many, missing, missing))
                    }
                }
            }
    ) {
        // Outline arrow-in-a-circle → solid accent circle with a tick (with a quick pop),
        // like the heart. While downloading, a ring fills up along the icon's circle.
        val done = state == CollectionDownloadState.Done
        val reduce = LocalReduceMotion.current
        val pop = remember { Animatable(1f) }
        var wasDone by remember { mutableStateOf(done) }
        LaunchedEffect(done) {
            if (done && !wasDone && !reduce) {
                pop.snapTo(0.6f)
                pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 600f))
            }
            wasDone = done
        }
        val iconSize = size * 0.66f
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
        ) {
            Icon(
                if (done) AuraIcons.DownloadDone else AuraIcons.Download,
                contentDescription = description,
                tint = when {
                    !enabled -> Color.White.copy(alpha = 0.25f)
                    done -> AuraTheme.colors.accentOnDark
                    else -> AuraTheme.colors.textSecondary
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (state is CollectionDownloadState.InProgress) {
                // The icon's circle is 3/4 of its box (Phosphor's 96-of-128 radius).
                ProgressRing(state.progress, Modifier.fillMaxSize(0.75f), stroke = 2.dp)
            }
        }
    }

    if (confirmRemove) RemoveDownloadsDialog(ids, onDismiss = { confirmRemove = false })
}

/** "Remove these downloads?" for an album or playlist (red Remove button). */
@Composable
fun RemoveDownloadsDialog(songIds: List<String>, onDismiss: () -> Unit) {
    val downloads = LocalDownloads.current
    AuraDialog(
        title = stringResource(R.string.downloads_remove_all_title),
        message = stringResource(R.string.downloads_remove_collection_message),
        confirmLabel = stringResource(R.string.action_remove),
        destructive = true,
        onConfirm = {
            onDismiss()
            downloads.remove(songIds)
        },
        onDismiss = onDismiss,
    )
}

/**
 * The Download line of an album/playlist menu: "Download" (starts the missing songs),
 * greyed while they download, or "Remove download" when all are saved ([onRemove] asks first).
 */
@Composable
fun CollectionDownloadMenuRow(songs: List<Song>, sheet: AuraSheetScope, onRemove: () -> Unit) {
    val downloads = LocalDownloads.current
    val notices = LocalNotices.current
    val context = LocalContext.current
    val ids = remember(songs) { songs.map { it.id } }
    when (val state = rememberCollectionDownload(ids)) {
        CollectionDownloadState.Done -> AuraMenuRow(
            AuraIcons.DownloadDone,
            stringResource(R.string.download_remove),
            iconTint = AuraTheme.colors.accentOnDark,
            onClick = { sheet.close(onRemove) },
        )
        else -> AuraMenuRow(
            AuraIcons.Download,
            stringResource(R.string.download),
            enabled = songs.isNotEmpty() && state !is CollectionDownloadState.InProgress,
            onClick = {
                sheet.close {
                    downloads.download(songs)
                    val missing = songs.count { !downloads.isDownloaded(it.id) }
                    notices.show(context.resources.getQuantityString(R.plurals.download_started_many, missing, missing))
                }
            },
        )
    }
}

/** One line saying where a download is: "1.2 MB of 4.0 MB", "Waiting for Wi-Fi", "Phone storage is full"… */
@Composable
fun downloadStatusText(d: Download): String {
    val downloads = LocalDownloads.current
    val context = LocalContext.current
    fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
    return when (d.status) {
        DownloadStatus.Completed -> size(d.totalBytes)
        DownloadStatus.Queued, DownloadStatus.Downloading -> when {
            !downloads.online -> stringResource(R.string.download_state_waiting_internet)
            downloads.waitingForWifi -> stringResource(R.string.download_state_waiting_wifi)
            d.status == DownloadStatus.Queued && d.downloadedBytes == 0L -> stringResource(R.string.download_state_queued)
            d.totalBytes <= 0 -> stringResource(R.string.download_state_starting)
            else -> stringResource(R.string.download_state_progress, size(d.downloadedBytes), size(d.totalBytes))
        }
        DownloadStatus.Paused -> stringResource(
            R.string.download_state_paused,
            if (d.totalBytes > 0) stringResource(R.string.download_state_progress, size(d.downloadedBytes), size(d.totalBytes)) else "0%",
        )
        DownloadStatus.Failed -> stringResource(problemText(d.problem))
    }
}

fun problemText(problem: DownloadProblem?): Int = when (problem) {
    DownloadProblem.NoInternet -> R.string.download_problem_no_internet
    DownloadProblem.NoSpace -> R.string.download_problem_no_space
    DownloadProblem.LimitReached -> R.string.download_problem_limit
    DownloadProblem.VideoUnavailable -> R.string.download_problem_unavailable
    DownloadProblem.AgeRestricted -> R.string.download_problem_age
    DownloadProblem.BlockedByYouTube -> R.string.download_problem_blocked
    DownloadProblem.ExtractorFailed -> R.string.download_problem_extractor
    DownloadProblem.Unknown, null -> R.string.download_problem_unknown
}

/** The Downloads cover: the filled download arrow on two shades of teal. */
@Composable
fun DownloadsCover(modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = androidx.compose.material3.MaterialTheme.shapes.small) {
    Box(
        modifier.clip(shape).background(Brush.linearGradient(com.aura.music.ui.theme.CollectionCoverColors.Downloads.toList())),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AuraIcons.DownloadFilled, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.45f))
    }
}
