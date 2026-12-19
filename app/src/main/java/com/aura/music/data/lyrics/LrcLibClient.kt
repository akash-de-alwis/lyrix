package com.aura.music.data.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Talks to LRCLIB (lrclib.net), a free lyrics database that needs no key.
 *  - /api/get    : one exact match by title, artist and length (404 if none)
 *  - /api/search : up to 20 results for looser matching
 */
class LrcLibClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://lrclib.net",
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The exact match, or null if LRCLIB has no song with this title, artist and length. */
    suspend fun get(query: LyricsQuery): LrcLibTrack? {
        val url = "$baseUrl/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", query.title)
            .addQueryParameter("artist_name", query.artist)
            .apply { if (query.durationSec > 0) addQueryParameter("duration", query.durationSec.toString()) }
            .build()
        val body = fetch(url) ?: return null
        return (json.parseToJsonElement(body) as? JsonObject)?.toTrack()
    }

    /** Search by title + artist. */
    suspend fun search(title: String, artist: String): List<LrcLibTrack> =
        search("$baseUrl/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build())

    /** Free-text search ("title artist"). */
    suspend fun search(text: String): List<LrcLibTrack> =
        search("$baseUrl/api/search".toHttpUrl().newBuilder().addQueryParameter("q", text).build())

    private suspend fun search(url: HttpUrl): List<LrcLibTrack> {
        val body = fetch(url) ?: return emptyList()
        val array = json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonObject)?.toTrack() }
    }

    /** The response text, or null for "not found". Network problems and server errors throw. */
    private suspend fun fetch(url: HttpUrl): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            // LRCLIB asks apps to name themselves. Just the app, nothing about the owner.
            .header("User-Agent", USER_AGENT)
            .header("Lrclib-Client", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("LRCLIB answered ${response.code}")
                else -> response.body.string()
            }
        }
    }

    private fun JsonObject.toTrack(): LrcLibTrack? {
        val title = string("trackName") ?: string("name") ?: return null
        return LrcLibTrack(
            trackName = title,
            artistName = string("artistName").orEmpty(),
            durationSec = (this["duration"])?.primitiveDouble() ?: 0.0,
            instrumental = this["instrumental"]?.jsonPrimitiveOrNull()?.booleanOrNull ?: false,
            plainLyrics = string("plainLyrics"),
            syncedLyrics = string("syncedLyrics"),
        )
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitiveOrNull()?.contentOrNull
    private fun JsonElement.primitiveDouble(): Double? = jsonPrimitiveOrNull()?.doubleOrNull
    private fun JsonElement.jsonPrimitiveOrNull() = runCatching { jsonPrimitive }.getOrNull()

    private companion object {
        val USER_AGENT = com.aura.music.util.AppIdentity.USER_AGENT
    }
}
