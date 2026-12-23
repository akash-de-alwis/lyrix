package com.aura.music.player.loudness

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Plugs [NormalizerDsp] into the player. It is the FIRST of the app's sound steps:
 *
 *   decoded song → [NormalizerProcessor] → slowed + reverb → speed/pitch → [FinalLimiterProcessor] → phone
 *
 * Rules it keeps (an earlier processor that broke them made songs play too fast):
 *  - It never changes the sample rate, channel count or sample format.
 *  - Every frame that goes in comes out, exactly once. Because the limiter looks
 *    3 ms ahead, the first 3 ms after a flush come out a moment later and the last
 *    3 ms are handed over when the stream ends ([onQueueEndOfStream] → [getOutput]);
 *    the total count is always the same as what came in.
 *  - When the setting is off it is not in the chain at all ([isActive] false), so the
 *    sound passes through untouched.
 *
 * Which song the sound belongs to comes with each flush: the player says which part
 * of its playlist ("period") follows, and the playlist tells us that item's song id.
 * A seek or speed change flushes with the same song; a new song with a new one.
 *
 * Switching on/off takes effect at the next flush (the player service makes one by
 * nudging the speed, see SoundEffectsEngine.refreshChain).
 */
@OptIn(UnstableApi::class)
class NormalizerProcessor(
    private val config: NormalizerConfig,
    book: LoudnessBook,
    measures: Boolean,
    /**
     * The song this sound belongs to, when it doesn't come from a player's playlist (the reel
     * creator renders one clip by itself, so there is no playlist to ask). Null = ask the flush.
     */
    private val fixedSongId: String? = null,
) : BaseAudioProcessor() {

    private val dsp = NormalizerDsp(config, book, measures)
    private val measuresForLog = measures
    private val blocks = PcmBlocks(PcmBlocks.BlockFrames)

    private var channels = 0
    private var isFloat = false
    private var active = false
    private var hasSong = false
    private var lastSongId: String? = null

    /** Silent frames still to drop at the start of the stream (the limiter's look-ahead). */
    private var toSkip = 0

    /** Frames still inside the limiter after the stream ended, to hand over in [getOutput]. */
    private var pendingTail = false

    private val period = Timeline.Period()
    private val window = Timeline.Window()

    // Frames in and out since the last flush (logged: they must always end up equal).
    private var framesIn = 0L
    private var framesOut = 0L

    /** The gain in use right now (dB), for logs. */
    val gainDb: Float get() = dsp.gainDb

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmBlocks.isSupported(inputAudioFormat.encoding, inputAudioFormat.channelCount, inputAudioFormat.sampleRate)) {
            return AudioProcessor.AudioFormat.NOT_SET // unusual formats play untouched
        }
        // A new format is always followed by a flush, which keeps this up to date.
        active = config.enabled
        return inputAudioFormat // exactly the same format out
    }

    override fun isActive(): Boolean = super.isActive() && active

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val format = inputAudioFormat
        pendingTail = false
        if (format == AudioProcessor.AudioFormat.NOT_SET || format.sampleRate <= 0) {
            active = false
            return
        }
        channels = format.channelCount
        isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        dsp.prepare(format.sampleRate, channels)
        val wasActive = active
        active = config.enabled
        val songId = songIdOf(streamMetadata)
        val durationSeconds = window.durationUs.let { if (songId != null && it > 0) it / 1_000_000.0 else 0.0 }
        val start = when {
            !hasSong || songId != lastSongId -> NormalizerDsp.Start.NewSong
            active && !wasActive -> NormalizerDsp.Start.Enabled
            else -> NormalizerDsp.Start.SameSong
        }
        hasSong = true
        lastSongId = songId
        dsp.startSong(songId, start, durationSeconds)
        toSkip = dsp.latencyFrames
        if (measuresForLog) runCatching {
            android.util.Log.i(
                "AuraLoudness",
                "flush song=$songId start=$start active=$active offsetUs=${streamMetadata.positionOffsetUs} gain=%+.2f dB (since last flush: in=$framesIn out=$framesOut)".format(dsp.gainDb),
            )
        }
        framesIn = 0
        framesOut = 0
    }

    /** The song id of the playlist item the coming sound belongs to, or null if unknown. */
    private fun songIdOf(meta: AudioProcessor.StreamMetadata): String? {
        if (fixedSongId != null) return fixedSongId
        val uid = meta.periodUid ?: return null
        val timeline = meta.timeline
        if (timeline.isEmpty) return null
        return runCatching {
            val windowIndex = timeline.getPeriodByUid(uid, period).windowIndex
            timeline.getWindow(windowIndex, window).mediaItem.mediaId
        }.getOrNull()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = channels * (if (isFloat) 4 else 2)
        val frames = if (frameBytes == 0) 0 else inputBuffer.remaining() / frameBytes
        if (frames == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        // Frames that come out of this call: all of them, minus the silent start.
        val skipNow = minOf(toSkip, frames)
        val outFrames = frames - skipNow
        val output = if (outFrames > 0) replaceOutputBuffer(outFrames * frameBytes) else null
        var left = frames
        while (left > 0) {
            val n = minOf(left, PcmBlocks.BlockFrames)
            blocks.read(inputBuffer, n, channels, isFloat)
            dsp.process(blocks.left, blocks.right, blocks.outLeft, blocks.outRight, n)
            val skip = minOf(toSkip, n)
            toSkip -= skip
            if (output != null && n > skip) blocks.write(output, blocks.outLeft, blocks.outRight, skip, n - skip, channels, isFloat)
            left -= n
        }
        inputBuffer.position(inputBuffer.limit()) // drop any half frame
        framesIn += frames
        framesOut += outFrames
        output?.flip()
    }

    override fun onQueueEndOfStream() {
        pendingTail = true
    }

    /**
     * After the end of the stream: hand over the last few milliseconds still inside the
     * limiter. Done here (not in [onQueueEndOfStream]) because the pipeline only asks for
     * output once our previous output has been fully taken.
     */
    override fun getOutput(): ByteBuffer {
        if (pendingTail && !hasPendingOutput()) {
            pendingTail = false
            val held = dsp.latencyFrames - toSkip // fewer if the stream was shorter than the look-ahead
            if (held > 0) {
                val frameBytes = channels * (if (isFloat) 4 else 2)
                val output = replaceOutputBuffer(held * frameBytes)
                var remaining = dsp.latencyFrames
                while (remaining > 0) {
                    val n = minOf(remaining, PcmBlocks.BlockFrames)
                    dsp.drain(blocks.outLeft, blocks.outRight, n)
                    val skip = minOf(toSkip, n)
                    toSkip -= skip
                    if (n > skip) blocks.write(output, blocks.outLeft, blocks.outRight, skip, n - skip, channels, isFloat)
                    remaining -= n
                }
                framesOut += held
                output.flip()
            }
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && !pendingTail

    override fun onReset() {
        active = false
        hasSong = false
        lastSongId = null
        pendingTail = false
        toSkip = 0
    }
}
