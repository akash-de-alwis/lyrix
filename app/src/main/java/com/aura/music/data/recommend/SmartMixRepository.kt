package com.aura.music.data.recommend

import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.SmartMixEntity
import com.aura.music.data.local.SmartMixSongEntity
import com.aura.music.data.local.toSong
import com.aura.music.data.browse.BrowseRepository
import com.aura.music.domain.model.ArtistSuggestions
import com.aura.music.domain.model.Genre
import com.aura.music.data.profile.ProfileRepository
import com.aura.music.data.youtube.FeedFilter
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.looseName
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.MixKind
import com.aura.music.domain.model.SmartMix
import com.aura.music.domain.model.Song
import com.aura.music.domain.primaryArtist
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/** Whether the mixes are being rebuilt right now (and how far along, 0..1), and whether the last try failed. */
data class MixStatus(val isBuilding: Boolean = false, val error: ErrorKind? = null, val progress: Float = 0f)

/**
 * Home's "Daily Mix 1, 2, 3" and "Because you listened to …" rows.
 *
 * Built on the phone from the play history and likes ([TasteProfile]), plus what was chosen in
 * the setup while there's little listening yet ([StarterSeeds] explains how much that counts).
 * YouTube is only asked for songs similar to those (each artist's radio). Saved
 * in the database, so Home shows them instantly and offline; rebuilt once a day (or on
 * pull-to-refresh). The lookups are spaced out so YouTube doesn't think we are a robot.
 */
class SmartMixRepository(
    private val db: AuraDatabase,
    private val radio: RadioRepository,
    private val network: NetworkMonitor,
    private val youtube: YouTubeClient,
    private val browse: BrowseRepository,
    private val profile: ProfileRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
) {
    private val dao = db.smartMixes()
    private val building = Mutex()
    private val _status = MutableStateFlow(MixStatus())
    val status: StateFlow<MixStatus> = _status.asStateFlow()

    /** The saved mixes: Daily Mixes first, then the "Because…" rows. */
    fun mixes(): Flow<List<SmartMix>> = combine(dao.observeMixes(), dao.observeSongs()) { mixes, songs ->
        val byMix = songs.groupBy { it.mixId }
        mixes.map { it.toMix(byMix[it.id].orEmpty().map { s -> s.toSong() }) }
    }

    fun mix(id: String): Flow<SmartMix?> = combine(dao.observeMix(id), dao.observeSongsOf(id)) { mix, songs ->
        mix?.toMix(songs.map { it.toSong() })
    }

    /** True once enough songs were played or liked for mixes to be made, or interests were chosen in the setup. */
    fun hasEnoughListening(): Flow<Boolean> =
        combine(db.history().observeRecent(TasteProfile.MIN_SONGS), db.likedSongs().observeAll(), profile.state) { played, liked, me ->
            me?.profile?.hasInterests == true || (played.map { it.songId } + liked.map { it.id }).toSet().size >= TasteProfile.MIN_SONGS
        }

    /** Rebuilds the mixes if they were made on an earlier day ([force] = rebuild now). */
    suspend fun refresh(force: Boolean) {
        if (building.isLocked) return // already being built
        refreshInTurn(force)
    }

    /** New interests were chosen: rebuild now, after any build that is still running with the old ones. */
    suspend fun rebuild() = refreshInTurn(force = true)

    private suspend fun refreshInTurn(force: Boolean) {
        building.withLock {
            val day = today().toString()
            if (!force && dao.builtDay() == day) return
            if (!network.isOnline()) return // keep yesterday's mixes until we're back online
            _status.value = MixStatus(isBuilding = true)
            try {
                build(day)
                _status.value = MixStatus()
            } catch (e: CancellationException) {
                _status.value = MixStatus()
                throw e
            } catch (e: Exception) {
                _status.value = MixStatus(error = classifyError(e, network.isOnline()))
            }
        }
    }

    private suspend fun build(day: String) {
        val backup = db.backup()
        val played = backup.history()
        val liked = backup.likes()
        val scored = TasteProfile.score(
            history = played.map { TasteProfile.Played(it.toSong(), it.playCount, it.lastPlayedAt) },
            likes = liked.map { TasteProfile.Liked(it.toSong(), it.likedAt) },
            now = now(),
        )
        val seed = day.hashCode()
        val me = profile.await()
        val heardSince = (played.filter { it.lastPlayedAt > me.chosenAt }.map { it.songId } + liked.filter { it.likedAt > me.chosenAt }.map { it.id }).toSet().size
        val choices = StarterSeeds.from(me, seed)
        val weight = if (choices.isEmpty()) 0.0 else StarterSeeds.weight(heardSince)
        if (!TasteProfile.hasEnough(scored) && weight <= 0.0) {
            dao.replaceAll(emptyList(), emptyList())
            return
        }

        // 0. Who the mixes grow from: the most-played artists and, while they count, the setup's choices.
        val listened = TasteProfile.topArtists(scored, MAX_ARTISTS)
        val starters = choices.filter { c -> listened.none { it.key == c.key } }
            .take(StarterSeeds.places(weight, listened.size, MAX_ARTISTS))
        val playedArtists = listened.take(MAX_ARTISTS - starters.size)
        val becauseSongs = playedArtists.mapTo(HashSet()) { it.songs.first().song.id }.let { used ->
            TasteProfile.becauseSeeds(scored, now(), BECAUSE_ROWS + 1)
                .filter { it.id !in used }.ifEmpty { TasteProfile.becauseSeeds(scored, now(), BECAUSE_ROWS) }
                .take(BECAUSE_ROWS)
        }
        val likeRows = StarterSeeds.likeRows(weight, becauseSongs.size, BECAUSE_ROWS)
        val becauseSeeds = becauseSongs.take(BECAUSE_ROWS - likeRows)

        var lookups = 0
        val allLookups = starters.size * 2 + playedArtists.size + becauseSeeds.size
        var lastError: Exception? = null
        // Every question to YouTube goes through here: spaced out, counted, and never fatal by itself.
        suspend fun lookUp(ask: suspend () -> List<Song>): List<Song> {
            if (lookups > 0) delay(PAUSE_BETWEEN_LOOKUPS_MS)
            return try {
                ask()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                emptyList()
            } finally {
                lookups++
                _status.value = MixStatus(isBuilding = true, progress = (lookups.toFloat() / allLookups).coerceAtMost(1f))
            }
        }

        // 1. The choices' own songs, then each artist's radio, seeded with the owner's favourite song by them.
        val topScore = listened.firstOrNull()?.score ?: 1.0
        val starterArtists = starters.mapNotNull { choice ->
            val songs = lookUp {
                when (choice) {
                    is StarterSeed.ByArtist -> youtube.songsBy(choice.artist.name, choice.artist.id)
                    is StarterSeed.ByCategory -> categorySongs(choice.category, seed, avoid = choices.mapTo(HashSet()) { it.key })
                }
            }
            if (songs.isEmpty()) return@mapNotNull null
            val name = if (choice is StarterSeed.ByCategory) primaryArtist(songs.first().artist) else choice.name
            choice to ArtistTaste(choice.key, name, topScore * weight, songs.map { ScoredSong(it, topScore * weight / songs.size, 0, 0) })
        }
        val artists = (starterArtists.map { it.second } + playedArtists).sortedByDescending { it.score }
        val radios = LinkedHashMap<String, List<Song>>() // seed song id → its radio
        suspend fun radioOf(song: Song): List<Song> = radios.getOrPut(song.id) { lookUp { radio.songsLike(song) } }
        val artistRadio = artists.associate { it.key to radioOf(it.songs.first().song) }
        // Nothing came back at all: report it, and keep the old mixes.
        if (artistRadio.values.all { it.isEmpty() }) lastError?.let { throw it }

        // 2. Group similar artists (one group per Daily Mix).
        val related = artistRadio.mapValues { (_, songs) -> songs.mapTo(HashSet()) { looseName(primaryArtist(it.artist)) } }
        val groups = TasteProfile.clusters(artists, related, DAILY_MIXES)
        val mixes = ArrayList<SmartMixEntity>()
        val songs = ArrayList<SmartMixSongEntity>()
        val time = now()
        groups.forEachIndexed { index, group ->
            val own = TasteProfile.interleave(group.map { a -> a.songs.take(OWN_PER_ARTIST).map { it.song } })
            val finds = TasteProfile.interleave(group.map { artistRadio[it.key].orEmpty() })
            val list = TasteProfile.mixSongs(own, finds, MIX_SIZE, seed + index)
            if (list.size < MIN_MIX_SIZE) return@forEachIndexed
            val id = "daily-${mixes.size + 1}"
            mixes += SmartMixEntity(
                id = id, kind = MixKind.Daily.name, position = mixes.size, title = (mixes.size + 1).toString(),
                subtitle = group.take(3).joinToString("|") { it.name },
                coverUrls = covers(own + list), day = day, builtAt = time,
            )
            songs += list.mapIndexed { i, s -> SmartMixSongEntity(id, i, s.id, s.title, s.artist, s.durationMs, s.artworkUrl) }
        }

        // 3. "Because you like …": one chosen artist, then one genre or language if there is one
        // (their songs and radio are already here, so this asks YouTube nothing more).
        val rowSeeds = starterArtists.distinctBy { it.first is StarterSeed.ByArtist } + starterArtists
        rowSeeds.distinctBy { it.second.key }.take(likeRows).forEach { (choice, artist) ->
            val list = RadioFilter.fresh(TasteProfile.interleave(listOf(artist.songs.map { it.song }, artistRadio[artist.key].orEmpty())), emptyList(), BECAUSE_SIZE)
            if (list.size < MIN_MIX_SIZE) return@forEach
            val id = "like-${choice.key}"
            mixes += SmartMixEntity(
                id = id, kind = MixKind.BecauseLike.name, position = mixes.size, title = choice.name, subtitle = "",
                coverUrls = covers(list), day = day, builtAt = time,
            )
            songs += list.mapIndexed { i, s -> SmartMixSongEntity(id, i, s.id, s.title, s.artist, s.durationMs, s.artworkUrl) }
        }

        // 4. "Because you listened to …": radios of recent favourites (not the Daily Mix seeds).
        becauseSeeds.forEachIndexed { index, seedSong ->
            val list = RadioFilter.fresh(radioOf(seedSong), exclude = listOf(seedSong), limit = BECAUSE_SIZE)
            if (list.size < MIN_MIX_SIZE) return@forEachIndexed
            val id = "because-${seedSong.id}"
            mixes += SmartMixEntity(
                id = id, kind = MixKind.Because.name, position = index, title = seedSong.title, subtitle = seedSong.artist,
                coverUrls = covers(listOf(seedSong) + list), day = day, builtAt = time,
            )
            songs += list.mapIndexed { i, s -> SmartMixSongEntity(id, i, s.id, s.title, s.artist, s.durationMs, s.artworkUrl) }
        }
        if (mixes.isEmpty()) lastError?.let { throw it }
        dao.replaceAll(mixes, songs)
    }

    /**
     * A few songs that stand for a genre or language: by one of its well-known artists, another
     * one each day (their radio then brings the rest). The plain song search is only the backup:
     * "pop hits" also finds pop from countries the owner didn't ask for.
     */
    private suspend fun categorySongs(category: Genre, seed: Int, avoid: Set<String>): List<Song> {
        val names = ArtistSuggestions.forCategory(category.id)
        val name = names.filter { looseName(it) !in avoid }.ifEmpty { names }.randomOrNull(Random(seed))
        return name?.let { youtube.songsBy(it, null).take(CATEGORY_OWN) }.orEmpty().ifEmpty {
            browse.songsFor(category)
                .filter { FeedFilter.isSongLength(it.durationMs) && FeedFilter.looksLikeASong(it.title) }
                .take(CATEGORY_TOP).shuffled(Random(seed))
        }
    }

    /** Up to four different covers, for the mix's picture. */
    private fun covers(songs: List<Song>): String =
        songs.mapNotNull { it.artworkUrl }.distinct().take(4).joinToString("|")

    private fun SmartMixEntity.toMix(songs: List<Song>) = SmartMix(
        id = id,
        kind = MixKind.entries.firstOrNull { it.name == kind } ?: MixKind.Daily,
        number = title.toIntOrNull() ?: 0,
        seedTitle = title,
        seedArtist = subtitle,
        artists = if (kind == MixKind.Daily.name) subtitle.split('|').filter { it.isNotBlank() } else emptyList(),
        coverUrls = coverUrls.split('|').filter { it.isNotBlank() },
        songs = songs,
    )

    private companion object {
        const val DAILY_MIXES = 3
        const val MAX_ARTISTS = 6
        const val OWN_PER_ARTIST = 6
        const val MIX_SIZE = 30
        const val MIN_MIX_SIZE = 5
        const val BECAUSE_ROWS = 2
        const val BECAUSE_SIZE = 15

        /** A chosen genre's songs are picked from this many top results. */
        const val CATEGORY_TOP = 12

        /** So "Because you like Pop" isn't half one singer. */
        const val CATEGORY_OWN = 3

        /** Gap between YouTube lookups: at most ~9 lookups (14 while the setup's choices count). */
        const val PAUSE_BETWEEN_LOOKUPS_MS = 800L
    }
}
