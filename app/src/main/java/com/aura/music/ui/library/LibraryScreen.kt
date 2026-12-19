package com.aura.music.ui.library

import com.aura.music.ui.components.auraSurface

import com.aura.music.ui.navigation.OnTabReselected
import com.aura.music.ui.navigation.AuraTab
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import com.aura.music.ui.components.LocalNotices
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.downloads.DownloadsCover
import com.aura.music.ui.downloads.rememberOnline
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.UiState
import com.aura.music.ui.components.ChipRow
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.HistoryCover
import com.aura.music.ui.components.LikedSongsCover
import com.aura.music.ui.components.MediaListRow
import com.aura.music.ui.components.PlaylistCover
import com.aura.music.ui.components.initialOf
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.profile.ProfileButton
import com.aura.music.ui.theme.AuraTheme

@Composable
fun LibraryScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: LibraryViewModel = viewModel { LibraryViewModel(graph.library, graph.enricher, graph.downloads.all) }
    val online = rememberOnline()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val listState = rememberLazyListState()
    OnTabReselected(AuraTab.Library) { listState.animateScrollToItem(0) }
    val bottom = contentPadding.calculateBottomPadding() + 16.dp
    var creating by remember { mutableStateOf(false) }
    val stagger = rememberStagger(state is UiState.Success)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LibraryHeader(onCreate = { creating = true }, onSettings = navigator.settings)
        // Offline: a calm note at the top, sliding in and out with the connection.
        AnimatedVisibility(visible = !online, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            OfflineBanner()
        }
        ChipRow(
            options = LibraryFilter.entries,
            selected = filter,
            label = { stringResource(it.label) },
            onSelect = viewModel::toggleFilter,
            modifier = Modifier.padding(bottom = AuraTheme.spacing.sm),
        )

        when (val s = state) {
            UiState.Loading -> LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = false) { shimmerRows(9, circleEvery = 3) }
            is UiState.Error -> Unit // reading the phone's own database doesn't fail in practice
            is UiState.Success -> {
                val rows = libraryRowsFor(s.data, filter, offline = !online)
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = AuraTheme.spacing.xs, bottom = bottom),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                        LibraryRowView(row, Modifier.animateItem().staggeredAppear(index, stagger))
                    }
                    // Each chip explains what will appear there.
                    if (rows.none { it !is LibraryRow.Liked && it !is LibraryRow.History && it !is LibraryRow.Downloads }) {
                        item(key = "empty-${filter?.name}") {
                            LibraryEmpty(filter, onCreate = { creating = true }, modifier = Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        NewPlaylistPage(
            onCreate = { name ->
                creating = false
                viewModel.createPlaylist(name) { id -> navigator.playlist(id) }
            },
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun LibraryHeader(onCreate: () -> Unit, onSettings: () -> Unit) {
    val spacing = AuraTheme.spacing
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = spacing.screen - 8.dp, end = 4.dp, top = spacing.md, bottom = spacing.md),
    ) {
        ProfileButton()
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.library_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = {
            haptics.tap()
            onSettings()
        }) {
            Icon(AuraIcons.Settings, contentDescription = stringResource(R.string.settings_title), modifier = Modifier.size(AuraIconSize.Medium))
        }
        IconButton(onClick = {
            haptics.tap()
            onCreate()
        }) {
            Icon(AuraIcons.Add, contentDescription = stringResource(R.string.playlist_new), modifier = Modifier.size(AuraIconSize.Large))
        }
    }
}

@Composable
private fun LibraryRowView(row: LibraryRow, modifier: Modifier = Modifier) {
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val online = rememberOnline()
    val context = LocalContext.current
    val notices = LocalNotices.current
    val actions = LocalSongActions.current
    val downloadsTitle = stringResource(R.string.downloads_title)
    fun open(action: () -> Unit) = { haptics.tap(); action() }
    // Artist and album pages come from YouTube: offline they're greyed out and explain why.
    fun openOnline(action: () -> Unit) = {
        haptics.tap()
        if (online) action() else notices.show(context.getString(R.string.offline_needs_internet))
    }
    when (row) {
        is LibraryRow.Downloads -> MediaListRow(
            seed = "downloads",
            title = stringResource(R.string.library_downloads),
            subtitle = if (row.count > 0) {
                pluralStringResource(R.plurals.library_downloads_count, row.count, row.count)
            } else {
                stringResource(R.string.library_downloads_none)
            },
            leading = { DownloadsCover(Modifier.size(AuraSizes.libraryArtwork)) },
            onClick = open(navigator.downloads),
            modifier = modifier,
        )
        is LibraryRow.Header -> Text(
            stringResource(row.title),
            style = MaterialTheme.typography.titleMedium,
            modifier = modifier.padding(start = AuraTheme.spacing.screen, top = AuraTheme.spacing.lg, bottom = AuraTheme.spacing.xs),
        )
        is LibraryRow.SongItem -> SongRow(
            row.song,
            onClick = { actions.withSource(PlaySource(SourceKind.Downloads, downloadsTitle)).playAll(row.all, row.all.indexOf(row.song), false) },
            modifier = modifier,
        )
        is LibraryRow.Liked -> MediaListRow(
            seed = "liked",
            title = stringResource(R.string.library_liked_songs),
            subtitle = pluralStringResource(R.plurals.library_liked_songs_count, row.count, row.count),
            leading = { LikedSongsCover(Modifier.size(AuraSizes.libraryArtwork)) },
            onClick = open(navigator.likedSongs),
            modifier = modifier,
        )
        is LibraryRow.History -> MediaListRow(
            seed = "history",
            title = stringResource(R.string.library_recently_played),
            subtitle = pluralStringResource(R.plurals.library_history_count, row.count, row.count),
            leading = { HistoryCover(Modifier.size(AuraSizes.libraryArtwork)) },
            onClick = open(navigator.history),
            modifier = modifier,
        )
        is LibraryRow.PlaylistRow -> MediaListRow(
            seed = row.key,
            title = row.playlist.name,
            subtitle = pluralStringResource(R.plurals.library_playlist_subtitle, row.playlist.songCount, row.playlist.songCount),
            leading = { PlaylistCover(row.playlist.coverUrls, row.key, Modifier.size(AuraSizes.libraryArtwork)) },
            onClick = open { navigator.playlist(row.playlist.id) },
            modifier = modifier,
        )
        is LibraryRow.ArtistRow -> MediaListRow(
            seed = row.artist.name,
            title = row.artist.name,
            subtitle = stringResource(R.string.library_artist_subtitle),
            artworkUrl = row.artist.artworkUrl,
            circleArt = true,
            initials = initialOf(row.artist.name),
            artSize = AuraSizes.libraryArtwork,
            dimmed = !online,
            onClick = openOnline { navigator.artist(row.artist.name, row.artist.id) },
            modifier = modifier,
        )
        is LibraryRow.AlbumRow -> MediaListRow(
            seed = row.album.id,
            title = row.album.title,
            subtitle = stringResource(R.string.search_album_subtitle, row.album.artist),
            artworkUrl = row.album.artworkUrl,
            icon = AuraIcons.Album,
            artSize = AuraSizes.libraryArtwork,
            dimmed = !online,
            onClick = openOnline { navigator.collection(row.album.id, row.album.title, row.album.artworkUrl) },
            modifier = modifier,
        )
    }
}

@Composable
private fun LibraryEmpty(filter: LibraryFilter?, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    when (filter) {
        LibraryFilter.Downloaded -> EmptyState(
            icon = AuraIcons.Download,
            title = stringResource(R.string.downloads_empty_title),
            message = stringResource(R.string.downloads_empty_message),
            modifier = modifier.padding(top = 8.dp),
        )
        LibraryFilter.Artists -> EmptyState(
            icon = AuraIcons.Person,
            title = stringResource(R.string.library_empty_artists_title),
            message = stringResource(R.string.library_empty_artists_message),
            modifier = modifier.padding(top = 8.dp),
        )
        LibraryFilter.Albums -> EmptyState(
            icon = AuraIcons.Album,
            title = stringResource(R.string.library_empty_albums_title),
            message = stringResource(R.string.library_empty_albums_message),
            modifier = modifier.padding(top = 8.dp),
        )
        LibraryFilter.Playlists, null -> EmptyState(
            icon = AuraIcons.PlaylistAdd,
            title = stringResource(R.string.library_empty_playlists_title),
            message = stringResource(R.string.library_empty_playlists_message),
            actionLabel = stringResource(R.string.playlist_create),
            onAction = onCreate,
            modifier = modifier.padding(top = 8.dp),
        )
    }
}

/** "You're offline · showing downloads and your playlists". */
@Composable
private fun OfflineBanner() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = AuraTheme.spacing.screen)
            .padding(bottom = AuraTheme.spacing.sm)
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceRaised)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Icon(AuraIcons.CloudOff, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Small))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.offline_banner), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
    }
}
