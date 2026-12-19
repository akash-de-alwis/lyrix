package com.aura.music.data.update

import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext

/** Why a download stopped. */
enum class DownloadStop { NoInternet, LowStorage, ServerProblem }

class UpdateDownloadException(val reason: DownloadStop, cause: Throwable? = null) : IOException(reason.name, cause)

/**
 * Downloads the update into the app's cache (cache/updates/lyrix-<code>.apk). A half-finished
 * download (<name>.part) continues where it stopped. Only https addresses are used, and a
 * redirect is never allowed to drop to plain http.
 */
class UpdateDownloader(baseClient: OkHttpClient, private val folder: File) {

    private val client = baseClient.newBuilder()
        .followRedirects(true)
        .followSslRedirects(false) // never from https to http
        .build()

    fun finalFile(m: UpdateManifest) = File(folder, "lyrix-${m.versionCode}.apk")
    private fun partFile(m: UpdateManifest) = File(folder, "lyrix-${m.versionCode}.apk.part")

    /** Deletes old update files (anything but [keep]'s files). */
    fun cleanUp(keep: UpdateManifest? = null) {
        val keepNames = keep?.let { setOf(finalFile(it).name, partFile(it).name) }.orEmpty()
        folder.listFiles()?.filter { it.name !in keepNames }?.forEach { it.delete() }
    }

    /** Bytes already downloaded for [m] (for showing progress before resuming). */
    fun downloadedBytes(m: UpdateManifest): Long = finalFile(m).takeIf { it.isFile }?.length() ?: partFile(m).length()

    suspend fun download(m: UpdateManifest, onProgress: (done: Long, total: Long) -> Unit): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val done = finalFile(m)
        if (done.isFile && done.length() == m.sizeBytes) return@withContext done
        done.delete()
        cleanUp(keep = m)
        val part = partFile(m)
        if (part.length() > m.sizeBytes) part.delete()

        val needed = m.sizeBytes - part.length() + UpdateConfig.SPARE_BYTES
        if (freeBytes() < needed) throw UpdateDownloadException(DownloadStop.LowStorage)

        var last: Throwable? = null
        for (url in UpdateRules.apkUrls(m)) {
            try {
                fetch(url, part, m.sizeBytes, onProgress)
                if (part.length() != m.sizeBytes) throw IOException("size ${part.length()} != ${m.sizeBytes}")
                if (!part.renameTo(done)) throw IOException("rename failed")
                return@withContext done
            } catch (e: UpdateDownloadException) {
                if (e.reason == DownloadStop.LowStorage) throw e
                last = e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IOException) {
                if (isNoSpace(e)) throw UpdateDownloadException(DownloadStop.LowStorage, e)
                last = e
            }
        }
        throw when (last) {
            is UpdateDownloadException -> last
            is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException,
            is java.net.SocketException, is javax.net.ssl.SSLException ->
                UpdateDownloadException(DownloadStop.NoInternet, last)
            else -> UpdateDownloadException(DownloadStop.ServerProblem, last)
        }
    }

    private suspend fun fetch(url: String, part: File, total: Long, onProgress: (Long, Long) -> Unit) {
        val have = part.length()
        val request = Request.Builder().url(url)
            .apply { if (have > 0) header("Range", "bytes=$have-") }
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!UpdateRules.isSafeUrl(response.request.url.toString())) throw UpdateDownloadException(DownloadStop.ServerProblem)
            val resumed = response.code == 206
            if (!response.isSuccessful) {
                // 416: the part is already complete (or wrong) -> start over next time.
                if (response.code == 416) part.delete()
                throw UpdateDownloadException(DownloadStop.ServerProblem, IOException("HTTP ${response.code}"))
            }
            val body = response.body
            RandomAccessFile(part, "rw").use { out ->
                var written = if (resumed) have else 0L
                out.setLength(written)
                out.seek(written)
                onProgress(written, total)
                val input = body.byteStream()
                val buf = ByteArray(64 * 1024)
                var lastReport = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    written += n
                    if (written > total) throw UpdateDownloadException(DownloadStop.ServerProblem, IOException("too big"))
                    if (written - lastReport >= 64 * 1024 || written == total) {
                        lastReport = written
                        onProgress(written, total)
                    }
                }
            }
        }
    }

    private fun freeBytes(): Long = runCatching { StatFs(folder.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private fun isNoSpace(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true }
}
