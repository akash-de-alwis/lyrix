package com.aura.music.data.downloads

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/** One audio stream of a song that can be downloaded. */
data class StreamLink(
    val url: String,
    /** YouTube's format number. A half-finished file can only be continued with the same one. */
    val itag: Int,
    /** Size of the whole file, or 0 if YouTube didn't say. */
    val totalBytes: Long,
    /** File ending to save it with ("webm" for opus, "m4a" for AAC). */
    val extension: String,
    val bitrate: Int,
)

/** Gets a fresh link. With [keepItag] it returns that same stream if YouTube still offers it. */
fun interface LinkSource {
    suspend fun fresh(keepItag: Int?): StreamLink
}

/** Opens bytes [from]..[toInclusive] of a link (toInclusive = -1: to the end). */
fun interface RangeFetcher {
    fun open(url: String, from: Long, toInclusive: Long): InputStream
}

/** The server answered with an error code (403 = the link expired or was refused). */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** The owner paused or cancelled this download (not an error). */
class DownloadStoppedException : IOException("Stopped by the owner")

/**
 * Downloads one audio stream into a ".part" file, in 1 MB pieces.
 *
 * Why pieces: YouTube slows one long download to about real-time speed, but serves
 * small pieces at full speed (same trick as the player's ChunkedDataSource).
 *
 * It survives the usual problems:
 *  - interrupted (no internet, app killed, phone restarted): whatever is already in
 *    the ".part" file is kept, and the next try continues from there, as long as
 *    YouTube still offers the same stream ([StreamLink.itag]);
 *  - expired link (YouTube answers 403 after a few hours): asks for a fresh link and
 *    carries on from the same byte;
 *  - paused / cancelled: [shouldStop] is checked between pieces.
 */
class RangeDownloader(
    private val fetcher: RangeFetcher,
    private val chunkSize: Long = CHUNK_SIZE,
) {
    /**
     * @param part the half-finished file (created if missing).
     * @param partItag the stream [part] was started with (0 = unknown, start over).
     * @param beforeStart called once the real size is known, with the bytes still to fetch;
     *        it may throw to refuse (no space / storage limit).
     * @param onProgress downloaded bytes so far and the total (often; keep it cheap).
     * @param onPiece called after each finished piece, so the caller can save how far it got.
     * @return the link that was used; [part] then holds the whole file.
     */
    suspend fun download(
        part: File,
        partItag: Int,
        links: LinkSource,
        beforeStart: suspend (link: StreamLink, remainingBytes: Long) -> Unit = { _, _ -> },
        shouldStop: suspend () -> Boolean = { false },
        onProgress: suspend (bytes: Long, total: Long) -> Unit = { _, _ -> },
        onPiece: suspend (bytes: Long, link: StreamLink) -> Unit = { _, _ -> },
    ): StreamLink {
        val existing = if (part.exists() && partItag != 0) part.length() else 0L
        var link = links.fresh(keepItag = partItag.takeIf { existing > 0 })
        var position = if (link.itag == partItag && (link.totalBytes == 0L || existing <= link.totalBytes)) existing else 0L
        // A file whose total size is unknown can't be continued safely: start over.
        if (link.totalBytes == 0L) position = 0L
        beforeStart(link, if (link.totalBytes > 0) link.totalBytes - position else 0L)

        part.parentFile?.mkdirs()
        RandomAccessFile(part, "rw").use { file ->
            file.setLength(position)
            file.seek(position)
            var refreshes = 0
            var emptyPieces = 0
            val buffer = ByteArray(BUFFER_SIZE)
            while (link.totalBytes == 0L || position < link.totalBytes) {
                if (shouldStop()) throw DownloadStoppedException()
                val total = link.totalBytes
                val end = if (total > 0) minOf(position + chunkSize, total) - 1 else -1L
                val pieceStart = position
                try {
                    fetcher.open(link.url, position, end).use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive() // the worker was stopped
                            val wanted = if (end >= 0) minOf(buffer.size.toLong(), end + 1 - position).toInt() else buffer.size
                            if (wanted <= 0) break
                            val read = input.read(buffer, 0, wanted)
                            if (read < 0) break
                            file.write(buffer, 0, read)
                            position += read
                            onProgress(position, total)
                        }
                    }
                } catch (e: HttpStatusException) {
                    // 403/410: the link expired (or YouTube refused it). Get a fresh one and go on.
                    if ((e.code == 403 || e.code == 410) && refreshes < MAX_LINK_REFRESHES) {
                        refreshes++
                        val fresh = links.fresh(keepItag = link.itag)
                        if (fresh.itag != link.itag || fresh.totalBytes != link.totalBytes) {
                            // A different stream has different bytes: start this song over.
                            position = 0L
                            file.setLength(0)
                            file.seek(0)
                            beforeStart(fresh, fresh.totalBytes)
                        }
                        link = fresh
                        continue
                    }
                    throw e
                }
                if (total == 0L) {
                    // Unknown size: one request until the end, and that's the whole file.
                    if (position == 0L) throw IOException("YouTube sent an empty file")
                    return link.copy(totalBytes = position)
                }
                if (position == pieceStart) {
                    // A piece with no bytes means the server is misbehaving; give it a couple of chances.
                    if (++emptyPieces > MAX_EMPTY_PIECES) throw IOException("YouTube sent empty pieces at byte $position of $total")
                } else {
                    emptyPieces = 0
                    onPiece(position, link)
                }
            }
        }
        if (part.length() != link.totalBytes) throw IOException("Downloaded ${part.length()} of ${link.totalBytes} bytes")
        return link
    }

    companion object {
        /** 1 MB is about a minute of music. */
        const val CHUNK_SIZE = 1024 * 1024L
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_LINK_REFRESHES = 3
        private const val MAX_EMPTY_PIECES = 2
    }
}

/** Free-space and storage-limit checks, kept apart so they are easy to test. */
object DownloadSpace {
    /** Room always left free on the phone, so downloads never fill it to the brim. */
    const val RESERVE_BYTES = 150L * 1024 * 1024

    /** Can [neededBytes] more be saved with [usableBytes] free on the phone? */
    fun fitsOnPhone(neededBytes: Long, usableBytes: Long): Boolean = usableBytes - neededBytes >= RESERVE_BYTES

    /** Is there room under the owner's limit ([limitBytes] 0 = no limit)? */
    fun fitsUnderLimit(usedBytes: Long, songBytes: Long, limitBytes: Long): Boolean =
        limitBytes <= 0L || usedBytes + songBytes <= limitBytes

    /** Rough size before the real one is known: length × bitrate (High ≈ 160 kbps). */
    fun estimate(durationMs: Long, bitsPerSecond: Int): Long = durationMs / 1000 * bitsPerSecond / 8

    /** Did a write fail because the phone is full? */
    fun isDiskFull(error: Throwable): Boolean = generateSequence(error) { it.cause }.take(8).any {
        val msg = it.message.orEmpty()
        "ENOSPC" in msg || "No space left" in msg
    }
}
