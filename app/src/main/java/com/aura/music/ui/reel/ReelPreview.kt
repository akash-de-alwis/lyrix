package com.aura.music.ui.reel

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.data.reel.ReelSong
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.player.effects.DspParams
import com.aura.music.player.effects.EffectsRenderersFactory
import com.aura.music.player.effects.PlayerAudio
import com.aura.music.player.loudness.KnownLoudness
import com.aura.music.player.loudness.LoudnessBook
import com.aura.music.player.loudness.NormalizerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The reel's live preview: what the export will sound and look like.
 *
 *  - Music: its own ExoPlayer with the PLAYER'S sound chain ([PlayerAudio]: normaliser →
 *    slowed + reverb → speed/pitch → final limiter), so it sounds like the export. It asks for
 *    audio focus, so the main player pauses while the preview plays.
 *  - Picture: a second, silent ExoPlayer for a video (its own sound only when "Original sound"
 *    is on, at that volume). A photo is just shown.
 *
 * Both follow the REEL's clock (output time). The music player runs at the effect's speed, so
 * its position ÷ speed = reel time; the video is nudged back in step if it drifts > 120 ms.
 * At the end of the reel both go back to the start and keep playing (a loop).
 */
@OptIn(UnstableApi::class)
class ReelPreview(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val config = NormalizerConfig()
    private val book = LoudnessBook()
    private val audio = PlayerAudio(config, book, main = false)

    val music: ExoPlayer = ExoPlayer.Builder(app, EffectsRenderersFactory(app, audio))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ true,
        )
        .build()

    val video: ExoPlayer = ExoPlayer.Builder(app).build().apply { volume = 0f }

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    /** 0..1 through the reel. */
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private var media: ReelMedia? = null
    private var trimStartUs = 0L
    private var song: ReelSong? = null
    private var clipStartUs = 0L
    private var lengthUs = ReelTiming.DEFAULT_LENGTH_US
    private var speed = 1f
    private var originalVolume = 0f
    private var ticker: Job? = null

    init {
        // The music losing focus (a call, another app) pauses the whole preview.
        music.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying && _playing.value && music.playbackState == Player.STATE_READY && !music.playWhenReady) pause()
            }
        })
    }

    fun attach(view: TextureView) = video.setVideoTextureView(view)

    fun detach(view: TextureView) = video.clearVideoTextureView(view)

    /** The picture part: a video's trimmed range (a photo needs no player). */
    fun setPicture(media: ReelMedia?, trimStartUs: Long, trimEndUs: Long) {
        val changed = media?.uri != this.media?.uri || trimStartUs != this.trimStartUs
        this.media = media
        this.trimStartUs = trimStartUs
        if (media == null || !media.isVideo) {
            video.clearMediaItems()
            return
        }
        if (changed || video.mediaItemCount == 0) {
            val item = MediaItem.Builder()
                .setUri(Uri.parse(media.uri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionUs(trimStartUs).setEndPositionUs(trimEndUs).build(),
                )
                .build()
            video.setMediaItem(item)
            video.prepare()
            seekAllTo(0L)
        }
    }

    /** The music part: from [clipStartUs] in the song. */
    fun setMusic(song: ReelSong?, clipStartUs: Long, lengthUs: Long) {
        val changed = song?.song?.id != this.song?.song?.id || clipStartUs != this.clipStartUs
        this.song = song
        this.clipStartUs = clipStartUs
        this.lengthUs = lengthUs
        if (song == null) {
            music.clearMediaItems()
            return
        }
        if (!song.analysis.lufs.isNaN()) book.put(song.song.id, KnownLoudness(song.analysis.lufs, 600f, 1f))
        if (changed || music.mediaItemCount == 0) {
            val item = MediaItem.Builder()
                .setMediaId(song.song.id) // the normaliser finds the song's loudness by this id
                .setUri(Uri.fromFile(song.file))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionUs(clipStartUs).build())
                .build()
            music.setMediaItem(item)
            music.prepare()
            seekAllTo(0L)
        }
    }

    fun setLength(lengthUs: Long) {
        this.lengthUs = lengthUs
    }

    /** The sound option, normalising and the video's own sound. Heard at once. */
    fun setSound(effects: EffectSettings, normalize: Boolean, originalVolume: Float) {
        val wasNormalizing = config.enabled
        val wasOn = audio.effects.params.on
        config.enabled = normalize
        audio.effects.setParams(DspParams.of(effects.sound(), effects.enabled))
        val newSpeed = if (effects.enabled) effects.sound().speed else 1f
        val position = outputPositionUs()
        val speedChanged = abs(newSpeed - speed) > 0.0005f
        speed = newSpeed
        if (speedChanged) {
            music.playbackParameters = PlaybackParameters(speed, speed)
            // Same reel moment at the new speed.
            if (music.mediaItemCount > 0) music.seekTo((position * speed / 1000).toLong())
        } else if (wasNormalizing != normalize || wasOn != effects.enabled) {
            // The normaliser (and an effect at 1.0×, like 8D) joins or leaves the chain only at a flush:
            // a tiny speed nudge makes one (as the player does).
            music.playbackParameters = PlaybackParameters(speed + 0.001f, speed + 0.001f)
            music.playbackParameters = PlaybackParameters(speed, speed)
        }
        this.originalVolume = originalVolume
        video.volume = originalVolume
    }

    /** Where the reel is now (µs of reel time). */
    fun outputPositionUs(): Long = when {
        song != null && music.mediaItemCount > 0 -> (music.currentPosition * 1000L / speed).toLong()
        media?.isVideo == true -> video.currentPosition * 1000L
        else -> (_progress.value * lengthUs).toLong()
    }

    fun toggle() = if (_playing.value) pause() else play()

    fun play() {
        if (lengthUs <= 0) return
        if (outputPositionUs() >= lengthUs - 50_000L) seekAllTo(0L)
        _playing.value = true
        val pos = outputPositionUs()
        if (media?.isVideo == true) video.seekTo(pos / 1000)
        music.playWhenReady = true
        video.playWhenReady = true
        startTicker()
    }

    fun pause() {
        _playing.value = false
        music.playWhenReady = false
        video.playWhenReady = false
        ticker?.cancel()
    }

    /** Back to the start of the reel (after a change that moves it). */
    fun restart() {
        seekAllTo(0L)
        _progress.value = 0f
    }

    private fun seekAllTo(outputUs: Long) {
        if (music.mediaItemCount > 0) music.seekTo((outputUs * speed / 1000).toLong())
        if (video.mediaItemCount > 0) video.seekTo(outputUs / 1000)
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            // A photo with no song yet has no player to count time: count it here.
            var lastTick = System.nanoTime()
            var stillUs = (_progress.value * lengthUs).toLong()
            while (isActive) {
                val now = System.nanoTime()
                val hasClock = (song != null && music.mediaItemCount > 0) || media?.isVideo == true
                if (!hasClock) stillUs += (now - lastTick) / 1000
                lastTick = now
                val pos = if (hasClock) outputPositionUs() else stillUs
                if (pos >= lengthUs) {
                    seekAllTo(0L)
                    stillUs = 0L
                    _progress.value = 0f
                } else {
                    _progress.value = (pos.toFloat() / lengthUs).coerceIn(0f, 1f)
                    // Keep the picture with the music.
                    if (song != null && media?.isVideo == true && music.isPlaying) {
                        val drift = video.currentPosition - pos / 1000
                        if (abs(drift) > 120) video.seekTo(pos / 1000)
                    }
                }
                delay(40)
            }
        }
    }

    fun release() {
        scope.cancel()
        music.release()
        video.release()
    }
}
