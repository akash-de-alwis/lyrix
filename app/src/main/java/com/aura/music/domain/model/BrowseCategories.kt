package com.aura.music.domain.model

/**
 * Search's "Browse all" categories, in the order they appear (two per row).
 * To add, remove or rename one, change only this list: the tile, its colour,
 * its cover lookup and its page all come from here.
 */
object BrowseCategories {

    // A small set of distinct, slightly muted colours (white text stays readable on all of
    // them). Each category keeps its own colour, and side-by-side / stacked tiles never match.
    private const val DeepRed = 0xFFA4302F
    private const val Navy = 0xFF1F3A6B
    private const val Purple = 0xFF5D3B9C
    private const val Magenta = 0xFFA12A7E
    private const val Forest = 0xFF2B6B40
    private const val BurntOrange = 0xFFB9531F
    private const val SkyBlue = 0xFF2A76AD
    private const val Teal = 0xFF15706C
    private const val Plum = 0xFF6D2C5B
    private const val Olive = 0xFF6A6823
    private const val Slate = 0xFF4A5970
    private const val Brown = 0xFF7A4A2C

    val all: List<Genre> = listOf(
        Genre("sinhala-new", "Sinhala new", "new sinhala songs", DeepRed),
        Genre("sinhala-old", "Sinhala old hits", "sinhala old songs", Navy),
        Genre("baila", "Baila", "sinhala baila songs", BurntOrange),
        Genre("sinhala-rap", "Sinhala rap", "sinhala rap", Purple),
        Genre("pop", "Pop", "pop hits", Magenta),
        Genre("hiphop", "Hip-hop", "hip hop hits", Forest),
        Genre("rock", "Rock", "rock classics", Slate),
        Genre("chill", "Chill", "chill songs", Teal),
        Genre("love", "Love songs", "love songs", Plum),
        Genre("workout", "Workout", "workout songs", Olive),
        Genre("bollywood", "Bollywood", "bollywood hits", SkyBlue),
        Genre("tamil", "Tamil hits", "tamil hits", Brown),
        Genre("kpop", "K-pop", "k-pop hits", Magenta),
        Genre("party", "Party", "party songs", Navy),
        Genre("focus", "Focus", "lofi focus music", Teal),
        Genre("sleep", "Sleep", "sleep music", Purple),
        Genre("acoustic", "Acoustic", "acoustic songs", BurntOrange),
        Genre("dance", "Dance", "dance hits", Forest),
    )

    fun byId(id: String): Genre? = all.firstOrNull { it.id == id }

    /**
     * The tiles with the owner's interests first: the genres they chose, then the ones that go
     * with their languages, then the rest in the usual order. (Listening never reorders the tiles,
     * so this order stays until the interests change.) A tile moves down a place when it would
     * otherwise touch one of the same colour.
     */
    fun orderedFor(languages: List<String>, genres: List<String>): List<Genre> {
        val first = (genres + languages.flatMap { MusicLanguage.byId(it)?.categories.orEmpty() }).distinct().mapNotNull(::byId)
        if (first.isEmpty()) return all
        val out = ArrayList<Genre>()
        fun clashes(next: Genre): Boolean {
            val i = out.size
            return (i % 2 == 1 && out[i - 1].color == next.color) || (i >= 2 && out[i - 2].color == next.color)
        }
        // Takes the tiles in order, stepping back if it ever runs into a dead end.
        fun fill(left: List<Genre>): Boolean {
            if (left.isEmpty()) return true
            for (next in left) {
                if (clashes(next)) continue
                out += next
                if (fill(left - next)) return true
                out.removeAt(out.lastIndex)
            }
            return false
        }
        return if (fill((first + all).distinct())) out else all
    }
}
