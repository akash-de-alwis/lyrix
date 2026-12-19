package com.aura.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.aura.music.R
import com.aura.music.domain.model.Song
import com.aura.music.ui.LocalCurrentSongId
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.MenuExtra
import com.aura.music.ui.downloads.DownloadMark
import com.aura.music.ui.downloads.rememberDownload
import com.aura.music.ui.downloads.rememberOnline
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.util.formatDuration

/**
 * A song in a list. Tap plays it (or does [onClick]); ⋮ or a long-press opens
 * its menu. The playing song's title shows in the accent colour.
 */
@Composable
fun SongRow(
    song: Song,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    menuExtras: List<MenuExtra> = emptyList(),
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** Swipe right to add the song to the queue. */
    swipeToQueue: Boolean = true,
    /** False on album pages: every song there has the same cover, so the rows show only words. */
    showArtwork: Boolean = true,
) {
    val actions = LocalSongActions.current
    val haptics = rememberHaptics()
    val download = rememberDownload(song.id)
    val online = rememberOnline()
    val notices = LocalNotices.current
    val queuedMessage = stringResource(R.string.song_queued_end)
    val queueLabel = stringResource(R.string.song_add_to_queue)
    MediaListRow(
        seed = song.id,
        title = song.title,
        subtitle = subtitle ?: songSubtitle(song),
        artworkUrl = song.artworkUrl,
        highlighted = song.id == LocalCurrentSongId.current,
        // Offline, songs that aren't downloaded are greyed out (a tap explains why).
        dimmed = !online && download?.isDone != true,
        subtitleLeading = if (download != null) { { DownloadMark(download) } } else null,
        onClick = onClick ?: { actions.play(song) },
        onLongClick = {
            haptics.longPress()
            actions.openMenu(song, menuExtras)
        },
        leading = leading,
        showArt = showArtwork,
        modifier = modifier.swipeToQueue(queueLabel, enabled = swipeToQueue) {
            actions.addToQueue(song) // offline + not downloaded: this explains instead
            if (online || download?.isDone == true) notices.show(queuedMessage)
        },
        trailing = {
            trailing?.invoke()
            SongMenuButton(song, menuExtras)
        },
    )
}

/** "Artist · 3:45" (or just the artist when the length is unknown). */
@Composable
fun songSubtitle(song: Song): String =
    if (song.durationMs > 0) {
        stringResource(R.string.search_result_subtitle, song.artist, formatDuration(song.durationMs))
    } else {
        song.artist
    }

/** The ⋮ button that opens a song's menu. */
@Composable
fun SongMenuButton(song: Song, extras: List<MenuExtra> = emptyList()) {
    val actions = LocalSongActions.current
    val haptics = rememberHaptics()
    Box {
        IconButton(onClick = {
            haptics.tap()
            actions.openMenu(song, extras)
        }) {
            Icon(
                AuraIcons.MoreHoriz,
                contentDescription = stringResource(R.string.song_more_options, song.title),
                tint = AuraTheme.colors.textSecondary,
            )
        }
    }
}

/** A song as a card in a sideways row (Home). Long-press opens its menu. */
@Composable
fun SongCard(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = AuraSizes.cardMedium,
    badge: String? = null,
    /** False = title only, for the small "Recently played" tiles. */
    showArtist: Boolean = true,
) {
    val actions = LocalSongActions.current
    val haptics = rememberHaptics()
    val playable = rememberDownload(song.id)?.isDone == true || rememberOnline()
    MediaCard(
        seed = song.id,
        title = song.title,
        subtitle = if (showArtist) song.artist else null,
        artworkUrl = song.artworkUrl,
        onClick = onClick,
        onLongClick = {
            haptics.longPress()
            actions.openMenu(song, emptyList())
        },
        size = size,
        badge = badge,
        modifier = modifier.graphicsLayer { alpha = if (playable) 1f else 0.4f },
    )
}
