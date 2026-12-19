package com.aura.music.data.importer

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aura.music.appGraph
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ImportJobEntity
import com.aura.music.data.local.ImportTrackEntity
import com.aura.music.data.local.PlaylistEntity
import com.aura.music.data.local.PlaylistTrackEntity
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.ImportItem
import com.aura.music.domain.model.ImportJob
import com.aura.music.domain.model.ImportStatus
import com.aura.music.domain.model.MatchCandidate
import com.aura.music.domain.model.MatchStatus
import com.aura.music.domain.model.SpotifyTrack
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

/** What happened to one picked file. */
sealed interface AddedFile {
    val fileName: String

    data class Added(override val fileName: String, val name: String, val songs: Int) : AddedFile
    data class Rejected(override val fileName: String, val reason: NotAPlaylistFileException.Reason) : AddedFile
}

/**
 * Importing Spotify playlists from Exportify CSV files.
 *
 * Picking files creates one "import" per playlist, saved in the database with all its
 * songs waiting. A background job ([ImportWorker]) then looks the songs up on YouTube one
 * at a time, gently, and stores the best results. When it's done the owner checks the
 * unsure ones and saves the playlist. Everything is in the database, so an import
 * survives the app being closed and simply continues.
 */
class ImportRepository(
    private val db: AuraDatabase,
    private val scheduler: ImportScheduler,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.imports()

    /** Why the lookups are waiting right now (no internet, YouTube asked us to slow down…), or null. */
    private val _waiting = MutableStateFlow<ErrorKind?>(null)
    val waiting: StateFlow<ErrorKind?> = _waiting.asStateFlow()

    internal fun setWaiting(kind: ErrorKind?) {
        _waiting.value = kind
    }

    fun jobs(): Flow<List<ImportJob>> = combine(dao.observeJobs(), dao.observeProgress()) { jobs, progress ->
        val byJob = progress.associateBy { it.jobId }
        jobs.map { it.toJob(byJob[it.id]?.done ?: 0, byJob[it.id]?.toCheck ?: 0) }
    }

    fun job(id: Long): Flow<ImportJob?> = jobs().map { all -> all.firstOrNull { it.id == id } }

    fun items(id: Long): Flow<List<ImportItem>> = dao.observeTracks(id).map { rows -> rows.map { it.toItem() } }

    /** Reads picked files ([fileName] to its text) and starts looking up their songs. */
    suspend fun addFiles(files: List<Pair<String, String>>): List<AddedFile> {
        val results = files.map { (fileName, text) ->
            try {
                val tracks = ExportifyCsv.parse(text)
                val name = ExportifyCsv.playlistName(fileName)
                val job = ImportJobEntity(name = name, fileName = fileName, total = tracks.size, status = ImportStatus.Matching.name, playlistId = null, createdAt = now())
                dao.createJob(job, tracks.mapIndexed { i, t -> t.toPendingRow(i) })
                AddedFile.Added(fileName, name, tracks.size)
            } catch (e: NotAPlaylistFileException) {
                AddedFile.Rejected(fileName, e.reason)
            }
        }
        if (results.any { it is AddedFile.Added }) scheduler.start()
        return results
    }

    /** The owner picked [candidateId] for one song (null = leave it out). */
    suspend fun choose(jobId: Long, position: Int, candidateId: String?) = dao.choose(jobId, position, candidateId)

    /** "Use best guesses": every unchecked song keeps its top result (songs with nothing close are left out). */
    suspend fun useBestGuesses(jobId: Long) = dao.acceptAllGuesses(jobId)

    suspend fun rename(jobId: Long, name: String) = dao.rename(jobId, name.trim())

    /** Looks up again the songs whose lookup failed (not the ones with no match). */
    suspend fun retryFailed(jobId: Long) {
        if (dao.retryFailed(jobId) > 0) {
            dao.setJobStatus(jobId, ImportStatus.Matching.name)
            scheduler.start()
        }
    }

    suspend fun delete(jobId: Long) = dao.deleteJob(jobId)

    /**
     * Saves the chosen songs, in the Spotify order, as a new playlist named [name].
     * A song that appears twice is kept once. Returns the playlist's id.
     */
    suspend fun save(jobId: Long, name: String): Long {
        val backup = db.backup()
        val songs = dao.tracks(jobId).mapNotNull { it.toItem().chosen }.distinctBy { it.id }
        val time = now()
        val playlistId = backup.insertPlaylist(PlaylistEntity(name = name.trim().ifEmpty { "Imported playlist" }, createdAt = time, updatedAt = time))
        backup.insertTracks(
            songs.mapIndexed { i, s -> PlaylistTrackEntity(playlistId, s.id, i, s.title, s.artist, s.durationMs, s.artworkUrl, time) },
        )
        dao.rename(jobId, name.trim())
        dao.markSaved(jobId, ImportStatus.Saved.name, playlistId)
        return playlistId
    }

    private fun ImportJobEntity.toJob(done: Int, toCheck: Int) = ImportJob(
        id = id, name = name, total = total, done = done, toCheck = toCheck,
        status = ImportStatus.entries.firstOrNull { it.name == status } ?: ImportStatus.Matching,
        playlistId = playlistId,
    )

    companion object {
        val json = Json { ignoreUnknownKeys = true }

        fun SpotifyTrack.toPendingRow(position: Int) = ImportTrackEntity(
            jobId = 0, position = position, title = title, artists = artists.joinToString("\n"), album = album,
            durationMs = durationMs, status = MatchStatus.Pending.name, candidates = null, chosenId = null,
            confidence = 0f, reviewed = false, tries = 0,
        )

        fun ImportTrackEntity.toItem() = ImportItem(
            position = position,
            track = toTrack(),
            status = MatchStatus.entries.firstOrNull { it.name == status } ?: MatchStatus.Pending,
            candidates = candidates?.let { runCatching { json.decodeFromString<List<MatchCandidate>>(it) }.getOrNull() }.orEmpty(),
            chosenId = chosenId,
            reviewed = reviewed,
            lookupFailed = status == MatchStatus.NotFound.name && candidates == null,
        )

        fun ImportTrackEntity.toTrack() = SpotifyTrack(title, artists.split('\n').filter { it.isNotBlank() }, album, durationMs)
    }
}

/** Starts the background lookup job (one at a time for all imports; waits for internet). */
class ImportScheduler(context: Context) {
    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }

    fun start() {
        val request = OneTimeWorkRequestBuilder<ImportWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "spotify-import"
    }
}

/** The background job: looks up every waiting song, one after the other. */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.appGraph
        return ImportRunner(graph.database, graph.imports, graph.youtube, graph.network, ImportNotifications(applicationContext))
            .run(attempt = runAttemptCount) { info ->
                try {
                    setForeground(info)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Started while the app was in the background: it still runs, just without the notification.
                    Log.w(TAG, "No foreground notification: ${e.message}")
                }
            }
    }

    private companion object {
        const val TAG = "AuraImport"
    }
}

/** What the job does, apart from WorkManager itself. */
class ImportRunner(
    private val db: AuraDatabase,
    private val repository: ImportRepository,
    private val youtube: YouTubeClient,
    private val network: NetworkMonitor,
    private val notifications: ImportNotifications,
) {
    private val dao = db.imports()

    suspend fun run(attempt: Int, showProgress: suspend (ForegroundInfo) -> Unit): ListenableWorker.Result {
        var looked = 0
        run {
            while (true) {
                val row = dao.nextPending() ?: break
                val job = dao.job(row.jobId)
                if (job == null) continue // deleted meanwhile (its songs went with it)
                val done = job.total - dao.countPendingIn(row.jobId)
                showProgress(notifications.progress(job.name, done, job.total))
                try {
                    match(row)
                    repository.setWaiting(null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val kind = classifyError(e, network.isOnline())
                    if (kind == ErrorKind.NoInternet || kind == ErrorKind.BlockedByYouTube) {
                        // Not this song's fault: wait (30 s, 1 min, 2 min…) and carry on from here.
                        Log.w(TAG, "Waiting (attempt $attempt): $kind")
                        repository.setWaiting(kind)
                        return ListenableWorker.Result.retry()
                    }
                    Log.w(TAG, "'${row.title}' failed: $e")
                    val tries = row.tries + 1
                    dao.updateTrack(
                        if (tries >= MAX_TRIES) row.copy(status = MatchStatus.NotFound.name, candidates = null, tries = tries)
                        else row.copy(tries = tries),
                    )
                }
                if (dao.countPendingIn(row.jobId) == 0) dao.setJobStatus(row.jobId, ImportStatus.Ready.name)
                looked++
                // Be gentle: one song at a time with a pause, and a longer rest every so often,
                // so YouTube doesn't ask "are you a robot?" halfway through a big playlist.
                if (dao.countPending() > 0) delay(if (looked % REST_EVERY == 0) REST_MS else PAUSE_MS)
            }
        }
        repository.setWaiting(null)
        if (looked > 0) notifications.finished()
        return ListenableWorker.Result.success()
    }

    /** Searches YouTube Music's songs first; if that isn't a clear match, also its music videos. */
    private suspend fun match(row: ImportTrackEntity) {
        val track = with(ImportRepository) { row.toTrack() }
        val query = TrackMatcher.query(track)
        var ranked = TrackMatcher.rank(track, youtube.matchSearch(query, videos = false))
        if (TrackMatcher.decide(ranked) != MatchStatus.Matched) {
            delay(PAUSE_MS)
            val videos = runCatching { youtube.matchSearch(query, videos = true) }.getOrDefault(emptyList())
            ranked = TrackMatcher.rank(
                track,
                (ranked.map { com.aura.music.data.youtube.MatchResult(it.toSong(), it.title, it.official) } + videos),
            )
        }
        val status = TrackMatcher.decide(ranked)
        val keep = ranked.take(KEEP_CANDIDATES)
        dao.updateTrack(
            row.copy(
                status = status.name,
                candidates = ImportRepository.json.encodeToString(keep),
                chosenId = if (status == MatchStatus.NotFound) null else keep.firstOrNull()?.id,
                confidence = keep.firstOrNull()?.score ?: 0f,
                reviewed = false,
            ),
        )
    }

    private companion object {
        const val TAG = "AuraImport"
        const val MAX_TRIES = 2
        const val KEEP_CANDIDATES = 3
        const val PAUSE_MS = 1_200L
        const val REST_EVERY = 25
        const val REST_MS = 6_000L
    }
}
