package com.aura.music.data.loudness

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Process
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aura.music.appGraph
import com.aura.music.player.loudness.LoudnessMeter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** The loudness of a whole file. */
data class FileLoudness(val lufs: Float, val seconds: Float)

/**
 * Decodes a sound file once with the phone's own decoder (MediaCodec) and measures
 * its integrated loudness. Nothing is played. A 4-minute song takes a second or two.
 */
object FileLoudnessReader {
    /** Returns null if the file can't be decoded (it's then simply measured while it plays). */
    fun measure(file: File, shouldStop: () -> Boolean = { false }): FileLoudness? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var meter: LoudnessMeter? = null
            var channels = 0
            var isFloat = false
            var inputDone = false
            while (true) {
                if (shouldStop()) return null
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        isFloat = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        meter = LoudnessMeter(rate, channels.coerceIn(1, 2))
                    }
                    outIndex >= 0 -> {
                        val m = meter
                        val buffer = decoder.getOutputBuffer(outIndex)
                        if (m != null && buffer != null && info.size > 0 && channels > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.nativeOrder())
                            // Only the first two channels count (surround files are rare here).
                            if (isFloat) {
                                val samples = buffer.asFloatBuffer()
                                val frames = samples.remaining() / channels
                                for (f in 0 until frames) {
                                    val l = samples.get(f * channels)
                                    m.add(l, if (channels > 1) samples.get(f * channels + 1) else l)
                                }
                            } else {
                                val samples = buffer.asShortBuffer()
                                val frames = samples.remaining() / channels
                                for (f in 0 until frames) {
                                    val l = samples.get(f * channels) / 32768f
                                    m.add(l, if (channels > 1) samples.get(f * channels + 1) / 32768f else l)
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            val m = meter ?: return null
            val lufs = m.integratedLufs()
            if (!lufs.isFinite()) return null
            return FileLoudness(lufs.toFloat(), m.seconds.toFloat())
        } catch (e: Exception) {
            Log.w(TAG, "Could not measure ${file.name}: $e")
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private const val TIMEOUT_US = 10_000L
    private const val TAG = "AuraLoudness"
}

/**
 * Runs [LoudnessScanWorker] after downloads finish. It only needs the battery not to be
 * low (one song takes a second or two at low priority, so waiting for charging isn't needed).
 */
class LoudnessScanScheduler(context: Context) {
    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }

    fun schedule() {
        val request = OneTimeWorkRequestBuilder<LoudnessScanWorker>()
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        // APPEND: a scan asked for while one runs follows it (it finds nothing left if the first got it all).
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "loudness-scan"
    }
}

/** Measures every downloaded song whose file hasn't been measured yet, one at a time, at low priority. */
class LoudnessScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val graph = applicationContext.appGraph
        val dao = graph.database.loudness()
        val failed = HashSet<String>()
        while (!isStopped) {
            val songId = dao.downloadsToScan().firstOrNull { it !in failed } ?: break
            val file = graph.downloads.localFile(songId)
            val started = System.nanoTime()
            val result = file?.let { lowPriority { FileLoudnessReader.measure(it) { isStopped } } }
            if (result == null) {
                failed += songId
                continue
            }
            graph.loudness.saveFile(songId, result.lufs, result.seconds)
            Log.i(TAG, "$songId scanned in ${(System.nanoTime() - started) / 1_000_000} ms")
        }
        Result.success()
    }

    /** Runs [block] (which must not suspend) at background priority, so music and screens always come first. */
    private fun <T> lowPriority(block: () -> T): T {
        val tid = Process.myTid()
        val previous = Process.getThreadPriority(tid)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            return block()
        } finally {
            Process.setThreadPriority(previous)
        }
    }

    private companion object {
        const val TAG = "AuraLoudness"
    }
}
