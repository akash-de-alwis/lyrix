package com.aura.music.ui.profile

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.MusicLanguage
import com.aura.music.domain.model.PickedArtist
import com.aura.music.ui.UiState
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.PillChip
import com.aura.music.ui.components.ShimmerBox
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.errorTitle
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.bestTextOn

// The pieces shared by the first-run setup and Edit profile.

/** Opens Android's own photo picker (it shows the photos itself, so LYRIX needs no permission). */
@Composable
fun rememberPhotoPicker(editor: ProfileEditorViewModel): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), editor::photoPicked)
    return {
        try {
            launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            editor.noPhotoPicker()
        }
    }
}

/** The language chips and, below them, the genre chips. Any number can be chosen. */
@Composable
fun TastePicker(
    languages: List<String>,
    genres: List<String>,
    onLanguage: (String) -> Unit,
    onGenre: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        PickerHeading(stringResource(R.string.interests_languages))
        ChipCloud(MusicLanguage.entries.map { it.id to it.label }, languages, onLanguage)
        Spacer(Modifier.height(20.dp))
        PickerHeading(stringResource(R.string.interests_genres))
        ChipCloud(BrowseCategories.all.map { it.id to it.name }, genres, onGenre)
    }
}

@Composable
fun PickerHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
}

@Composable
private fun ChipCloud(options: List<Pair<String, String>>, chosen: List<String>, onToggle: (String) -> Unit) {
    val haptics = rememberHaptics()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            val on = id in chosen
            PillChip(label, selected = on, multiSelect = true) {
                haptics.toggle(!on)
                onToggle(id)
            }
        }
    }
}

/**
 * The artist grid: [header] and a search box on top, then round photos, three to a row (more on a
 * wide screen). The box stays at the top while the grid scrolls. Empty box = suggestions for the
 * chosen languages and genres; typing = YouTube Music's artists.
 */
@Composable
fun ArtistPicker(editor: ProfileEditorViewModel, modifier: Modifier = Modifier, header: @Composable () -> Unit) {
    val draft by editor.draft.collectAsStateWithLifecycle()
    val suggested by editor.suggested.collectAsStateWithLifecycle()
    val extra by editor.extraArtists.collectAsStateWithLifecycle()
    val query by editor.artistQuery.collectAsStateWithLifecycle()
    val results by editor.artistResults.collectAsStateWithLifecycle()
    val online by LocalContext.current.appGraph.network.online.collectAsStateWithLifecycle()
    // Also loads by itself as soon as the internet is back.
    LaunchedEffect(online) { editor.loadArtists() }

    val focus = LocalFocusManager.current
    val colors = AuraTheme.colors
    val chosen = draft.artists.mapTo(HashSet()) { it.key }
    val grid = rememberLazyGridState()
    val glass = LocalGlass.current.isGlass
    // Glass: the search box gets a backing only while artists scroll under it (Classic: always).
    val stuck by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
    BoxWithConstraints(modifier) {
        val columns = (maxWidth / 150.dp).toInt().coerceAtLeast(3)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            state = grid,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
            stickyHeader(key = "search") {
                AuraTextField(
                    value = query,
                    onValueChange = { editor.searchArtists(it) },
                    placeholder = stringResource(R.string.artists_search),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        editor.searchArtists(query, now = true)
                    }),
                    modifier = Modifier
                        .drawBehind {
                            when {
                                !glass -> drawRect(colors.background)
                                // Glass: full width (past the grid's side padding), easing out at the bottom.
                                stuck -> {
                                    val side = 16.dp.toPx()
                                    val fade = 16.dp.toPx()
                                    drawRect(
                                        Brush.verticalGradient(
                                            0f to colors.background,
                                            size.height / (size.height + fade) to colors.background,
                                            1f to colors.background.copy(alpha = 0f),
                                            startY = 0f,
                                            endY = size.height + fade,
                                        ),
                                        topLeft = Offset(-side, 0f),
                                        size = Size(size.width + side * 2, size.height + fade),
                                    )
                                }
                            }
                        }
                        .padding(vertical = 8.dp),
                )
            }

            fun message(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
            fun tiles(artists: List<PickedArtist?>) = itemsIndexed(artists, key = { i, a -> a?.key ?: "loading-$i" }) { _, artist ->
                if (artist == null) {
                    ArtistTileLoading()
                } else {
                    ArtistTile(artist, selected = artist.key in chosen, modifier = Modifier.animateItem()) { editor.toggleArtist(artist) }
                }
            }

            val found = results
            val spots = suggested
            when {
                query.isNotBlank() -> when (found) {
                    null, UiState.Loading -> tiles(List(9) { null })
                    is UiState.Error -> message("error") { ErrorState(found.kind, onRetry = { editor.searchArtists(query, now = true) }) }
                    is UiState.Success -> if (found.data.isEmpty()) {
                        message("none") {
                            EmptyState(
                                icon = AuraIcons.Person,
                                title = stringResource(R.string.artists_none_found, query.trim()),
                                message = stringResource(R.string.search_no_results_message),
                            )
                        }
                    } else {
                        tiles(found.data)
                    }
                }
                else -> {
                    val inFront = extra.mapTo(HashSet()) { it.key }
                    tiles((extra + spots?.spots.orEmpty().filter { it == null || it.key !in inFront }).distinctUnlessLoading())
                    if (spots?.error != null) message("error") {
                        if (spots.error == ErrorKind.NoInternet) {
                            EmptyState(
                                icon = AuraIcons.CloudOff,
                                title = errorTitle(spots.error),
                                message = stringResource(R.string.artists_offline),
                                actionLabel = stringResource(R.string.action_try_again),
                                onAction = { editor.loadArtists(retry = true) },
                            )
                        } else {
                            ErrorState(spots.error, onRetry = { editor.loadArtists(retry = true) })
                        }
                    }
                }
            }
        }
    }
}

/** Two names can turn out to be the same channel: each artist is shown once. */
private fun List<PickedArtist?>.distinctUnlessLoading(): List<PickedArtist?> {
    val seen = HashSet<String>()
    return filter { it == null || seen.add(it.key) }
}

/** A round photo with the name under it. Chosen = a ring in the accent and a tick. */
@Composable
private fun ArtistTile(artist: PickedArtist, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val accent = AuraTheme.colors.accentOnDark
    val ring by animateColorAsState(if (selected) accent else Color.Transparent, tween(if (reduce) 0 else 180), label = "artistRing")
    val tick by animateFloatAsState(if (selected) 1f else 0f, tween(if (reduce) 0 else 180), label = "artistTick")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.94f, role = Role.Checkbox) {
                haptics.toggle(!selected)
                onClick()
            }
            .semantics { toggleableState = ToggleableState(selected) }
            .padding(vertical = 8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            SongArtwork(
                url = artist.artworkUrl,
                seed = artist.name,
                shape = CircleShape,
                icon = AuraIcons.Person,
                modifier = Modifier.fillMaxSize().border(3.dp, ring, CircleShape).padding(6.dp),
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(26.dp)
                    .graphicsLayer {
                        alpha = tick
                        scaleX = 0.5f + 0.5f * tick
                        scaleY = 0.5f + 0.5f * tick
                    }
                    .clip(CircleShape)
                    .background(accent),
            ) {
                Icon(AuraIcons.Check, contentDescription = null, tint = bestTextOn(accent), modifier = Modifier.size(16.dp))
            }
        }
        // Two lines are always kept free, so the rows line up.
        Text(
            artist.name,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}

@Composable
private fun ArtistTileLoading() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        ShimmerBox(Modifier.fillMaxWidth().aspectRatio(1f).padding(6.dp), CircleShape)
        Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.padding(top = 10.dp).height(36.dp)) {
            ShimmerBox(Modifier.size(width = 64.dp, height = 12.dp))
        }
    }
}
