package com.aura.music.data.youtube

import com.aura.music.domain.model.Album
import com.aura.music.domain.model.Artist
import com.aura.music.domain.model.ArtistDetails
import com.aura.music.domain.model.ArtistProfile
import com.aura.music.domain.model.CollectionDetails
import com.aura.music.domain.model.OnlinePlaylist
import com.aura.music.domain.model.Song
import com.aura.music.domain.looseName
import com.aura.music.domain.normalizeName
import com.aura.music.domain.primaryArtist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeChannelLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubePlaylistLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeStreamLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import com.aura.music.domain.model.AudioQuality
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Everything that talks to YouTube, through NewPipeExtractor. All calls are slow
 * network work, so they always run on a background thread.
 */
class YouTubeClient(downloader: OkHttpDownloader, private val countryCode: String) {

    init {
        // NewPipe is set up once for the whole app. The country makes results
        // (e.g. Sinhala songs) match what YouTube shows people in that country.
        NewPipe.init(downloader, Localization.DEFAULT, ContentCountry(countryCode))
    }

    private val youtube get() = ServiceList.YouTube

    // ------------------------------------------------------------------ search

    /**
     * Searches YouTube Music's "Songs" section, which gives clean tracks with the
     * real artist name. Many Sinhala songs only exist as normal YouTube videos, so
     * if Songs finds too little we top up with YouTube Music's "Videos" section.
     */
    suspend fun searchSongs(query: String): List<Song> = withContext(Dispatchers.IO) {
        val songs = searchStreams(query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS).mapNotNull { it.toSong() }
        if (songs.size >= MIN_SONG_RESULTS) return@withContext songs.distinctBy { it.id }

        val videos = runCatching { searchStreams(query, YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS).mapNotNull { it.toSong() } }
            .getOrElse { if (songs.isEmpty()) throw it else emptyList() }
        (songs + videos).distinctBy { it.id }
    }

    suspend fun searchArtists(query: String): List<Artist> = withContext(Dispatchers.IO) {
        search(query, YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS).filterIsInstance<ChannelInfoItem>().mapNotNull { it.toArtist() }
            .distinctBy { it.id }
    }

    suspend fun searchAlbums(query: String): List<Album> = withContext(Dispatchers.IO) {
        search(query, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS).filterIsInstance<PlaylistInfoItem>().mapNotNull { it.toAlbum() }
            .distinctBy { it.id }
    }

    suspend fun searchPlaylists(query: String): List<OnlinePlaylist> = withContext(Dispatchers.IO) {
        search(query, YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS).filterIsInstance<PlaylistInfoItem>().mapNotNull { item ->
            val id = playlistId(item.url) ?: return@mapNotNull null
            OnlinePlaylist(id, item.name, TitleCleaner.cleanArtist(item.uploaderName.orEmpty()), bestArtwork(item.thumbnails))
        }.distinctBy { it.id }
    }

    /** YouTube's own "what you might be typing" list. */
    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        youtube.suggestionExtractor.suggestionList(query).filter { it.isNotBlank() }.distinct()
    }

    private fun search(query: String, filter: String): List<InfoItem> {
        val handler = youtube.searchQHFactory.fromQuery(query, listOf(filter), "")
        val info = SearchInfo.getInfo(youtube, handler)
        // NewPipe collects per-item problems instead of failing. If nothing at all
        // came back and there were problems, report the first one.
        if (info.relatedItems.isEmpty() && info.errors.isNotEmpty()) throw info.errors.first()
        return info.relatedItems
    }

    private fun searchStreams(query: String, filter: String): List<StreamInfoItem> =
        search(query, filter).filterIsInstance<StreamInfoItem>()

    /** A search done as if from [country] (e.g. "US" for English new releases), in English. */
    private fun searchStreamsIn(country: String, query: String, filter: String): List<StreamInfoItem> {
        val handler = youtube.searchQHFactory.fromQuery(query, listOf(filter), "")
        val extractor = youtube.getSearchExtractor(handler)
        extractor.forceContentCountry(ContentCountry(country))
        extractor.forceLocalization(Localization("en", country))
        extractor.fetchPage()
        val info = SearchInfo.getInfo(extractor)
        if (info.relatedItems.isEmpty() && info.errors.isNotEmpty()) throw info.errors.first()
        return info.relatedItems.filterIsInstance<StreamInfoItem>()
    }

    // ------------------------------------------------------------ artist pages

    /**
     * An artist's page. YouTube Music artist channels ("… - Topic") have no
     * tabs NewPipe can read, so the page is built from three searches instead:
     * the artist itself (picture), their songs and their albums, each filtered
     * to items that really are by this artist.
     */
    suspend fun artist(name: String, artistId: String?): ArtistDetails = withContext(Dispatchers.IO) {
        coroutineScope {
            val found = async { runCatching { pickArtist(name, artistId, searchArtists(name)) }.getOrNull() }
            val songs = async { searchStreams(name, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS) }
            val albums = async { runCatching { search(name, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS) }.getOrDefault(emptyList()) }

            val artist = found.await() ?: Artist(artistId, name)
            val channel = artist.id ?: artistId
            val wanted = looseName(artist.name)
            val asked = looseName(name)
            fun isTheirs(uploaderName: String?, uploaderUrl: String?): Boolean {
                if (channel != null && uploaderUrl != null && channelId(uploaderUrl) == channel) return true
                val who = looseName(TitleCleaner.cleanArtist(uploaderName.orEmpty()))
                val first = looseName(primaryArtist(uploaderName.orEmpty()))
                return who == wanted || first == wanted || who == asked || first == asked
            }
            val topSongs = songs.await()
                .filter { isTheirs(it.uploaderName, it.uploaderUrl) }
                .mapNotNull { it.toSong() }
                .distinctBy { it.id }
                .distinctBy { normalizeName(it.title) } // the same song uploaded twice
                .take(TOP_SONGS)
            val albumList = albums.await().filterIsInstance<PlaylistInfoItem>()
                .filter { isTheirs(it.uploaderName, it.uploaderUrl) }
                .mapNotNull { it.toAlbum() }
                .distinctBy { it.id }
            ArtistDetails(artist, topSongs, albumList)
        }
    }

    /** Songs by this artist, best known first (one search: what a Home mix grows from when the artist was only chosen, not played yet). */
    suspend fun songsBy(name: String, artistId: String?): List<Song> = withContext(Dispatchers.IO) {
        val who = looseName(name)
        searchStreams(name, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            .filter { item ->
                (artistId != null && item.uploaderUrl?.let(::channelId) == artistId) ||
                    looseName(TitleCleaner.cleanArtist(item.uploaderName.orEmpty())) == who || looseName(primaryArtist(item.uploaderName.orEmpty())) == who
            }
            .filter { FeedFilter.isSongLength(it.duration * 1000) && FeedFilter.looksLikeASong(it.name) }
            .mapNotNull { it.toSong() }
            .distinctBy { it.id }
            .distinctBy { normalizeName(it.title) }
            .take(TOP_SONGS)
    }

    /** The same artist by channel id, else an exact name match, else YouTube's best guess. */
    private fun pickArtist(name: String, artistId: String?, results: List<Artist>): Artist? =
        results.firstOrNull { artistId != null && it.id == artistId }
            ?: results.firstOrNull { looseName(it.name) == looseName(name) }
            ?: results.firstOrNull()

    /**
     * The artist's YouTube Music profile for the full player's "About the artist" card:
     * name, channel, picture and subscriber count (null if YouTube doesn't know them).
     */
    suspend fun artistProfile(name: String): ArtistProfile? = withContext(Dispatchers.IO) {
        val items = search(name, YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS).filterIsInstance<ChannelInfoItem>()
        val item = items.firstOrNull { looseName(it.name.removeSuffix(" - Topic")) == looseName(name) } ?: return@withContext null
        val artist = item.toArtist() ?: return@withContext null
        ArtistProfile(artist, item.subscriberCount.takeIf { it > 0 })
    }

    /** Finds an artist's picture and channel (used to decorate the Library's Artists list). */
    suspend fun findArtist(name: String): Artist? = withContext(Dispatchers.IO) {
        searchArtists(name).firstOrNull { looseName(it.name) == looseName(name) }
    }

    // ---------------------------------------------------- albums and playlists

    /** An album or someone's playlist, with its songs (first 100 for very long playlists). */
    suspend fun collection(id: String, artworkHint: String? = null): CollectionDetails = withContext(Dispatchers.IO) {
        val info = PlaylistInfo.getInfo(youtube, "https://music.youtube.com/playlist?list=$id")
        val isAlbum = id.startsWith(ALBUM_PREFIX)
        val cover = bestArtwork(info.thumbnails)?.takeUnless { "i.ytimg.com" in it && isAlbum && it.contains("/s_p/") }
        var songs = info.relatedItems.mapNotNull { it.toSong() }
        val owner = if (isAlbum) {
            // Album pages don't name the artist; it is whoever made most of its songs.
            songs.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        } else {
            TitleCleaner.cleanArtist(info.uploaderName.orEmpty())
        }
        // Album songs all share the album's cover (their own thumbnails are video frames).
        // [artworkHint] is the square cover from the search result that was tapped.
        val albumArt = if (isAlbum) artworkHint ?: cover ?: songs.firstNotNullOfOrNull { it.artworkUrl } else null
        if (albumArt != null) songs = songs.map { it.copy(artworkUrl = albumArt) }
        CollectionDetails(
            id = id,
            title = cleanAlbumTitle(info.name),
            subtitle = owner,
            artworkUrl = albumArt ?: artworkHint ?: cover ?: songs.firstNotNullOfOrNull { it.artworkUrl },
            songs = songs.distinctBy { it.id },
            isAlbum = isAlbum,
        )
    }

    /**
     * Which album a song is on. YouTube Music songs have an auto-generated
     * description ("Provided to YouTube by … / Song · Artist / <album> / ℗ …")
     * that names the album; we read that name, find that album by the same
     * artist, and check the song is really on it. Music videos have no album,
     * so they return null.
     */
    suspend fun findAlbumOf(song: Song): Album? = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(youtube, YOUTUBE_WATCH_URL + song.id)
        val albumName = albumNameFromDescription(info.description?.content.orEmpty()) ?: return@withContext null
        val artist = primaryArtist(song.artist)
        val who = looseName(artist)
        val wanted = normalizeName(albumName)
        // Exactly the same artist (not a tribute act or cover band whose name merely contains it).
        val matches = searchAlbums("$albumName $artist")
            .filter { looseName(primaryArtist(it.artist)) == who || looseName(it.artist) == looseName(song.artist) }
            .sortedByDescending { normalizeName(it.title) == wanted } // the exact name first
            .filter { normalizeName(it.title) == wanted || normalizeName(it.title).startsWith(wanted) }
            .take(MAX_ALBUM_CHECKS)
        val title = normalizeName(song.title)
        // The same song can have a different video id on each edition of an album,
        // so an album also counts if it has a song with exactly this title.
        matches.firstOrNull { album ->
            val tracks = runCatching {
                PlaylistInfo.getInfo(youtube, "https://music.youtube.com/playlist?list=${album.id}").relatedItems
            }.getOrDefault(emptyList())
            tracks.any { videoId(it.url) == song.id || normalizeName(it.name) == title }
        }
    }

    // ------------------------------------------------------------ radio (Phase 8)

    /**
     * Songs that go with [videoId], for autoplay, "Start radio" and the Home mixes.
     * First YouTube Music's own radio for the song (its "RDAMVM" mix: one quick request,
     * about 25 songs, works for Sinhala songs too). If that fails, the video page's
     * "related videos" list (slower, and needs more filtering). The song itself, live
     * streams, non-songs (nonstops, karaoke, 1-hour mixes…) and repeats are left out.
     */
    suspend fun radio(videoId: String): List<Song> = withContext(Dispatchers.IO) {
        val fromMix = runCatching {
            PlaylistInfo.getInfo(youtube, "https://music.youtube.com/watch?v=$videoId&list=$MUSIC_MIX_PREFIX$videoId")
                .relatedItems
        }
        val items = fromMix.getOrNull()?.takeIf { it.size >= MIN_RADIO }
            ?: runCatching { StreamInfo.getInfo(youtube, YOUTUBE_WATCH_URL + videoId).relatedItems.filterIsInstance<StreamInfoItem>() }
                .getOrElse { e -> fromMix.getOrNull() ?: throw (fromMix.exceptionOrNull() ?: e) }
        items.asSequence()
            .filter { it.streamType != StreamType.LIVE_STREAM && it.streamType != StreamType.AUDIO_LIVE_STREAM }
            .filter { FeedFilter.isSongLength(it.duration * 1000) && FeedFilter.looksLikeASong(it.name) }
            .mapNotNull { it.toCleanSong() }
            .filter { it.id != videoId }
            .distinctBy { it.id }
            .toList()
    }

    // ------------------------------------------------------- import (Phase 8)

    /**
     * Search results for matching a Spotify song, keeping the raw YouTube title and
     * whether it came from YouTube Music's "Songs" section (official audio uploads).
     * [videos] = search the music videos section instead (used as a second try).
     */
    suspend fun matchSearch(query: String, videos: Boolean): List<MatchResult> = withContext(Dispatchers.IO) {
        val filter = if (videos) YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS else YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
        searchStreams(query, filter).take(MAX_MATCH_RESULTS).mapNotNull { item ->
            val song = (if (videos) item.toCleanSong() else item.toSong()) ?: return@mapNotNull null
            MatchResult(song, rawTitle = item.name, fromSongsSection = !videos)
        }
    }

    // ------------------------------------------------------------------- Home

    /**
     * Trending music. NewPipe's "trending_music" chart first (for the phone's
     * country). YouTube's charts don't cover every country (Sri Lanka isn't
     * one) and sometimes return nothing, so then use YouTube Music's official
     * "Top 100 Songs Global" chart playlist instead.
     */
    suspend fun trending(): List<Song> = withContext(Dispatchers.IO) {
        val fromKiosk = runCatching {
            val extractor = youtube.kioskList.getExtractorById(TRENDING_MUSIC_KIOSK, null)
            extractor.fetchPage()
            KioskInfo.getInfo(extractor).relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toCleanSong() }
        }.getOrDefault(emptyList())
        if (fromKiosk.size >= MIN_SONG_RESULTS) return@withContext fromKiosk.distinctBy { it.id }.take(FEED_SIZE)

        PlaylistInfo.getInfo(youtube, "https://music.youtube.com/playlist?list=$TOP_100_GLOBAL")
            .relatedItems.mapNotNull { it.toCleanSong() }
            .filter { FeedFilter.isSongLength(it.durationMs) || it.durationMs == 0L }
            .distinctBy { it.id }
            .take(FEED_SIZE)
    }

    /**
     * New songs found by searching ([musicQueries] in YouTube Music "Songs",
     * [videoQueries] in normal YouTube videos, which carry upload dates), then
     * filtered to recent, song-length music and de-duplicated.
     */
    suspend fun newSongs(
        musicQueries: List<String>,
        videoQueries: List<String>,
        maxAgeDays: Int,
        englishOnly: Boolean,
        requireOfficial: Boolean,
        /** Search as if from this country (null = the phone's own). */
        country: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Song> = withContext(Dispatchers.IO) {
        coroutineScope {
            val music = musicQueries.map { q ->
                async {
                    runCatching { searchStreams(q, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS) }.getOrDefault(emptyList())
                        .filter { FeedFilter.isSongLength(it.duration * 1000) && FeedFilter.looksLikeASong(it.name) }
                        .filter { !englishOnly || FeedFilter.mostlyLatin(it.name) }
                        .mapNotNull { it.toSong() }
                }
            }
            val videos = videoQueries.map { q ->
                async {
                    runCatching {
                        if (country == null) searchStreams(q, YoutubeSearchQueryHandlerFactory.VIDEOS)
                        else searchStreamsIn(country, q, YoutubeSearchQueryHandlerFactory.VIDEOS)
                    }.getOrDefault(emptyList())
                        .mapNotNull { item ->
                            val song = item.toCleanSong() ?: return@mapNotNull null
                            val uploaded = runCatching { item.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() }.getOrNull()
                            val keep = FeedFilter.accept(
                                FeedCandidate(song, uploaded), item.name, nowMs, maxAgeDays,
                                keepUndated = false, englishOnly = englishOnly, requireOfficial = requireOfficial,
                            )
                            if (keep) song to (uploaded ?: 0L) else null
                        }
                        .sortedByDescending { it.second } // newest first
                        .map { it.first }
                }
            }
            val lists = videos.map { it.await() } + music.map { it.await() }
            if (lists.all { it.isEmpty() }) {
                // Nothing passed: try one plain search so a real network error is reported.
                searchStreams((musicQueries + videoQueries).first(), YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            }
            FeedFilter.mergeUnique(lists, FEED_SIZE)
        }
    }

    // ------------------------------------------------------------------ audio

    /**
     * Finds every audio stream of a video (the caller picks one by quality). Links
     * expire after a few hours, so this is called right before playing and the
     * result is only ever kept in memory.
     */
    suspend fun resolveStreams(videoId: String): ResolvedStreams = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(youtube, YOUTUBE_WATCH_URL + videoId)
        val candidates = AudioStreamPicker.fromNewPipe(info.audioStreams)
        if (AudioStreamPicker.pick(candidates) == null) throw NoPlayableAudioException(videoId)
        ResolvedStreams(videoId, candidates)
    }

    /** The audio link for a video at one quality. */
    suspend fun resolveAudio(videoId: String, quality: AudioQuality = AudioQuality.High): ResolvedAudio {
        val streams = resolveStreams(videoId)
        val best = AudioStreamPicker.pick(streams.candidates, quality) ?: throw NoPlayableAudioException(videoId)
        return ResolvedAudio(videoId = videoId, url = best.url, bitrate = best.bitrate, isOpus = best.isOpus)
    }

    // ------------------------------------------------------------- converting

    private fun StreamInfoItem.toSong(): Song? {
        if (streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM) return null
        val id = videoId(url) ?: return null
        return Song(
            id = id,
            title = name,
            artist = TitleCleaner.cleanArtist(uploaderName.orEmpty()),
            durationMs = if (duration > 0) duration * 1000 else 0,
            artworkUrl = videoArtwork(id, thumbnails),
        )
    }

    /** Like [toSong], but tidies a video's title ("Artist - Song (Official Video)" → "Song"). */
    private fun StreamInfoItem.toCleanSong(): Song? {
        val song = toSong() ?: return null
        val (title, artist) = TitleCleaner.clean(name, uploaderName.orEmpty())
        return song.copy(title = title, artist = artist)
    }

    private fun ChannelInfoItem.toArtist(): Artist? {
        val id = channelId(url) ?: return null
        return Artist(id = id, name = name.removeSuffix(" - Topic"), artworkUrl = bestArtwork(thumbnails))
    }

    private fun PlaylistInfoItem.toAlbum(): Album? {
        val id = playlistId(url) ?: return null
        return Album(id, cleanAlbumTitle(name), TitleCleaner.cleanArtist(uploaderName.orEmpty()), bestArtwork(thumbnails))
    }

    companion object {
        private const val MIN_SONG_RESULTS = 8
        private const val TOP_SONGS = 10
        private const val FEED_SIZE = 30
        private const val MAX_ALBUM_CHECKS = 3
        private const val ALBUM_PREFIX = "OLAK5uy_"
        private const val TRENDING_MUSIC_KIOSK = "trending_music"

        /** YouTube Music's "radio" for one song is the mix playlist "RDAMVM<video id>". */
        private const val MUSIC_MIX_PREFIX = "RDAMVM"
        private const val MIN_RADIO = 5
        private const val MAX_MATCH_RESULTS = 8

        /** YouTube Music's official "Top 100 Songs Global" chart. */
        const val TOP_100_GLOBAL = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i"
        private const val YOUTUBE_WATCH_URL = "https://www.youtube.com/watch?v="

        fun videoId(url: String): String? = runCatching { YoutubeStreamLinkHandlerFactory.getInstance().getId(url) }.getOrNull()
        fun channelId(url: String): String? =
            runCatching { YoutubeChannelLinkHandlerFactory.getInstance().getId(url) }.getOrNull()?.removePrefix("channel/")
        fun playlistId(url: String): String? = runCatching { YoutubePlaylistLinkHandlerFactory.getInstance().getId(url) }.getOrNull()

        /**
         * The album named in a YouTube Music song's auto-generated description:
         * the paragraph after "Song · Artist". Null if it isn't that kind of description.
         */
        fun albumNameFromDescription(description: String): String? {
            // The description comes as HTML: paragraphs are separated by two line breaks.
            val paragraphs = description.replace(Regex("<br\\s*/?>"), "\n")
                .split(Regex("\n\\s*\n"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val start = paragraphs.indexOfFirst { it.startsWith("Provided to YouTube by") }
            if (start < 0) return null
            val name = paragraphs.getOrNull(start + 2) ?: return null
            // Not the album if it is already the copyright / release-date part.
            if (name.startsWith("℗") || name.startsWith("©") || name.startsWith("Released on")) return null
            return decodeHtml(name).trim().takeIf { it.isNotEmpty() && '\n' !in it }
        }

        /** Turns the few HTML codes YouTube uses ("&amp;", "&#39;"…) back into characters. */
        private fun decodeHtml(text: String): String =
            text.replace(Regex("<[^>]+>"), "")
                .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: it.value }
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

        /** "Album • 1989" → "1989" (album pages put the type in front of the name). */
        fun cleanAlbumTitle(name: String): String =
            // YouTube puts a non-breaking space around the dot, which "\s" doesn't match.
            name.replace(Regex("^(Album|Single|EP)[\\s\\u00A0]*[•·\\-–—][\\s\\u00A0]*", RegexOption.IGNORE_CASE), "").trim()

        /** Picks the biggest thumbnail, and asks Google's image server for a sharper square one when possible. */
        fun bestArtwork(images: List<Image>): String? {
            val url = images.maxByOrNull { it.width * it.height }?.url ?: return null
            return upscaleArtwork(url)
        }

        /**
         * Cover for a video. YouTube Music covers are already square; video
         * thumbnails like "hqdefault" have black bars above and below, which
         * would show when cropped to a square, so ask for the bar-free wide "hq720" copy.
         */
        fun videoArtwork(videoId: String, images: List<Image>): String? {
            val best = bestArtwork(images) ?: return null
            val barred = Regex("/vi(_webp)?/[^/]+/(hq|sd|mq)?default\\.(jpg|webp)").containsMatchIn(best)
            return if ("i.ytimg.com" in best && barred) "https://i.ytimg.com/vi/$videoId/hq720.jpg" else best
        }

        /**
         * YouTube Music covers end in something like "=w120-h120-l90-rj"; changing the
         * numbers gets a larger copy of the same picture.
         */
        fun upscaleArtwork(url: String): String =
            if ("googleusercontent.com" in url || "ggpht.com" in url) {
                url.replace(Regex("=w\\d+-h\\d+.*$"), "=w544-h544-l90-rj")
            } else {
                url
            }
    }
}

/** One YouTube search result when matching an imported song. */
data class MatchResult(
    val song: Song,
    /** The title exactly as on YouTube ("Song (Official Audio)"…), to spot live/cover/remix versions. */
    val rawTitle: String,
    /** From YouTube Music's "Songs" section: the official audio upload of a release. */
    val fromSongsSection: Boolean,
)

/** All audio streams of one video, as found at [fetchedAtMs]. Never saved to disk. */
data class ResolvedStreams(
    val videoId: String,
    val candidates: List<AudioCandidate>,
    val fetchedAtMs: Long = System.currentTimeMillis(),
) {
    /** All links from one lookup expire together. */
    val expiresAtMs: Long = linkExpiry(candidates.firstOrNull()?.url.orEmpty(), fetchedAtMs)
}

/**
 * When a link stops working: YouTube writes it into the link ("expire=" in
 * seconds since 1970). If it is missing, assume three hours.
 */
fun linkExpiry(url: String, fetchedAtMs: Long): Long =
    Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
        ?: (fetchedAtMs + 3 * 60 * 60 * 1000L)

/** A playable audio link. Never saved to disk: it stops working after a few hours. */
data class ResolvedAudio(
    val videoId: String,
    val url: String,
    val bitrate: Int,
    val isOpus: Boolean,
    val fetchedAtMs: Long = System.currentTimeMillis(),
) {
    val expiresAtMs: Long = linkExpiry(url, fetchedAtMs)
}
