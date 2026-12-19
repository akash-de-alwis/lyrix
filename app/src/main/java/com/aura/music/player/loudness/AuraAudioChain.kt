package com.aura.music.player.loudness

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * The player's sound chain, in order:
 *
 *   [first] (normaliser, slowed + reverb) → silence skipping → speed/pitch (Sonic) → [last] (final limiter)
 *
 * Media3's standard chain only lets our steps go BEFORE the speed changer; this wraps it
 * and adds [last] after it. Speed, silence skipping and the position maths are still done
 * by Media3's own chain ([inner]); [last] never changes the number of frames, so the
 * playing position stays exact.
 */
@OptIn(UnstableApi::class)
class AuraAudioChain(first: Array<AudioProcessor>, last: AudioProcessor) : AudioProcessorChain {
    private val inner = DefaultAudioSink.DefaultAudioProcessorChain(*first)
    private val all: Array<AudioProcessor> = inner.audioProcessors + last

    override fun getAudioProcessors(): Array<AudioProcessor> = all

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters =
        inner.applyPlaybackParameters(playbackParameters)

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = inner.applySkipSilenceEnabled(skipSilenceEnabled)

    override fun getMediaDuration(playoutDuration: Long): Long = inner.getMediaDuration(playoutDuration)

    override fun getSkippedOutputFrameCount(): Long = inner.skippedOutputFrameCount
}
