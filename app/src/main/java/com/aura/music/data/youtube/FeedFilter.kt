package com.aura.music.data.youtube

import com.aura.music.domain.model.Song
import com.aura.music.domain.normalizeName

/** A search result with the extra facts needed to decide if it belongs on Home. */
data class FeedCandidate(
    val song: Song,
    /** When it was uploaded (ms since 1970), or null if YouTube didn't say. */
    val uploadedAtMs: Long?,
)

/**
 * Rules for Home's "new songs" rows: keep real, recent single songs and drop
 * hour-long collections, nonstops, karaoke, teledrama clips and duplicates.
 */
object FeedFilter {
    private const val MIN_MS = 90_000L
    private const val MAX_MS = 8 * 60_000L
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private val notASong = Regex(
        "collection|non\\s?-?stop|mash\\s?-?up|jukebox|playlist|\\btop\\s?\\d+|\\bhits\\b|\\bmix\\b|\\bvol\\.?\\s?\\d|" +
            "full album|karaoke|reaction|teledrama|trailer|\\bep\\.?\\s?\\d+|episode|live stream|\\bpodcast|" +
            "8d audio|slowed|reverb|\\bsped up|ringtone|status video|whatsapp",
        RegexOption.IGNORE_CASE,
    )

    /** Titles that say which (other) language market the song is for. Used to keep "New releases" English. */
    private val otherLanguages = Regex(
        "punjabi|haryanvi|hindi|bollywood|tamil|telugu|bhojpuri|kannada|malayalam|marathi|sinhala|nepali|urdu|" +
            "\\btelenovela|k-?pop|arabic|turkish|spanish version",
        RegexOption.IGNORE_CASE,
    )

    fun isSongLength(durationMs: Long) = durationMs in MIN_MS..MAX_MS

    fun looksLikeASong(rawTitle: String) = !notASong.containsMatchIn(rawTitle)

    /**
     * @param maxAgeDays drop anything older than this (unknown dates are kept only if [keepUndated]).
     * @param englishOnly also drop titles in other scripts or marked for another language's market.
     */
    fun accept(
        candidate: FeedCandidate,
        rawTitle: String,
        nowMs: Long,
        maxAgeDays: Int,
        keepUndated: Boolean,
        englishOnly: Boolean = false,
        requireOfficial: Boolean = false,
    ): Boolean {
        if (!isSongLength(candidate.song.durationMs)) return false
        if (!looksLikeASong(rawTitle)) return false
        val uploaded = candidate.uploadedAtMs
        if (uploaded == null && !keepUndated) return false
        if (uploaded != null && nowMs - uploaded > maxAgeDays * DAY_MS) return false
        if (requireOfficial && !rawTitle.contains("official", ignoreCase = true)) return false
        if (englishOnly && (otherLanguages.containsMatchIn(rawTitle) || !mostlyLatin(rawTitle))) return false
        return true
    }

    /** True if at least 85% of the letters are A–Z style letters. */
    fun mostlyLatin(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return true
        val latin = letters.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        return latin >= letters.length * 0.85
    }

    /**
     * Mixes several result lists (taking one from each in turn) and removes
     * repeats: the same video, or the same song uploaded twice under a different video.
     */
    fun mergeUnique(lists: List<List<Song>>, limit: Int): List<Song> {
        val seenIds = HashSet<String>()
        val seenNames = HashSet<String>()
        val out = ArrayList<Song>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) {
            for (list in lists) {
                val song = list.getOrNull(i) ?: continue
                val name = normalizeName(song.title.substringBefore(" (")) + "|" + normalizeName(song.artist).take(12)
                if (seenIds.add(song.id) && seenNames.add(name)) out += song
                if (out.size >= limit) return out
            }
        }
        return out
    }
}
