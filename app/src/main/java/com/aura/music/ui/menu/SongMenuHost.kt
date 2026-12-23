package com.aura.music.ui.menu

import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.components.sheetContentSpring
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Song
import com.aura.music.domain.primaryArtist
import com.aura.music.ui.MenuExtra
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.ui.downloads.LocalDownloads
import com.aura.music.ui.downloads.rememberDownload
import com.aura.music.ui.downloads.rememberOnline
import androidx.compose.ui.graphics.graphicsLayer
import com.aura.music.ui.components.PlaylistCover
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.library.NewPlaylistPage
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.AuraMenuRow
import com.aura.music.ui.components.AuraMenuSheet
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.shareSong
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.detail.rememberArtworkColors
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch

/** Which song's menu is open (if any), and which song is being added to a playlist. */
@Stable
class SongMenuState {
    var menu by mutableStateOf<MenuRequest?>(null)
    var addToPlaylist by mutableStateOf<Song?>(null)
    var newPlaylistFor by mutableStateOf<Song?>(null)

    fun open(song: Song, extras: List<MenuExtra>) {
        menu = MenuRequest(song, extras, nowPlaying = false)
    }

    /** The full player's ⋮: no "Play next" / "Add to queue" (it's already playing). */
    fun openNowPlaying(song: Song, extras: List<MenuExtra>) {
        menu = MenuRequest(song, extras, nowPlaying = true)
    }
}

/** One open song menu. */
data class MenuRequest(val song: Song, val extras: List<MenuExtra>, val nowPlaying: Boolean)

/**
 * Draws the song menu sheets on top of everything. Lives once in the app
 * frame; any screen opens it through [com.aura.music.ui.SongActions.openMenu].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMenuHost(
    state: SongMenuState,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onGoToArtist: (String) -> Unit,
    onStartRadio: (Song) -> Unit,
    onMakeReel: (Song) -> Unit = {},
) {
    val context = LocalContext.current
    val library = context.appGraph.library
    // Outlives the sheets, so saving still finishes after a sheet closes.
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val notices = LocalNotices.current

    state.menu?.let { request ->
        val song = request.song
        val extras = request.extras
        val liked by remember(song.id) { library.isLiked(song.id) }.collectAsState(initial = false)
        val downloads = LocalDownloads.current
        val download = rememberDownload(song.id)
        val online = rememberOnline()
        // Offline, only downloaded songs can be queued; pages like the artist's need internet.
        val playable = online || download?.isDone == true
        val queuedNext = stringResource(R.string.song_queued_next)
        val queuedEnd = stringResource(R.string.song_queued_end)
        val likedMsg = stringResource(R.string.song_liked)
        val unlikedMsg = stringResource(R.string.song_unliked)
        val removedMsg = stringResource(R.string.download_removed)
        val downloadingMsg = stringResource(R.string.download_started)
        val radioMsg = stringResource(R.string.radio_starting, song.title)

        // The same sheet as the playlist / album / artist menus: the cover, name and artist
        // at the top, then 56 dp lines. Each action runs once the sheet has slid away.
        AuraMenuSheet(
            // Only forget this menu (a newer one may already be open).
            onDismiss = { if (state.menu === request) state.menu = null },
            title = song.title,
            subtitle = song.artist,
            artwork = { SongArtwork(song.artworkUrl, song.id, it, shape = MaterialTheme.shapes.extraSmall) },
        ) { sheet ->
            AuraMenuRow(
                if (liked) AuraIcons.Heart else AuraIcons.HeartOutline,
                stringResource(if (liked) R.string.player_unlike else R.string.player_like),
                iconTint = if (liked) AuraTheme.colors.accentOnDark else null,
                onClick = {
                    haptics.toggle(on = !liked)
                    val nowLiked = !liked
                    scope.launch { library.setLiked(song, nowLiked) }
                    sheet.close { notices.show(if (nowLiked) likedMsg else unlikedMsg) }
                },
            )
            AuraMenuRow(AuraIcons.PlaylistAdd, stringResource(R.string.song_add_to_playlist), onClick = { sheet.close { state.addToPlaylist = song } })
            if (!request.nowPlaying) {
                AuraMenuRow(AuraIcons.QueueAdd, stringResource(R.string.song_add_to_queue), enabled = playable, onClick = {
                    sheet.close {
                        onAddToQueue(song)
                        notices.show(queuedEnd)
                    }
                })
                AuraMenuRow(AuraIcons.PlayNext, stringResource(R.string.song_play_next), enabled = playable, onClick = {
                    sheet.close {
                        onPlayNext(song)
                        notices.show(queuedNext)
                    }
                })
            }
            when {
                download?.isDone == true -> AuraMenuRow(AuraIcons.DownloadDone, stringResource(R.string.download_remove), iconTint = AuraTheme.colors.accentOnDark, onClick = {
                    sheet.close {
                        downloads.remove(listOf(song.id))
                        notices.show(removedMsg)
                    }
                })
                download?.isPending == true && download.status != DownloadStatus.Paused ->
                    AuraMenuRow(AuraIcons.Close, stringResource(R.string.download_cancel), onClick = { sheet.close { downloads.remove(listOf(song.id)) } })
                else -> AuraMenuRow(AuraIcons.Download, stringResource(R.string.download), onClick = {
                    sheet.close {
                        downloads.download(listOf(song))
                        notices.show(downloadingMsg)
                    }
                })
            }
            AuraMenuRow(AuraIcons.Share, stringResource(R.string.song_share), onClick = { sheet.close { shareSong(context, song) } })
            // Needs YouTube to find similar songs, so only online.
            AuraMenuRow(AuraIcons.Radio, stringResource(R.string.song_start_radio), enabled = online, onClick = {
                sheet.close {
                    onStartRadio(song)
                    notices.show(radioMsg)
                }
            })
            AuraMenuRow(AuraIcons.Reel, stringResource(R.string.reel_make_with_song), onClick = { sheet.close { onMakeReel(song) } })
            if (song.artist.isNotBlank()) {
                AuraMenuRow(AuraIcons.Person, stringResource(R.string.song_go_to_artist), enabled = online, onClick = {
                    sheet.close { onGoToArtist(primaryArtist(song.artist)) }
                })
            }
            extras.forEach { extra ->
                AuraMenuRow(extra.icon, stringResource(extra.label), onClick = { sheet.close(extra.onClick) })
            }
        }
    }

    state.addToPlaylist?.let { song ->
        val playlists by remember { library.playlists() }.collectAsState(initial = null)
        val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.7f
        AuraBottomSheet(onDismiss = { state.addToPlaylist = null }) { sheet ->
            Text(
                stringResource(R.string.song_add_to_playlist),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 12.dp), modifier = Modifier.heightIn(max = maxHeight)) {
                item(key = "new") {
                    AuraMenuRow(AuraIcons.AddCircle, stringResource(R.string.playlist_new), onClick = { sheet.close { state.newPlaylistFor = song } })
                }
                items(playlists.orEmpty(), key = { it.id }) { playlist ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bouncyClickable(pressedScale = 0.98f) {
                                haptics.tap()
                                scope.launch {
                                    val added = library.addToPlaylist(playlist.id, song)
                                    val msg = if (added) R.string.playlist_added_to else R.string.playlist_already_in
                                    notices.show(context.getString(msg, playlist.name))
                                }
                                sheet.close()
                            }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        PlaylistCover(playlist.coverUrls, "playlist-${playlist.id}", Modifier.size(48.dp), name = playlist.name)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                pluralStringResource(R.plurals.song_count, playlist.songCount, playlist.songCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = AuraTheme.colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    state.newPlaylistFor?.let { song ->
        // The same full-screen "Give your playlist a name" page; the song goes straight in.
        NewPlaylistPage(
            onCreate = { name ->
                state.newPlaylistFor = null
                scope.launch {
                    val id = library.createPlaylist(name)
                    library.addToPlaylist(id, song)
                    notices.show(context.getString(R.string.playlist_added_to, name))
                }
            },
            onDismiss = { state.newPlaylistFor = null },
        )
    }
}
