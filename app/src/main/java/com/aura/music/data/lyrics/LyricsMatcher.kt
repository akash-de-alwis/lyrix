package com.aura.music.data.lyrics

import com.aura.music.data.youtube.TitleCleaner
import com.aura.music.domain.looseName
import com.aura.music.domain.model.LrcParser
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.Song
import com.aura.music.domain.primaryArtist
import kotlin.math.abs
import kotlin.math.roundToInt

/** One result from LRCLIB. */
data class LrcLibTrack(
    val trackName: String,
    val artistName: String,
    val durationSec: Double,
    val instrumental: Boolean,
    val plainLyrics: String?,
    val syncedLyrics: String?,
)

/** What we ask LRCLIB for: a tidied title and artist, and the length in whole seconds (0 = unknown). */
data class LyricsQuery(val title: String, val artist: String, val durationSec: Int)

/**
 * Decides which LRCLIB result belongs to a YouTube song.
 *
 * YouTube names are messy ("Song (Official Video)", "Artist - Topic"), so both
 * sides are simplified before comparing. Time-synced lyrics are only trusted
 * when the lengths agree within a few seconds: a music video with a long intro
 * would otherwise show every line too early. In that case the words are still
 * shown, just without the timing.
 */
object LyricsMatcher {
    /** Lengths may differ by this much and synced lyrics still line up. */
    const val SYNC_TOLERANCE_SEC = 3.0

    private val brackets = Regex("\\s*[(\\[【][^)\\]】]*[)\\]】]")
    private val featuring = Regex("\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$", RegexOption.IGNORE_CASE)
    private val remaster = Regex("\\s+-\\s+.*\\b(remaster(ed)?|version|edit|live|mono|stereo)\\b.*$", RegexOption.IGNORE_CASE)
    private val artistSplit = Regex("\\s*(,|&|/|•|·|;|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bx\\b|\\band\\b|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE)

    fun queryFor(song: Song, durationMs: Long): LyricsQuery {
        val artist = primaryArtist(TitleCleaner.cleanArtist(song.artist))
        var title = song.title.split(" | ", "｜").firstOrNull { it.isNotBlank() }?.trim() ?: song.title
        // "Artist - Song" left in a video title.
        val dash = Regex("\\s+[-–—]\\s+").find(title)
        if (dash != null && sameArtist(title.substring(0, dash.range.first), artist)) {
            title = title.substring(dash.range.last + 1)
        }
        title = title.replace(brackets, "").replace(remaster, "").replace(featuring, "")
            .replace(Regex("\\s+"), " ").trim()
            .ifBlank { song.title.trim() }
        val ms = durationMs.takeIf { it > 0 } ?: song.durationMs
        return LyricsQuery(title, artist, (ms / 1000.0).roundToInt())
    }

    /** The best result for [query], turned into [Lyrics], or null if none is a real match. */
    fun choose(query: LyricsQuery, candidates: List<LrcLibTrack>): Lyrics? {
        var best: Lyrics? = null
        var bestScore = Int.MIN_VALUE
        val wantTitle = simplify(query.title)
        for (c in candidates) {
            val title = simplify(c.trackName)
            if (title.isEmpty() || wantTitle.isEmpty()) continue
            val titleScore = when {
                title == wantTitle -> 30
                title.contains(wantTitle) || wantTitle.contains(title) -> 18
                else -> continue
            }
            val diff = if (query.durationSec > 0 && c.durationSec > 0) abs(c.durationSec - query.durationSec) else null
            val artistMatches = sameArtist(c.artistName, query.artist)
            // A different artist is only believable when the length matches almost exactly
            // (e.g. the artist's name is written in Sinhala on one side and in English on the other).
            if (!artistMatches && (diff == null || diff > 2.0)) continue
            val lyrics = toLyrics(c, syncOk = diff == null || diff <= SYNC_TOLERANCE_SEC) ?: continue
            val score = titleScore +
                (if (artistMatches) 20 else 0) +
                (if (lyrics.isSynced) 15 else 0) +
                (if (lyrics.instrumental) -5 else 0) -
                (diff?.coerceAtMost(30.0)?.roundToInt() ?: 5)
            if (score > bestScore) {
                bestScore = score
                best = lyrics
            }
        }
        return best
    }

    private fun toLyrics(c: LrcLibTrack, syncOk: Boolean): Lyrics? {
        val lines = if (syncOk) LrcParser.parse(c.syncedLyrics) else emptyList()
        val plain = c.plainLyrics?.takeIf { it.isNotBlank() }
            ?: LrcParser.parse(c.syncedLyrics).joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
        val lyrics = Lyrics(lines = lines, plain = plain, instrumental = c.instrumental && lines.isEmpty() && plain == null)
        return lyrics.takeUnless { it.isEmpty }
    }

    /** "Blinding Lights (Remastered)" → "blindinglights". Keeps Sinhala and other letters. */
    fun simplify(text: String): String = looseName(text.replace(brackets, "").replace(featuring, ""))

    /** True if any artist named in [a] is also named in [b] ("Chamath Sangeeth • Yohani" vs "Yohani"). */
    fun sameArtist(a: String, b: String): Boolean {
        val left = a.split(artistSplit).map(::looseName).filter { it.length >= 2 }
        val right = b.split(artistSplit).map(::looseName).filter { it.length >= 2 }
        return left.any { l -> right.any { r -> l == r || (minOf(l.length, r.length) >= 4 && (l.contains(r) || r.contains(l))) } }
    }
}
