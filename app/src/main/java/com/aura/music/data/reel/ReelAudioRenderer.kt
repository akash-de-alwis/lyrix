package com.aura.music.data.reel

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.player.effects.DspParams
import com.aura.music.player.effects.SoundEffectsProcessor
import com.aura.music.player.loudness.KnownLoudness
import com.aura.music.player.loudness.LoudnessBook
import com.aura.music.player.loudness.NormalizerConfig
import com.aura.music.player.loudness.NormalizerProcessor
import com.aura.music.player.loudness.SoftLimiter
import com.google.common.collect.ImmutableList
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decoded sound, a piece at a time: 16-bit numbers, interleaved, in the phone's byte order.
 * (The Android one decodes a file with MediaCodec; tests make tones.)
 */
interface PcmSource : Closeable {
    val sampleRate: Int
    val channels: Int

    /** The next piece, or null at the end. The buffer may be reused by the next call. */
    fun read(): ByteBuffer?

    override fun close() {}
}

/** Where the finished sound goes: stereo, 16-bit, [ReelTiming.OUTPUT_SAMPLE_RATE]. */
fun interface PcmSink {
    /** [frames] frames of interleaved stereo shorts, from [samples] index 0. */
    fun write(samples: ShortArray, frames: Int)
}

/** The reel's sound choices, as the renderer needs them. */
data class ReelAudioPlan(
    val songId: String,
    /** The song's measured loudness (LUFS), or NaN if unknown (normalising then uses a typical value). */
    val songLufs: Float,
    val normalize: Boolean,
    val targetLufs: Float,
    /** `enabled = false` = Normal (no effect, speed exactly 1.0). */
    val effects: EffectSettings,
    /** OUTPUT length (what the listener hears). */
    val lengthUs: Long,
    /** 0..1, or 0 for no original sound. */
    val originalVolume: Float,
) {
    val speed: Float get() = if (effects.enabled) effects.sound().speed else 1f
}

/**
 * Makes the reel's sound, using the SAME steps as the player (Phase 5 and 11A):
 *
 *   music → [NormalizerProcessor] → [SoundEffectsProcessor] (reverb, bass, 8D) → Sonic (speed = pitch,
 *           and resampling to 48 kHz) ─┐
 *   video's own sound (optional) → Sonic (resample only) × volume ─────────────┴→ sum → soft limiter
 *           (−1 dBFS, like the player's final limiter) → 10 ms fade in / out → exactly N frames
 *
 * Why it is made here, before the video, instead of inside Transformer: the length must be
 * exact to the sample. N = reel length × 48 000, so the sound and the picture end together, and
 * the speed change can't leave Transformer guessing the track length. The processors are the
 * player's own classes, with the same rules (same format in and out; the normaliser hands back
 * exactly as many frames as it got).
 */
@OptIn(UnstableApi::class)
class ReelAudioRenderer {

    class StoppedException : Exception("Stopped")

    /**
     * Renders into [sink]. [music] must start at the clip start (song time) and [original]
     * (if any) at the video's trim start. Returns the number of frames written (always N).
     */
    fun render(
        music: PcmSource,
        original: PcmSource?,
        plan: ReelAudioPlan,
        sink: PcmSink,
        shouldStop: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
    ): Long {
        val rate = ReelTiming.OUTPUT_SAMPLE_RATE
        val total = ReelTiming.outputFrames(plan.lengthUs, rate)
        val ramp = ReelTiming.rampFrames(rate).toLong()
        val effectOn = plan.effects.enabled
        val mixOriginal = original != null && plan.originalVolume > 0f
        // Like the player: the limiter is only there while something can push the level up.
        val limit = plan.normalize || effectOn || mixOriginal

        val musicChain = musicPipeline(plan, music.sampleRate, music.channels)
        val originalChain = if (mixOriginal) resamplePipeline(original!!.sampleRate, original.channels) else null
        val musicReader = ChainReader(music, musicChain, music.channels)
        val originalReader = originalChain?.let { ChainReader(original!!, it, original.channels) }

        val limiter = SoftLimiter(rate).apply { setCeilingDb(-1f) }
        val left = FloatArray(Block)
        val right = FloatArray(Block)
        val oLeft = FloatArray(Block)
        val oRight = FloatArray(Block)
        val out = ShortArray(Block * 2)
        var written = 0L
        try {
            while (written < total) {
                if (shouldStop()) throw StoppedException()
                val n = minOf(Block.toLong(), total - written).toInt()
                // Missing music (it ran out early, which the flow doesn't allow) is silence.
                musicReader.take(left, right, n)
                if (originalReader != null) {
                    originalReader.take(oLeft, oRight, n)
                    val v = plan.originalVolume
                    for (i in 0 until n) {
                        left[i] += oLeft[i] * v
                        right[i] += oRight[i] * v
                    }
                }
                if (limit) limiter.process(left, right, n)
                for (i in 0 until n) {
                    val frame = written + i
                    // 10 ms straight ramps at both ends, so the reel never starts or stops with a click.
                    val g = when {
                        frame < ramp -> frame.toFloat() / ramp
                        frame >= total - ramp -> (total - 1 - frame).toFloat() / ramp
                        else -> 1f
                    }.coerceIn(0f, 1f)
                    out[i * 2] = toShort(left[i] * g)
                    out[i * 2 + 1] = toShort(right[i] * g)
                }
                sink.write(out, n)
                written += n
                onProgress(written.toFloat() / total)
            }
        } finally {
            musicChain.reset()
            originalChain?.reset()
        }
        return written
    }

    /** normaliser → effect → speed/pitch + resample to 48 kHz, set up and started. */
    private fun musicPipeline(plan: ReelAudioPlan, sampleRate: Int, channels: Int): AudioProcessingPipeline {
        val config = NormalizerConfig().apply {
            enabled = plan.normalize
            targetLufs = plan.targetLufs
        }
        val book = LoudnessBook()
        if (!plan.songLufs.isNaN()) {
            // Known loudness → one fixed gain from the first sample (as the player does for a known song).
            book.put(plan.songId, KnownLoudness(plan.songLufs, seconds = 600f, confidence = 1f))
        }
        val normalizer = NormalizerProcessor(config, book, measures = false, fixedSongId = plan.songId)
        val effects = SoundEffectsProcessor()
        effects.setParams(DspParams.of(plan.effects.sound(), plan.effects.enabled))
        val sonic = SonicAudioProcessor().apply {
            setSpeed(plan.speed)
            setPitch(plan.speed)
            setOutputSampleRateHz(ReelTiming.OUTPUT_SAMPLE_RATE)
        }
        val pipeline = AudioProcessingPipeline(ImmutableList.of<AudioProcessor>(normalizer, effects, sonic))
        pipeline.configure(AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
        pipeline.flush(AudioProcessor.StreamMetadata.DEFAULT)
        return pipeline
    }

    /** Only resampling to 48 kHz (for the video's own sound). */
    private fun resamplePipeline(sampleRate: Int, channels: Int): AudioProcessingPipeline {
        val sonic = SonicAudioProcessor().apply { setOutputSampleRateHz(ReelTiming.OUTPUT_SAMPLE_RATE) }
        val pipeline = AudioProcessingPipeline(ImmutableList.of<AudioProcessor>(sonic))
        pipeline.configure(AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
        pipeline.flush(AudioProcessor.StreamMetadata.DEFAULT)
        return pipeline
    }

    /**
     * Pulls processed frames out of a pipeline, feeding it from [source] as needed. Hands out
     * -1…1 floats as stereo (mono is copied to both sides); silence once everything is used up.
     */
    private class ChainReader(
        private val source: PcmSource,
        private val pipeline: AudioProcessingPipeline,
        private val channels: Int,
    ) {
        private var pending: ByteBuffer? = null
        private var sourceDone = false
        private var output: ByteBuffer = EmptyBuffer

        // A pipeline with nothing to do (Normal, same rate) is "not operational": then the
        // source's samples are used as they come.
        private val operational = pipeline.isOperational

        fun take(left: FloatArray, right: FloatArray, frames: Int) {
            var filled = 0
            while (filled < frames) {
                if (!output.hasRemaining()) {
                    if (!refill()) break
                    continue
                }
                val available = output.remaining() / (channels * 2)
                val n = minOf(available, frames - filled)
                for (i in 0 until n) {
                    val l = output.getShort() / 32768f
                    left[filled + i] = l
                    right[filled + i] = if (channels == 2) output.getShort() / 32768f else l
                }
                filled += n
                if (output.remaining() < channels * 2) output.position(output.limit()) // a stray half frame
            }
            for (i in filled until frames) {
                left[i] = 0f
                right[i] = 0f
            }
        }

        /** Gets the next processed piece into [output]; false when there is nothing more. */
        private fun refill(): Boolean {
            if (!operational) {
                val next = source.read() ?: return false
                output = next.order(ByteOrder.nativeOrder())
                return true
            }
            while (true) {
                val out = pipeline.output
                if (out.hasRemaining()) {
                    output = out.order(ByteOrder.nativeOrder())
                    return true
                }
                if (pipeline.isEnded) return false
                val input = pending?.takeIf { it.hasRemaining() } ?: if (sourceDone) null else source.read()?.also { pending = it }
                if (input == null) {
                    if (!sourceDone) {
                        sourceDone = true
                        pipeline.queueEndOfStream()
                    } else if (!pipeline.output.hasRemaining() && pipeline.isEnded) {
                        return false
                    }
                    continue
                }
                pipeline.queueInput(input)
            }
        }
    }

    companion object {
        private const val Block = 2048
        private val EmptyBuffer: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

        private fun toShort(x: Float): Short = (x * 32767f).let { Math.round(it) }.coerceIn(-32768, 32767).toShort()
    }
}
