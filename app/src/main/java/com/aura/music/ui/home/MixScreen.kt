package com.aura.music.ui.home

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
import com.aura.music.data.recommend.SmartMixRepository
import com.aura.music.domain.model.SmartMix
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.UiState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.detail.DetailHeader
import com.aura.music.ui.detail.DetailScaffold
import com.aura.music.ui.downloads.DownloadAllButton
import com.aura.music.ui.theme.AuraIcons
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class MixViewModel(repository: SmartMixRepository, id: String) : ViewModel() {
    /** Success(null) = this mix no longer exists (the mixes were remade). */
    val state: StateFlow<UiState<SmartMix?>> = repository.mix(id)
        .map<SmartMix?, UiState<SmartMix?>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)
}

/** One Daily Mix (or "Because you listened to…" mix) with all its songs. */
@Composable
fun MixScreen(id: String, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: MixViewModel = viewModel(key = "mix-$id") { MixViewModel(graph.smartMixes, id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val mix = (state as? UiState.Success)?.data
    val songs = mix?.songs.orEmpty()
    val title = mix?.let { mixTitle(it) } ?: stringResource(R.string.home_made_for_you)
    val actions = rememberSongActions(PlaySource(SourceKind.Mix, title))
    val stagger = rememberStagger(state is UiState.Success)

    DetailScaffold(title, rememberLazyListState(), contentPadding, colorUrl = mix?.coverUrls?.firstOrNull(), colorSeed = id) {
        when {
            state is UiState.Loading -> shimmerRows(8)
            mix == null -> item(key = "gone") {
                EmptyState(
                    icon = AuraIcons.Playlist,
                    title = stringResource(R.string.mix_gone_title),
                    message = stringResource(R.string.mix_gone_message),
                )
            }
            else -> {
                item(key = "header") {
                    DetailHeader(
                        title = title,
                        subtitle = mixSubtitle(mix),
                        detail = stringResource(R.string.mix_page_detail) + " · " +
                            pluralStringResource(R.plurals.song_count, songs.size, songs.size),
                        art = { MixCover(mix, Modifier.size(220.dp), MaterialTheme.shapes.large, large = true) },
                        onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                        onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
                        extraButtons = { if (songs.isNotEmpty()) DownloadAllButton(songs) },
                    )
                }
                itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                    SongRow(song, onClick = { actions.playAll(songs, index, false) }, modifier = Modifier.staggeredAppear(index, stagger))
                }
            }
        }
    }
}
