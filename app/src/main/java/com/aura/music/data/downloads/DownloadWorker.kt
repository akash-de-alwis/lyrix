package com.aura.music.data.downloads

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aura.music.appGraph
import com.aura.music.data.local.DownloadDao
import com.aura.music.data.local.DownloadEntity
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.DownloadProblem
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.domain.model.ErrorKind
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Starts the background download job. WorkManager keeps it going when the app is
 * closed, re-runs it after the phone restarts, and waits for the right network.
 */
class DownloadScheduler(context: Context) {
    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }

    /**
     * Makes sure the job runs. [wifiOnly] = only on Wi-Fi. [replace] restarts it with
     * the new network rule (used when the Wi-Fi setting changes); the song being
     * downloaded is simply continued by the new job.
     */
    fun start(wifiOnly: Boolean, replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .addTag(WORK_NAME)
            .build()
        // APPEND: a job added while one is finishing runs right after it, so no song is left behind.
        workManager.enqueueUniqueWork(WORK_NAME, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun stop() {
        workManager.cancelUniqueWork(WORK_NAME)
    }

    private companion object {
        const val WORK_NAME = "downloads"
    }
}

/** The background job: downloads every waiting song, one after the other. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.appGraph
        return DownloadRunner(
            dao = graph.downloadDao,
            repository = graph.downloads,
            files = graph.downloadFiles,
            youtube = graph.youtube,
            streamHttp = graph.streamHttp,
            imageHttp = graph.http,
            network = graph.network,
            notifications = graph.downloadNotifications,
            quality = { graph.settings.currentBlocking().downloadQuality },
            limitBytes = { graph.settings.currentBlocking().downloadLimitBytes },
        ).run(
            attempt = runAttemptCount,
            showProgress = { info ->
                // Android may refuse to show it if the job started while the app was in the
                // background; the download still runs, just without the ongoing notification.
                try {
                    setForeground(info)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "No foreground notification: ${e.message}")
                }
            },
        )
    }

    private companion object {
        const val TAG = "AuraDownloads"
    }
}

/** What the job does, apart from WorkManager itself. */
class DownloadRunner(
    private val dao: DownloadDao,
    private val repository: DownloadRepository,
    private val files: DownloadFiles,
    private val youtube: YouTubeClient,
    private val streamHttp: OkHttpClient,
    private val imageHttp: OkHttpClient,
    private val network: NetworkMonitor,
    private val notifications: DownloadNotifications,
    private val quality: () -> AudioQuality,
    private val limitBytes: () -> Long,
) {
    private val downloader = RangeDownloader(OkHttpRangeFetcher(streamHttp))
    private var done = 0
    private var failed = 0
    private var lastNotified = 0L
    private var lastLive = 0L

    suspend fun run(attempt: Int, showProgress: suspend (androidx.work.ForegroundInfo) -> Unit): androidx.work.ListenableWorker.Result {
        repository.awaitReady()
        // Nothing waiting (e.g. a job added right as the last one finished): no notification.
        if (dao.countWaiting() == 0) return androidx.work.ListenableWorker.Result.success()
        notifications.clearFinished()
        showProgress(notifications.progress(1, dao.countWaiting().coerceAtLeast(1), 0f, null))
        while (true) {
            val item = dao.nextQueued() ?: break
            dao.setStatus(item.songId, DownloadStatus.Downloading.name)
            try {
                downloadOne(item, showProgress)
                done++
                // A short breather between songs: asking YouTube for many songs in a burst
                // makes it ask "are you a robot?" (seen after ~16 songs in 20 seconds).
                if (dao.countWaiting() > 0) delay(PAUSE_BETWEEN_SONGS_MS)
            } catch (e: CancellationException) {
                // Android stopped the job (Wi-Fi lost, setting changed…). Put the song back in
                // line; what's downloaded so far is kept, and the next run continues it.
                withContext(NonCancellable) { backInLine(item.songId) }
                throw e
            } catch (e: DownloadStoppedException) {
                // Paused or cancelled by the owner; a cancelled song's leftovers are removed.
                if (dao.status(item.songId) == null) files.deleteSong(item.songId, null)
            } catch (e: Exception) {
                Log.w(TAG, "${item.songId} failed: $e")
                val problem = problemOf(e)
                val temporary = problem == DownloadProblem.NoInternet || problem == DownloadProblem.BlockedByYouTube
                if (temporary && attempt < MAX_RETRIES) {
                    // Connection trouble, or YouTube asking us to slow down: put the song back in
                    // line and try again later (20 s, 40 s, 80 s…; WorkManager also waits for the network).
                    backInLine(item.songId)
                    repository.clearLive(item.songId)
                    return androidx.work.ListenableWorker.Result.retry()
                }
                if (dao.status(item.songId) != null) {
                    dao.setStatus(item.songId, DownloadStatus.Failed.name, problem.name)
                    failed++
                }
                // A full phone fails every song the same way: no point trying the rest now.
                if (problem == DownloadProblem.NoSpace) failRemaining(DownloadProblem.NoSpace)
            } finally {
                repository.clearLive(item.songId)
            }
        }
        notifications.finished(done, failed)
        return androidx.work.ListenableWorker.Result.success()
    }

    private suspend fun backInLine(songId: String) {
        if (dao.status(songId) == DownloadStatus.Downloading.name) dao.setStatus(songId, DownloadStatus.Queued.name)
    }

    private suspend fun failRemaining(problem: DownloadProblem) {
        while (true) {
            val next = dao.nextQueued() ?: return
            dao.setStatus(next.songId, DownloadStatus.Failed.name, problem.name)
            failed++
        }
    }

    private suspend fun downloadOne(item: DownloadEntity, showProgress: suspend (androidx.work.ForegroundInfo) -> Unit) {
        val songId = item.songId
        val quality = quality()
        // Quick check before asking YouTube: don't even start when the phone is full.
        val estimate = DownloadSpace.estimate(item.durationMs, ESTIMATE_BITRATE)
        if (!DownloadSpace.fitsOnPhone(estimate, files.usableSpace())) throw NoSpaceException()

        // A half-finished file is continued with the stream (and quality) it started with.
        val partItag = if (files.part(songId).length() > 0) item.itag else 0
        val startedQuality = AudioQuality.entries.firstOrNull { it.name == item.quality } ?: quality
        val link = withContext(Dispatchers.IO) {
            downloader.download(
                part = files.part(songId),
                partItag = partItag,
                links = YouTubeLinkSource(youtube, songId, if (partItag != 0) startedQuality else quality),
                beforeStart = { link, remaining ->
                    if (!DownloadSpace.fitsOnPhone(remaining, files.usableSpace())) throw NoSpaceException()
                    if (!DownloadSpace.fitsUnderLimit(dao.completedBytes(), link.totalBytes, limitBytes())) throw LimitReachedException()
                    // Remember which stream this is, so an interrupted download can continue.
                    val usedQuality = if (partItag != 0 && link.itag == partItag) startedQuality else quality
                    val from = link.totalBytes - remaining
                    Log.i(TAG, "$songId: itag ${link.itag} ${link.bitrate / 1000} kbps, starting at byte $from of ${link.totalBytes}")
                    dao.progress(songId, from, link.totalBytes, link.itag, usedQuality.name)
                },
                shouldStop = {
                    val status = dao.status(songId)
                    status == null || status == DownloadStatus.Paused.name
                },
                onProgress = { bytes, total ->
                    val now = SystemClock.elapsedRealtime()
                    // The screens' progress rings: a few updates a second is smooth enough.
                    if (now - lastLive > LIVE_EVERY_MS || bytes == total) {
                        lastLive = now
                        repository.setLive(songId, bytes)
                    }
                    if (now - lastNotified > NOTIFY_EVERY_MS) {
                        lastNotified = now
                        notify(item.title, if (total > 0) bytes.toFloat() / total else 0f, showProgress)
                    }
                },
                onPiece = { bytes, link -> dao.progress(songId, bytes, link.totalBytes, link.itag, dao.get(songId)?.quality ?: quality.name) },
            )
        }

        // The whole file is here: give it its real name, save the cover, and mark it done.
        val fileName = files.audioName(songId, link.extension)
        val target = files.audio(fileName)
        target.delete()
        if (!files.part(songId).renameTo(target)) throw IOException("Could not save the file")
        val art = saveArtwork(songId, item.artworkUrl)
        if (dao.status(songId) == null) {
            // Cancelled in the very last moment.
            files.deleteSong(songId, fileName)
            throw DownloadStoppedException()
        }
        dao.complete(songId, fileName, art, target.length(), System.currentTimeMillis())
    }

    private suspend fun notify(title: String, songFraction: Float, showProgress: suspend (androidx.work.ForegroundInfo) -> Unit) {
        val waiting = dao.countWaiting() // includes this song
        val count = done + failed + waiting
        val fraction = (done + failed + songFraction) / count.coerceAtLeast(1)
        showProgress(notifications.progress(done + failed + 1, count, fraction, title))
    }

    /** Saves the cover next to the song, so it shows with no internet. Never fails the download. */
    private suspend fun saveArtwork(songId: String, url: String?): String? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        val file = files.art(songId)
        if (file.exists() && file.length() > 0) return@withContext file.absolutePath
        // Wide "hq720" video covers don't exist for some older videos; the smaller one always does.
        val tries = listOfNotNull(url, url.replace("/hq720.jpg", "/mqdefault.jpg").takeIf { it != url })
        for (candidate in tries) {
            val ok = runCatching {
                imageHttp.newCall(Request.Builder().url(candidate).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use false
                    file.parentFile?.mkdirs()
                    file.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    file.length() > 0
                }
            }.getOrDefault(false)
            if (ok) return@withContext file.absolutePath
            file.delete()
        }
        null
    }

    private fun problemOf(e: Exception): DownloadProblem = when {
        e is NoSpaceException || DownloadSpace.isDiskFull(e) -> DownloadProblem.NoSpace
        e is LimitReachedException -> DownloadProblem.LimitReached
        e is HttpStatusException && e.code == 403 -> DownloadProblem.ExtractorFailed
        else -> {
            val kind = classifyError(e, network.isOnline())
            // A plain read error with the internet up is most likely a dropped connection.
            if (kind == ErrorKind.Unknown && e is IOException && e !is HttpStatusException) DownloadProblem.NoInternet else DownloadProblem.from(kind)
        }
    }

    private companion object {
        const val TAG = "AuraDownloads"
        const val NOTIFY_EVERY_MS = 700L
        const val LIVE_EVERY_MS = 120L
        const val ESTIMATE_BITRATE = 160_000

        /** After this many tries (bad connection / YouTube blocking), the song is marked failed (with a Retry button). */
        const val MAX_RETRIES = 6
        const val PAUSE_BETWEEN_SONGS_MS = 1_500L
    }
}

class NoSpaceException : IOException("Not enough free space")
class LimitReachedException : IOException("Download storage limit reached")
