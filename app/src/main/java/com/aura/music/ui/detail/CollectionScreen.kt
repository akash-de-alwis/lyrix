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
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.CollectionDetails
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.domain.primaryArtist
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.UiState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.downloads.DownloadAllButton
import com.aura.music.ui.downloads.CollectionDownloadMenuRow
import com.aura.music.ui.downloads.RemoveDownloadsDialog
import com.aura.music.ui.downloads.rememberOnline
import com.aura.music.ui.components.AuraMenuRow
import com.aura.music.ui.components.AuraMenuSheet
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.shareLink
import com.aura.music.ui.collectionLink
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.util.formatTotalLength
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CollectionViewModel(
    private val music: MusicRepository,
    private val id: String,
    private val artworkHint: String?,
) : ViewModel() {
    private val _state = MutableStateFlow<UiState<CollectionDetails>>(UiState.Loading)
    val state: StateFlow<UiState<CollectionDetails>> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = runCatching { music.collection(id, artworkHint) }.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message, it.musicErrorKind() ?: ErrorKind.Unknown) },
            )
        }
    }
}

/** An album or someone's playlist from YouTube. [title] and [artworkUrl] show while it loads. */
@Composable
fun CollectionScreen(id: String, title: String, artworkUrl: String?, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: CollectionViewModel = viewModel { CollectionViewModel(graph.music, id, artworkUrl) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // YouTube Music albums have ids starting with "OLAK5uy_"; anything else is someone's playlist.
    val actions = rememberSongActions(PlaySource(if (id.startsWith("OLAK5uy_")) SourceKind.Album else SourceKind.Playlist, title))
    val navigator = LocalNavigator.current
    val listState = rememberLazyListState()
    val stagger = rememberStagger(state is UiState.Success)

    val details = (state as? UiState.Success)?.data
    val songs = details?.songs.orEmpty()
    val art = details?.artworkUrl ?: artworkUrl
    val isAlbum = details?.isAlbum ?: id.startsWith("OLAK5uy_")
    val totalMs = songs.sumOf { it.durationMs }
    var menuOpen by remember { mutableStateOf(false) }
    var removingDownloads by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notices = LocalNotices.current
    val online = rememberOnline()
    val queuedMessage = stringResource(R.string.menu_queued_many)

    DetailScaffold(
        title = details?.title ?: title,
        listState = listState,
        contentPadding = contentPadding,
        colorUrl = art,
        colorSeed = id,
    ) {
        item(key = "header") {
            DetailHeader(
                title = details?.title ?: title,
                subtitle = details?.subtitle,
                // Tapping an album's artist opens their page.
                onSubtitleClick = details?.takeIf { isAlbum && it.subtitle.isNotBlank() }
                    ?.let { d -> { navigator.artist(primaryArtist(d.subtitle), null) } },
                detail = if (songs.isNotEmpty()) {
                    val kind = stringResource(if (isAlbum) R.string.collection_album else R.string.collection_playlist)
                    kind + " · " + pluralStringResource(R.plurals.song_count, songs.size, songs.size) +
                        (if (totalMs > 0) " · " + formatTotalLength(totalMs) else "")
                } else {
                    null
                },
                art = {
                    PageCover {
                        SongArtwork(
                            url = art,
                            seed = id,
                            shape = PageCoverShape,
                            icon = if (isAlbum) AuraIcons.Album else AuraIcons.Playlist,
                            modifier = it,
                        )
                    }
                },
                onPlay = songs.takeIf { it.isNotEmpty() }?.let { { actions.playAll(it, 0, false) } },
                onShuffle = songs.takeIf { it.size > 1 }?.let { { actions.playAll(it, 0, true) } },
                extraButtons = {
                    if (songs.isNotEmpty()) DownloadAllButton(songs)
                    if (details != null) {
                        CircleAction(AuraIcons.MoreHoriz, stringResource(if (isAlbum) R.string.album_options else R.string.playlist_options)) { menuOpen = true }
                    }
                },
            )
        }
        when (val s = state) {
            UiState.Loading -> shimmerRows(8)
            is UiState.Error -> item(key = "error") { ErrorState(kind = s.kind, onRetry = viewModel::load) }
            is UiState.Success -> if (s.data.songs.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = if (isAlbum) AuraIcons.Album else AuraIcons.Playlist,
                        title = stringResource(R.string.collection_empty_title),
                        message = stringResource(R.string.collection_empty_message),
                    )
                }
            } else {
                itemsIndexed(s.data.songs, key = { _, song -> song.id }) { index, song ->
                    SongRow(
                        song,
                        onClick = { actions.playAll(s.data.songs, index, false) },
                        showArtwork = !isAlbum,
                        modifier = Modifier.staggeredAppear(index, stagger),
                    )
                }
            }
        }
    }

    // The ⋯ menu: the same sheet as a song's, for the whole album / playlist.
    if (menuOpen && details != null) {
        AuraMenuSheet(
            onDismiss = { menuOpen = false },
            title = details.title,
            subtitle = listOfNotNull(
                stringResource(if (isAlbum) R.string.collection_album else R.string.collection_playlist),
                details.subtitle.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            artwork = { SongArtwork(art, id, it, shape = MaterialTheme.shapes.extraSmall, icon = if (isAlbum) AuraIcons.Album else AuraIcons.Playlist) },
        ) { sheet ->
            AuraMenuRow(AuraIcons.QueueAdd, stringResource(R.string.song_add_to_queue), enabled = songs.isNotEmpty() && online, onClick = {
                sheet.close {
                    songs.forEach(actions.addToQueue)
                    notices.show(queuedMessage)
                }
            })
            CollectionDownloadMenuRow(songs, sheet, onRemove = { removingDownloads = true })
            if (isAlbum && details.subtitle.isNotBlank()) {
                AuraMenuRow(AuraIcons.Person, stringResource(R.string.song_go_to_artist), enabled = online, onClick = {
                    sheet.close { navigator.artist(primaryArtist(details.subtitle), null) }
                })
            }
            AuraMenuRow(AuraIcons.Share, stringResource(R.string.song_share), onClick = {
                sheet.close { shareLink(context, details.title, collectionLink(details.id)) }
            })
        }
    }
    if (removingDownloads) RemoveDownloadsDialog(songs.map { it.id }, onDismiss = { removingDownloads = false })
}
