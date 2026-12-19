package com.aura.music.domain.model

// The basic things the app shows. Plain data, no UI or Android code.

data class Song(
    /** The YouTube video id. */
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
)

/** An artist. [id] is the YouTube channel id when known; pages can also be opened by name alone. */
data class Artist(
    val id: String?,
    val name: String,
    val artworkUrl: String? = null,
)

/** An album on YouTube Music. [id] is its YouTube playlist id (starts with "OLAK5uy_"). */
data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
)

/** Someone else's playlist on YouTube (from search). */
data class OnlinePlaylist(
    val id: String,
    val title: String,
    val owner: String,
    val artworkUrl: String? = null,
)

/** One of the owner's own playlists, saved on the phone. */
data class Playlist(
    val id: Long,
    val name: String,
    val songCount: Int,
    /** Cover art of the first (up to) four songs, used to build the playlist's cover. */
    val coverUrls: List<String> = emptyList(),
)

/** A song from the owner's play history. */
data class PlayedSong(
    val song: Song,
    val playCount: Int,
    val lastPlayedAt: Long,
)

/**
 * A Search "Browse all" category ("Sinhala new", "Workout"…): its page shows the songs
 * of the YouTube Music search [query]. [color] is the tile's flat colour (0xAARRGGBB).
 * All categories are listed in one place: [BrowseCategories].
 */
data class Genre(
    val id: String,
    val name: String,
    val query: String = name,
    val color: Long = 0xFF4A5A70,
)

/** Everything on an artist's page. */
data class ArtistDetails(
    val artist: Artist,
    val topSongs: List<Song>,
    val albums: List<Album>,
)

/** Album or online playlist with its songs. */
data class CollectionDetails(
    val id: String,
    val title: String,
    /** Album artist, or the playlist's owner. */
    val subtitle: String,
    val artworkUrl: String?,
    val songs: List<Song>,
    val isAlbum: Boolean,
)

/** Which kind of thing a search is looking for (the chips under the search box). */
enum class SearchFilter { Songs, Artists, Albums, Playlists }

/** Search results of any of the four kinds. */
sealed interface SearchResults {
    val isEmpty: Boolean

    data class Songs(val items: List<Song>) : SearchResults {
        override val isEmpty get() = items.isEmpty()
    }

    data class Artists(val items: List<Artist>) : SearchResults {
        override val isEmpty get() = items.isEmpty()
    }

    data class Albums(val items: List<Album>) : SearchResults {
        override val isEmpty get() = items.isEmpty()
    }

    data class Playlists(val items: List<OnlinePlaylist>) : SearchResults {
        override val isEmpty get() = items.isEmpty()
    }
}

/** An artist's YouTube Music profile: [subscribers] is null when YouTube doesn't say. */
data class ArtistProfile(val artist: Artist, val subscribers: Long?)

/**
 * What the full player's "About the artist" card shows. [bio] is a short summary from
 * Wikipedia (only when its page is clearly about this musician), with [bioUrl] its page.
 */
data class ArtistAbout(
    val name: String,
    val channelId: String?,
    val photoUrl: String?,
    val subscribers: Long?,
    val bio: String? = null,
    val bioUrl: String? = null,
)
