package com.aura.music.data.downloads

import com.aura.music.data.SettingsRepository
import com.aura.music.data.local.DownloadDao
import com.aura.music.data.local.DownloadEntity
import com.aura.music.data.local.toSong
import com.aura.music.domain.model.Download
import com.aura.music.domain.model.DownloadProblem
import com.aura.music.domain.model.DownloadStatus
import com.aura.music.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The owner's downloads: the list (with live progress), and every action on it.
 * The actual downloading happens in [DownloadWorker]; this only writes down what
 * should happen and makes sure the background job runs.
 */
class DownloadRepository(
    private val dao: DownloadDao,
    private val files: DownloadFiles,
    private val settings: SettingsRepository,
    private val scheduler: DownloadScheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Bytes downloaded so far of songs in progress, updated far more often than the database. */
    private val live = MutableStateFlow<Map<String, Long>>(emptyMap())

    /**
     * On app start nothing is downloading yet, so anything marked "downloading" was cut
     * off (app killed, phone restarted): put it back in line, and restart the job.
     */
    private val ready = scope.async {
        dao.moveAll(listOf(DownloadStatus.Downloading.name), DownloadStatus.Queued.name)
        if (dao.countWaiting() > 0) startJob()
    }

    suspend fun awaitReady() = ready.await()

    /** Every download, oldest first. null until first read. */
    val all: StateFlow<List<Download>?> = combine(dao.observeAll(), live) { rows, progress ->
        rows.map { it.toDownload(progress[it.songId]) }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The same, by song id, for the little "downloaded" marks on song rows. */
    val byId: StateFlow<Map<String, Download>> = all.map { list -> list.orEmpty().associateBy { it.song.id } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Remote cover link → saved cover file, so covers show offline (see [localArtworkFor]). */
    @Volatile
    private var artByUrl: Map<String, String> = emptyMap()

    init {
        scope.launch {
            all.filterNotNull().collect { list ->
                artByUrl = list.mapNotNull { d -> d.song.artworkUrl?.let { url -> d.artworkPath?.let { url to it } } }.toMap()
            }
        }
        // "Download on Wi-Fi only" changed: restart the job with the new network rule.
        scope.launch {
            settings.settings.filterNotNull().map { it.downloadWifiOnly }.distinctUntilChanged().drop(1).collect { wifiOnly ->
                if (dao.countWaiting() > 0) scheduler.start(wifiOnly, replace = true)
            }
        }
    }

    // ------------------------------------------------------------------ actions

    /** Adds songs to the download queue. Already-downloaded songs are skipped; failed or paused ones restart. */
    fun download(songs: List<Song>) {
        if (songs.isEmpty()) return
        scope.launch {
            ready.await()
            val unique = songs.distinctBy { it.id }
            val existing = dao.getAll(unique.map { it.id }).associateBy { it.songId }
            val now = System.currentTimeMillis()
            val fresh = unique.filter { it.id !in existing }.mapIndexed { i, song ->
                DownloadEntity(
                    songId = song.id,
                    title = song.title,
                    artist = song.artist,
                    durationMs = song.durationMs,
                    artworkUrl = song.artworkUrl,
                    artworkPath = null,
                    fileName = null,
                    status = DownloadStatus.Queued.name,
                    problem = null,
                    downloadedBytes = 0,
                    totalBytes = 0,
                    itag = 0,
                    quality = settings.current.downloadQuality.name,
                    // Time × 1000 + place in the list: downloads go in the list's order, and
                    // screens can show the newest batch first while keeping album order inside it.
                    createdAt = now * 1000 + i.coerceAtMost(999),
                    completedAt = null,
                )
            }
            dao.insertNew(fresh)
            val restart = existing.values.filter { it.status == DownloadStatus.Failed.name || it.status == DownloadStatus.Paused.name }
            if (restart.isNotEmpty()) dao.move(restart.map { it.songId }, STOPPED, DownloadStatus.Queued.name)
            startJob()
        }
    }

    /** Stops a song for now; what's downloaded so far is kept. */
    fun pause(songId: String) = scope.launch { dao.move(listOf(songId), MOVING, DownloadStatus.Paused.name) }

    fun resume(songId: String) = scope.launch {
        dao.move(listOf(songId), STOPPED, DownloadStatus.Queued.name)
        startJob()
    }

    fun pauseAll() = scope.launch { dao.moveAll(MOVING, DownloadStatus.Paused.name) }

    fun resumeAll() = scope.launch {
        dao.moveAll(STOPPED, DownloadStatus.Queued.name)
        startJob()
    }

    /** Cancels a download in progress, or deletes a finished one. Its files are removed. */
    fun remove(songIds: Collection<String>) = scope.launch {
        if (songIds.isEmpty()) return@launch
        val rows = dao.getAll(songIds.toList())
        dao.deleteAll(songIds.toList())
        rows.forEach { files.deleteSong(it.songId, it.fileName) }
        live.update { it - songIds.toSet() }
    }

    fun remove(songId: String) = remove(listOf(songId))

    /** Deletes every download and stops the job. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        scheduler.stop()
        dao.clear()
        files.deleteAll()
        live.value = emptyMap()
    }

    // ------------------------------------------------------------- for others

    /**
     * The saved file of a downloaded song, or null. Called by the player right before
     * a song loads (on its loading thread). A file that went missing is forgotten.
     */
    fun localFile(songId: String): File? {
        val name = runCatching { dao.completedFileBlocking(songId) }.getOrNull() ?: return null
        val file = files.audio(name)
        if (file.isFile && file.length() > 0) return file
        // The file is gone (deleted outside the app?): mark it failed so it can be downloaded again.
        scope.launch { dao.setStatus(songId, DownloadStatus.Failed.name, DownloadProblem.Unknown.name) }
        return null
    }

    fun isDownloaded(songId: String): Boolean = byId.value[songId]?.isDone == true

    /** The saved cover for a cover link, if that song is downloaded. */
    fun localArtworkFor(url: String): File? = artByUrl[url]?.let(::File)?.takeIf { it.isFile }

    /** Bytes used by downloads on the phone. */
    suspend fun bytesUsed(): Long = withContext(Dispatchers.IO) { files.totalBytes() }

    internal fun setLive(songId: String, bytes: Long) = live.update { it + (songId to bytes) }

    internal fun clearLive(songId: String) = live.update { it - songId }

    private fun startJob() = scheduler.start(settings.currentBlocking().downloadWifiOnly)

    private fun DownloadEntity.toDownload(liveBytes: Long?): Download {
        val status = DownloadStatus.entries.firstOrNull { it.name == status } ?: DownloadStatus.Failed
        return Download(
            song = toSong(),
            status = status,
            downloadedBytes = if (status == DownloadStatus.Downloading && liveBytes != null) liveBytes else downloadedBytes,
            totalBytes = totalBytes,
            problem = problem?.let { p -> DownloadProblem.entries.firstOrNull { it.name == p } ?: DownloadProblem.Unknown },
            artworkPath = artworkPath,
            createdAt = createdAt,
        )
    }

    private companion object {
        val MOVING = listOf(DownloadStatus.Queued.name, DownloadStatus.Downloading.name)
        val STOPPED = listOf(DownloadStatus.Paused.name, DownloadStatus.Failed.name)
    }
}
