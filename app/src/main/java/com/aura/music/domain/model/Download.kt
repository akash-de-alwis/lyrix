package com.aura.music.domain.model

/** Where a song's download is at. */
enum class DownloadStatus {
    /** Waiting its turn (or waiting for Wi-Fi / the internet). */
    Queued,

    /** Being downloaded right now. */
    Downloading,

    /** Stopped by the owner; the part already downloaded is kept. */
    Paused,

    /** Went wrong; see [Download.problem]. Can be retried. */
    Failed,

    /** Saved on the phone; plays with no internet. */
    Completed,
}

/** Why a download failed, in words the owner understands. */
enum class DownloadProblem {
    NoInternet,

    /** The phone is (almost) full. */
    NoSpace,

    /** The owner's own storage limit for downloads (Settings) is reached. */
    LimitReached,

    VideoUnavailable,
    AgeRestricted,
    BlockedByYouTube,
    ExtractorFailed,
    Unknown,
    ;

    companion object {
        fun from(kind: ErrorKind): DownloadProblem = when (kind) {
            ErrorKind.NoInternet, ErrorKind.WifiOnly -> NoInternet
            ErrorKind.VideoUnavailable -> VideoUnavailable
            ErrorKind.AgeRestricted -> AgeRestricted
            ErrorKind.BlockedByYouTube -> BlockedByYouTube
            ErrorKind.ExtractorFailed -> ExtractorFailed
            ErrorKind.Unknown -> Unknown
        }
    }
}

/** One song in the download list (finished or not). */
data class Download(
    val song: Song,
    val status: DownloadStatus,
    val downloadedBytes: Long,
    /** 0 until the size is known. */
    val totalBytes: Long,
    val problem: DownloadProblem? = null,
    /** The saved cover picture, so covers show with no internet. */
    val artworkPath: String? = null,
    /** When it was asked for (ms × 1000) plus its place in that batch; see [NewestFirst]. */
    val createdAt: Long = 0L,
) {
    /** 0..1, or 0 while the size is unknown. */
    val progress: Float
        get() = if (status == DownloadStatus.Completed) 1f else if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f

    val isDone: Boolean get() = status == DownloadStatus.Completed

    /** Still on its way: waiting, downloading or paused (not failed, not finished). */
    val isPending: Boolean get() = status == DownloadStatus.Queued || status == DownloadStatus.Downloading || status == DownloadStatus.Paused

    companion object {
        /** Newest download batch first; songs of one batch (an album…) keep their order. */
        val NewestFirst: Comparator<Download> =
            compareByDescending<Download> { it.createdAt / 1000 }.thenBy { it.createdAt % 1000 }
    }
}

/** What a "Download all" button for a list of songs shows. */
sealed interface CollectionDownloadState {
    /** None of the songs are downloaded or on their way. */
    data object None : CollectionDownloadState

    /** Some are still downloading / waiting. [progress] covers the whole list (0..1). */
    data class InProgress(val progress: Float, val done: Int, val total: Int) : CollectionDownloadState

    /** Every song is saved on the phone. */
    data object Done : CollectionDownloadState

    /** Some are saved or failed, nothing is moving, and some are missing. Tapping downloads the rest. */
    data class Partial(val done: Int, val total: Int) : CollectionDownloadState

    companion object {
        fun of(songIds: List<String>, downloads: Map<String, Download>): CollectionDownloadState {
            if (songIds.isEmpty()) return None
            val mine = songIds.mapNotNull { downloads[it] }
            val done = mine.count { it.isDone }
            if (done == songIds.size) return Done
            val pending = mine.filter { it.isPending && it.status != DownloadStatus.Paused }
            if (pending.isNotEmpty()) {
                // Finished songs count fully, the moving ones by how far along they are.
                val progress = (done + pending.sumOf { it.progress.toDouble() }.toFloat()) / (done + pending.size)
                return InProgress(progress.coerceIn(0f, 1f), done, songIds.size)
            }
            return if (mine.isEmpty()) None else Partial(done, songIds.size)
        }
    }
}

/** Storage limits the owner can choose for downloads (bytes; 0 = no limit). */
object DownloadLimits {
    // 1000-based, like the sizes Android shows ("1 GB", not "1.1 GB").
    private const val GB = 1000L * 1000 * 1000
    val choices: List<Long> = listOf(0L, 1 * GB, 2 * GB, 5 * GB, 10 * GB, 20 * GB)
}
