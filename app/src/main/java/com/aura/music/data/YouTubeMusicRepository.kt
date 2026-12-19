package com.aura.music.data

import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.asMusicException
import com.aura.music.domain.MusicRepository
import com.aura.music.domain.model.ArtistDetails
import com.aura.music.domain.model.CollectionDetails
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.util.NetworkMonitor
import kotlin.coroutines.cancellation.CancellationException

/** Search, suggestions, artist and album pages, straight from YouTube. */
class YouTubeMusicRepository(
    private val youtube: YouTubeClient,
    private val network: NetworkMonitor,
) : MusicRepository {

    override suspend fun search(query: String, filter: SearchFilter): SearchResults = guarded {
        when (filter) {
            SearchFilter.Songs -> SearchResults.Songs(youtube.searchSongs(query))
            SearchFilter.Artists -> SearchResults.Artists(youtube.searchArtists(query))
            SearchFilter.Albums -> SearchResults.Albums(youtube.searchAlbums(query))
            SearchFilter.Playlists -> SearchResults.Playlists(youtube.searchPlaylists(query))
        }
    }

    override suspend fun suggestions(query: String): List<String> = guarded { youtube.suggestions(query) }

    override suspend fun artist(name: String, artistId: String?): ArtistDetails = guarded { youtube.artist(name, artistId) }

    override suspend fun collection(id: String, artworkHint: String?): CollectionDetails =
        guarded { youtube.collection(id, artworkHint) }

    /** Turns any failure into one of the plain-language error kinds. */
    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e // the user moved on (typed something newer, left the page); not an error
    } catch (e: Exception) {
        throw e.asMusicException(network.isOnline())
    }
}
