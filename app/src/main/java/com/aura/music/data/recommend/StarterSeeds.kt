package com.aura.music.data.recommend

import com.aura.music.domain.looseName
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.Genre
import com.aura.music.domain.model.MusicLanguage
import com.aura.music.domain.model.PickedArtist
import com.aura.music.domain.model.Profile
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** Something the owner chose in the setup that a mix can grow from. */
sealed interface StarterSeed {
    data class ByArtist(val artist: PickedArtist) : StarterSeed

    /** A genre or a language: it starts from one of its well-known artists. */
    data class ByCategory(val category: Genre) : StarterSeed

    val key: String
        get() = when (this) {
            is ByArtist -> looseName(artist.name)
            is ByCategory -> "category:" + category.id
        }

    val name: String
        get() = when (this) {
            is ByArtist -> artist.name
            is ByCategory -> category.name
        }
}

/**
 * How the setup's choices (artists, genres, languages) feed the Home mixes until real listening
 * takes over.
 *
 * THE WEIGHT. A fresh choice counts fully (1.0) and fades in a straight line to 0 over the next
 * [TAKEOVER_SONGS] different songs the owner plays or likes AFTER choosing: 10 songs later it
 * counts two thirds, 30 songs later not at all. Changing the choices starts again at 1.0, so a
 * new choice always shows on Home, even for someone with years of history.
 *
 * WHAT IT DECIDES. The mixes grow from [SmartMixRepository]'s six "artist places":
 *  - with plenty of listening, the choices get up to [MAX_PLACES] of the six, times the weight
 *    (4, then 3, 2, 1, 0); the most-played artists get the rest;
 *  - places listening can't fill yet (a brand-new phone) also go to the choices.
 * A chosen artist starts with the score of the best-loved real artist times the weight, so it
 * ranks with them at first and slips behind as it fades.
 *
 * WHICH CHOICES. Three artists, then one genre or language, and so on; the order is reshuffled
 * each day, so with many choices everyone gets a turn.
 */
object StarterSeeds {
    const val TAKEOVER_SONGS = 30
    const val MAX_PLACES = 4

    /** [heardSince] = different songs played or liked since the choices were made. */
    fun weight(heardSince: Int): Double = (1.0 - heardSince.toDouble() / TAKEOVER_SONGS).coerceIn(0.0, 1.0)

    /** How many of the [places] go to the choices, when [listened] real artists are available. */
    fun places(weight: Double, listened: Int, places: Int): Int =
        if (weight <= 0.0) 0 else max((MAX_PLACES * weight).roundToInt(), places - listened).coerceIn(0, places)

    /** How many "Because you like …" rows, when [listenedRows] "Because you listened to …" rows are possible. */
    fun likeRows(weight: Double, listenedRows: Int, rows: Int): Int = when {
        weight <= 0.0 -> 0
        listenedRows >= rows -> if (weight >= 0.5) 1 else 0
        else -> rows - listenedRows
    }

    /** Everything the owner chose, in today's order ([daySeed]). */
    fun from(profile: Profile, daySeed: Int): List<StarterSeed> {
        val random = Random(daySeed)
        val artists = profile.artists.shuffled(random).map { StarterSeed.ByArtist(it) }
        val categories = (profile.genres.mapNotNull(BrowseCategories::byId) + profile.languages.mapNotNull { MusicLanguage.byId(it)?.songs })
            .shuffled(random).map { StarterSeed.ByCategory(it) }
        val out = ArrayList<StarterSeed>()
        val a = artists.iterator()
        val c = categories.iterator()
        while (a.hasNext() || c.hasNext()) {
            repeat(3) { if (a.hasNext()) out += a.next() }
            if (c.hasNext()) out += c.next()
        }
        return out.distinctBy { it.key }
    }
}
