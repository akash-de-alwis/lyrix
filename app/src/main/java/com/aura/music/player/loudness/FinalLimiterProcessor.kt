package com.aura.music.player.loudness

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * The last step of the app's sound chain, after slowed + reverb and the speed
 * changer: a [SoftLimiter] at −1 dBFS so the reverb, extra bass or 8D can never clip.
 * No delay, and exactly the same format and number of frames out as in.
 *
 * It is in the chain while normalising is on or an effect is on (so effects never
 * clip); with both off it is not in the chain and the sound is untouched.
 *
 * The main player's copy also measures what actually comes out per song
 * ([logOutput]), which is how the on-phone check reads the result of normalising.
 */
@OptIn(UnstableApi::class)
class FinalLimiterProcessor(
    private val config: NormalizerConfig,
    /** True while slowed + reverb (or another preset) is on. */
    private val effectsOn: () -> Boolean,
    private val logOutput: Boolean = false,
    /** The normaliser's current gain, for the log line. */
    private val gainDb: () -> Float = { 0f },
) : BaseAudioProcessor() {

    private val blocks = PcmBlocks(PcmBlocks.BlockFrames)
    private var limiter: SoftLimiter? = null
    private var meter: LoudnessMeter? = null
    private var rate = 0
    private var channels = 0
    private var isFloat = false
    private var active = false

    private var songId: String? = null
    private var lastLogFrames = 0L
    private var recentGain = 0f
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmBlocks.isSupported(inputAudioFormat.encoding, inputAudioFormat.channelCount, inputAudioFormat.sampleRate)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        active = config.enabled || effectsOn()
        return inputAudioFormat
    }

    override fun isActive(): Boolean = super.isActive() && active

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val format = inputAudioFormat
        if (format == AudioProcessor.AudioFormat.NOT_SET || format.sampleRate <= 0) {
            active = false
            return
        }
        isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        if (format.sampleRate != rate || format.channelCount != channels) {
            rate = format.sampleRate
            channels = format.channelCount
            limiter = SoftLimiter(rate)
            meter = if (logOutput) LoudnessMeter(rate, channels) else null
        }
        active = config.enabled || effectsOn()
        limiter?.reset()
        val id = songIdOf(streamMetadata)
        if (id != songId) {
            logNow("end")
            songId = id
            meter?.reset()
            lastLogFrames = 0
        }
    }

    private fun songIdOf(meta: AudioProcessor.StreamMetadata): String? {
        val uid = meta.periodUid ?: return songId
        if (meta.timeline.isEmpty) return songId
        return runCatching {
            meta.timeline.getWindow(meta.timeline.getPeriodByUid(uid, period).windowIndex, window).mediaItem.mediaId
        }.getOrNull()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val lim = limiter
        val frameBytes = channels * (if (isFloat) 4 else 2)
        val frames = if (frameBytes == 0) 0 else inputBuffer.remaining() / frameBytes
        if (frames == 0 || lim == null) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        lim.setCeilingDb(config.finalCeilingDb)
        val output = replaceOutputBuffer(frames * frameBytes)
        var left = frames
        while (left > 0) {
            val n = minOf(left, PcmBlocks.BlockFrames)
            blocks.read(inputBuffer, n, channels, isFloat)
            lim.process(blocks.left, blocks.right, n)
            meter?.add(blocks.left, blocks.right, n)
            blocks.write(output, blocks.left, blocks.right, 0, n, channels, isFloat)
            left -= n
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
        if (logOutput) recentGain = gainDb()
        val m = meter
        if (m != null && m.frames - lastLogFrames >= rate.toLong() * LogEverySeconds) {
            lastLogFrames = m.frames
            logNow("playing")
        }
    }

    private fun logNow(what: String) {
        val m = meter ?: return
        if (m.frames == 0L || songId == null) return
        Log.i(
            TAG,
            "out $what song=$songId after=%.1fs I=%.2f LUFS M=%.1f gain=%+.2f dB".format(
                m.seconds, m.integratedLufs(), m.momentaryLufs, recentGain,
            ),
        )
    }

    override fun onReset() {
        logNow("reset")
        active = false
        rate = 0
        channels = 0
        songId = null
        limiter = null
        meter = null
    }

    private companion object {
        const val TAG = "AuraLoudness"
        const val LogEverySeconds = 15
    }
}
