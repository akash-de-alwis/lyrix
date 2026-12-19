package com.aura.music.domain

import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.Flow

/** The sections on Home that come from YouTube. */
enum class HomeSection { Trending, NewSinhala, NewReleases }

/** One Home section: the saved songs (maybe a few hours old) plus whether a fresh copy is loading or failed. */
data class SectionState(
    val songs: List<Song> = emptyList(),
    val isLoading: Boolean = false,
    val error: ErrorKind? = null,
    /** When [songs] were fetched (0 = never). */
    val fetchedAt: Long = 0,
)

interface HomeRepository {
    /** Saved sections, updated live while fresh copies arrive. */
    fun sections(): Flow<Map<HomeSection, SectionState>>

    /** Fetches sections that are missing or older than a few hours ([force] = all of them, e.g. pull-to-refresh). */
    suspend fun refresh(force: Boolean)
}
