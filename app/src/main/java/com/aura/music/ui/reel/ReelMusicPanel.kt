package com.aura.music.ui.reel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.Song
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.ChipRow
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the song list comes from when nothing is typed. */
private enum class SongSource(val label: Int) {
    NowPlaying(R.string.reel_music_now_playing),
    Liked(R.string.reel_music_liked),
    Recent(R.string.reel_music_recent),
    Playlists(R.string.reel_music_playlists),
    Downloaded(R.string.reel_music_downloaded),
}

/**
 * The Music panel: the chosen song (Change, Preview from start), a search field and the owner's
 * own lists (Liked songs, Recently played, Playlists, Downloaded; Playing now when something
 * plays). One scrolling list, so nothing is cut off on a small screen. Tapping a song chooses it.
 */
@Composable
internal fun MusicPanel(vm: ReelViewModel) {
    val graph = LocalContext.current.appGraph
    val focus = LocalFocusManager.current
    val songState by vm.song.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf(SongSource.Liked) }
    var openPlaylist by remember { mutableStateOf<Playlist?>(null) }
    val nowPlaying by graph.player.state.collectAsStateWithLifecycle()
    val playingSong = nowPlaying.current
    val searchFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // The lists (read here: a lazy list can't collect them itself).
    val liked = remember { graph.library.likedSongs() }.collectAsState(null).value
    val recent = remember { graph.library.history(50) }.collectAsState(null).value?.map { it.song }
    val downloaded = graph.downloads.all.collectAsStateWithLifecycle().value?.filter { it.isDone }?.map { it.song }
    val playlists = remember { graph.library.playlists() }.collectAsState(null).value
    val playlistSongs = openPlaylist?.let { pl -> remember(pl.id) { graph.library.playlistSongs(pl.id) }.collectAsState(null).value }

    // Search: waits until typing pauses.
    val trimmed = query.trim()
    var result by remember { mutableStateOf<Result<List<Song>>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(trimmed, attempt) {
        result = null
        if (trimmed.isEmpty()) return@LaunchedEffect
        delay(350)
        result = runCatching { (graph.music.search(trimmed, SearchFilter.Songs) as? SearchResults.Songs)?.items.orEmpty() }
    }

    val chosenId = when (val s = songState) {
        is SongState.Preparing -> s.song.id
        is SongState.Ready -> s.song.song.id
        is SongState.Failed -> s.song.id
        SongState.Empty -> null
    }
    val choose = { song: Song ->
        focus.clearFocus()
        query = ""
        vm.chooseSong(song)
        scope.launch { list.animateScrollToItem(0) }
        Unit
    }

    val noResults = stringResource(R.string.reel_music_no_results)
    val empty = stringResource(R.string.reel_music_empty)
    val noPlaylists = stringResource(R.string.reel_music_no_playlists)
    LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
        item(key = "chosen") {
            ChosenSong(
                state = songState,
                onChange = {
                    scope.launch { list.animateScrollToItem(1) }
                    searchFocus.requestFocus()
                },
                onPreview = vm::previewFromStart,
                onRetry = { s -> vm.chooseSong(s) },
            )
        }
        item(key = "search") {
            AuraTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.reel_music_search),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().focusRequester(searchFocus),
            )
        }
        if (trimmed.isNotEmpty()) {
            val r = result
            when {
                r == null -> item(key = "searching") { Loading() }
                r.isFailure -> item(key = "searchFailed") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.reel_music_search_failed), style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)
                        AuraTextAction(stringResource(R.string.action_try_again), onClick = { attempt++ })
                    }
                }
                else -> songs(r.getOrNull(), noResults, chosenId, choose)
            }
        } else {
            val options = SongSource.entries.filter { it != SongSource.NowPlaying || playingSong != null }
            item(key = "sources") {
                ChipRow(
                    options = options,
                    selected = source,
                    label = { stringResource(it.label) },
                    onSelect = {
                        source = it
                        openPlaylist = null
                    },
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            when (source) {
                SongSource.NowPlaying -> songs(listOfNotNull(playingSong), empty, chosenId, choose)
                SongSource.Liked -> songs(liked, empty, chosenId, choose)
                SongSource.Recent -> songs(recent, empty, chosenId, choose)
                SongSource.Downloaded -> songs(downloaded, empty, chosenId, choose)
                SongSource.Playlists -> {
                    val pl = openPlaylist
                    if (pl == null) {
                        playlistItems(playlists, noPlaylists) { openPlaylist = it }
                    } else {
                        item(key = "playlistBack") {
                            AuraTextAction(pl.name, onClick = { openPlaylist = null }, icon = AuraIcons.ArrowBack, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                        songs(playlistSongs, empty, chosenId, choose)
                    }
                }
            }
        }
        item(key = "end") { Spacer(Modifier.height(16.dp)) }
    }
}

/** The chosen song at the top of the panel, with its state and actions. */
@Composable
private fun ChosenSong(state: SongState, onChange: () -> Unit, onPreview: () -> Unit, onRetry: (Song) -> Unit) {
    val song = when (state) {
        is SongState.Preparing -> state.song
        is SongState.Ready -> state.song.song
        is SongState.Failed -> state.song
        SongState.Empty -> null
    }
    if (song == null) {
        Text(
            stringResource(R.string.reel_music_pick_prompt),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        return
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SongArtwork(url = song.artworkUrl, seed = song.id, modifier = Modifier.size(56.dp), shape = RoundedCornerShape(6.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            AuraButton(stringResource(R.string.reel_change), onClick = onChange, style = AuraButtonStyle.Secondary, compact = true)
        }
        when (state) {
            // Preparing: the timeline's Music track already shows the progress.
            is SongState.Preparing -> Unit
            is SongState.Failed -> Column(Modifier.padding(top = 8.dp)) {
                Text(
                    stringResource(if (state.noInternet) R.string.reel_music_failed_offline else R.string.reel_music_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTones.Error,
                )
                AuraTextAction(stringResource(R.string.action_try_again), onClick = { onRetry(state.song) }, modifier = Modifier.padding(start = 0.dp))
            }
            is SongState.Ready -> AuraButton(
                stringResource(R.string.reel_music_preview_start),
                onClick = onPreview,
                style = AuraButtonStyle.Secondary,
                icon = AuraIcons.Play,
                compact = true,
                modifier = Modifier.padding(top = 10.dp),
            )
            SongState.Empty -> Unit
        }
    }
}

private fun LazyListScope.songs(songs: List<Song>?, emptyText: String, chosenId: String?, onChosen: (Song) -> Unit) {
    when {
        songs == null -> item(key = "loading") { Loading() }
        songs.isEmpty() -> item(key = "empty") { EmptyLine(emptyText) }
        else -> items(songs, key = { "song-" + it.id }) { song ->
            ReelRow(song.artworkUrl, song.id, song.title, song.artist, chosen = song.id == chosenId) { onChosen(song) }
        }
    }
}

private fun LazyListScope.playlistItems(playlists: List<Playlist>?, emptyText: String, onOpen: (Playlist) -> Unit) {
    when {
        playlists == null -> item(key = "loading") { Loading() }
        playlists.isEmpty() -> item(key = "empty") { EmptyLine(emptyText) }
        else -> items(playlists, key = { "pl-" + it.id }) { pl ->
            ReelRow(
                artworkUrl = pl.coverUrls.firstOrNull(),
                seed = pl.name,
                title = pl.name,
                subtitle = pluralStringResource(R.plurals.reel_music_song_count, pl.songCount, pl.songCount),
                onClick = { onOpen(pl) },
            )
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = AuraTheme.colors.accentLine, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = AuraTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
    )
}

/** A plain line: cover, title, subtitle; a tick when it's the chosen song. (The app's SongRow needs the app's menus, which aren't here.) */
@Composable
private fun ReelRow(artworkUrl: String?, seed: String, title: String, subtitle: String, chosen: Boolean = false, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        SongArtwork(url = artworkUrl, seed = seed, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (chosen) AuraTheme.colors.accentOnDark else Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chosen) {
            Spacer(Modifier.width(8.dp))
            Icon(AuraIcons.Check, contentDescription = stringResource(R.string.reel_music_chosen), tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(20.dp))
        }
    }
}
