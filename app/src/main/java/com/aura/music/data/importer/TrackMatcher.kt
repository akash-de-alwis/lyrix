package com.aura.music.data.importer

import com.aura.music.data.youtube.MatchResult
import com.aura.music.domain.looseName
import com.aura.music.domain.model.MatchCandidate
import com.aura.music.domain.model.MatchStatus
import com.aura.music.domain.model.SpotifyTrack
import com.aura.music.domain.normalizeName
import kotlin.math.abs
import kotlin.math.max

/**
 * Decides which YouTube result is the same recording as a Spotify song. Plain logic,
 * so it is unit-tested. Each result gets a score of about 0 to 1:
 *  - title (45%): the same words, ignoring "(feat. …)", "- Remastered 2011" and the like
 *  - artist (30%): one of the Spotify artists is the YouTube artist (or is in the title)
 *  - length (25%): within 2 s is perfect; more than ~40 s off is a different version
 *  - official audio (YouTube Music "song") gets a small bonus, music videos a tiny minus
 *    (they often have intros); live / cover / remix / slowed / karaoke versions lose
 *    points unless the Spotify title says that version too.
 */
object TrackMatcher {
    /** At or above this, with a clear lead, the match is used without asking. */
    const val SURE = 0.80f

    /** Below this, nothing counts as found (results are still offered to pick from). */
    const val FOUND = 0.40f

    private val versionWords = listOf(
        "live", "cover", "karaoke", "instrumental", "remix", "slowed", "sped up", "speed up", "reverb", "8d",
        "nightcore", "acoustic", "lofi", "lo-fi", "mashup", "extended", "piano version", "reaction", "teaser", "1 hour",
    )

    /** Spotify title extras that don't change the song: "- Remastered 2011", "- Radio Edit", "(feat. X)". */
    private val spotifyExtras = Regex(
        "\\s+-\\s+(.*(remaster|version|edit|mono|stereo|mix|from|bonus|single|deluxe|anniversary).*)$|" +
            "\\s*[(\\[](feat\\.?|ft\\.?|with)\\s[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val brackets = Regex("[(\\[][^)\\]]*[)\\]]")

    /** The words of a title, for comparing ("Don't Start Now (Official Audio)" → [dont, start, now]). */
    fun words(title: String): List<String> =
        normalizeName(title.replace(spotifyExtras, "").replace(brackets, " "))
            .replace("'", "").replace("’", "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    /** What to search YouTube for: "title main-artist", without "- Remastered" or "(feat.)" bits. */
    fun query(track: SpotifyTrack): String {
        val title = track.title.replace(spotifyExtras, "").trim().ifEmpty { track.title }
        return listOfNotNull(title, track.artists.firstOrNull()).joinToString(" ")
    }

    fun titleScore(spotify: String, youtube: String): Double {
        val a = words(spotify)
        val b = words(youtube)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val common = a.toSet() intersect b.toSet()
        // Every Spotify word is there (YouTube may add "Official Audio" etc.): nearly perfect.
        if (common.containsAll(a.toSet())) return max(0.85, 1.0 - 0.05 * (b.toSet().size - a.toSet().size))
        return 2.0 * common.size / (a.toSet().size + b.toSet().size)
    }

    fun artistScore(spotifyArtists: List<String>, youtubeArtist: String, rawTitle: String): Double {
        if (spotifyArtists.isEmpty()) return 0.5
        val who = looseName(youtubeArtist)
        val title = looseName(rawTitle)
        var best = 0.0
        spotifyArtists.forEachIndexed { index, name ->
            val key = looseName(name)
            if (key.isEmpty()) return@forEachIndexed
            val weight = if (index == 0) 1.0 else 0.85 // the main artist counts most
            val s = when {
                who == key -> 1.0
                who.isNotEmpty() && (who.contains(key) || key.contains(who)) -> 0.9
                // Named only in the title ("Song (Queen)") while someone else uploaded it: often a cover.
                title.contains(key) -> 0.6
                else -> 0.0
            }
            best = max(best, s * weight)
        }
        return best
    }

    fun durationScore(spotifyMs: Long, youtubeMs: Long): Double {
        if (spotifyMs <= 0 || youtubeMs <= 0) return 0.5
        val diff = abs(spotifyMs - youtubeMs) / 1000.0
        return when {
            diff <= 2 -> 1.0
            diff <= 5 -> 0.9
            diff <= 10 -> 0.7
            diff <= 20 -> 0.45
            diff <= 40 -> 0.2
            else -> 0.0
        }
    }

    fun score(track: SpotifyTrack, result: MatchResult): Float {
        val song = result.song
        val artist = artistScore(track.artists, song.artist, result.rawTitle)
        var s = 0.45 * titleScore(track.title, song.title) + 0.30 * artist + 0.25 * durationScore(track.durationMs, song.durationMs)
        // No sign of the right artist anywhere: a different song that happens to share words
        // ("Walrus Lullaby" for "Zzyzx Purple Walrus Lullaby"), not worth offering as a guess.
        if (track.artists.isNotEmpty() && artist == 0.0) s -= 0.15
        val raw = result.rawTitle.lowercase()
        val wanted = track.title.lowercase()
        // A different version (live, cover, remix…) that the Spotify song isn't.
        if (versionWords.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(raw) && !wanted.contains(it) }) s -= 0.3
        when {
            result.fromSongsSection -> s += 0.08
            raw.contains("official audio") -> s += 0.05
            raw.contains("official video") || raw.contains("music video") -> s -= 0.02
        }
        // Not cut off at 1: the official upload (a bit over 1) must still beat a perfect-looking cover.
        return s.coerceIn(0.0, 1.2).toFloat()
    }

    /** All results, best first, as candidates to keep. */
    fun rank(track: SpotifyTrack, results: List<MatchResult>): List<MatchCandidate> =
        results.distinctBy { it.song.id }
            .map { r ->
                MatchCandidate(
                    id = r.song.id, title = r.song.title, artist = r.song.artist, durationMs = r.song.durationMs,
                    artworkUrl = r.song.artworkUrl, score = score(track, r), official = r.fromSongsSection,
                )
            }
            .sortedByDescending { it.score }

    /**
     * Clear match, check needed, or nothing found. A "sure" score also needs a lead over
     * the next result, unless that next result is the same song (same title and artist).
     */
    fun decide(ranked: List<MatchCandidate>): MatchStatus {
        val best = ranked.firstOrNull() ?: return MatchStatus.NotFound
        if (best.score < FOUND) return MatchStatus.NotFound
        if (best.score < SURE) return MatchStatus.Uncertain
        val second = ranked.getOrNull(1) ?: return MatchStatus.Matched
        val sameSong = words(second.title) == words(best.title) && looseName(second.artist) == looseName(best.artist)
        return if (sameSong || best.score - second.score >= 0.05f) MatchStatus.Matched else MatchStatus.Uncertain
    }
}
