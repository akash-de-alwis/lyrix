package com.aura.music.data.reel

import android.content.Context
import com.aura.music.data.downloads.DownloadRepository
import com.aura.music.data.downloads.OkHttpRangeFetcher
import com.aura.music.data.downloads.RangeDownloader
import com.aura.music.data.downloads.YouTubeLinkSource
import com.aura.music.data.loudness.LoudnessRepository
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/** A song ready for the reel: a sound file on the phone plus its waveform and loudness. */
class ReelSong(
    val song: Song,
    val file: File,
    /** True when it's one of the owner's downloads (never deleted by the reel creator). */
    val isDownload: Boolean,
    val analysis: SongAnalysis,
) {
    val durationUs: Long get() = analysis.durationUs.takeIf { it > 0 } ?: song.durationMs * 1000L
}

/** The steps of getting a song ready, for the screen. */
sealed interface SongPrep {
    data class Fetching(val fraction: Float) : SongPrep
    data object Reading : SongPrep
}

class NoInternetForSongException : Exception("This song needs the internet")

/**
 * Gets a song's sound onto the phone for the reel creator:
 *  - a downloaded song: its file, as it is;
 *  - otherwise: YouTube's best audio stream (High quality, whatever the streaming setting;
 *    Opus or AAC, both decoded by the phone), fetched in 1 MB pieces with the same code as
 *    downloads into `cache/reels/music/`. Kept until the reel creator closes, so going back
 *    and forth between songs doesn't fetch again.
 * Then it's read once for the waveform and its loudness (if the normaliser doesn't know it yet).
 */
class ReelMusicRepository(
    context: Context,
    private val downloads: DownloadRepository,
    private val youtube: YouTubeClient,
    streamHttp: OkHttpClient,
    private val loudness: LoudnessRepository,
    private val isOnline: () -> Boolean,
) {
    private val dir = File(context.cacheDir, "reels/music")
    private val downloader = RangeDownloader(OkHttpRangeFetcher(streamHttp))

    suspend fun prepare(song: Song, onStep: (SongPrep) -> Unit): ReelSong = withContext(Dispatchers.IO) {
        val local = downloads.localFile(song.id)
        val file = local ?: fetch(song, onStep)
        onStep(SongPrep.Reading)
        val stop = { false }
        val analysis = SongAnalyzer.analyze(file, song.durationMs * 1000L, shouldStop = stop)
        // Prefer the value the normaliser already uses for this song (a file scan or a listen),
        // so the reel sounds as loud as the song does in the player.
        val known = loudness.book.known(song.id)?.lufs
        val result = if (known != null) SongAnalysis(analysis.peaks, analysis.durationUs, known) else analysis
        ReelSong(song, file, isDownload = local != null, analysis = result)
    }

    private suspend fun fetch(song: Song, onStep: (SongPrep) -> Unit): File {
        dir.mkdirs()
        dir.listFiles()?.firstOrNull { it.name.startsWith(safe(song.id) + ".") && !it.name.endsWith(".part") }?.let { return it }
        if (!isOnline()) throw NoInternetForSongException()
        onStep(SongPrep.Fetching(0f))
        val part = File(dir, safe(song.id) + ".part")
        val link = downloader.download(
            part = part,
            partItag = 0,
            links = YouTubeLinkSource(youtube, song.id, AudioQuality.High),
            shouldStop = { !currentCoroutineContext().isActive },
            onProgress = { bytes, total -> if (total > 0) onStep(SongPrep.Fetching(bytes.toFloat() / total)) },
        )
        val done = File(dir, safe(song.id) + "." + link.extension)
        if (!part.renameTo(done)) throw java.io.IOException("Could not keep the song file")
        return done
    }

    /** Deletes the fetched songs (never downloads). Called when the reel creator closes. */
    fun clearCache() {
        dir.deleteRecursively()
    }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
