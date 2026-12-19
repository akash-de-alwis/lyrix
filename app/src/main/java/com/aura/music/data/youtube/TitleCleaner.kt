package com.aura.music.data.youtube

import com.aura.music.domain.normalizeName

/**
 * Turns messy YouTube video titles into clean song titles, e.g.
 *   "LISA - Tarantino (Official Music Video)"  by "LLOUD Official"  →  "Tarantino" by "LISA"
 *   "Magema Radha (මගේම රාධා) | Mage Prane | Imesh Sandeepa | Official Music Video"  →  "Magema Radha (මගේම රාධා)"
 * Only used for regular videos; YouTube Music "songs" already have clean names.
 */
object TitleCleaner {

    /** Words that mark a bracket or " | " part as video decoration, not part of the song's name. */
    private val decoration = Regex(
        "official|lyric|lyrics|audio|video|visuali[sz]er|\\bmv\\b|\\bhd\\b|\\b4k\\b|explicit|\\bclip\\b|music video|full song",
        RegexOption.IGNORE_CASE,
    )
    private val brackets = Regex("\\s*[(\\[【]([^)\\]】]*)[)\\]】]")
    private val trailingOfficial = Regex("\\s+[-–|]?\\s*official\\b.*$", RegexOption.IGNORE_CASE)
    private val moreArtists = Regex("\\s+and\\s+\\d+\\s+more$", RegexOption.IGNORE_CASE)

    /** "Imesh Sandeepa and 3 more" → "Imesh Sandeepa"; "Taylor Swift - Topic" → "Taylor Swift"; "TaylorSwiftVEVO" stays readable. */
    fun cleanArtist(uploader: String): String =
        uploader.replace(moreArtists, "").removeSuffix(" - Topic").replace(Regex("VEVO$"), "").trim()

    /** Returns the cleaned (title, artist). */
    fun clean(rawTitle: String, uploader: String): Pair<String, String> {
        var artist = cleanArtist(uploader)
        // "Song | Other info | Artist | Official Music Video" → the first part is the song.
        var title = rawTitle.split(" | ", "｜").firstOrNull { it.isNotBlank() }?.trim() ?: rawTitle
        // Drop "(Official Video)", "[Lyric Video]"… but keep "(මගේම රාධා)" or "(feat. X)".
        title = brackets.replace(title) { m -> if (decoration.containsMatchIn(m.groupValues[1])) "" else m.value }
        title = title.replace(trailingOfficial, "")

        val dash = Regex("\\s+[-–—]\\s+").find(title)
        if (dash != null) {
            val left = title.substring(0, dash.range.first).trim()
            val right = title.substring(dash.range.last + 1).trim()
            val who = normalizeName(artist)
            when {
                left.isEmpty() || right.isEmpty() -> Unit
                // "Artist - Song" (the left side may name more artists: "Lady Gaga, Bruno Mars - …")
                who.isNotEmpty() && (normalizeName(left).contains(who) || who.contains(normalizeName(left))) -> {
                    if (left.length > artist.length) artist = left
                    title = right
                }
                // "Song - Artist ft. Someone"
                who.isNotEmpty() && normalizeName(right).contains(who) -> title = left
                // Label upload, "Song (ගීතය) - Artist": a song's own-language name in brackets marks the title side.
                hasTranslatedName(left) && !hasTranslatedName(right) -> {
                    artist = right
                    title = left
                }
                // Uploaded by a record label: "Artist - Song"
                else -> {
                    artist = left
                    title = right
                }
            }
        }
        title = title.replace(Regex("\\s+"), " ").trim().trim('-', '–', '|', ' ')
        // "Uvindu Ayshcharya Ft. @DILUBeats": YouTube @handles read better without the @.
        artist = artist.replace(Regex("@(\\w)"), "$1")
        return (title.ifBlank { rawTitle.trim() }) to artist.ifBlank { uploader.trim() }
    }

    /** True for text like "GUZARISH (गुज़ारिश)": a bracket written in a non-Latin script. */
    private fun hasTranslatedName(text: String): Boolean =
        brackets.findAll(text).any { m -> m.groupValues[1].any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN } }
}
