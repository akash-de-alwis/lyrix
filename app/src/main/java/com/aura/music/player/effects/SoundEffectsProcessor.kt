package com.aura.music.player.effects

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Plugs [EffectsDsp] into the player's audio pipeline. ExoPlayer hands us the
 * decoded song in small pieces (16-bit or float numbers, mono or stereo); we
 * convert them to -1…1 numbers, run the effect, and hand back stereo in the
 * same number format. It sits before the speed changer, so the slowdown is
 * applied on top of the reverb.
 *
 * It always stays in the pipeline (even when off) so switching on or off never
 * has to rebuild the pipeline, which would cause a gap.
 *
 * About "flush": the player flushes every processor both when the song jumps
 * (seek, next song) AND whenever the speed changes. We must clear the echo on
 * a jump but keep it on a speed change (or toggling would cut the reverb off
 * with a click). The flush tells us where in the song we are, so we compare
 * that with how far we've actually played.
 */
@OptIn(UnstableApi::class)
class SoundEffectsProcessor(
    /** True for the main player only: its sound drives the full player's bass glow (see [BassMeter]). */
    private val feedsBassMeter: Boolean = false,
    /** While volume normalising is on, the effect keeps the song's loudness (see [EffectsDsp.matchLoudness]). */
    private val normalizer: com.aura.music.player.loudness.NormalizerConfig? = null,
) : BaseAudioProcessor() {

    private val dsp = EffectsDsp()

    // Work buffers, made once: one block of samples at a time, never allocating while playing.
    private val inL = FloatArray(BlockFrames)
    private val inR = FloatArray(BlockFrames)
    private val outL = FloatArray(BlockFrames)
    private val outR = FloatArray(BlockFrames)

    private var channels = 0
    private var isFloat = false
    private var rate = 0

    // Where the last flush said we were, and how much we've played since.
    private var lastPeriodUid: Any? = null
    private var lastOffsetUs = 0L
    private var framesSinceFlush = 0L

    /** Safe to call from any thread; the audio picks it up within a few milliseconds. */
    fun setParams(params: DspParams) {
        dsp.params = params
    }

    /** The settings in use (copied to the crossfade helper so the old song keeps its sound). */
    val params: DspParams get() = dsp.params

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) &&
            inputAudioFormat.channelCount in 1..2 &&
            inputAudioFormat.sampleRate > 0
        // Anything unusual (surround sound, 24-bit…) just plays without the effect.
        if (!supported) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun isActive(): Boolean = super.isActive() && (dsp.params.on || !dsp.isBypassed)

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val format = inputAudioFormat
        channels = format.channelCount
        isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        if (format.sampleRate != rate && format.sampleRate > 0) {
            rate = format.sampleRate
            dsp.prepare(rate) // allocates, but only when the format changes
        }
        if (!isContinuation(streamMetadata)) dsp.clearTail()
        lastPeriodUid = streamMetadata.periodUid
        lastOffsetUs = streamMetadata.positionOffsetUs
        framesSinceFlush = 0
    }

    /**
     * True when this flush is just a speed change: same song, and the position it
     * reports is where we'd expect after playing [framesSinceFlush] frames.
     * A seek reports position 0, a new song a different song id.
     */
    private fun isContinuation(meta: AudioProcessor.StreamMetadata): Boolean =
        isContinuousFlush(
            offsetUs = meta.positionOffsetUs,
            periodUid = meta.periodUid,
            lastOffsetUs = lastOffsetUs,
            lastPeriodUid = lastPeriodUid,
            framesSinceFlush = framesSinceFlush,
            sampleRate = rate,
        )

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytesPerSample = if (isFloat) 4 else 2
        val frameBytes = channels * bytesPerSample
        val frames = if (channels == 0) 0 else inputBuffer.remaining() / frameBytes
        if (frames == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val byteCount = frames * frameBytes
        dsp.matchLoudness = normalizer?.enabled == true
        val output = replaceOutputBuffer(byteCount) // reuses its buffer once big enough
        if (!dsp.params.on && dsp.isBypassed) {
            val savedLimit = inputBuffer.limit()
            inputBuffer.limit(inputBuffer.position() + byteCount)
            output.put(inputBuffer)
            inputBuffer.limit(savedLimit)
            inputBuffer.position(savedLimit)
            framesSinceFlush += frames
            output.flip()
            return
        }
        var left = frames
        while (left > 0) {
            val n = minOf(left, BlockFrames)
            read(inputBuffer, n)
            dsp.process(inL, inR, outL, outR, n)
            if (feedsBassMeter) BassMeter.feed(outL, outR, n, rate)
            write(output, n)
            left -= n
        }
        inputBuffer.position(inputBuffer.limit()) // drop any half frame
        framesSinceFlush += frames
        output.flip()
    }

    private fun read(buffer: ByteBuffer, frames: Int) {
        if (isFloat) {
            for (i in 0 until frames) {
                val l = buffer.getFloat()
                inL[i] = l
                inR[i] = if (channels == 2) buffer.getFloat() else l
            }
        } else {
            for (i in 0 until frames) {
                val l = buffer.getShort() * ShortToFloat
                inL[i] = l
                inR[i] = if (channels == 2) buffer.getShort() * ShortToFloat else l
            }
        }
    }

    private fun write(buffer: ByteBuffer, frames: Int) {
        if (isFloat) {
            if (channels == 1) {
                for (i in 0 until frames) {
                    buffer.putFloat((outL[i] + outR[i]) * 0.5f)
                }
            } else {
                for (i in 0 until frames) {
                    buffer.putFloat(outL[i])
                    buffer.putFloat(outR[i])
                }
            }
        } else {
            if (channels == 1) {
                for (i in 0 until frames) {
                    buffer.putShort(toShort((outL[i] + outR[i]) * 0.5f))
                }
            } else {
                for (i in 0 until frames) {
                    buffer.putShort(toShort(outL[i]))
                    buffer.putShort(toShort(outR[i]))
                }
            }
        }
    }

    override fun onReset() {
        rate = 0
        lastPeriodUid = null
        lastOffsetUs = 0
        framesSinceFlush = 0
        dsp.reset()
    }

    companion object {
        /** Samples handled per inner step (about 20 ms); the work buffers are this big. */
        const val BlockFrames = 1024
        private const val ShortToFloat = 1f / 32768f

        /** How far off the reported position may be and still count as "the same spot". */
        private const val ToleranceUs = 300_000L

        private fun toShort(x: Float): Short = (x * 32767f).toInt().coerceIn(-32768, 32767).toShort()

        /** See [isContinuation]. Kept separate (no Media3 types) so it can be unit-tested. */
        fun isContinuousFlush(
            offsetUs: Long,
            periodUid: Any?,
            lastOffsetUs: Long,
            lastPeriodUid: Any?,
            framesSinceFlush: Long,
            sampleRate: Int,
        ): Boolean {
            if (offsetUs <= 0L || sampleRate <= 0) return false // a seek or a fresh start
            if (periodUid != lastPeriodUid) return false // a different song
            if (lastOffsetUs <= 0L) return true // last flush was a seek: we can't check, assume fine
            val expected = lastOffsetUs + framesSinceFlush * 1_000_000L / sampleRate
            return abs(offsetUs - expected) <= ToleranceUs
        }
    }
}
