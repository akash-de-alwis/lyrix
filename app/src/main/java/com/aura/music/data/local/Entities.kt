package com.aura.music.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.aura.music.domain.model.Song

// The database tables. Each song row keeps its own copy of the title, artist
// and cover link so lists show instantly, even without the internet.

/** A song the owner tapped the heart on. (Unchanged since v1.) */
@Entity(tableName = "liked_songs")
data class LikedSongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
    /** When it was liked (milliseconds since 1970), so the newest can be shown first. */
    val likedAt: Long,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One song in a playlist. [position] keeps the owner's order (0 = top). A song is in a playlist at most once. */
@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        // Deleting a playlist deletes its songs too.
        ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("playlistId", "position")],
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val songId: String,
    val position: Int,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val addedAt: Long,
)

/** One row per song ever played, with how often and when it was last played. */
@Entity(tableName = "play_history", indices = [Index("lastPlayedAt")])
data class PlayHistoryEntity(
    @PrimaryKey val songId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val playCount: Int,
    val firstPlayedAt: Long,
    val lastPlayedAt: Long,
)

/** Something the owner searched for. [query] is stored as typed; [key] is its lower-case form so "BNS" and "bns" count once. */
@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val key: String,
    val query: String,
    val searchedAt: Long,
)

/** Saved copy of a Home section (Trending, New Sinhala…), so Home opens instantly. */
@Entity(tableName = "feed_songs", primaryKeys = ["section", "position"])
data class FeedSongEntity(
    val section: String,
    val position: Int,
    val songId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val fetchedAt: Long,
)

/**
 * Which album a song belongs to, looked up once on YouTube Music in the background.
 * [albumId] is null when no album was found (so we don't keep asking).
 */
@Entity(tableName = "song_albums")
data class SongAlbumEntity(
    @PrimaryKey val songId: String,
    val albumId: String?,
    val albumTitle: String?,
    val albumArtist: String?,
    val albumArtworkUrl: String?,
    val checkedAt: Long,
)

/** An artist's picture and channel, looked up once. [key] is the simplified name (see looseName). */
@Entity(tableName = "artist_info")
data class ArtistInfoEntity(
    @PrimaryKey val key: String,
    val name: String,
    val channelId: String?,
    val avatarUrl: String?,
    val checkedAt: Long,
)

// Converting rows back into the app's plain Song.
fun LikedSongEntity.toSong() = Song(id, title, artist, durationMs, artworkUrl)
fun PlaylistTrackEntity.toSong() = Song(songId, title, artist, durationMs, artworkUrl)
fun PlayHistoryEntity.toSong() = Song(songId, title, artist, durationMs, artworkUrl)
fun FeedSongEntity.toSong() = Song(songId, title, artist, durationMs, artworkUrl)

/**
 * Saved lyrics for a song (v3), so they show instantly next time and work offline.
 * [found] = false remembers "LRCLIB had nothing" for a few days, so we don't ask every play.
 * [synced] is the time-synced ".lrc" text, only kept when it lines up with this YouTube version.
 */
@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val songId: String,
    val synced: String?,
    val plain: String?,
    val instrumental: Boolean,
    val found: Boolean,
    val checkedAt: Long,
)

/**
 * A downloaded (or downloading) song (v4). Keeps its own copy of the title, artist,
 * length and cover so the Downloads list works with no internet.
 *
 * [status] is a [com.aura.music.domain.model.DownloadStatus] name; [problem] a
 * [com.aura.music.domain.model.DownloadProblem] name when it failed.
 * [itag] is YouTube's format number of the stream being saved: a half-finished file
 * can only be continued with the very same stream. [fileName] is inside the app's
 * private "downloads/audio" folder.
 */
@Entity(tableName = "downloads", indices = [Index("status", "createdAt")])
data class DownloadEntity(
    @PrimaryKey val songId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val artworkPath: String?,
    val fileName: String?,
    val status: String,
    val problem: String?,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val itag: Int,
    val quality: String,
    val createdAt: Long,
    val completedAt: Long?,
)

fun DownloadEntity.toSong() = Song(songId, title, artist, durationMs, artworkUrl)

// ---------------------------------------------------------------- Phase 8 (v5)

/**
 * A ready-made mix on Home, rebuilt once a day from the owner's own listening.
 * [kind] is "Daily" (Daily Mix 1, 2, 3: [title] is its number) or "Because"
 * ("Because you listened to …": [title] is that song's name, [subtitle] its artist) or
 * "BecauseLike" ("Because you like …": [title] is the artist, genre or language chosen in the setup).
 * For Daily mixes [subtitle] lists the mix's main artists. [coverUrls] are joined with "|".
 */
@Entity(tableName = "smart_mixes")
data class SmartMixEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val position: Int,
    val title: String,
    val subtitle: String,
    val coverUrls: String,
    /** The day it was built ("2026-12-01"), so it is rebuilt the next day. */
    val day: String,
    val builtAt: Long,
)

@Entity(
    tableName = "smart_mix_songs",
    primaryKeys = ["mixId", "position"],
    foreignKeys = [ForeignKey(entity = SmartMixEntity::class, parentColumns = ["id"], childColumns = ["mixId"], onDelete = ForeignKey.CASCADE)],
)
data class SmartMixSongEntity(
    val mixId: String,
    val position: Int,
    val songId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String?,
)

fun SmartMixSongEntity.toSong() = Song(songId, title, artist, durationMs, artworkUrl)

/**
 * One Spotify playlist being imported from an Exportify CSV file.
 * [status] is an [com.aura.music.domain.model.ImportStatus] name.
 * [playlistId] is set once it has been saved as one of the owner's playlists.
 */
@Entity(tableName = "import_jobs")
data class ImportJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fileName: String,
    val total: Int,
    val status: String,
    val playlistId: Long?,
    val createdAt: Long,
)

/**
 * One song from the CSV file and what was found for it on YouTube.
 * [status] is a [com.aura.music.domain.model.MatchStatus] name. [candidates] is a
 * small JSON list of the best YouTube results. [chosenId] is the song that will go into
 * the playlist (null = skipped / nothing chosen). [reviewed] = the owner decided it.
 */
@Entity(
    tableName = "import_tracks",
    primaryKeys = ["jobId", "position"],
    foreignKeys = [ForeignKey(entity = ImportJobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("status")],
)
data class ImportTrackEntity(
    val jobId: Long,
    val position: Int,
    val title: String,
    val artists: String,
    val album: String,
    val durationMs: Long,
    val status: String,
    val candidates: String?,
    val chosenId: String?,
    val confidence: Float,
    val reviewed: Boolean,
    val tries: Int,
)

/**
 * The cover shown on one Search "Browse all" tile (v6): the top song of that category's
 * search, remembered for 7 days so the tiles show their pictures straight away.
 */
@Entity(tableName = "browse_artwork")
data class BrowseArtworkEntity(
    @PrimaryKey val categoryId: String,
    val artworkUrl: String,
    val songId: String,
    val fetchedAt: Long,
)

/**
 * How loud a song is, measured by the volume normaliser (v7, Phase 11A), so the next
 * time it plays its gain is used from the very first sample.
 */
@Entity(tableName = "track_loudness")
data class TrackLoudnessEntity(
    /** YouTube video id (downloaded songs use the same id). */
    @PrimaryKey val songId: String,
    /** Integrated loudness of the song itself (BS.1770), in LUFS. */
    val loudnessLufs: Float,
    /** The gain it needed for the target in use when measured, in dB (the player works it out again from [loudnessLufs] for the current target). */
    val gainDb: Float,
    /** Seconds of the song that were measured. */
    val measuredSeconds: Float,
    /** 1 = the whole file was measured; less = the part that was listened to. */
    val confidence: Float,
    /** "playback" (measured while it played) or "file" (a downloaded file scanned in the background). */
    val source: String,
    val measuredAt: Long,
)
