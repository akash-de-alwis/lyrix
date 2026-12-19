package com.aura.music.domain

import com.aura.music.domain.model.Album
import com.aura.music.domain.model.Artist
import com.aura.music.domain.model.PlayedSong
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.Flow

/** Liked songs ("the heart"). Saved on the phone, so they survive restarts. */
interface LikesRepository {
    fun isLiked(songId: String): Flow<Boolean>
    suspend fun setLiked(song: Song, liked: Boolean)
    /** Newest first. */
    fun likedSongs(): Flow<List<Song>>
}

/** Everything the owner keeps on the phone: likes, playlists, history and recent searches. */
interface LibraryRepository : LikesRepository {
    // Playlists
    fun playlists(): Flow<List<Playlist>>
    fun playlist(id: Long): Flow<Playlist?>
    fun playlistSongs(id: Long): Flow<List<Song>>
    suspend fun createPlaylist(name: String): Long
    suspend fun renamePlaylist(id: Long, name: String)
    suspend fun deletePlaylist(id: Long)

    /** Adds to the end. Returns false if the song was already in the playlist. */
    suspend fun addToPlaylist(id: Long, song: Song): Boolean
    suspend fun removeFromPlaylist(id: Long, songId: String)

    /** Saves a new order (the full list of song ids, top to bottom). */
    suspend fun reorderPlaylist(id: Long, songIds: List<String>)

    // Play history
    suspend fun recordPlay(song: Song)
    /** Most recent first, one entry per song. */
    fun history(limit: Int = 200): Flow<List<PlayedSong>>

    // Artists and albums built from what was liked or played
    fun libraryArtists(): Flow<List<Artist>>
    fun libraryAlbums(): Flow<List<Album>>

    // Recent searches
    fun recentSearches(): Flow<List<String>>
    suspend fun addRecentSearch(query: String)
    suspend fun removeRecentSearch(query: String)
    suspend fun clearRecentSearches()
}
