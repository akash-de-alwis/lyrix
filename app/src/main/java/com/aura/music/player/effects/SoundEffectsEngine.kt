package com.aura.music.player.effects

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.data.SoundEffectsRepository
import com.aura.music.domain.model.EffectSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Lives in the background player. Watches the saved effect settings and the
 * song playing, and applies them:
 *  - speed + pitch through ExoPlayer's PlaybackParameters (both the same number,
 *    which is exactly what playing a record slower does), gliding over ~0.35 s
 *    instead of jumping, so it sounds like a turntable slowing down, not a click;
 *  - the reverb/bass/8D numbers straight into [SoundEffectsProcessor].
 *
 * Runs on the main thread (like the player itself).
 */
@OptIn(UnstableApi::class)
class SoundEffectsEngine(
    private val player: ExoPlayer,
    private val processor: SoundEffectsProcessor,
    private val repository: SoundEffectsRepository,
    private val scope: CoroutineScope,
    /** Called with "is the effect on for this song" whenever that changes (for the notification). */
    private val onActiveChanged: (Boolean) -> Unit,
) {
    private val currentSongId = MutableStateFlow(player.currentMediaItem?.mediaId)
    private var lastSongId: String? = currentSongId.value
    private var speedGlide: Job? = null
    private var targetSpeed = 1f
    private var active: Boolean? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            currentSongId.value = mediaItem?.mediaId
        }
    }

    fun start() {
        player.addListener(listener)
        scope.launch {
            combine(repository.settings.filterNotNull(), currentSongId, ::Pair).collect { (settings, songId) ->
                val songChanged = songId != lastSongId
                lastSongId = songId
                apply(settings, songId, songChanged)
            }
        }
    }

    fun stop() {
        player.removeListener(listener)
        speedGlide?.cancel()
    }

    /**
     * Makes the player flush its sound chain, so each step re-checks whether it is on
     * (the volume normaliser and final limiter join or leave the chain only at a flush).
     * A tiny speed change and back does it: the player drains and flushes the chain
     * without a gap, and the change is far too small and short to hear.
     */
    fun refreshChain() {
        if (player.playbackState == Player.STATE_IDLE || player.currentMediaItem == null) return
        if (speedGlide?.isActive == true) return // the glide's own speed changes flush the chain anyway
        val speed = player.playbackParameters.speed
        setSpeed(speed + 0.001f)
        setSpeed(speed)
    }

    /** The notification button. */
    fun toggle() = repository.update { it.toggledFor(currentSongId.value) }

    private fun apply(settings: EffectSettings, songId: String?, songChanged: Boolean) {
        val on = settings.isOnFor(songId)
        val sound = settings.sound()
        val turnedOn = on && active != true
        processor.setParams(DspParams.of(sound, on))
        val target = settings.playbackSpeedFor(songId)
        // If turning on at 1.0x speed (e.g. 8D), nudge playbackParameters so ExoPlayer flushes
        // the AudioProcessorChain and picks up processor.isActive() == true.
        if (turnedOn && abs(player.playbackParameters.speed - target) <= 0.001f) {
            setSpeed(target + 0.001f)
            setSpeed(target)
        } else {
            // A new song (or nothing playing) gets its speed straight away; otherwise glide.
            glideSpeedTo(target, instant = songChanged || !player.isPlaying)
        }
        if (active != on) {
            active = on
            onActiveChanged(on)
        }
    }

    private fun glideSpeedTo(target: Float, instant: Boolean) {
        targetSpeed = target
        if (instant) {
            speedGlide?.cancel()
            if (abs(player.playbackParameters.speed - target) > 0.001f) setSpeed(target)
            return
        }
        if (speedGlide?.isActive == true) return // already gliding; it will follow the new target
        // Every speed change makes the player re-tune its speed changer, so move in small
        // steps about every 35 ms (not every frame): big steps first, then easing in.
        speedGlide = scope.launch {
            while (true) {
                val current = player.playbackParameters.speed
                val diff = targetSpeed - current
                if (abs(diff) <= MinStep) {
                    if (diff != 0f) setSpeed(targetSpeed)
                    break
                }
                val step = (diff * Easing).let { if (abs(it) < MinStep) MinStep * sign(diff) else it }
                setSpeed(current + step.coerceIn(-MaxStep, MaxStep))
                delay(StepMs)
            }
        }
    }

    /** Speed and pitch always move together: the "vinyl" sound. */
    private fun setSpeed(speed: Float) {
        player.playbackParameters = PlaybackParameters(speed, speed)
    }

    private companion object {
        // 1.0 → 0.85 takes about 10 steps ≈ 0.35 s.
        const val StepMs = 35L
        const val MaxStep = 0.03f
        const val MinStep = 0.004f
        const val Easing = 0.35f
    }
}
