package com.aura.music.ui.detail

import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraMenuRow
import com.aura.music.ui.components.AuraMenuSheet
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.downloads.CollectionDownloadMenuRow
import com.aura.music.ui.downloads.RemoveDownloadsDialog
import com.aura.music.ui.library.AddSongsPage
import com.aura.music.ui.library.RenamePlaylistDialog
import com.aura.music.ui.songLink
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Song
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.MenuExtra
import com.aura.music.ui.UiState
import com.aura.music.ui.downloads.DownloadAllButton
import com.aura.music.ui.components.PlaylistCover
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.library.DeletePlaylistDialog
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.util.formatTotalLength
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** A playlist and its songs; [playlist] is null once it has been deleted. */
data class PlaylistPage(val playlist: Playlist?, val songs: List<Song>)

class PlaylistViewModel(private val library: LibraryRepository, private val id: Long) : ViewModel() {
    val state: StateFlow<UiState<PlaylistPage>> =
        combine(library.playlist(id), library.playlistSongs(id)) { p, songs -> UiState.Success(PlaylistPage(p, songs)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun rename(name: String) = viewModelScope.launch { library.renamePlaylist(id, name) }
    fun delete() = viewModelScope.launch { library.deletePlaylist(id) }
    fun remove(songId: String) = viewModelScope.launch { library.removeFromPlaylist(id, songId) }
    fun saveOrder(songIds: List<String>) = viewModelScope.launch { library.reorderPlaylist(id, songIds) }
}

@Composable
fun PlaylistScreen(id: Long, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: PlaylistViewModel = viewModel { PlaylistViewModel(graph.library, id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val stagger = rememberStagger(state is UiState.Success)

    val page = (state as? UiState.Success)?.data
    val playlist = page?.playlist
    // The playlist was deleted (here or elsewhere): leave the page.
    LaunchedEffect(page) { if (page != null && playlist == null) navigator.back() }

    // The list keeps its own copy while dragging so rows move instantly; it is
    // saved to the database when the finger lifts.
    val fromDb = page?.songs.orEmpty()
    var songs by remember { mutableStateOf(fromDb) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(fromDb) { if (!dragging) songs = fromDb }
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = songs.indexOfFirst { it.id == from.key }
        val toIndex = songs.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            songs = songs.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            haptics.tick()
        }
    }

    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var addingSongs by remember { mutableStateOf(false) }
    var removingDownloads by remember { mutableStateOf(false) }
    val notices = LocalNotices.current
    val removedMessage = stringResource(R.string.playlist_removed_song)
    val name = playlist?.name.orEmpty()
    val actions = rememberSongActions(PlaySource(SourceKind.Playlist, name))
    val totalMs = songs.sumOf { it.durationMs }
    val countLine = pluralStringResource(R.plurals.song_count, songs.size, songs.size) + " · " +
        (if (totalMs > 0) formatTotalLength(totalMs) else stringResource(R.string.minutes_zero))

    DetailScaffold(
        title = name,
        listState = listState,
        contentPadding = contentPadding,
        colorUrl = playlist?.coverUrls?.firstOrNull(),
        colorSeed = "playlist-$id",
        // An empty playlist has no cover to take a colour from: use the accent.
        fallbackTint = AuraTheme.colors.accentWash,
    ) {
        item(key = "header") {
            DetailHeader(
                title = name,
                subtitle = null,
                byline = stringResource(R.string.playlist_by_you),
                detail = countLine,
                art = { PageCover { PlaylistCover(covers = playlist?.coverUrls.orEmpty(), seed = "playlist-$id", name = name, shape = PageCoverShape, modifier = it) } },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, true) } },
                showDisabledActions = true,
                extraButtons = {
                    DownloadAllButton(songs, enabled = songs.isNotEmpty())
                    CircleAction(AuraIcons.AddCircle, stringResource(R.string.playlist_add_songs)) { addingSongs = true }
                    CircleAction(AuraIcons.MoreHoriz, stringResource(R.string.playlist_options)) { menuOpen = true }
                },
            )
        }
        when {
            state is UiState.Loading -> shimmerRows(6)
            songs.isEmpty() -> item(key = "empty") {
                // A short invitation and one clear button (no glow, no long hint).
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
                ) {
                    Text(
                        stringResource(R.string.playlist_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    AuraButton(text = stringResource(R.string.playlist_add_songs), onClick = { addingSongs = true })
                }
            }
            else -> itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                ReorderableItem(reorderState, key = song.id) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 12.dp else 0.dp, label = "dragLift")
                    SongRow(
                        song = song,
                        onClick = { actions.playAll(songs, songs.indexOf(song), false) },
                        menuExtras = listOf(
                            MenuExtra(R.string.playlist_remove_song, AuraIcons.RemoveCircle) {
                                viewModel.remove(song.id)
                                notices.show(removedMessage)
                            },
                        ),
                        modifier = Modifier.staggeredAppear(index, stagger).shadow(elevation).then(
                            if (isDragging) Modifier.background(AuraTheme.colors.surfaceHigh) else Modifier,
                        ),
                        // The only drag handle on the row (two handles would break the drop).
                        trailing = {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = {
                                        dragging = true
                                        haptics.threshold()
                                    },
                                    onDragStopped = {
                                        dragging = false
                                        haptics.release()
                                        if (songs.map { it.id } != fromDb.map { it.id }) viewModel.saveOrder(songs.map { it.id })
                                    },
                                ),
                            ) {
                                Icon(
                                    AuraIcons.DragHandle,
                                    contentDescription = stringResource(R.string.queue_drag, song.title),
                                    tint = AuraTheme.colors.textSecondary,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    if (menuOpen && playlist != null) {
        AuraMenuSheet(
            onDismiss = { menuOpen = false },
            title = playlist.name,
            subtitle = countLine,
            artwork = { PlaylistCover(playlist.coverUrls, "playlist-$id", name = playlist.name, modifier = it) },
        ) { sheet ->
            AuraMenuRow(AuraIcons.AddCircle, stringResource(R.string.playlist_add_songs), onClick = { sheet.close { addingSongs = true } })
            AuraMenuRow(AuraIcons.Edit, stringResource(R.string.playlist_rename), onClick = { sheet.close { renaming = true } })
            CollectionDownloadMenuRow(songs, sheet, onRemove = { removingDownloads = true })
            AuraMenuRow(
                AuraIcons.Share,
                stringResource(R.string.player_share),
                enabled = songs.isNotEmpty(),
                onClick = { sheet.close { sharePlaylist(context, playlist.name, songs) } },
            )
            AuraMenuRow(AuraIcons.Delete, stringResource(R.string.playlist_delete), destructive = true, onClick = { sheet.close { deleting = true } })
        }
    }
    if (addingSongs) AddSongsPage(playlistId = id, onDismiss = { addingSongs = false })
    if (removingDownloads) RemoveDownloadsDialog(songs.map { it.id }, onDismiss = { removingDownloads = false })
    if (renaming && playlist != null) {
        RenamePlaylistDialog(
            initialName = playlist.name,
            onRename = {
                viewModel.rename(it)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && playlist != null) {
        DeletePlaylistDialog(
            name = playlist.name,
            onConfirm = {
                deleting = false
                viewModel.delete()
            },
            onDismiss = { deleting = false },
        )
    }
}

/** Shares a playlist as text: its name, then each song with its YouTube Music link. */
private fun sharePlaylist(context: Context, name: String, songs: List<Song>) {
    val lines = songs.take(100).mapIndexed { i, song -> "${i + 1}. ${song.title} – ${song.artist}  ${songLink(song.id)}" }
    val text = context.getString(R.string.playlist_share_text, name) + "\n\n" + lines.joinToString("\n")
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.player_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
