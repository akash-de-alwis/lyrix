package com.aura.music.ui.downloads

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.aura.music.ui.components.AuraTextAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Download
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.detail.DetailHeader
import com.aura.music.ui.detail.DetailScaffold
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.util.formatTotalLength

/**
 * The Downloads page: songs still on their way at the top (with progress, pause,
 * resume, cancel and retry), then every song saved on the phone.
 */
@Composable
fun DownloadsScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val all by graph.downloads.all.collectAsStateWithLifecycle()
    val downloads = LocalDownloads.current
    val actions = rememberSongActions(PlaySource(SourceKind.Downloads, stringResource(R.string.downloads_title)))
    val context = LocalContext.current
    val online = rememberOnline()

    val list = all
    val queue = list.orEmpty().filter { !it.isDone }
    val done = list.orEmpty().filter { it.isDone }.sortedWith(Download.NewestFirst)
    val songs = done.map { it.song }
    // Size on the phone, re-measured whenever a download finishes or is removed.
    val bytes by produceState(0L, done.size) { value = graph.downloads.bytesUsed() }
    val title = stringResource(R.string.downloads_title)
    val totalMs = songs.sumOf { it.durationMs }
    val stagger = rememberStagger(list != null)

    DetailScaffold(title, rememberLazyListState(), contentPadding, colorUrl = null, colorSeed = "downloads") {
        item(key = "header") {
            DetailHeader(
                title = title,
                subtitle = null,
                detail = if (songs.isNotEmpty()) {
                    stringResource(
                        R.string.downloads_summary,
                        pluralStringResource(R.plurals.downloads_song_count, songs.size, songs.size) +
                            (if (totalMs > 0) " · " + formatTotalLength(totalMs) else ""),
                        Formatter.formatShortFileSize(context, bytes),
                    )
                } else {
                    null
                },
                art = { DownloadsCover(Modifier.size(200.dp), MaterialTheme.shapes.large) },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
            )
        }
        when {
            list == null -> shimmerRows(6)
            list.isEmpty() -> item(key = "empty") {
                EmptyState(
                    icon = AuraIcons.Download,
                    title = stringResource(if (online) R.string.downloads_empty_title else R.string.downloads_offline_empty_title),
                    message = stringResource(if (online) R.string.downloads_empty_message else R.string.downloads_offline_empty_message),
                )
            }
            else -> {
                if (queue.isNotEmpty()) {
                    item(key = "queue-title") {
                        val anyMoving = queue.any { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading }
                        val anyStopped = queue.any { it.status == DownloadStatus.Paused || it.status == DownloadStatus.Failed }
                        SectionTitle(
                            // Only failed / paused songs left: "Not finished" rather than "Downloading".
                            text = stringResource(if (anyMoving) R.string.download_in_progress_title else R.string.download_not_finished) + " · " + queue.size,
                            action = when {
                                anyMoving -> stringResource(R.string.download_pause_all) to downloads.pauseAll
                                anyStopped -> stringResource(R.string.download_resume_all) to downloads.resumeAll
                                else -> null
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    items(queue, key = { "q-" + it.song.id }) { d ->
                        QueueRow(d, Modifier.animateItem())
                    }
                }
                if (done.isNotEmpty()) {
                    if (queue.isNotEmpty()) {
                        item(key = "done-title") {
                            SectionTitle(stringResource(R.string.download_done_section) + " · " + done.size, modifier = Modifier.animateItem())
                        }
                    }
                    itemsIndexed(done, key = { _, d -> "d-" + d.song.id }) { index, d ->
                        SongRow(
                            d.song,
                            subtitle = d.song.artist,
                            onClick = { actions.playAll(songs, songs.indexOfFirst { it.id == d.song.id }, false) },
                            modifier = Modifier.animateItem().staggeredAppear(index, stagger),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AuraTheme.spacing.screen, end = 8.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) {
            AuraTextAction(text = action.first, onClick = action.second)
        }
    }
}

/**
 * A song still downloading: its cover inside a filling ring, how far along it is
 * (or why it's waiting / what went wrong), and its buttons.
 */
@Composable
private fun QueueRow(d: Download, modifier: Modifier = Modifier) {
    val downloads = LocalDownloads.current
    val haptics = rememberHaptics()
    val failed = d.status == DownloadStatus.Failed
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AuraTheme.spacing.screen, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(AuraSizes.listArtwork)) {
            SongArtwork(
                d.song.artworkUrl,
                d.song.id,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.size(AuraSizes.listArtwork - 10.dp),
            )
            if (!failed) ProgressRing(d.progress, Modifier.size(AuraSizes.listArtwork), stroke = 3.dp)
        }
        Spacer(Modifier.width(AuraTheme.spacing.md))
        Column(Modifier.weight(1f)) {
            Text(d.song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AnimatedContent(
                targetState = downloadStatusText(d),
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
                label = "downloadStatus",
            ) { text ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) AuraTones.Error else AuraTheme.colors.textSecondary,
                    // A failure says what to do next, so give it room for two lines.
                    maxLines = if (failed) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Pause / resume / retry
        val (icon, label, action) = when (d.status) {
            DownloadStatus.Paused -> Triple(AuraIcons.Play, R.string.download_resume) { downloads.resume(d.song.id) }
            DownloadStatus.Failed -> Triple(AuraIcons.Refresh, R.string.download_retry) { downloads.resume(d.song.id) }
            else -> Triple(AuraIcons.Pause, R.string.download_pause) { downloads.pause(d.song.id) }
        }
        IconButton(onClick = {
            haptics.tap()
            action()
        }) {
            Icon(icon, contentDescription = stringResource(label), tint = Color.White, modifier = Modifier.size(AuraIconSize.Medium))
        }
        IconButton(onClick = {
            haptics.tap()
            downloads.remove(listOf(d.song.id))
        }) {
            Icon(AuraIcons.Close, contentDescription = stringResource(R.string.download_cancel), tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
        }
    }
}
