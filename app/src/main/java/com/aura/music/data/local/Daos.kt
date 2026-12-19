package com.aura.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LikedSongDao {
    /** Emits true/false now, and again every time this song is liked or unliked. */
    @Query("SELECT EXISTS(SELECT 1 FROM liked_songs WHERE id = :id)")
    fun observeIsLiked(id: String): Flow<Boolean>

    @Query("SELECT * FROM liked_songs ORDER BY likedAt DESC")
    fun observeAll(): Flow<List<LikedSongEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(song: LikedSongEntity)

    @Query("DELETE FROM liked_songs WHERE id = :id")
    suspend fun delete(id: String)
}

/** A playlist with its song count and the covers of its first four songs (joined with "|"). */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val updatedAt: Long,
    val songCount: Int,
    val covers: String?,
)

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.updatedAt,
            (SELECT COUNT(*) FROM playlist_tracks t WHERE t.playlistId = p.id) AS songCount,
            (SELECT GROUP_CONCAT(artworkUrl, '|') FROM
                (SELECT artworkUrl FROM playlist_tracks t WHERE t.playlistId = p.id AND artworkUrl IS NOT NULL
                 ORDER BY position LIMIT 4)) AS covers
        FROM playlists p
        ORDER BY p.updatedAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position")
    fun observeTracks(id: Long): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position")
    suspend fun tracks(id: Long): List<PlaylistTrackEntity>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, now: Long)

    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_tracks WHERE playlistId = :id AND songId = :songId)")
    suspend fun contains(id: Long, songId: String): Boolean

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun nextPosition(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrack(track: PlaylistTrackEntity): Long

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id AND songId = :songId")
    suspend fun deleteTrack(id: Long, songId: String)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :id AND songId = :songId")
    suspend fun setPosition(id: Long, songId: String, position: Int)

    /** Adds a song at the end, in one step so two quick taps can't give the same position. */
    @Transaction
    suspend fun append(track: PlaylistTrackEntity, now: Long): Boolean {
        if (contains(track.playlistId, track.songId)) return false
        insertTrack(track.copy(position = nextPosition(track.playlistId)))
        touch(track.playlistId, now)
        return true
    }

    @Transaction
    suspend fun remove(id: Long, songId: String, now: Long) {
        deleteTrack(id, songId)
        // Close the gap so positions stay 0, 1, 2…
        tracks(id).forEachIndexed { index, t -> if (t.position != index) setPosition(id, t.songId, index) }
        touch(id, now)
    }

    @Transaction
    suspend fun reorder(id: Long, songIds: List<String>, now: Long) {
        songIds.forEachIndexed { index, songId -> setPosition(id, songId, index) }
        touch(id, now)
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM play_history ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE songId = :id")
    suspend fun get(id: String): PlayHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PlayHistoryEntity)

    /** Adds one play: a new row the first time, otherwise count + 1. Keeps the newest title/cover. */
    @Transaction
    suspend fun recordPlay(entry: PlayHistoryEntity) {
        val old = get(entry.songId)
        upsert(
            if (old == null) {
                entry.copy(playCount = 1)
            } else {
                entry.copy(playCount = old.playCount + 1, firstPlayedAt = old.firstPlayedAt)
            },
        )
    }
}

@Dao
interface RecentSearchDao {
    @Query("SELECT * FROM recent_searches ORDER BY searchedAt DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: RecentSearchEntity)

    @Query("DELETE FROM recent_searches WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM recent_searches")
    suspend fun clear()

    /** Keeps only the newest [keep] searches. */
    @Query("DELETE FROM recent_searches WHERE `key` NOT IN (SELECT `key` FROM recent_searches ORDER BY searchedAt DESC LIMIT :keep)")
    suspend fun trim(keep: Int)
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feed_songs ORDER BY section, position")
    fun observeAll(): Flow<List<FeedSongEntity>>

    @Query("SELECT MAX(fetchedAt) FROM feed_songs WHERE section = :section")
    suspend fun fetchedAt(section: String): Long?

    @Query("DELETE FROM feed_songs WHERE section = :section")
    suspend fun clear(section: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<FeedSongEntity>)

    /** Swaps a section's songs for fresh ones in one step, so Home never sees it half-empty. */
    @Transaction
    suspend fun replace(section: String, rows: List<FeedSongEntity>) {
        clear(section)
        insertAll(rows)
    }
}

@Dao
interface LookupDao {
    @Query("SELECT * FROM song_albums")
    fun observeSongAlbums(): Flow<List<SongAlbumEntity>>

    @Query("SELECT songId FROM song_albums")
    suspend fun checkedSongIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongAlbum(entry: SongAlbumEntity)

    @Query("SELECT * FROM artist_info")
    fun observeArtists(): Flow<List<ArtistInfoEntity>>

    @Query("SELECT `key` FROM artist_info")
    suspend fun checkedArtistKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtist(entry: ArtistInfoEntity)
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE songId = :songId")
    suspend fun get(songId: String): LyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: LyricsEntity)

    @Query("DELETE FROM lyrics")
    suspend fun clear()

    /** Roughly how many bytes the saved lyrics take (their text length). */
    @Query("SELECT COALESCE(SUM(LENGTH(synced)), 0) + COALESCE(SUM(LENGTH(plain)), 0) + COUNT(*) * 64 FROM lyrics")
    suspend fun approximateBytes(): Long
}

@Dao
interface DownloadDao {
    /** Oldest first: the order they were asked for, which is also the download order. */
    @Query("SELECT * FROM downloads ORDER BY createdAt, songId")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE songId = :id")
    suspend fun get(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE songId IN (:ids)")
    suspend fun getAll(ids: List<String>): List<DownloadEntity>

    /** For the player's loading thread (not a coroutine): the saved file of a finished download. */
    @Query("SELECT fileName FROM downloads WHERE songId = :id AND status = 'Completed'")
    fun completedFileBlocking(id: String): String?

    @Query("SELECT * FROM downloads WHERE status = 'Queued' ORDER BY createdAt, songId LIMIT 1")
    suspend fun nextQueued(): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('Queued', 'Downloading')")
    suspend fun countWaiting(): Int

    @Query("SELECT status FROM downloads WHERE songId = :id")
    suspend fun status(id: String): String?

    @Query("SELECT COALESCE(SUM(downloadedBytes), 0) FROM downloads WHERE status = 'Completed'")
    suspend fun completedBytes(): Long

    @Query("SELECT * FROM downloads WHERE status = 'Completed'")
    suspend fun completed(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(rows: List<DownloadEntity>)

    @Query("UPDATE downloads SET status = :status, problem = :problem WHERE songId = :id")
    suspend fun setStatus(id: String, status: String, problem: String? = null)

    /** Only moves downloads that are in one of [from] (e.g. "resume" only touches paused ones). */
    @Query("UPDATE downloads SET status = :to, problem = NULL WHERE status IN (:from)")
    suspend fun moveAll(from: List<String>, to: String)

    @Query("UPDATE downloads SET status = :to, problem = NULL WHERE songId IN (:ids) AND status IN (:from)")
    suspend fun move(ids: List<String>, from: List<String>, to: String)

    @Query("UPDATE downloads SET downloadedBytes = :bytes, totalBytes = :total, itag = :itag, quality = :quality WHERE songId = :id")
    suspend fun progress(id: String, bytes: Long, total: Long, itag: Int, quality: String)

    @Query(
        """
        UPDATE downloads SET status = 'Completed', problem = NULL, fileName = :fileName, artworkPath = :artworkPath,
            downloadedBytes = :bytes, totalBytes = :bytes, completedAt = :now
        WHERE songId = :id
        """,
    )
    suspend fun complete(id: String, fileName: String, artworkPath: String?, bytes: Long, now: Long)

    @Query("DELETE FROM downloads WHERE songId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM downloads WHERE songId IN (:ids)")
    suspend fun deleteAll(ids: List<String>)

    @Query("DELETE FROM downloads")
    suspend fun clear()
}

// ---------------------------------------------------------------- Phase 8 (v5)

@Dao
interface SmartMixDao {
    @Query("SELECT * FROM smart_mixes ORDER BY kind DESC, position")
    fun observeMixes(): Flow<List<SmartMixEntity>>

    @Query("SELECT * FROM smart_mix_songs ORDER BY mixId, position")
    fun observeSongs(): Flow<List<SmartMixSongEntity>>

    @Query("SELECT * FROM smart_mix_songs WHERE mixId = :id ORDER BY position")
    fun observeSongsOf(id: String): Flow<List<SmartMixSongEntity>>

    @Query("SELECT * FROM smart_mixes WHERE id = :id")
    fun observeMix(id: String): Flow<SmartMixEntity?>

    @Query("SELECT MAX(day) FROM smart_mixes")
    suspend fun builtDay(): String?

    @Query("DELETE FROM smart_mixes")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMixes(rows: List<SmartMixEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongs(rows: List<SmartMixSongEntity>)

    /** Swaps all mixes for new ones in one step, so Home never sees them half-built. */
    @Transaction
    suspend fun replaceAll(mixes: List<SmartMixEntity>, songs: List<SmartMixSongEntity>) {
        clear()
        insertMixes(mixes)
        insertSongs(songs)
    }
}

@Dao
interface ImportDao {
    @Query("SELECT * FROM import_jobs ORDER BY createdAt DESC, id DESC")
    fun observeJobs(): Flow<List<ImportJobEntity>>

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    fun observeJob(id: Long): Flow<ImportJobEntity?>

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    suspend fun job(id: Long): ImportJobEntity?

    @Query("SELECT * FROM import_tracks WHERE jobId = :id ORDER BY position")
    fun observeTracks(id: Long): Flow<List<ImportTrackEntity>>

    @Query("SELECT * FROM import_tracks WHERE jobId = :id ORDER BY position")
    suspend fun tracks(id: Long): List<ImportTrackEntity>

    /** Per job: how many songs have been looked up so far, and how many need the owner's check. */
    @Query(
        """
        SELECT jobId,
            SUM(CASE WHEN status != 'Pending' THEN 1 ELSE 0 END) AS done,
            SUM(CASE WHEN status IN ('Uncertain', 'NotFound') AND reviewed = 0 THEN 1 ELSE 0 END) AS toCheck
        FROM import_tracks GROUP BY jobId
        """,
    )
    fun observeProgress(): Flow<List<ImportProgressRow>>

    @Query("SELECT * FROM import_tracks WHERE status = 'Pending' ORDER BY jobId, position LIMIT 1")
    suspend fun nextPending(): ImportTrackEntity?

    @Query("SELECT COUNT(*) FROM import_tracks WHERE status = 'Pending'")
    suspend fun countPending(): Int

    @Query("SELECT COUNT(*) FROM import_tracks WHERE jobId = :id AND status = 'Pending'")
    suspend fun countPendingIn(id: Long): Int

    @Insert
    suspend fun insertJob(job: ImportJobEntity): Long

    @Insert
    suspend fun insertTracks(rows: List<ImportTrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun updateTrack(row: ImportTrackEntity)

    @Query("UPDATE import_tracks SET chosenId = :chosenId, reviewed = 1 WHERE jobId = :jobId AND position = :position")
    suspend fun choose(jobId: Long, position: Int, chosenId: String?)

    /** "Use the best guesses": every song still waiting for a check gets its top result. */
    @Query(
        """
        UPDATE import_tracks SET reviewed = 1
        WHERE jobId = :jobId AND status IN ('Uncertain', 'NotFound') AND reviewed = 0
        """,
    )
    suspend fun acceptAllGuesses(jobId: Long)

    @Query("UPDATE import_jobs SET status = :status WHERE id = :id")
    suspend fun setJobStatus(id: Long, status: String)

    @Query("UPDATE import_jobs SET status = :status, playlistId = :playlistId WHERE id = :id")
    suspend fun markSaved(id: Long, status: String, playlistId: Long)

    @Query("UPDATE import_jobs SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM import_jobs WHERE id = :id")
    suspend fun deleteJob(id: Long)

    /** Songs whose lookup kept failing (not "nothing found") go back in line. Returns how many. */
    @Query("UPDATE import_tracks SET status = 'Pending', tries = 0, reviewed = 0 WHERE jobId = :id AND status = 'NotFound' AND candidates IS NULL")
    suspend fun retryFailed(id: Long): Int

    @Transaction
    suspend fun createJob(job: ImportJobEntity, tracks: List<ImportTrackEntity>): Long {
        val id = insertJob(job)
        insertTracks(tracks.map { it.copy(jobId = id) })
        return id
    }
}

data class ImportProgressRow(val jobId: Long, val done: Int, val toCheck: Int)

/** Everything a backup needs, read and written in one go. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM liked_songs ORDER BY likedAt")
    suspend fun likes(): List<LikedSongEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLikes(rows: List<LikedSongEntity>): List<Long>

    @Query("SELECT * FROM playlists ORDER BY createdAt")
    suspend fun playlists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position")
    suspend fun playlistTracks(): List<PlaylistTrackEntity>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTracks(rows: List<PlaylistTrackEntity>): List<Long>

    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("SELECT * FROM play_history")
    suspend fun history(): List<PlayHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(rows: List<PlayHistoryEntity>)
}

@Dao
interface BrowseArtworkDao {
    @Query("SELECT * FROM browse_artwork")
    fun observeAll(): Flow<List<BrowseArtworkEntity>>

    @Query("SELECT * FROM browse_artwork")
    suspend fun all(): List<BrowseArtworkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: BrowseArtworkEntity)
}

@Dao
interface LoudnessDao {
    @Query("SELECT * FROM track_loudness")
    suspend fun all(): List<TrackLoudnessEntity>

    @Query("SELECT * FROM track_loudness WHERE songId = :songId")
    suspend fun get(songId: String): TrackLoudnessEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: TrackLoudnessEntity)

    /** Downloaded songs whose file hasn't been scanned yet. */
    @Query(
        "SELECT d.songId FROM downloads d LEFT JOIN track_loudness t ON t.songId = d.songId " +
            "WHERE d.status = 'Completed' AND d.fileName IS NOT NULL AND (t.songId IS NULL OR t.source != 'file')",
    )
    suspend fun downloadsToScan(): List<String>
}
