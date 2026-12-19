package com.aura.music.data.artist

import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.ArtistAbout
import com.aura.music.domain.primaryArtist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * "About the artist" for the full player: the YouTube Music profile (picture,
 * subscribers) plus a short Wikipedia summary when there is one. Results (also
 * "nothing found") are kept in memory, so going back to an artist is instant and
 * skipping through songs by the same artist asks only once.
 */
class ArtistAboutRepository(
    private val youtube: YouTubeClient,
    private val wikipedia: WikipediaClient,
) {
    /** The 60 most recent artists (oldest dropped first). */
    private val cache = object : LinkedHashMap<String, Result>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result>?) = size > 60
    }

    private class Result(val about: ArtistAbout?)

    /** True when [artist] was already looked up (so the answer is instant). */
    fun isKnown(artist: String): Boolean = synchronized(cache) { cache[primaryArtist(artist).trim()] != null }

    /** About the main artist of [artist] ("A feat. B" → A). Null if nothing useful was found. Throws on network problems. */
    suspend fun aboutArtistOf(artist: String): ArtistAbout? {
        val name = primaryArtist(artist).trim()
        if (name.isEmpty()) return null
        synchronized(cache) { cache[name] }?.let { return it.about }
        var wikiFailed = false
        val about = coroutineScope {
            val profile = async { youtube.artistProfile(name) }
            // Wikipedia is a bonus: if it fails, the card still shows the YouTube part.
            val bio = async {
                try {
                    wikipedia.bioFor(name)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    wikiFailed = true
                    null
                }
            }
            val p = profile.await()
            val b = bio.await()
            when {
                p == null && b == null -> null
                else -> ArtistAbout(
                    name = p?.artist?.name ?: name,
                    channelId = p?.artist?.id,
                    photoUrl = p?.artist?.artworkUrl,
                    subscribers = p?.subscribers,
                    bio = b?.summary,
                    bioUrl = b?.pageUrl,
                )
            }
        }
        // If Wikipedia was busy, don't remember this answer: the next song by this artist asks again.
        if (!wikiFailed) synchronized(cache) { cache[name] = Result(about) }
        return about
    }
}
