package com.aura.music.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.data.recommend.MixStatus
import com.aura.music.data.recommend.SmartMixRepository
import com.aura.music.domain.HomeRepository
import com.aura.music.domain.HomeSection
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.SectionState
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.MixKind
import com.aura.music.domain.model.SmartMix
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Home's "made for you" part: the Daily Mixes and "Because you listened to…" rows. */
data class MixesUiState(
    val mixes: List<SmartMix> = emptyList(),
    /** Enough songs were played/liked (or interests chosen) to make mixes. */
    val hasEnoughListening: Boolean = true,
    val status: MixStatus = MixStatus(),
) {
    val daily: List<SmartMix> get() = mixes.filter { it.kind == MixKind.Daily }
    val because: List<SmartMix> get() = mixes.filter { it.kind != MixKind.Daily }
}

/** Everything on Home. [loaded] is false only for the moment before the saved copy is read. */
data class HomeUiState(
    val loaded: Boolean = false,
    val recentlyPlayed: List<Song> = emptyList(),
    val sections: Map<HomeSection, SectionState> = emptyMap(),
    val isRefreshing: Boolean = false,
    val mixes: MixesUiState = MixesUiState(),
) {
    private val all get() = HomeSection.entries.map { sections[it] ?: SectionState() }

    /** Nothing at all to show, and nothing on the way. */
    val isEmpty: Boolean get() = loaded && recentlyPlayed.isEmpty() && mixes.mixes.isEmpty() && all.all { it.songs.isEmpty() && !it.isLoading }

    /** Every YouTube row failed and there is nothing saved to show: one big error instead of three. */
    val fullError: ErrorKind? get() = if (isEmpty && all.all { it.error != null }) all.first().error else null

    /** First open with nothing saved yet: show the shimmer page. */
    val firstLoad: Boolean get() = !loaded || (recentlyPlayed.isEmpty() && mixes.mixes.isEmpty() && all.all { it.songs.isEmpty() } && all.any { it.isLoading })
}

class HomeViewModel(
    library: LibraryRepository,
    private val home: HomeRepository,
    private val smartMixes: SmartMixRepository,
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)

    private val mixes = combine(smartMixes.mixes(), smartMixes.hasEnoughListening(), smartMixes.status, ::MixesUiState)

    val state: StateFlow<HomeUiState> =
        combine(library.history(RECENT_COUNT), home.sections(), refreshing, mixes) { history, sections, isRefreshing, mixes ->
            HomeUiState(loaded = true, recentlyPlayed = history.map { it.song }, sections = sections, isRefreshing = isRefreshing, mixes = mixes)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        // Uses the saved rows if they are fresh enough; otherwise fetches new ones in the background.
        viewModelScope.launch { home.refresh(force = false) }
        // The mixes are remade once a day (the first time Home opens that day).
        viewModelScope.launch { smartMixes.refresh(force = false) }
    }

    /** Pull-to-refresh: fetch every row again now, and remake the mixes. */
    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                home.refresh(force = true)
            } finally {
                refreshing.value = false
            }
        }
        // Not waited for: the mixes take a few seconds, and show their own loading row.
        viewModelScope.launch { smartMixes.refresh(force = true) }
    }

    /** "Try again" on one row (or the whole page). */
    fun retry() {
        viewModelScope.launch { home.refresh(force = false) }
        viewModelScope.launch { smartMixes.refresh(force = false) }
    }

    private companion object {
        const val RECENT_COUNT = 20
    }
}
