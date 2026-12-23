package com.aura.music.data.reel

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.aura.music.player.loudness.LoudnessMeter
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * Decodes the sound of a file (a song, or a video's own sound) with the phone's decoder,
 * starting exactly at [startUs]: it jumps a little before (Opus and AAC need a short run-up)
 * and drops whatever comes before [startUs], by the decoder's timestamps. 16-bit output.
 */
class MediaPcmSource private constructor(
    private val extractor: MediaExtractor,
    private val codec: MediaCodec,
    private val startUs: Long,
) : PcmSource {
    override var sampleRate: Int = 0
        private set
    override var channels: Int = 0
        private set
    private var isFloat = false
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    private var scratch: ByteBuffer = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.nativeOrder())

    init {
        // The output format (rate, channels) is only certain once the decoder says so.
        val format = extractor.getTrackFormat(extractor.sampleTrackIndex.coerceAtLeast(0))
        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    }

    override fun read(): ByteBuffer? {
        while (!outputDone) {
            if (!inputDone) feed()
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val out = codec.outputFormat
                    sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                index >= 0 -> {
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val result = take(index)
                    codec.releaseOutputBuffer(index, false)
                    if (end) outputDone = true
                    if (result != null) return result
                }
            }
        }
        return null
    }

    /** Copies the useful part of one decoded buffer (16-bit, from [startUs] on) into [scratch]. */
    private fun take(index: Int): ByteBuffer? {
        val buffer = codec.getOutputBuffer(index) ?: return null
        if (info.size <= 0 || channels <= 0) return null
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        buffer.order(ByteOrder.nativeOrder())
        val bytesPerSample = if (isFloat) 4 else 2
        val frames = info.size / (bytesPerSample * channels)
        // Frames before the start are dropped (by timestamp).
        var skip = 0
        if (info.presentationTimeUs < startUs) {
            skip = ((startUs - info.presentationTimeUs) * sampleRate / 1_000_000L).toInt().coerceAtMost(frames)
        }
        val keep = frames - skip
        if (keep <= 0) return null
        val needed = keep * channels * 2
        if (scratch.capacity() < needed) scratch = ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder())
        scratch.clear()
        if (isFloat) {
            val f = buffer.asFloatBuffer()
            for (i in skip * channels until frames * channels) {
                scratch.putShort((f.get(i) * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        } else {
            val s = buffer.asShortBuffer()
            for (i in skip * channels until frames * channels) scratch.putShort(s.get(i))
        }
        scratch.flip()
        return scratch
    }

    private fun feed() {
        val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
        if (inIndex < 0) return
        val buffer = codec.getInputBuffer(inIndex) ?: return
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L

        /** How far before the start decoding begins (Opus needs 80 ms to settle). */
        private const val RUN_UP_US = 200_000L

        /** Opens the first sound track of [file] or [uri] at [startUs]; null if it has none. */
        fun open(context: Context?, uri: Uri?, file: File?, startUs: Long): MediaPcmSource? {
            val extractor = MediaExtractor()
            try {
                if (file != null) extractor.setDataSource(file.path) else extractor.setDataSource(context!!, uri!!, null)
                val track = audioTrack(extractor) ?: run {
                    extractor.release()
                    return null
                }
                extractor.selectTrack(track)
                extractor.seekTo((startUs - RUN_UP_US).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val format = extractor.getTrackFormat(track)
                val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(format, null, null, 0)
                codec.start()
                return MediaPcmSource(extractor, codec, startUs)
            } catch (e: Exception) {
                extractor.release()
                throw e
            }
        }

        fun audioTrack(extractor: MediaExtractor): Int? = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
    }
}

/** A plain 16-bit stereo WAV file; the sizes in its header are written at the end. */
class WavWriter(private val file: File, private val sampleRate: Int) : PcmSink, AutoCloseable {
    private val out = RandomAccessFile(file, "rw")
    private var dataBytes = 0L
    private var bytes = ByteArray(0)

    init {
        out.setLength(0)
        out.write(ByteArray(44)) // header, filled in at close
    }

    override fun write(samples: ShortArray, frames: Int) {
        val n = frames * 2
        if (bytes.size < n * 2) bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = samples[i].toInt()
            bytes[i * 2] = (v and 0xFF).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        out.write(bytes, 0, n * 2)
        dataBytes += n * 2
    }

    override fun close() {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * 4).putShort(4).putShort(16)
        h.put("data".toByteArray()).putInt(dataBytes.toInt())
        out.seek(0)
        out.write(h.array())
        out.close()
    }
}

/** What one look through a song gives: its waveform (for the clip picker) and its loudness. */
class SongAnalysis(
    /**
     * How loud each slice is, 0..1, [peaks].size slices over the whole song: average energy in
     * dB, scaled between the song's quiet parts and its loudest part (peaks alone are near the
     * top all the time in today's loud masters, so the shape of the song wouldn't show).
     */
    val peaks: FloatArray,
    val durationUs: Long,
    /** Integrated loudness (LUFS), NaN if it couldn't be measured. */
    val lufs: Float,
)

object SongAnalyzer {
    const val SLICES = 600

    /**
     * Turns each slice's summed energy into a 0..1 bar height: dB of the average, then scaled
     * from the song's quiet level (10th percentile of the non-silent slices) to its loudest.
     * Silence (below -60 dB) stays a thin line.
     */
    fun waveformFrom(energy: DoubleArray, counts: LongArray): FloatArray {
        val db = DoubleArray(energy.size) { i ->
            if (counts[i] == 0L) -120.0 else 10.0 * log10(max(energy[i] / counts[i], 1e-12))
        }
        val sounding = db.filter { it > -60.0 }.sorted()
        if (sounding.isEmpty()) return FloatArray(energy.size) { 0.03f }
        val lo = sounding[(sounding.size * 0.10).toInt().coerceIn(0, sounding.size - 1)] - 3.0
        val hi = sounding.last()
        val range = max(hi - lo, 6.0)
        return FloatArray(energy.size) { i ->
            if (db[i] <= -60.0) 0.03f
            else (0.12 + 0.88 * ((db[i] - lo) / range).coerceIn(0.0, 1.0)).toFloat()
        }
    }

    /**
     * Decodes the whole song once: [SLICES] peak values and the integrated loudness (the same
     * BS.1770 meter as the volume normaliser). A 4-minute song takes a second or two.
     */
    fun analyze(file: File, knownDurationUs: Long, shouldStop: () -> Boolean = { false }): SongAnalysis {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        val track = MediaPcmSource.audioTrack(extractor) ?: run {
            extractor.release()
            throw IllegalArgumentException("No sound in ${file.name}")
        }
        val format = extractor.getTrackFormat(track)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else knownDurationUs
        extractor.release()

        val source = MediaPcmSource.open(context = null, uri = null, file = file, startUs = 0L)
            ?: throw IllegalArgumentException("No sound in ${file.name}")
        val energy = DoubleArray(SLICES)
        val counts = LongArray(SLICES)
        var meter: LoudnessMeter? = null
        var frame = 0L
        source.use {
            while (true) {
                if (shouldStop()) throw ReelAudioRenderer.StoppedException()
                val buf = source.read() ?: break
                val ch = source.channels
                val m = meter ?: LoudnessMeter(source.sampleRate, ch.coerceIn(1, 2)).also { meter = it }
                val totalFrames = max(1L, durationUs * source.sampleRate / 1_000_000L)
                val shorts = buf.asShortBuffer()
                val frames = shorts.remaining() / ch
                for (f in 0 until frames) {
                    val l = shorts.get(f * ch) / 32768f
                    val r = if (ch > 1) shorts.get(f * ch + 1) / 32768f else l
                    m.add(l, r)
                    val slice = ((frame * SLICES) / totalFrames).toInt().coerceIn(0, SLICES - 1)
                    energy[slice] += (l * l + r * r) / 2.0
                    counts[slice]++
                    frame++
                }
            }
        }
        val lufs = meter?.integratedLufs()?.toFloat()?.takeIf { it.isFinite() } ?: Float.NaN
        return SongAnalysis(waveformFrom(energy, counts), durationUs, lufs)
    }
}
