package com.aura.music.domain.model

/**
 * The languages in "What do you listen to?".
 *
 * [query] is the song search that stands for the language, [categories] the Search tiles that
 * go with it, and [artists] well-known names for the artist step. (YouTube Music's artist search
 * can't be asked for "Spanish singers": it answers with channels called "Spanish Lessons".
 * So we start from names, and the search supplies each artist's channel and photo.)
 */
enum class MusicLanguage(val id: String, val label: String, val query: String, val categories: List<String>, val artists: List<String>) {
    Sinhala(
        "sinhala", "Sinhala", "sinhala hits", listOf("sinhala-new", "sinhala-old", "baila", "sinhala-rap"),
        listOf(
            "Bathiya & Santhush", "Yohani", "Chamara Weerasinghe", "Kasun Kalhara", "SANUKA", "Umariya Sinhawansa",
            "Milton Mallawarachchi", "Iraj", "Victor Rathnayake", "Centigradz", "Nanda Malini", "Damith Asanka", "Raveen Tharuka",
            "Rookantha Gunathilake", "W. D. Amaradeva",
        ),
    ),
    English(
        "english", "English", "english hits", listOf("pop", "hiphop", "rock"),
        listOf(
            "Taylor Swift", "The Weeknd", "Ed Sheeran", "Billie Eilish", "Dua Lipa", "Bruno Mars", "Adele", "Coldplay",
            "Ariana Grande", "Justin Bieber", "Rihanna", "Drake",
        ),
    ),
    Hindi(
        "hindi", "Hindi", "hindi hits", listOf("bollywood"),
        listOf(
            "Arijit Singh", "Shreya Ghoshal", "Atif Aslam", "Pritam", "Neha Kakkar", "Jubin Nautiyal", "Badshah", "Sonu Nigam",
            "Lata Mangeshkar", "Kishore Kumar", "Udit Narayan", "Alka Yagnik",
        ),
    ),
    Tamil(
        "tamil", "Tamil", "tamil hits", listOf("tamil"),
        listOf(
            "Anirudh Ravichander", "A. R. Rahman", "Sid Sriram", "Yuvan Shankar Raja", "Harris Jayaraj", "Ilaiyaraaja",
            "Hiphop Tamizha", "Dhanush", "G. V. Prakash Kumar", "Santhosh Narayanan", "S. P. Balasubrahmanyam", "Sai Abhyankkar",
        ),
    ),
    Korean(
        "korean", "Korean", "k-pop hits", listOf("kpop"),
        listOf("BTS", "BLACKPINK", "TWICE", "Stray Kids", "NewJeans", "IU", "SEVENTEEN", "aespa", "EXO", "LE SSERAFIM", "Jung Kook", "BIGBANG"),
    ),
    Spanish(
        "spanish", "Spanish", "reggaeton hits", emptyList(),
        listOf(
            "Bad Bunny", "Shakira", "KAROL G", "J Balvin", "ROSALÍA", "Maluma", "Daddy Yankee", "Enrique Iglesias",
            "Rauw Alejandro", "Peso Pluma", "Luis Fonsi", "Ozuna",
        ),
    ),
    Other(
        "other", "Other", "world music hits", emptyList(),
        listOf("Stromae", "YOASOBI", "Burna Boy", "Aya Nakamura", "Ado", "Måneskin", "Wizkid", "Anitta", "Rammstein", "Indila", "Tarkan", "Nancy Ajram"),
    ),
    ;

    /** Its songs, looked up the same way as a Search category. */
    val songs: Genre get() = Genre("language-$id", label, query)

    companion object {
        fun byId(id: String): MusicLanguage? = entries.firstOrNull { it.id == id }
    }
}

/** Which artists the setup suggests for the chosen languages and genres. */
object ArtistSuggestions {
    const val MAX = 30

    /** Well-known artists for each Search category (same reason as [MusicLanguage.artists]). */
    internal val byGenre: Map<String, List<String>> = mapOf(
        "sinhala-new" to listOf("Yohani", "SANUKA", "Raveen Tharuka", "Uvindu Ayshcharya", "Dinesh Gamage", "Centigradz"),
        "sinhala-old" to listOf("Milton Mallawarachchi", "Victor Rathnayake", "Nanda Malini", "W. D. Amaradeva", "Clarence Wijewardena", "H. R. Jothipala"),
        "baila" to listOf("Sunil Perera", "2FORTY2", "Desmond de Silva", "Anton Jones", "Rookantha Gunathilake"),
        "sinhala-rap" to listOf("Iraj", "SHAN PUTHA", "Kevin Smokio", "Lil Rome Praba", "Keefa", "Zany Inzane"),
        "pop" to listOf("Dua Lipa", "Taylor Swift", "Harry Styles", "Katy Perry", "Sabrina Carpenter", "Lady Gaga", "Olivia Rodrigo", "Shawn Mendes"),
        "hiphop" to listOf("Eminem", "Drake", "Kendrick Lamar", "Travis Scott", "Kanye West", "Post Malone", "Nicki Minaj", "50 Cent"),
        "rock" to listOf("Queen", "Linkin Park", "Imagine Dragons", "Nirvana", "AC/DC", "Arctic Monkeys", "Guns N' Roses", "Bon Jovi"),
        "chill" to listOf("Lana Del Rey", "Cigarettes After Sex", "Joji", "The Neighbourhood", "keshi", "Khalid"),
        "love" to listOf("Ed Sheeran", "John Legend", "Céline Dion", "Westlife", "Backstreet Boys", "Whitney Houston"),
        "workout" to listOf("Eminem", "David Guetta", "Survivor", "The Prodigy", "Skrillex", "Linkin Park"),
        "bollywood" to listOf("Arijit Singh", "Shreya Ghoshal", "Pritam", "Atif Aslam", "Badshah", "Vishal-Shekhar"),
        "tamil" to listOf("Anirudh Ravichander", "A. R. Rahman", "Sid Sriram", "Yuvan Shankar Raja", "Hiphop Tamizha", "Dhanush"),
        "kpop" to listOf("BTS", "BLACKPINK", "TWICE", "Stray Kids", "NewJeans", "aespa"),
        "party" to listOf("Pitbull", "Bruno Mars", "The Black Eyed Peas", "Flo Rida", "Rihanna", "LMFAO"),
        "focus" to listOf("Lofi Girl", "Nujabes", "Ludovico Einaudi", "Hans Zimmer", "Tycho", "Idealism"),
        "sleep" to listOf("Max Richter", "Brian Eno", "Ludovico Einaudi", "Yiruma", "Enya", "Sigur Rós"),
        "acoustic" to listOf("Jack Johnson", "James Arthur", "Passenger", "Jason Mraz", "Tracy Chapman", "Boyce Avenue"),
        "dance" to listOf("Calvin Harris", "Avicii", "David Guetta", "Marshmello", "Martin Garrix", "Alan Walker"),
    )

    /** The well-known artists of a Search category or of a language ([MusicLanguage.songs]). */
    fun forCategory(id: String): List<String> =
        byGenre[id] ?: MusicLanguage.entries.firstOrNull { it.songs.id == id }?.artists.orEmpty()

    /**
     * Names to suggest: one from each chosen language and genre in turn, so every choice shows up
     * near the top. Nothing chosen = Sinhala and English.
     */
    fun namesFor(languages: List<String>, genres: List<String>, max: Int = MAX): List<String> {
        val lists = languages.mapNotNull { MusicLanguage.byId(it)?.artists } + genres.mapNotNull { byGenre[it] }
        val from = lists.ifEmpty { listOf(MusicLanguage.Sinhala.artists, MusicLanguage.English.artists) }
        return (0 until from.maxOf { it.size }).flatMap { i -> from.mapNotNull { it.getOrNull(i) } }.distinct().take(max)
    }
}
