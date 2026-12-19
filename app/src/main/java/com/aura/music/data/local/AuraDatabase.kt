package com.aura.music.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The app's on-phone database.
 *
 * Every change to its layout bumps [version] and adds a migration, so the
 * owner's likes and playlists are never lost when the app is updated:
 *  - v1 (Phase 3): liked songs
 *  - v2 (Phase 4): playlists, play history, recent searches, Home cache,
 *    album/artist lookups. Only new tables were added, so Room upgrades it
 *    automatically ([AutoMigration]); the saved layouts live in app/schemas.
 *  - v3 (Phase 6): saved lyrics. Again only a new table, so automatic too.
 *  - v4 (Phase 7): downloads. Only a new table, so automatic too.
 *  - v5 (Phase 8): Home's smart mixes and Spotify imports. Only new tables, so automatic too.
 *  - v6 (Phase 9H): covers for Search's Browse all tiles. Only a new table, so automatic too.
 *  - v7 (Phase 11A): each song's measured loudness. Only a new table, so automatic too.
 */
@Database(
    entities = [
        LikedSongEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayHistoryEntity::class,
        RecentSearchEntity::class,
        FeedSongEntity::class,
        SongAlbumEntity::class,
        ArtistInfoEntity::class,
        LyricsEntity::class,
        DownloadEntity::class,
        SmartMixEntity::class,
        SmartMixSongEntity::class,
        ImportJobEntity::class,
        ImportTrackEntity::class,
        BrowseArtworkEntity::class,
        TrackLoudnessEntity::class,
    ],
    version = 7,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
    ],
)
abstract class AuraDatabase : RoomDatabase() {
    abstract fun likedSongs(): LikedSongDao
    abstract fun playlists(): PlaylistDao
    abstract fun history(): HistoryDao
    abstract fun searches(): RecentSearchDao
    abstract fun feed(): FeedDao
    abstract fun lookups(): LookupDao
    abstract fun lyrics(): LyricsDao
    abstract fun downloads(): DownloadDao
    abstract fun smartMixes(): SmartMixDao
    abstract fun imports(): ImportDao
    abstract fun backup(): BackupDao
    abstract fun browseArtwork(): BrowseArtworkDao
    abstract fun loudness(): LoudnessDao

    companion object {
        const val NAME = "aura.db"

        fun build(context: Context): AuraDatabase =
            Room.databaseBuilder(context.applicationContext, AuraDatabase::class.java, NAME).build()
    }
}
