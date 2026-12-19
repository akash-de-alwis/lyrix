package com.aura.music.ui.search

import androidx.compose.foundation.border
import com.aura.music.ui.theme.PillShape

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.navigation.OnTabReselected
import com.aura.music.ui.navigation.AuraTab
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.staggeredAppear
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.aura.music.ui.components.AuraTextAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Genre
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.UiState
import com.aura.music.ui.components.ChipRow
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.MediaListRow
import com.aura.music.ui.components.SongRow
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.initialOf
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmerRows
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme

@Composable
fun SearchScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: SearchViewModel = viewModel { SearchViewModel(graph.music, graph.library, graph.browse, graph.network, graph.profile) }
    val text by viewModel.text.collectAsStateWithLifecycle()
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val recents by viewModel.recentSearches.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val covers by viewModel.covers.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val bottom = contentPadding.calculateBottomPadding() + 16.dp

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // The text box keeps its own text; every change is passed on to the ViewModel.
    val fieldState = rememberTextFieldState(text)
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect(viewModel::onTextChange)
    }
    /** Search for [query] now (from a suggestion, a recent search or a tile). */
    fun pick(query: String) {
        fieldState.setTextAndPlaceCursorAtEnd(query.trim())
        keyboard?.hide()
        focusManager.clearFocus()
        viewModel.submit(query)
    }

    // "Typing mode" (as in the reference layout): once the box is tapped, or while there is
    // text in it, the big title folds away, the box moves to the top and Cancel appears.
    // The box's own text is read here (not the ViewModel's) so the switch happens in the same frame.
    var focused by remember { mutableStateOf(false) }
    val hasText = fieldState.text.isNotEmpty()
    val active = focused || hasText
    fun cancel() {
        fieldState.clearText()
        keyboard?.hide()
        focusManager.clearFocus()
    }
    BackHandler(enabled = active) { cancel() }
    val page = when {
        !hasText -> if (focused) SearchPage.Recent else SearchPage.Browse
        mode == SearchMode.Results -> SearchPage.Results
        else -> SearchPage.Suggestions
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AnimatedVisibility(visible = !active, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                text = stringResource(R.string.tab_search),
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = AuraTheme.spacing.screen, vertical = AuraTheme.spacing.md),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = AuraTheme.spacing.sm, start = 4.dp, end = AuraTheme.spacing.screen),
        ) {
            // Searching: a back arrow on the left leaves the search view (like Back does).
            // At rest it folds away and the bar keeps the usual 16 dp margin.
            AnimatedVisibility(visible = active, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = stringResource(R.string.search_cancel), onClick = ::cancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AuraIcons.ArrowBack, contentDescription = stringResource(R.string.search_cancel), tint = Color.White)
                }
            }
            Spacer(Modifier.width(if (active) 4.dp else AuraTheme.spacing.screen - 4.dp))
            SearchBar(
                state = fieldState,
                isEmpty = !hasText,
                active = active,
                onFocusChange = { focused = it },
                onSearch = { pick(fieldState.text.toString()) },
                modifier = Modifier.weight(1f),
            )
        }
        // In the search view the chips sit under the box; they pick what the results show.
        AnimatedVisibility(visible = active, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            ChipRow(
                options = SearchFilter.entries,
                selected = filter,
                label = { stringResource(it.label) },
                onSelect = viewModel::selectFilter,
                modifier = Modifier.padding(top = AuraTheme.spacing.md),
            )
        }
        Spacer(Modifier.height(AuraTheme.spacing.md))

        AnimatedContent(
            targetState = page,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
            label = "searchMode",
        ) { current ->
            when (current) {
                SearchPage.Browse -> BrowsePage(
                    genres = genres,
                    covers = covers,
                    bottomPadding = bottom,
                    onOpen = { navigator.genre(it.id) },
                )
                SearchPage.Recent -> RecentPage(
                    recents = recents,
                    bottomPadding = bottom,
                    onPick = ::pick,
                    onRemoveRecent = { viewModel.removeRecent(it) },
                    onClearRecents = { viewModel.clearRecents() },
                )
                SearchPage.Suggestions -> SuggestionList(
                    typed = text.trim(),
                    suggestions = suggestions,
                    bottomPadding = bottom,
                    onPick = ::pick,
                    onFillIn = { fieldState.setTextAndPlaceCursorAtEnd("$it ") },
                )
                SearchPage.Results -> ResultsPage(
                    state = results ?: UiState.Loading,
                    query = text.trim(),
                    filter = filter,
                    bottomPadding = bottom,
                    onRetry = viewModel::retry,
                )
            }
        }
    }
}

/** What the area under the search box shows. */
private enum class SearchPage { Browse, Recent, Suggestions, Results }

private val SearchFilter.label: Int
    get() = when (this) {
        SearchFilter.Songs -> R.string.search_filter_songs
        SearchFilter.Artists -> R.string.search_filter_artists
        SearchFilter.Albums -> R.string.search_filter_albums
        SearchFilter.Playlists -> R.string.search_filter_playlists
    }

@Composable
private fun SearchBar(
    state: TextFieldState,
    isEmpty: Boolean,
    active: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // At rest: a white bar with dark text and a dark magnifier. Searching: it turns dark grey
    // with white text and a white ✕, so the results underneath stay the brightest thing.
    // The same in Classic and Glass: the box sits above the list, never over scrolling content (Phase 12B).
    val boxColor by animateColorAsState(if (active) AuraTheme.colors.surfaceHigh else Color.White, tween(220), label = "searchBox")
    val inkColor by animateColorAsState(if (active) Color.White else SearchInkDark, tween(220), label = "searchInk")
    val hintColor by animateColorAsState(if (active) AuraTheme.colors.textTertiary else SearchHintDark, tween(220), label = "searchHint")
    val textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)

    BasicTextField(
        state = state,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = textStyle.copy(color = inkColor),
        cursorBrush = SolidColor(inkColor),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { onSearch() },
        modifier = modifier.onFocusChanged { onFocusChange(it.isFocused) },
        decorator = { innerField ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(SearchBoxShape)
                    .drawBehind { drawRect(boxColor) }
                    .height(48.dp)
                    .padding(start = if (active) 16.dp else 12.dp, end = 0.dp),
            ) {
                AnimatedVisibility(visible = !active, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                    Row {
                        Icon(AuraIcons.Search, contentDescription = null, tint = inkColor, modifier = Modifier.size(AuraIconSize.Medium))
                        Spacer(Modifier.width(10.dp))
                    }
                }
                Box(Modifier.weight(1f)) {
                    if (isEmpty) {
                        Text(
                            stringResource(R.string.search_hint),
                            style = textStyle,
                            color = hintColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerField()
                }
                AnimatedVisibility(visible = !isEmpty, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { state.clearText() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AuraIcons.Close, contentDescription = stringResource(R.string.search_clear), tint = inkColor, modifier = Modifier.size(AuraIconSize.Small))
                    }
                }
                if (isEmpty) Spacer(Modifier.width(12.dp))
            }
        },
    )
}

private val SearchBoxShape = RoundedCornerShape(8.dp)
private val SearchInkDark = Color(0xFF121212)
private val SearchHintDark = Color(0xFF535353)

// ------------------------------------------------------------------ browse

@Composable
private fun BrowsePage(
    genres: List<Genre>,
    covers: Map<String, String>,
    bottomPadding: Dp,
    onOpen: (Genre) -> Unit,
) {
    val gridState = rememberLazyGridState()
    OnTabReselected(AuraTab.Search) { gridState.animateScrollToItem(0) }
    val stagger = rememberStagger()
    val spacing = AuraTheme.spacing
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = gridState,
        // The bottom padding already covers the mini-player and the tab bar, so the last row
        // scrolls fully clear of them.
        contentPadding = PaddingValues(start = spacing.screen, end = spacing.screen, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "title") {
            Text(
                stringResource(R.string.search_browse_all),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = spacing.xs),
            )
        }
        items(genres.size, key = { genres[it].id }) { i ->
            val genre = genres[i]
            GenreTile(genre, coverUrl = covers[genre.id], onClick = { onOpen(genre) }, modifier = Modifier.staggeredAppear(i, stagger))
        }
    }
}

/** Shown while the box is tapped but still empty: your recent searches (or a note when there are none). */
@Composable
private fun RecentPage(
    recents: List<String>,
    bottomPadding: Dp,
    onPick: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
) {
    if (recents.isEmpty()) {
        EmptyState(
            icon = AuraIcons.History,
            title = stringResource(R.string.search_recent_empty_title),
            message = stringResource(R.string.search_recent_empty_message),
            modifier = Modifier.padding(top = 24.dp),
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = AuraTheme.spacing.screen, end = 4.dp, bottom = bottomPadding),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "recent-title") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = AuraTheme.spacing.xs)) {
                Text(stringResource(R.string.search_recent), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                AuraTextAction(text = stringResource(R.string.search_recent_clear), onClick = onClearRecents, color = AuraTheme.colors.textSecondary)
            }
        }
        items(recents, key = { "recent-$it" }) { query ->
            RecentRow(query, onClick = { onPick(query) }, onRemove = { onRemoveRecent(query) }, modifier = Modifier.animateItem())
        }
    }
}

@Composable
private fun RecentRow(query: String, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Icon(AuraIcons.History, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(14.dp))
        Text(query, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = onRemove) {
            Icon(
                AuraIcons.Close,
                contentDescription = stringResource(R.string.search_recent_remove, query),
                tint = AuraTheme.colors.textSecondary,
                modifier = Modifier.size(AuraIconSize.Small),
            )
        }
    }
}

/**
 * One "Browse all" tile: a flat colour, the name top-left, and a real cover tilted 25° in the
 * bottom-right corner, partly cut off by the edge. Until the cover has loaded (or with no
 * internet) the tile is just its colour; the cover fades in when ready.
 */
@Composable
private fun GenreTile(genre: Genre, coverUrl: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val color = Color(genre.color)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(AuraSizes.genreTileHeight)
            .bouncyClickable(pressedScale = 0.97f, onClickLabel = genre.name) {
                haptics.tap()
                onClick()
            }
            .clip(GenreTileShape)
            .drawBehind { drawRect(color) },
    ) {
        if (coverUrl != null) TiltedCover(coverUrl, Modifier.align(Alignment.BottomEnd))
        Text(
            genre.name,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // Stops short of the cover so a long name never runs under it.
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 52.dp),
        )
    }
}

/** The tile's tilted cover. Invisible (no shadow, nothing) until the picture has loaded. */
@Composable
private fun TiltedCover(url: String, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    var loaded by remember(url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (loaded) 1f else 0f, tween(if (reduce) 120 else 320), label = "coverFade")
    Box(
        modifier
            .offset(x = 16.dp, y = 6.dp)
            .graphicsLayer {
                rotationZ = 25f
                this.alpha = alpha
            }
            .size(68.dp)
            .dropShadow(TiltedCoverShape) {
                radius = 10.dp.toPx()
                color = Color.Black
                this.alpha = if (loaded) 0.35f else 0f
            }
            .clip(TiltedCoverShape),
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop, // video stills are wide: centre square
            onSuccess = { loaded = true },
            modifier = Modifier.matchParentSize(),
        )
    }
}

private val GenreTileShape = RoundedCornerShape(8.dp)
private val TiltedCoverShape = RoundedCornerShape(4.dp)

// -------------------------------------------------------------- suggestions

@Composable
private fun SuggestionList(
    typed: String,
    suggestions: List<String>,
    bottomPadding: Dp,
    onPick: (String) -> Unit,
    onFillIn: (String) -> Unit,
) {
    // Always offer the exact text first, then YouTube's guesses.
    val rows = remember(typed, suggestions) {
        (listOf(typed) + suggestions).distinctBy { it.trim().lowercase() }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = bottomPadding), modifier = Modifier.fillMaxSize()) {
        items(rows, key = { it }) { suggestion ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .bouncyClickable(pressedScale = 0.98f) { onPick(suggestion) }
                    .padding(start = AuraTheme.spacing.screen, end = 4.dp, top = 2.dp, bottom = 2.dp),
            ) {
                Icon(AuraIcons.Search, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Small))
                Spacer(Modifier.width(16.dp))
                Text(
                    highlightTyped(suggestion, typed),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // ↖ puts the suggestion in the box so you can keep typing.
                IconButton(onClick = { onFillIn(suggestion) }) {
                    Icon(
                        AuraIcons.FillIn,
                        contentDescription = stringResource(R.string.search_fill_in, suggestion),
                        tint = AuraTheme.colors.textSecondary,
                        modifier = Modifier.size(AuraIconSize.Small),
                    )
                }
            }
        }
    }
}

/** Shows the part you already typed in grey and the rest in bold, like most search boxes. */
@Composable
private fun highlightTyped(suggestion: String, typed: String) = buildAnnotatedString {
    if (typed.isNotEmpty() && suggestion.startsWith(typed, ignoreCase = true)) {
        withStyle(SpanStyle(color = AuraTheme.colors.textSecondary)) { append(suggestion.substring(0, typed.length)) }
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(suggestion.substring(typed.length)) }
    } else {
        append(suggestion)
    }
}

// ------------------------------------------------------------------ results

@Composable
private fun ResultsPage(
    state: UiState<SearchResults>,
    query: String,
    filter: SearchFilter,
    bottomPadding: Dp,
    onRetry: () -> Unit,
) {
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    // A fresh list per chip, so each starts at the top.
    val listState = remember(filter, query) { androidx.compose.foundation.lazy.LazyListState() }
    OnTabReselected(AuraTab.Search) { listState.animateScrollToItem(0) }
    // A fresh cascade for each new set of results.
    val stagger = rememberStagger(filter, query, state is UiState.Success)
    val searchActions = rememberSongActions(PlaySource(SourceKind.Search, query))
    when (state) {
        UiState.Loading -> LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = false) {
            shimmerRows(8, circleEvery = if (filter == SearchFilter.Artists) 1 else 0)
        }
        is UiState.Error -> ErrorState(kind = state.kind, onRetry = onRetry, modifier = Modifier.padding(top = 40.dp))
        is UiState.Success -> if (state.data.isEmpty) {
            EmptyState(
                icon = AuraIcons.Search,
                title = stringResource(R.string.search_no_results_title, query),
                message = stringResource(R.string.search_no_results_message),
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = bottomPadding), modifier = Modifier.fillMaxSize()) {
                when (val data = state.data) {
                    is SearchResults.Songs -> itemsIndexed(data.items, key = { _, song -> song.id }) { index, song ->
                        SongRow(song, onClick = { searchActions.play(song) }, modifier = Modifier.animateItem().staggeredAppear(index, stagger))
                    }
                    is SearchResults.Artists -> itemsIndexed(data.items, key = { _, artist -> artist.id ?: artist.name }) { index, artist ->
                        MediaListRow(
                            seed = artist.id ?: artist.name,
                            title = artist.name,
                            subtitle = stringResource(R.string.library_artist_subtitle),
                            artworkUrl = artist.artworkUrl,
                            circleArt = true,
                            initials = initialOf(artist.name),
                            onClick = {
                                haptics.tap()
                                navigator.artist(artist.name, artist.id)
                            },
                            modifier = Modifier.animateItem().staggeredAppear(index, stagger),
                        )
                    }
                    is SearchResults.Albums -> itemsIndexed(data.items, key = { _, album -> album.id }) { index, album ->
                        MediaListRow(
                            seed = album.id,
                            title = album.title,
                            subtitle = stringResource(R.string.search_album_subtitle, album.artist),
                            artworkUrl = album.artworkUrl,
                            icon = AuraIcons.Album,
                            onClick = {
                                haptics.tap()
                                navigator.collection(album.id, album.title, album.artworkUrl)
                            },
                            modifier = Modifier.animateItem().staggeredAppear(index, stagger),
                        )
                    }
                    is SearchResults.Playlists -> itemsIndexed(data.items, key = { _, playlist -> playlist.id }) { index, playlist ->
                        MediaListRow(
                            seed = playlist.id,
                            title = playlist.title,
                            subtitle = stringResource(R.string.search_playlist_subtitle, playlist.owner),
                            artworkUrl = playlist.artworkUrl,
                            icon = AuraIcons.Playlist,
                            onClick = {
                                haptics.tap()
                                navigator.collection(playlist.id, playlist.title, playlist.artworkUrl)
                            },
                            modifier = Modifier.animateItem().staggeredAppear(index, stagger),
                        )
                    }
                }
            }
        }
    }
}
