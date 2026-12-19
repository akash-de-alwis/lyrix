package com.aura.music.data.backup

import androidx.room.withTransaction
import com.aura.music.data.SettingsRepository
import com.aura.music.data.SoundEffectsRepository
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.LikedSongEntity
import com.aura.music.data.local.PlayHistoryEntity
import com.aura.music.data.local.PlaylistEntity
import com.aura.music.data.local.PlaylistTrackEntity
import com.aura.music.data.local.TrackLoudnessEntity
import com.aura.music.data.loudness.LoudnessRepository
import com.aura.music.data.profile.ProfileRepository
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.MusicLanguage
import com.aura.music.domain.model.Nickname
import com.aura.music.domain.model.PickedArtist
import com.aura.music.domain.model.Profile
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * The backup file: plain JSON, so it can be kept anywhere (Drive, a computer, email)
 * and read on a new phone. Downloads aren't included (they would be far too big;
 * they can be downloaded again).
 */
@Serializable
data class AuraBackup(
    /** Marks the file as ours, so a random JSON file is refused (no default: it must be in the file). */
    val app: String,
    val version: Int = CURRENT_VERSION,
    val createdAt: Long,
    val appVersion: String = "",
    val likedSongs: List<BackupSong> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val settings: AppSettings? = null,
    @SerialName("soundEffects") val effects: EffectSettings? = null,
    /** Nickname, interests and photo (since Phase 9J; older files don't have it). */
    val profile: BackupProfile? = null,
    /** Each song's measured loudness, for the volume normaliser (since Phase 11A). */
    val loudness: List<BackupLoudness> = emptyList(),
    /** What was played and how often (Recently played, Daily Mixes). Since 1.0.0; older files don't have it. */
    val history: List<BackupPlay> = emptyList(),
) {
    companion object {
        /** Written into every new backup. */
        const val APP_MARK = "lyrix-music-backup"

        /** Marks of files made before the app was renamed from Aura to LYRIX: still restored. */
        val LEGACY_APP_MARKS = setOf("aura-music-backup")

        fun isKnownMark(mark: String) = mark == APP_MARK || mark in LEGACY_APP_MARKS
        const val CURRENT_VERSION = 1
    }
}

@Serializable
data class BackupSong(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long = 0,
    val artworkUrl: String? = null,
    /** When it was liked / added to the playlist. */
    val addedAt: Long = 0,
)

@Serializable
data class BackupProfile(
    val nickname: String = "",
    val languages: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artists: List<PickedArtist> = emptyList(),
    val chosenAt: Long = 0,
    /** The photo itself (a small JPEG written as Base64 text), so the one file has everything. */
    val photo: String? = null,
)

@Serializable
data class BackupLoudness(
    val id: String,
    val lufs: Float,
    val gainDb: Float = 0f,
    val seconds: Float = 0f,
    val confidence: Float = 0f,
    val source: String = LoudnessRepository.SOURCE_PLAYBACK,
    val measuredAt: Long = 0,
) {
    fun toEntity() = TrackLoudnessEntity(id, lufs, gainDb, seconds, confidence, source, measuredAt)

    companion object {
        fun of(e: TrackLoudnessEntity) = BackupLoudness(e.songId, e.loudnessLufs, e.gainDb, e.measuredSeconds, e.confidence, e.source, e.measuredAt)
    }
}

@Serializable
data class BackupPlay(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long = 0,
    val artworkUrl: String? = null,
    val playCount: Int = 1,
    val firstPlayedAt: Long = 0,
    val lastPlayedAt: Long = 0,
) {
    companion object {
        fun of(e: PlayHistoryEntity) = BackupPlay(e.songId, e.title, e.artist, e.durationMs, e.artworkUrl, e.playCount, e.firstPlayedAt, e.lastPlayedAt)
    }
}

/**
 * One song's history after a restore: the larger play count (not the sum, so restoring the
 * same file twice changes nothing), the earliest first play and the latest last play.
 */
internal fun BackupPlay.mergedWith(current: PlayHistoryEntity?, time: Long): PlayHistoryEntity {
    val first = firstPlayedAt.takeIf { it > 0 } ?: lastPlayedAt.takeIf { it > 0 } ?: time
    val last = lastPlayedAt.takeIf { it > 0 } ?: first
    val count = playCount.coerceAtLeast(1)
    if (current == null) return PlayHistoryEntity(id, title, artist, durationMs, artworkUrl, count, first, last)
    return current.copy(
        playCount = maxOf(current.playCount, count),
        firstPlayedAt = minOf(current.firstPlayedAt, first),
        lastPlayedAt = maxOf(current.lastPlayedAt, last),
    )
}

@Serializable
data class BackupPlaylist(
    val name: String,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val songs: List<BackupSong> = emptyList(),
)

/** [current] with everything this backup has. [newPhoto] = its photo, already saved as a file. */
internal fun BackupProfile.mergedInto(current: Profile, newPhoto: String?): Profile {
    val restored = current.copy(nickname = Nickname.clean(nickname).ifEmpty { current.nickname }, photo = newPhoto ?: current.photo)
    val interests = Profile(
        languages = languages.filter { MusicLanguage.byId(it) != null }.distinct(),
        genres = genres.filter { BrowseCategories.byId(it) != null }.distinct(),
        artists = artists.filter { it.name.isNotBlank() }.distinctBy { it.key },
    )
    if (!interests.hasInterests) return restored
    return restored.copy(languages = interests.languages, genres = interests.genres, artists = interests.artists, chosenAt = chosenAt)
}

/** What a restore did, for the message afterwards. */
data class RestoreResult(
    val likesAdded: Int,
    val playlistsCreated: Int,
    val playlistsMerged: Int,
    val songsAdded: Int,
    val settingsRestored: Boolean,
    /** The languages, genres or artists changed (the Home mixes need remaking). */
    val interestsChanged: Boolean = false,
)

class NotABackupException(cause: Throwable? = null) : Exception("Not a LYRIX backup", cause)

/**
 * Saves likes, playlists, play history, the profile and settings to one file, and puts them back from it.
 *
 * Restoring ADDS to what's on the phone instead of wiping it: likes are added (keeping
 * when they were first liked), a playlist whose name already exists gets the missing
 * songs added at its end, other playlists are created. Settings are replaced. The nickname,
 * photo and interests are each replaced only if the backup has one, so nothing is blanked.
 */
class BackupRepository(
    private val db: AuraDatabase,
    private val settings: SettingsRepository,
    private val effects: SoundEffectsRepository,
    private val profile: ProfileRepository,
    private val appVersion: String,
    private val loudness: LoudnessRepository? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.backup()

    suspend fun create(): AuraBackup {
        val tracks = dao.playlistTracks().groupBy { it.playlistId }
        return AuraBackup(
            app = AuraBackup.APP_MARK,
            createdAt = now(),
            appVersion = appVersion,
            likedSongs = dao.likes().map { BackupSong(it.id, it.title, it.artist, it.durationMs, it.artworkUrl, it.likedAt) },
            playlists = dao.playlists().map { p ->
                BackupPlaylist(
                    name = p.name, createdAt = p.createdAt, updatedAt = p.updatedAt,
                    songs = tracks[p.id].orEmpty().sortedBy { it.position }
                        .map { BackupSong(it.songId, it.title, it.artist, it.durationMs, it.artworkUrl, it.addedAt) },
                )
            },
            settings = settings.settings.value,
            effects = effects.settings.value,
            profile = profile.await().let { p ->
                BackupProfile(p.nickname, p.languages, p.genres, p.artists, p.chosenAt, photo = profile.photos.export(p.photo))
            },
            loudness = loudness?.all().orEmpty().map(BackupLoudness::of),
            history = dao.history().sortedByDescending { it.lastPlayedAt }.map(BackupPlay::of),
        )
    }

    fun encode(backup: AuraBackup): String = json.encodeToString(backup)

    /** Reads a backup file's text. Throws [NotABackupException] for anything else. */
    fun decode(text: String): AuraBackup = parse(text)

    suspend fun restore(backup: AuraBackup): RestoreResult {
        val time = now()
        var created = 0
        var merged = 0
        var songsAdded = 0
        val likesAdded = db.withTransaction {
            val added = dao.insertLikes(
                backup.likedSongs.distinctBy { it.id }.map {
                    LikedSongEntity(it.id, it.title, it.artist, it.durationMs, it.artworkUrl, it.addedAt.takeIf { t -> t > 0 } ?: time)
                },
            ).count { it != -1L }

            val existing = dao.playlists().associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
            val tracks = dao.playlistTracks().groupBy { it.playlistId }
            for (p in backup.playlists) {
                val name = p.name.trim().ifEmpty { "Playlist" }
                val key = name.lowercase(Locale.ROOT)
                val target = existing[key]
                val playlistId: Long
                val have: Set<String>
                var position: Int
                if (target != null) {
                    playlistId = target.id
                    val current = tracks[target.id].orEmpty()
                    have = current.mapTo(HashSet()) { it.songId }
                    position = (current.maxOfOrNull { it.position } ?: -1) + 1
                    merged++
                } else {
                    playlistId = dao.insertPlaylist(
                        PlaylistEntity(name = name, createdAt = p.createdAt.takeIf { it > 0 } ?: time, updatedAt = time),
                    )
                    existing[key] = PlaylistEntity(playlistId, name, time, time)
                    have = emptySet()
                    position = 0
                    created++
                }
                val newSongs = p.songs.distinctBy { it.id }.filter { it.id !in have }
                val rows = newSongs.map { s ->
                    PlaylistTrackEntity(playlistId, s.id, position++, s.title, s.artist, s.durationMs, s.artworkUrl, s.addedAt.takeIf { it > 0 } ?: time)
                }
                songsAdded += dao.insertTracks(rows).count { it != -1L }
                if (rows.isNotEmpty() || target == null) dao.touch(playlistId, time)
            }

            if (backup.history.isNotEmpty()) {
                val have = dao.history().associateBy { it.songId }
                dao.upsertHistory(backup.history.distinctBy { it.id }.map { it.mergedWith(have[it.id], time) })
            }
            added
        }

        backup.settings?.let { saved -> settings.update { saved } }
        // "Only this song" makes no sense on another phone (or later): restore it as "all songs", off.
        backup.effects?.let { saved ->
            effects.update {
                if (saved.scope == EffectScope.ThisSong) saved.copy(enabled = false, scope = EffectScope.AllSongs, songId = null) else saved
            }
        }
        val before = profile.await()
        val after = backup.profile?.mergedInto(before, newPhoto = backup.profile.photo?.let { profile.photos.import(it) }) ?: before
        if (after != before) profile.save(after)
        loudness?.restore(backup.loudness.map { it.toEntity() })
        return RestoreResult(
            likesAdded, created, merged, songsAdded,
            settingsRestored = backup.settings != null || backup.effects != null,
            interestsChanged = !after.sameInterests(before),
        )
    }

    companion object {
        val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true // a backup from a newer app version still opens
            coerceInputValues = true // an unknown choice falls back to the default
            encodeDefaults = true
        }

        fun parse(text: String): AuraBackup {
            val backup = try {
                json.decodeFromString<AuraBackup>(text.removePrefix("﻿"))
            } catch (e: Exception) {
                throw NotABackupException(e)
            }
            if (!AuraBackup.isKnownMark(backup.app)) throw NotABackupException()
            return backup
        }

        /** "lyrix-backup-2026-12-01.json" */
        fun fileName(date: java.time.LocalDate = java.time.LocalDate.now()) = "lyrix-backup-$date.json"
    }
}
