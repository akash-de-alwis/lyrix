package com.aura.music.ui.detail

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aura.music.ui.artistLink
import com.aura.music.ui.shareLink
import com.aura.music.ui.components.AuraMenuRow
import com.aura.music.ui.components.AuraMenuSheet
import com.aura.music.ui.components.LocalNotices

import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.ArtistDetails
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.UiState
import com.aura.music.ui.components.CardRowSection
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.MediaCard
import com.aura.music.ui.components.SectionHeader
import com.aura.music.ui.components.ShimmerBox
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.initialOf
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ArtistViewModel(
    private val music: MusicRepository,
    private val name: String,
    private val artistId: String?,
) : ViewModel() {
    private val _state = MutableStateFlow<UiState<ArtistDetails>>(UiState.Loading)
    val state: StateFlow<UiState<ArtistDetails>> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = runCatching { music.artist(name, artistId) }.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message, it.musicErrorKind() ?: ErrorKind.Unknown) },
            )
        }
    }
}

@Composable
fun ArtistScreen(name: String, artistId: String?, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: ArtistViewModel = viewModel { ArtistViewModel(graph.music, name, artistId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = rememberSongActions(PlaySource(SourceKind.Artist, name))
    val navigator = LocalNavigator.current
    val listState = rememberLazyListState()
    val stagger = rememberStagger(state is UiState.Success)

    val details = (state as? UiState.Success)?.data
    val artist = details?.artist
    val songs = details?.topSongs.orEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notices = LocalNotices.current
    val queuedMessage = stringResource(R.string.menu_queued_many)

    DetailScaffold(
        title = artist?.name ?: name,
        listState = listState,
        contentPadding = contentPadding,
        colorUrl = artist?.artworkUrl,
        colorSeed = name,
    ) {
        item(key = "header") {
            DetailHeader(
                title = artist?.name ?: name,
                subtitle = stringResource(R.string.library_artist_subtitle),
                art = {
                    SongArtwork(
                        url = artist?.artworkUrl,
                        seed = name,
                        shape = CircleShape,
                        icon = null,
                        initials = initialOf(name),
                        modifier = Modifier.size(200.dp),
                    )
                },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
                extraButtons = {
                    if (details != null) CircleAction(AuraIcons.MoreHoriz, stringResource(R.string.artist_options)) { menuOpen = true }
                },
            )
        }
        when (val s = state) {
            UiState.Loading -> {
                item(key = "loading-title") {
                    ShimmerBox(Modifier.padding(horizontal = AuraTheme.spacing.screen, vertical = 8.dp).size(140.dp, 20.dp))
                }
                shimmerRows(6)
            }
            is UiState.Error -> item(key = "error") { ErrorState(kind = s.kind, onRetry = viewModel::load) }
            is UiState.Success -> {
                if (s.data.topSongs.isEmpty() && s.data.albums.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            icon = AuraIcons.Person,
                            title = stringResource(R.string.artist_empty_title),
                            message = stringResource(R.string.artist_empty_message),
                        )
                    }
                }
                if (s.data.topSongs.isNotEmpty()) {
                    item(key = "songs-title") {
                        SectionHeader(stringResource(R.string.artist_top_songs), Modifier.padding(top = 8.dp, bottom = 4.dp))
                    }
                    itemsIndexed(s.data.topSongs, key = { _, song -> "song-" + song.id }) { index, song ->
                        SongRow(song, onClick = { actions.playAll(s.data.topSongs, index, false) }, modifier = Modifier.staggeredAppear(index, stagger))
                    }
                }
                if (s.data.albums.isNotEmpty()) {
                    item(key = "albums") {
                        CardRowSection(
                            title = stringResource(R.string.artist_albums),
                            items = s.data.albums,
                            key = { it.id },
                        ) { _, album ->
                            MediaCard(
                                seed = album.id,
                                title = album.title,
                                subtitle = album.artist,
                                artworkUrl = album.artworkUrl,
                                onClick = { navigator.collection(album.id, album.title, album.artworkUrl) },
                            )
                        }
                    }
                }
            }
        }
    }

    // The ⋯ menu: the same sheet as a song's, for the artist.
    if (menuOpen && artist != null) {
        AuraMenuSheet(
            onDismiss = { menuOpen = false },
            title = artist.name,
            subtitle = stringResource(R.string.library_artist_subtitle),
            artwork = { SongArtwork(artist.artworkUrl, name, it, shape = CircleShape, icon = null, initials = initialOf(artist.name)) },
        ) { sheet ->
            AuraMenuRow(AuraIcons.QueueAdd, stringResource(R.string.song_add_to_queue), enabled = songs.isNotEmpty(), onClick = {
                sheet.close {
                    songs.forEach(actions.addToQueue)
                    notices.show(queuedMessage)
                }
            })
            AuraMenuRow(AuraIcons.Share, stringResource(R.string.song_share), onClick = {
                sheet.close { shareLink(context, artist.name, artistLink(artist.name, artist.id)) }
            })
        }
    }
}
