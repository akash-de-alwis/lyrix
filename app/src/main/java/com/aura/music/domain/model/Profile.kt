package com.aura.music.domain.model

import com.aura.music.domain.looseName
import kotlinx.serialization.Serializable
import java.text.BreakIterator
import java.util.Locale

/** An artist the owner chose in the setup (or in Edit profile). */
@Serializable
data class PickedArtist(val name: String, val id: String? = null, val artworkUrl: String? = null) {
    /** Two picks with the same key are the same artist. */
    val key: String get() = id ?: looseName(name)
}

fun Artist.toPick() = PickedArtist(name, id, artworkUrl)

/**
 * Who uses this phone's LYRIX: a nickname, a photo and what they listen to. Saved only on the
 * phone (and in the backup file the owner makes by hand). Everything is optional.
 */
@Serializable
data class Profile(
    /** Empty = none set. */
    val nickname: String = "",
    /** File name inside the app's private "profile" folder, or null. A new photo gets a new name. */
    val photo: String? = null,
    /** [MusicLanguage] ids. */
    val languages: List<String> = emptyList(),
    /** [BrowseCategories] ids. */
    val genres: List<String> = emptyList(),
    val artists: List<PickedArtist> = emptyList(),
    /** When the languages, genres or artists were last chosen (see StarterSeeds for why it matters). */
    val chosenAt: Long = 0,
) {
    val hasInterests: Boolean get() = languages.isNotEmpty() || genres.isNotEmpty() || artists.isNotEmpty()

    fun sameInterests(other: Profile) =
        languages.toSet() == other.languages.toSet() && genres.toSet() == other.genres.toSet() &&
            artists.map { it.key }.toSet() == other.artists.map { it.key }.toSet()
}

/** The rules for nicknames. "Characters" are what a person sees: "කි" or a family emoji counts as one. */
object Nickname {
    const val MAX = 20

    /** A few emoji are many code units long; this only stops absurd pasted text. */
    private const val MAX_UNITS = 220

    /** What gets saved: one line, no spaces around it, at most [MAX] characters. Invisible text counts as empty. */
    fun clean(text: String): String {
        val tidy = limit(text.replace(Regex("\\s+"), " ").trim()).trim()
        return if (tidy.any(::isVisible)) tidy else ""
    }

    /** Cuts [text] to [MAX] characters, never through the middle of one. */
    fun limit(text: String): String {
        val ends = boundaries(text)
        val end = if (ends.size > MAX) ends[MAX - 1] else text.length
        return text.substring(0, if (end <= MAX_UNITS) end else ends.lastOrNull { it <= MAX_UNITS } ?: 0)
    }

    fun length(text: String): Int = boundaries(text).size

    /** The letter on the coloured avatar ("a" → "A", "නිමල්" → "නි"), or null with no nickname. */
    fun initial(nickname: String): String? {
        val name = clean(nickname)
        return if (name.isEmpty()) null else name.substring(0, boundaries(name).first()).uppercase(Locale.ROOT)
    }

    private fun isVisible(c: Char) = !c.isWhitespace() && c.category != CharCategory.FORMAT &&
        c.category != CharCategory.CONTROL && c.category != CharCategory.NON_SPACING_MARK

    /** Where each character ends. */
    private fun boundaries(text: String): List<Int> {
        val it = BreakIterator.getCharacterInstance(Locale.ROOT)
        it.setText(text)
        val ends = ArrayList<Int>()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            ends += end
            end = it.next()
        }
        return ends
    }
}
