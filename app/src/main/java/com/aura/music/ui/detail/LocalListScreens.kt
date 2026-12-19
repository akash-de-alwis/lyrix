package com.aura.music.ui.detail

import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.aura.music.domain.model.PlayedSong
import com.aura.music.domain.model.Song
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.UiState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.downloads.DownloadAllButton
import com.aura.music.ui.components.HistoryCover
import com.aura.music.ui.components.LikedSongsCover
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalAuraPalette
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class LikedSongsViewModel(library: LibraryRepository) : ViewModel() {
    val state: StateFlow<UiState<List<Song>>> = library.likedSongs()
        .map<List<Song>, UiState<List<Song>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)
}

class HistoryViewModel(library: LibraryRepository) : ViewModel() {
    val state: StateFlow<UiState<List<PlayedSong>>> = library.history()
        .map<List<PlayedSong>, UiState<List<PlayedSong>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)
}

/** Every liked song, newest first. */
@Composable
fun LikedSongsScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: LikedSongsViewModel = viewModel { LikedSongsViewModel(graph.library) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = rememberSongActions(PlaySource(SourceKind.LikedSongs, stringResource(R.string.library_liked_songs)))
    val songs = (state as? UiState.Success)?.data.orEmpty()
    val title = stringResource(R.string.library_liked_songs)
    val stagger = rememberStagger(state is UiState.Success)

    // The page matches its accent-coloured cover (the default palette keeps its original warm wash).
    val tint = if (LocalAuraPalette.current.id == AuraPalettes.Aura.id) null else AuraTheme.colors.accentWash
    DetailScaffold(title, rememberLazyListState(), contentPadding, colorUrl = null, colorSeed = "liked", fallbackTint = tint) {
        item(key = "header") {
            DetailHeader(
                title = title,
                subtitle = null,
                detail = pluralStringResource(R.plurals.song_count, songs.size, songs.size),
                art = { LikedSongsCover(Modifier.size(200.dp), MaterialTheme.shapes.large) },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
                extraButtons = { if (songs.isNotEmpty()) DownloadAllButton(songs) },
            )
        }
        when (state) {
            UiState.Loading -> shimmerRows(6)
            is UiState.Error -> Unit // the database can't fail to read in practice
            is UiState.Success -> if (songs.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = AuraIcons.HeartOutline,
                        title = stringResource(R.string.liked_empty_title),
                        message = stringResource(R.string.liked_empty_message),
                    )
                }
            } else {
                itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                    SongRow(song, onClick = { actions.playAll(songs, index, false) }, modifier = Modifier.staggeredAppear(index, stagger))
                }
            }
        }
    }
}

/** Everything played, most recent first, with how many times. */
@Composable
fun HistoryScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: HistoryViewModel = viewModel { HistoryViewModel(graph.library) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = rememberSongActions(PlaySource(SourceKind.RecentlyPlayed, stringResource(R.string.library_recently_played)))
    val played = (state as? UiState.Success)?.data.orEmpty()
    val songs = played.map { it.song }
    val title = stringResource(R.string.library_recently_played)
    val stagger = rememberStagger(state is UiState.Success)

    DetailScaffold(title, rememberLazyListState(), contentPadding, colorUrl = null, colorSeed = "history") {
        item(key = "header") {
            DetailHeader(
                title = title,
                subtitle = null,
                detail = pluralStringResource(R.plurals.song_count, songs.size, songs.size),
                art = { HistoryCover(Modifier.size(200.dp), MaterialTheme.shapes.large) },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
            )
        }
        when (state) {
            UiState.Loading -> shimmerRows(6)
            is UiState.Error -> Unit
            is UiState.Success -> if (played.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = AuraIcons.History,
                        title = stringResource(R.string.history_empty_title),
                        message = stringResource(R.string.history_empty_message),
                    )
                }
            } else {
                itemsIndexed(played, key = { _, p -> p.song.id }) { index, entry ->
                    SongRow(
                        entry.song,
                        subtitle = entry.song.artist + " · " +
                            pluralStringResource(R.plurals.history_play_count, entry.playCount, entry.playCount),
                        onClick = { actions.playAll(songs, index, false) },
                        modifier = Modifier.staggeredAppear(index, stagger),
                    )
                }
            }
        }
    }
}
