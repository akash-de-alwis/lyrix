package com.aura.music.data.artist

import com.aura.music.domain.looseName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A short Wikipedia summary of an artist. */
data class ArtistBio(val title: String, val summary: String, val pageUrl: String)

/**
 * Reads short artist summaries from English Wikipedia (free, no key):
 *  1. search for "<name> musician" and keep a page titled exactly the name, or the
 *     name with a music note in brackets ("Drake (musician)", "Queen (band)");
 *  2. read that page's summary, and only keep it if Wikipedia describes it as a
 *     singer / band / rapper…, so we never show some other person with the same name.
 */
class WikipediaClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://en.wikipedia.org",
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The artist's summary, or null if Wikipedia has no page clearly about them.
     * One request per spelling: the search and the pages' first paragraphs come back together.
     */
    suspend fun bioFor(artistName: String): ArtistBio? {
        for (query in searchSpellings(artistName)) {
            val url = "$baseUrl/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "query")
                .addQueryParameter("format", "json")
                .addQueryParameter("formatversion", "2")
                .addQueryParameter("redirects", "1")
                .addQueryParameter("generator", "search")
                .addQueryParameter("gsrsearch", "$query musician")
                .addQueryParameter("gsrlimit", "6")
                .addQueryParameter("prop", "description|extracts|pageprops")
                .addQueryParameter("ppprop", "disambiguation")
                .addQueryParameter("exintro", "1")
                .addQueryParameter("explaintext", "1")
                .addQueryParameter("exsentences", "4")
                .build()
            val body = fetch(url) ?: continue
            val pages = ((json.parseToJsonElement(body) as? JsonObject)?.get("query") as? JsonObject)?.get("pages") as? JsonArray
                ?: continue
            val byTitle = pages.mapNotNull { it as? JsonObject }
                .sortedBy { it["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE }
                .associateBy { it["title"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            val title = pickTitle(artistName, byTitle.keys.toList()) ?: continue
            return pageToBio(byTitle.getValue(title))
        }
        return null
    }

    private fun pageToBio(page: JsonObject): ArtistBio? {
        fun text(key: String) = page[key]?.jsonPrimitive?.contentOrNull
        if ((page["pageprops"] as? JsonObject)?.containsKey("disambiguation") == true) return null
        val title = text("title").orEmpty()
        val description = text("description").orEmpty()
        val extract = tidy(text("extract").orEmpty())
        if (title.isEmpty() || extract.isEmpty() || !looksLikeMusician(description, extract)) return null
        return ArtistBio(title = title, summary = extract, pageUrl = "$baseUrl/wiki/" + title.replace(' ', '_'))
    }

    private suspend fun fetch(url: HttpUrl): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            // Wikipedia asks apps to name themselves. Just the app, nothing about the owner.
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("Wikipedia answered ${response.code}")
                else -> response.body.string()
            }
        }
    }

    companion object {
        private val USER_AGENT = com.aura.music.util.AppIdentity.USER_AGENT

        private val MusicWords = Regex(
            "\\b(singer|songwriter|musician|rapper|band|duo|trio|group|vocalist|composer|dj|producer|guitarist|pianist|" +
                "music|musical|hip hop|boy band|girl group|orchestra|choir|lyricist)\\b",
            RegexOption.IGNORE_CASE,
        )

        /** Bracket notes on a page title that mean "the music act of this name". */
        private val MusicNote = Regex(
            "\\((singer|musician|rapper|band|group|duo|artist|entertainer|songwriter|DJ|producer|record producer|" +
                "[A-Za-z ]*(singer|musician|rapper|band|group|duo))\\)$",
            RegexOption.IGNORE_CASE,
        )

        /** A bracket holding pronunciation, other-language spellings or birth details. */
        private val ClutterBracket = Regex("""\s*\(([^()]*)\)""")
        private val ClutterHints = Regex("""[;:\[]|\bborn\b|\bpronounced\b|/""", RegexOption.IGNORE_CASE)

        /**
         * Removes the brackets that make a summary hard to read out loud:
         * "Dua Lipa (DOO-ə LEE-pə; Albanian: […]; born 22 August 1995) is…" → "Dua Lipa is…".
         * Plain notes like "(BnS)" stay.
         */
        fun tidy(extract: String): String =
            ClutterBracket.replace(extract.trim()) { m -> if (ClutterHints.containsMatchIn(m.groupValues[1])) "" else m.value }
                .replace(Regex(""" {2,}"""), " ")
                .replace(" ,", ",")
                .trim()

        /** "Bathiya N Santhush" is also searched as "Bathiya and Santhush" (how Wikipedia names duos). */
        fun searchSpellings(artistName: String): List<String> =
            listOf(artistName, artistName.replace(Regex("""\s+(n|&|\+)\s+""", RegexOption.IGNORE_CASE), " and ")).distinct()

        /** Wikipedia's page title for [artistName] among [titles], or null if none is clearly them. */
        fun pickTitle(artistName: String, titles: List<String>): String? {
            val wanted = looseName(artistName)
            if (wanted.isEmpty()) return null
            return titles.firstOrNull { looseName(it) == wanted }
                ?: titles.firstOrNull { title ->
                    val bare = title.substringBefore(" (").trim()
                    MusicNote.containsMatchIn(title) && looseName(bare) == wanted
                }
        }

        /** True when the summary describes a musician or music act. */
        fun looksLikeMusician(description: String, extract: String): Boolean =
            MusicWords.containsMatchIn(description) || MusicWords.containsMatchIn(extract.take(300))
    }
}
