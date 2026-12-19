package com.aura.music.ui.library

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.R
import com.aura.music.data.LibraryEnricher
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.model.Album
import com.aura.music.domain.model.Artist
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Download
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.aura.music.ui.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The chips at the top of Library. */
enum class LibraryFilter(@param:StringRes val label: Int) {
    Downloaded(R.string.library_filter_downloaded),
    Playlists(R.string.library_filter_playlists),
    Artists(R.string.library_filter_artists),
    Albums(R.string.library_filter_albums),
}

/** Everything on the Library screen. */
data class LibraryContent(
    val likedCount: Int,
    val historyCount: Int,
    val playlists: List<Playlist>,
    val artists: List<Artist>,
    val albums: List<Album>,
    /** Downloaded songs, newest first. */
    val downloaded: List<Song> = emptyList(),
)

/** One row of the Library list. */
sealed interface LibraryRow {
    val key: String

    data class Liked(val count: Int) : LibraryRow {
        override val key get() = "liked"
    }

    data class History(val count: Int) : LibraryRow {
        override val key get() = "history"
    }

    data class Downloads(val count: Int) : LibraryRow {
        override val key get() = "downloads"
    }

    /** A small title above a group of rows. */
    data class Header(@param:StringRes val title: Int) : LibraryRow {
        override val key get() = "header-$title"
    }

    /** A downloaded song, right in the Library (Downloaded chip, and offline). */
    data class SongItem(val song: Song, val all: List<Song>) : LibraryRow {
        override val key get() = "song-${song.id}"
    }

    data class PlaylistRow(val playlist: Playlist) : LibraryRow {
        override val key get() = "playlist-${playlist.id}"
    }

    data class ArtistRow(val artist: Artist) : LibraryRow {
        override val key get() = "artist-${artist.name}"
    }

    data class AlbumRow(val album: Album) : LibraryRow {
        override val key get() = "album-${album.id}"
    }
}

/**
 * Picks the rows to show for a chip. No chip = everything: Liked Songs, Downloads
 * and Recently played pinned on top, then playlists, artists and albums.
 *
 * [offline]: the downloaded songs are also listed right in the Library (after the
 * playlists), since those are what can play. The top rows keep their places, so
 * nothing jumps when the connection comes and goes. Artists and albums
 * stay at the end (shown greyed out: their pages need the internet).
 */
fun libraryRowsFor(content: LibraryContent, filter: LibraryFilter?, offline: Boolean = false): List<LibraryRow> {
    val playlists = content.playlists.map { LibraryRow.PlaylistRow(it) }
    val artists = content.artists.map { LibraryRow.ArtistRow(it) }
    val albums = content.albums.map { LibraryRow.AlbumRow(it) }
    val songs = content.downloaded.map { LibraryRow.SongItem(it, content.downloaded) }
    val liked = LibraryRow.Liked(content.likedCount)
    val downloads = LibraryRow.Downloads(content.downloaded.size)
    val history = LibraryRow.History(content.historyCount)
    return when (filter) {
        null -> if (offline) {
            listOf(liked, downloads, history) + playlists +
                (if (songs.isNotEmpty()) listOf(LibraryRow.Header(R.string.library_downloaded_songs)) + songs else emptyList()) +
                artists + albums
        } else {
            listOf(liked, downloads, history) + playlists + artists + albums
        }
        LibraryFilter.Downloaded -> songs
        LibraryFilter.Playlists -> listOf(liked) + playlists
        LibraryFilter.Artists -> artists
        LibraryFilter.Albums -> albums
    }
}

class LibraryViewModel(
    private val library: LibraryRepository,
    enricher: LibraryEnricher,
    downloads: Flow<List<Download>?>,
) : ViewModel() {

    private val downloadedSongs = downloads.map { list ->
        list.orEmpty().filter { it.isDone }.sortedWith(Download.NewestFirst).map { it.song }
    }.distinctUntilChanged()

    val state: StateFlow<UiState<LibraryContent>> = combine(
        combine(library.likedSongs(), library.history(), ::Pair),
        library.playlists(),
        library.libraryArtists(),
        library.libraryAlbums(),
        downloadedSongs,
    ) { (liked, history), playlists, artists, albums, downloaded ->
        UiState.Success(LibraryContent(liked.size, history.size, playlists, artists, albums, downloaded))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    private val _filter = MutableStateFlow<LibraryFilter?>(null)
    val filter: StateFlow<LibraryFilter?> = _filter.asStateFlow()

    init {
        // Fill in artist pictures and albums for anything new since last time.
        enricher.runSoon()
    }

    /** Tapping the selected chip again clears it. */
    fun toggleFilter(filter: LibraryFilter) {
        _filter.value = if (_filter.value == filter) null else filter
    }

    fun createPlaylist(name: String, then: (Long) -> Unit) {
        viewModelScope.launch { then(library.createPlaylist(name)) }
    }
}
