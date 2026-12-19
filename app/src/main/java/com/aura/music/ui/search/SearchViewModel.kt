package com.aura.music.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.ErrorKind
import com.aura.music.data.browse.BrowseRepository
import com.aura.music.data.profile.ProfileRepository
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.Genre
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.ui.UiState
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the area under the search box shows. */
enum class SearchMode { Browse, Suggestions, Results }

/**
 * Search works in three steps:
 *  1. empty box: recent searches and "Browse all" shortcuts
 *  2. typing: YouTube's suggestions, live
 *  3. a search is chosen (keyboard Search key, a suggestion, a recent search
 *     or a shortcut): results, with chips for Songs / Artists / Albums / Playlists
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val music: MusicRepository,
    private val library: LibraryRepository,
    private val browse: BrowseRepository,
    network: NetworkMonitor,
    profile: ProfileRepository,
) : ViewModel() {

    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text.asStateFlow()

    /** The search whose results are showing (null = none yet). */
    private val _submitted = MutableStateFlow<String?>(null)
    val submitted: StateFlow<String?> = _submitted.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilter.Songs)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()

    private val retryTick = MutableStateFlow(0)

    /** Results already fetched for (search, chip), so switching chips back and forth is instant. */
    private val cache = HashMap<Pair<String, SearchFilter>, SearchResults>()

    val mode: StateFlow<SearchMode> = combine(_text, _submitted) { text, submitted ->
        val typed = text.trim()
        when {
            submitted != null && typed == submitted -> SearchMode.Results
            typed.isEmpty() -> SearchMode.Browse
            else -> SearchMode.Suggestions
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchMode.Browse)

    val recentSearches: StateFlow<List<String>> =
        library.recentSearches().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Live suggestions for what is being typed. Errors just mean "no suggestions" (the search itself still works). */
    val suggestions: StateFlow<List<String>> = combine(_text.map { it.trim() }.distinctUntilChanged(), _submitted) { t, s -> t to s }
        .debounce(SUGGEST_DELAY_MS)
        .flatMapLatest { (typed, submitted) ->
            if (typed.isEmpty() || typed == submitted) {
                flowOf(emptyList())
            } else {
                flow { emit(runCatching { music.suggestions(typed) }.getOrDefault(emptyList()).take(MAX_SUGGESTIONS)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Results for the chosen search and chip. Null when no search has been made. */
    val results: StateFlow<UiState<SearchResults>?> = combine(_submitted, _filter, retryTick) { q, f, _ -> q to f }
        .flatMapLatest { (query, filter) ->
            if (query == null) {
                flowOf(null)
            } else {
                flow<UiState<SearchResults>?> {
                    val key = query to filter
                    cache[key]?.let { emit(UiState.Success(it)); return@flow }
                    emit(UiState.Loading)
                    emit(
                        runCatching { music.search(query, filter) }.fold(
                            onSuccess = { cache[key] = it; UiState.Success(it) },
                            onFailure = { UiState.Error(it.message, it.musicErrorKind() ?: ErrorKind.Unknown) },
                        ),
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Browse all" tiles: the owner's interests first, then the usual order (see [BrowseCategories]). */
    val genres: StateFlow<List<Genre>> = profile.state
        .map { me -> me?.profile?.let { BrowseCategories.orderedFor(it.languages, it.genres) } ?: BrowseCategories.all }
        .stateIn(viewModelScope, SharingStarted.Eagerly, profile.current.let { BrowseCategories.orderedFor(it.languages, it.genres) })

    /** Category id → its tile's cover link (only the ones found so far). */
    val covers: StateFlow<Map<String, String>> =
        browse.covers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        // Missing or week-old covers are looked up quietly in the background, also as soon
        // as the internet comes back.
        viewModelScope.launch {
            network.online.collect { online -> if (online) browse.refreshCovers(genres.value) }
        }
    }

    fun onTextChange(value: String) {
        _text.value = value
        if (value.isBlank()) _submitted.value = null
    }

    /** Shows results for [query] and remembers it in recent searches. */
    fun submit(query: String) {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return
        _text.value = q
        _submitted.value = q
        viewModelScope.launch { library.addRecentSearch(q) }
    }

    fun selectFilter(filter: SearchFilter) {
        _filter.value = filter
    }

    fun removeRecent(query: String) = viewModelScope.launch { library.removeRecentSearch(query) }
    fun clearRecents() = viewModelScope.launch { library.clearRecentSearches() }

    /** "Try again" after a failed search: re-run it. */
    fun retry() {
        _submitted.value?.let { q -> cache.keys.removeAll { it.first == q && it.second == _filter.value } }
        retryTick.value++
    }

    private companion object {
        const val SUGGEST_DELAY_MS = 150L
        const val MAX_SUGGESTIONS = 8
    }
}
