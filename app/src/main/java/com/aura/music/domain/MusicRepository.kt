package com.aura.music.domain

import com.aura.music.domain.model.ArtistDetails
import com.aura.music.domain.model.CollectionDetails
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults

/**
 * Music that lives on YouTube: search, suggestions, artist and album pages.
 * Every call needs the internet and may throw a [com.aura.music.domain.model.MusicException]
 * that says in plain words what went wrong.
 */
interface MusicRepository {
    suspend fun search(query: String, filter: SearchFilter): SearchResults

    /** What YouTube thinks the owner is typing ("sinhala so" → "sinhala songs new"…). */
    suspend fun suggestions(query: String): List<String>

    /** [artistId] is the YouTube channel id if known; otherwise the artist is found by [name]. */
    suspend fun artist(name: String, artistId: String?): ArtistDetails

    /** An album or online playlist. [artworkHint] is the cover already known from where it was tapped. */
    suspend fun collection(id: String, artworkHint: String?): CollectionDetails
}
