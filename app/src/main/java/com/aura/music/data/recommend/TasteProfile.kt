package com.aura.music.data.recommend

import com.aura.music.domain.looseName
import com.aura.music.domain.model.Song
import com.aura.music.domain.primaryArtist
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random

/** A song the owner has played and/or liked, with how much they seem to like it. */
data class ScoredSong(val song: Song, val score: Double, val lastPlayedAt: Long, val plays: Int)

/** An artist the owner listens to: their songs (best first) and a total score. */
data class ArtistTaste(val key: String, val name: String, val score: Double, val songs: List<ScoredSong>)

/**
 * The maths behind the Home mixes. Everything here is plain logic on the owner's own
 * history and likes (it never leaves the phone), so it is unit-tested.
 */
object TasteProfile {
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** A like counts as much as this many plays. */
    const val LIKE_POINTS = 3.0

    /** Songs played or liked before mixes can be made. */
    const val MIN_SONGS = 3

    /**
     * How much the owner likes each song: plays (recent plays count more: a play
     * a month ago counts half, but never less than a quarter) plus points for a like.
     */
    fun score(history: List<Played>, likes: List<Liked>, now: Long): List<ScoredSong> {
        val byId = LinkedHashMap<String, ScoredSong>()
        for (p in history) {
            val ageDays = (now - p.lastPlayedAt).coerceAtLeast(0) / DAY_MS.toDouble()
            val recency = max(0.25, 0.5.pow(ageDays / 30.0))
            byId[p.song.id] = ScoredSong(p.song, p.plays * recency, p.lastPlayedAt, p.plays)
        }
        for (l in likes) {
            val old = byId[l.song.id]
            byId[l.song.id] = old?.copy(score = old.score + LIKE_POINTS)
                ?: ScoredSong(l.song, LIKE_POINTS, lastPlayedAt = 0, plays = 0)
        }
        return byId.values.sortedByDescending { it.score }
    }

    fun hasEnough(scored: List<ScoredSong>) = scored.size >= MIN_SONGS

    /** The owner's artists, most loved first (songs grouped by their main artist). */
    fun topArtists(scored: List<ScoredSong>, max: Int): List<ArtistTaste> =
        scored.filter { it.song.artist.isNotBlank() }
            .groupBy { looseName(primaryArtist(it.song.artist)) }
            .filterKeys { it.isNotEmpty() }
            .map { (key, songs) ->
                ArtistTaste(key, primaryArtist(songs.first().song.artist), songs.sumOf { it.score }, songs.sortedByDescending { it.score })
            }
            .sortedByDescending { it.score }
            .take(max)

    /**
     * How alike two artists are, judged by their radios: an artist that turns up in the
     * other's radio, and radios that share many artists, mean the same kind of music.
     * [related] maps an artist's key to the keys of the artists in their radio.
     */
    fun similarity(a: String, b: String, related: Map<String, Set<String>>): Double {
        val ra = related[a].orEmpty()
        val rb = related[b].orEmpty()
        var sim = 0.0
        if (b in ra) sim += 0.5
        if (a in rb) sim += 0.5
        if (ra.isNotEmpty() && rb.isNotEmpty()) sim += (ra intersect rb).size.toDouble() / (ra union rb).size
        return sim
    }

    /**
     * Splits the owner's top artists into up to [count] groups of similar artists (one
     * group per Daily Mix). YouTube doesn't say what genre a song is, so these groups
     * stand in for genres: e.g. Sinhala pop artists end up apart from English rappers.
     * Each group starts from the best-loved artist that is most unlike the groups so far.
     */
    fun clusters(artists: List<ArtistTaste>, related: Map<String, Set<String>>, count: Int): List<List<ArtistTaste>> {
        if (artists.isEmpty() || count <= 0) return emptyList()
        val top = artists.first().score.coerceAtLeast(1e-9)
        val centers = mutableListOf(artists.first())
        val rest = artists.drop(1).toMutableList()
        while (centers.size < count && rest.isNotEmpty()) {
            val next = rest.maxBy { a ->
                val closest = centers.maxOf { c -> similarity(a.key, c.key, related) }
                (a.score / top) * (1.0 - (closest / 2.0).coerceAtMost(0.95))
            }
            centers += next
            rest -= next
        }
        val groups = centers.map { mutableListOf(it) }
        for (a in rest) {
            // Most alike group; on a tie, the smaller group (so mixes stay balanced).
            val best = groups.indices.maxWith(
                compareBy<Int> { i -> similarity(a.key, centers[i].key, related) }.thenByDescending { i -> groups[i].size },
            )
            groups[best] += a
        }
        return groups
    }

    /**
     * One mix's songs: the owner's own favourites by these artists mixed with new
     * finds from their radios (one favourite, then two finds…). Favourites are
     * shuffled with [seed] (the date), so each day's mix starts differently.
     * No song twice, and at most [perArtist] finds from any one artist.
     */
    fun mixSongs(own: List<Song>, finds: List<Song>, size: Int, seed: Int, perArtist: Int = 3): List<Song> {
        val favourites = own.shuffled(Random(seed))
        val keys = HashSet<String>()
        val ids = HashSet<String>()
        val perArtistCount = HashMap<String, Int>()
        val pickedFavourites = favourites.filter { ids.add(it.id) && keys.add(RadioFilter.songKey(it)) }
        val pickedFinds = finds.filter { song ->
            val artist = looseName(primaryArtist(song.artist))
            val n = perArtistCount.getOrDefault(artist, 0)
            if (n >= perArtist || song.id in ids || RadioFilter.songKey(song) in keys) return@filter false
            ids += song.id
            keys += RadioFilter.songKey(song)
            perArtistCount[artist] = n + 1
            true
        }
        val out = ArrayList<Song>()
        var f = 0
        var r = 0
        while (out.size < size && (f < pickedFavourites.size || r < pickedFinds.size)) {
            if (f < pickedFavourites.size) out += pickedFavourites[f++]
            repeat(2) { if (out.size < size && r < pickedFinds.size) out += pickedFinds[r++] }
        }
        return out
    }

    /** Takes one from each list in turn: a fair mix of several radios. */
    fun interleave(lists: List<List<Song>>): List<Song> {
        val out = ArrayList<Song>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) for (list in lists) list.getOrNull(i)?.let(out::add)
        return out
    }

    /**
     * Songs for the "Because you listened to …" rows: what the owner has played most
     * in the last [days] days, one per artist, leaving out [excludeArtists].
     */
    fun becauseSeeds(scored: List<ScoredSong>, now: Long, count: Int, excludeArtists: Set<String> = emptySet(), days: Int = 14): List<Song> {
        val recent = scored.filter { it.plays > 0 && now - it.lastPlayedAt <= days * DAY_MS }
            .sortedWith(compareByDescending<ScoredSong> { it.plays }.thenByDescending { it.lastPlayedAt })
        val seenArtists = HashSet(excludeArtists)
        val first = recent.filter { seenArtists.add(looseName(primaryArtist(it.song.artist))) }.take(count)
        if (first.size >= count) return first.map { it.song }
        // Not enough different artists: allow the excluded ones too.
        val more = recent.filter { it !in first }.distinctBy { looseName(primaryArtist(it.song.artist)) }
        return (first + more).take(count).map { it.song }
    }

    /** Input: a song from the play history. */
    data class Played(val song: Song, val plays: Int, val lastPlayedAt: Long)

    /** Input: a liked song. */
    data class Liked(val song: Song, val likedAt: Long)
}
