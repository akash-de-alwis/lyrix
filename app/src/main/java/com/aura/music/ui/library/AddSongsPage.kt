package com.aura.music.ui.library

import com.aura.music.ui.components.pageBackground

import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.Song
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.ui.UiState
import com.aura.music.ui.components.AuraDialogWindow
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.MediaListRow
import com.aura.music.ui.components.PillChip
import com.aura.music.ui.components.ShimmerListRow
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.songSubtitle
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which suggestions show under the empty search box. */
private enum class Suggestions { Liked, Recent }

/**
 * Looks up songs for the Add songs page: waits until typing pauses (or Search is pressed),
 * then asks YouTube Music for songs, the same search the Search tab uses.
 */
@Stable
private class AddSongsSearch(private val music: MusicRepository, private val scope: CoroutineScope) {
    var results by mutableStateOf<UiState<List<Song>>?>(null)
        private set
    private var lastQuery = ""
    private var job: Job? = null

    fun onTyped(text: String) = run(text, delayMs = 450)

    fun submit(text: String) = run(text, delayMs = 0, force = true)

    fun retry() = run(lastQuery, delayMs = 0, force = true)

    private fun run(text: String, delayMs: Long, force: Boolean = false) {
        val query = text.trim().replace(Regex("\\s+"), " ")
        if (query.isEmpty()) {
            job?.cancel()
            lastQuery = ""
            results = null
            return
        }
        if (query == lastQuery && !force && results != null) return
        lastQuery = query
        job?.cancel()
        job = scope.launch {
            delay(delayMs)
            results = UiState.Loading
            results = try {
                val found = music.search(query, SearchFilter.Songs) as? SearchResults.Songs
                UiState.Success(found?.items.orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message, e.musicErrorKind() ?: com.aura.music.domain.model.ErrorKind.Unknown)
            }
        }
    }
}

/**
 * "Add songs" for one playlist, as a full-screen page: a search box at the top; under it,
 * your Liked Songs or Recently played while it's empty, or YouTube's songs once you type.
 * Every song has a + that turns into a tick when it's in the playlist (tap again to take it out).
 */
@Composable
fun AddSongsPage(playlistId: Long, onDismiss: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val library: LibraryRepository = graph.library
    val scope = rememberCoroutineScope()
    val search = remember { AddSongsSearch(graph.music, scope) }
    val inPlaylist by remember(playlistId) { library.playlistSongs(playlistId) }.collectAsState(initial = null)
    val inIds = remember(inPlaylist) { inPlaylist.orEmpty().map { it.id }.toSet() }
    val liked by remember { library.likedSongs() }.collectAsState(initial = null)
    val recent by remember { library.history(limit = 50) }.collectAsState(initial = null)
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var tab by remember { mutableStateOf(Suggestions.Liked) }
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current

    fun toggle(song: Song) {
        val adding = song.id !in inIds
        haptics.toggle(adding)
        scope.launch {
            if (adding) library.addToPlaylist(playlistId, song) else library.removeFromPlaylist(playlistId, song.id)
        }
    }

    AuraDialogWindow(onDismiss = onDismiss, showScrim = false) { dialog, progress ->
        val focusManager = LocalFocusManager.current
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = progress()
                    if (!reduce) translationY = (1f - progress()) * 32.dp.toPx()
                }
                .pageBackground()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top bar: ✕, the title in the middle, Done on the right.
            Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
                val closeLabel = stringResource(R.string.action_close)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(48.dp)
                        .bouncyClickable(pressedScale = 0.88f, onClickLabel = closeLabel) { dialog.close(onDismiss) }
                        .semantics { contentDescription = closeLabel },
                ) {
                    Icon(AuraIcons.Close, contentDescription = null, tint = Color.White)
                }
                Text(
                    stringResource(R.string.playlist_add_songs),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center).semantics { heading() },
                )
                Text(
                    stringResource(R.string.add_songs_done),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .bouncyClickable(pressedScale = 0.92f) { dialog.close(onDismiss) }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                )
            }
            AuraTextField(
                value = text,
                onValueChange = {
                    text = it
                    search.onTyped(it.text)
                },
                placeholder = stringResource(R.string.add_songs_search_hint),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    search.submit(text.text)
                    focusManager.clearFocus()
                }),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))

            val results = search.results
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (results == null) {
                    // Empty box: your own songs to pick from.
                    item(key = "tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item { PillChip(stringResource(R.string.add_songs_liked), tab == Suggestions.Liked) { tab = Suggestions.Liked } }
                            item { PillChip(stringResource(R.string.add_songs_recent), tab == Suggestions.Recent) { tab = Suggestions.Recent } }
                        }
                    }
                    val songs = when (tab) {
                        Suggestions.Liked -> liked
                        Suggestions.Recent -> recent?.map { it.song }
                    }
                    when {
                        songs == null -> items(6) { ShimmerListRow() }
                        songs.isEmpty() -> item(key = "none") { Hint(stringResource(R.string.add_songs_suggestions_empty)) }
                        else -> items(songs, key = { "s-" + tab.name + it.id }) { song ->
                            AddSongRow(song, added = song.id in inIds, onToggle = { toggle(song) })
                        }
                    }
                } else {
                    when (results) {
                        UiState.Loading -> items(8) { ShimmerListRow() }
                        is UiState.Error -> item(key = "error") { ErrorState(kind = results.kind, onRetry = search::retry) }
                        is UiState.Success -> if (results.data.isEmpty()) {
                            item(key = "empty") { Hint(stringResource(R.string.add_songs_no_results, text.text.trim())) }
                        } else {
                            items(results.data, key = { "r-" + it.id }) { song ->
                                AddSongRow(song, added = song.id in inIds, onToggle = { toggle(song) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = AuraTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp),
    )
}

/** A song with a + on the right that turns into an accent tick once it's in the playlist. */
@Composable
private fun AddSongRow(song: Song, added: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (added) R.string.add_songs_added else R.string.add_songs_add, song.title)
    MediaListRow(
        seed = song.id,
        title = song.title,
        subtitle = songSubtitle(song),
        artworkUrl = song.artworkUrl,
        onClick = onToggle,
        trailing = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.85f, onClickLabel = label, onClick = onToggle)
                    .semantics { contentDescription = label },
            ) {
                AnimatedContent(
                    targetState = added,
                    transitionSpec = {
                        (scaleIn(spring(dampingRatio = 0.45f, stiffness = 600f), initialScale = 0.5f) + fadeIn(tween(120))) togetherWith fadeOut(tween(90))
                    },
                    label = "addTick",
                ) { isIn ->
                    Icon(
                        if (isIn) AuraIcons.DownloadDone else AuraIcons.AddCircle,
                        contentDescription = null,
                        tint = if (isIn) AuraTheme.colors.accentOnDark else AuraTheme.colors.textSecondary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        },
    )
}
