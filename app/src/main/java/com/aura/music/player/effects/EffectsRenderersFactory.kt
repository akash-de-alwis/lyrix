package com.aura.music.player.effects

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.aura.music.player.loudness.AuraAudioChain
import com.aura.music.player.loudness.FinalLimiterProcessor
import com.aura.music.player.loudness.LoudnessBook
import com.aura.music.player.loudness.NormalizerConfig
import com.aura.music.player.loudness.NormalizerProcessor

/**
 * One player's own sound steps (the main player and the crossfade helper each get one):
 *
 *   decoded song → [normalizer] (+ true-peak limiter) → [effects] (slowed + reverb, bass, 8D)
 *     → silence skipping → speed/pitch (Sonic) → [finalLimiter] → phone (equaliser) → speaker
 *
 * [main] = the main player: it measures songs, drives the bass glow and logs the result.
 */
@OptIn(UnstableApi::class)
class PlayerAudio(config: NormalizerConfig, book: LoudnessBook, main: Boolean) {
    val normalizer = NormalizerProcessor(config, book, measures = main)
    val effects = SoundEffectsProcessor(feedsBassMeter = main, normalizer = config)
    val finalLimiter = FinalLimiterProcessor(
        config = config,
        effectsOn = { effects.params.on },
        logOutput = main,
        gainDb = { normalizer.gainDb },
    )

    fun chain() = AuraAudioChain(arrayOf(normalizer, effects), finalLimiter)
}

/**
 * The standard ExoPlayer set-up, except the audio output uses our sound chain
 * (see [PlayerAudio]).
 */
@OptIn(UnstableApi::class)
class EffectsRenderersFactory(
    context: Context,
    private val audio: PlayerAudio,
) : DefaultRenderersFactory(context) {

    @Suppress("DEPRECATION") // the replacement API in Media3 1.11 is still experimental
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            // Speed and pitch are done by Media3's own Sonic in software, so they sound the same on every phone.
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(audio.chain())
            .build()
}
