package com.aura.music.ui.search

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.aura.music.data.browse.BrowseRepository
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Genre
import com.aura.music.domain.model.Song
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.UiState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.components.staggeredAppear
import com.aura.music.ui.detail.DetailHeader
import com.aura.music.ui.detail.DetailScaffold
import com.aura.music.ui.downloads.DownloadAllButton
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.theme.AuraIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GenreViewModel(private val browse: BrowseRepository, private val genre: Genre?) : ViewModel() {
    private val _state = MutableStateFlow<UiState<List<Song>>>(UiState.Loading)
    val state: StateFlow<UiState<List<Song>>> = _state.asStateFlow()

    init {
        load(fresh = false)
    }

    fun retry() = load(fresh = true)

    private fun load(fresh: Boolean) {
        val category = genre ?: return
        _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = try {
                UiState.Success(browse.songsFor(category, forceFresh = fresh))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message, e.musicErrorKind() ?: ErrorKind.Unknown)
            }
        }
    }
}

/**
 * A "Browse all" category ("Baila", "Workout"…), laid out like a playlist page: the tile's
 * flat colour fading into near-black, the name in big letters, Play and Shuffle, then the
 * songs of that category's YouTube Music search.
 */
@Composable
fun GenreScreen(id: String, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val genre = BrowseCategories.byId(id)
    val viewModel: GenreViewModel = viewModel(key = "genre-$id") { GenreViewModel(graph.browse, genre) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = genre?.name.orEmpty()
    val actions = rememberSongActions(PlaySource(SourceKind.Category, title))
    val stagger = rememberStagger(state is UiState.Success)
    val songs = (state as? UiState.Success)?.data.orEmpty()

    DetailScaffold(
        title = title,
        listState = rememberLazyListState(),
        contentPadding = contentPadding,
        colorUrl = null,
        colorSeed = id,
        fallbackTint = genre?.let { Color(it.color) },
        washStrength = 0.9f,
    ) {
        if (genre == null) {
            item(key = "gone") {
                EmptyState(
                    icon = AuraIcons.Search,
                    title = stringResource(R.string.error_title),
                    message = stringResource(R.string.error_message),
                    modifier = Modifier.padding(top = 120.dp),
                )
            }
            return@DetailScaffold
        }
        item(key = "header") {
            DetailHeader(
                title = title,
                subtitle = null,
                detail = stringResource(R.string.genre_page_detail) +
                    if (songs.isNotEmpty()) " · " + pluralStringResource(R.plurals.song_count, songs.size, songs.size) else "",
                art = null,
                largeTitle = true,
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
                showDisabledActions = true,
                extraButtons = { if (songs.isNotEmpty()) DownloadAllButton(songs) },
            )
        }
        when (val s = state) {
            UiState.Loading -> shimmerRows(8)
            is UiState.Error -> item(key = "error") {
                ErrorState(kind = s.kind, onRetry = viewModel::retry, modifier = Modifier.padding(top = 24.dp))
            }
            is UiState.Success -> if (s.data.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = AuraIcons.Search,
                        title = stringResource(R.string.search_no_results_title, title),
                        message = stringResource(R.string.search_no_results_message),
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                itemsIndexed(s.data, key = { _, song -> song.id }) { index, song ->
                    SongRow(song, onClick = { actions.playAll(s.data, index, false) }, modifier = Modifier.staggeredAppear(index, stagger))
                }
            }
        }
    }
}
