package com.aura.music.data

import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ArtistInfoEntity
import com.aura.music.data.local.LikedSongEntity
import com.aura.music.data.local.PlayHistoryEntity
import com.aura.music.data.local.PlaylistEntity
import com.aura.music.data.local.PlaylistTrackEntity
import com.aura.music.data.local.RecentSearchEntity
import com.aura.music.data.local.SongAlbumEntity
import com.aura.music.data.local.toSong
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.model.Album
import com.aura.music.domain.model.Artist
import com.aura.music.domain.model.PlayedSong
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.Song
import com.aura.music.domain.looseName
import com.aura.music.domain.primaryArtist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale

class RoomLibraryRepository(
    private val db: AuraDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) : LibraryRepository {

    private val likes = db.likedSongs()
    private val playlists = db.playlists()
    private val history = db.history()
    private val searches = db.searches()
    private val lookups = db.lookups()

    // ---- Likes ----

    override fun isLiked(songId: String): Flow<Boolean> = likes.observeIsLiked(songId).distinctUntilChanged()

    override suspend fun setLiked(song: Song, liked: Boolean) {
        if (liked) {
            likes.insert(LikedSongEntity(song.id, song.title, song.artist, song.durationMs, song.artworkUrl, now()))
        } else {
            likes.delete(song.id)
        }
    }

    override fun likedSongs(): Flow<List<Song>> = likes.observeAll().map { rows -> rows.map { it.toSong() } }

    // ---- Playlists ----

    override fun playlists(): Flow<List<Playlist>> = playlists.observeSummaries().map { rows ->
        rows.map { Playlist(it.id, it.name, it.songCount, it.covers?.split('|')?.filter(String::isNotBlank).orEmpty()) }
    }

    override fun playlist(id: Long): Flow<Playlist?> = playlists().map { all -> all.firstOrNull { it.id == id } }

    override fun playlistSongs(id: Long): Flow<List<Song>> = playlists.observeTracks(id).map { rows -> rows.map { it.toSong() } }

    override suspend fun createPlaylist(name: String): Long {
        val time = now()
        return playlists.insertPlaylist(PlaylistEntity(name = name.trim(), createdAt = time, updatedAt = time))
    }

    override suspend fun renamePlaylist(id: Long, name: String) = playlists.rename(id, name.trim(), now())

    override suspend fun deletePlaylist(id: Long) = playlists.deletePlaylist(id)

    override suspend fun addToPlaylist(id: Long, song: Song): Boolean = playlists.append(
        PlaylistTrackEntity(id, song.id, 0, song.title, song.artist, song.durationMs, song.artworkUrl, now()),
        now(),
    )

    override suspend fun removeFromPlaylist(id: Long, songId: String) = playlists.remove(id, songId, now())

    override suspend fun reorderPlaylist(id: Long, songIds: List<String>) = playlists.reorder(id, songIds, now())

    // ---- History ----

    override suspend fun recordPlay(song: Song) {
        val time = now()
        history.recordPlay(PlayHistoryEntity(song.id, song.title, song.artist, song.durationMs, song.artworkUrl, 1, time, time))
    }

    override fun history(limit: Int): Flow<List<PlayedSong>> = history.observeRecent(limit).map { rows ->
        rows.map { PlayedSong(it.toSong(), it.playCount, it.lastPlayedAt) }
    }

    // ---- Artists and albums from likes + history ----

    override fun libraryArtists(): Flow<List<Artist>> =
        combine(likes.observeAll(), history.observeRecent(HISTORY_FOR_LIBRARY), lookups.observeArtists()) { liked, played, infos ->
            buildLibraryArtists(liked.map { it.toSong() }, played.map { PlayedSong(it.toSong(), it.playCount, it.lastPlayedAt) }, infos)
        }.distinctUntilChanged()

    override fun libraryAlbums(): Flow<List<Album>> =
        combine(likes.observeAll(), history.observeRecent(HISTORY_FOR_LIBRARY), lookups.observeSongAlbums()) { liked, played, found ->
            buildLibraryAlbums(liked.map { it.id } + played.map { it.songId }, found)
        }.distinctUntilChanged()

    // ---- Recent searches ----

    override fun recentSearches(): Flow<List<String>> = searches.observe(MAX_RECENT_SEARCHES).map { rows -> rows.map { it.query } }

    override suspend fun addRecentSearch(query: String) {
        val text = query.trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty()) return
        searches.upsert(RecentSearchEntity(text.lowercase(Locale.ROOT), text, now()))
        searches.trim(MAX_RECENT_SEARCHES)
    }

    override suspend fun removeRecentSearch(query: String) = searches.delete(query.trim().lowercase(Locale.ROOT))

    override suspend fun clearRecentSearches() = searches.clear()

    companion object {
        const val MAX_RECENT_SEARCHES = 15
        private const val HISTORY_FOR_LIBRARY = 300

        /**
         * Artists the owner listens to: everyone with a liked or played song,
         * most-listened first (a like counts as 3 plays). Pictures come from the
         * background lookups when they have finished.
         */
        fun buildLibraryArtists(liked: List<Song>, played: List<PlayedSong>, infos: List<ArtistInfoEntity>): List<Artist> {
            val score = LinkedHashMap<String, Pair<String, Int>>() // key → (display name, score)
            fun add(name: String, points: Int) {
                val display = primaryArtist(name)
                if (display.isBlank()) return
                val key = looseName(display)
                val old = score[key]
                score[key] = (old?.first ?: display) to ((old?.second ?: 0) + points)
            }
            liked.forEach { add(it.artist, 3) }
            played.forEach { add(it.song.artist, it.playCount) }
            val byKey = infos.associateBy { it.key }
            return score.entries
                .sortedByDescending { it.value.second }
                .map { (key, value) ->
                    val info = byKey[key]
                    Artist(id = info?.channelId, name = info?.name ?: value.first, artworkUrl = info?.avatarUrl)
                }
        }

        /** Albums that contain at least one liked or played song, in order of the first such song. */
        fun buildLibraryAlbums(songIds: List<String>, found: List<SongAlbumEntity>): List<Album> {
            val bySong = found.associateBy { it.songId }
            return songIds.asSequence()
                .mapNotNull { bySong[it] }
                .filter { it.albumId != null }
                .distinctBy { it.albumId }
                .map { Album(it.albumId!!, it.albumTitle.orEmpty(), it.albumArtist.orEmpty(), it.albumArtworkUrl) }
                .toList()
        }
    }
}
