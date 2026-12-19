package com.aura.music.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.data.SettingsRepository
import com.aura.music.data.loudness.LoudnessRepository
import com.aura.music.domain.model.AppSettings
import com.aura.music.player.loudness.LiveLoudness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The volume normaliser's helper in the player service (main thread):
 *  - copies "Normalise volume" and Quiet/Normal/Loud into the shared config the audio
 *    threads read, and after an on/off change makes the sound chain re-check which steps
 *    are on ([refreshChain]);
 *  - lowers the final limiter's ceiling a little while the equaliser boosts some bands;
 *  - saves each song's measured loudness once 20 seconds or more were heard (on pause,
 *    on song change and every 20 s), so next time its gain is right from the start;
 *  - publishes the gain on the playing song for the line under the setting.
 */
@OptIn(UnstableApi::class)
class LoudnessRunner(
    private val player: ExoPlayer,
    private val repository: LoudnessRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    /** Makes the player flush its sound chain (see SoundEffectsEngine.refreshChain). */
    private val refreshChain: () -> Unit,
) {
    /** Saving runs on its own scope so it finishes even while the service shuts down. */
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ticker: Job? = null
    private var refreshJob: Job? = null
    private val config get() = repository.config

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveLive()
            tick()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = tick()
    }

    fun start() {
        player.addListener(listener)
        scope.launch {
            var first = true
            settings.settings.filterNotNull()
                .map { Triple(it.normalizeVolume, it.loudnessLevel.targetLufs, ceilingFor(it)) }
                .distinctUntilChanged()
                .collect { (on, target, ceiling) ->
                    val switched = on != config.enabled
                    config.enabled = on
                    config.targetLufs = target
                    config.finalCeilingDb = ceiling
                    // The first value is the saved setting: the chain isn't built yet, nothing to refresh.
                    if (switched && (!first || player.playbackState != Player.STATE_IDLE)) {
                        refreshJob?.cancel()
                        // Let the gain glide to its new value (0.25 s) before the step leaves the chain.
                        refreshJob = scope.launch {
                            delay(REFRESH_DELAY_MS)
                            refreshChain()
                        }
                    }
                    first = false
                    tick()
                }
        }
        ticker = scope.launch {
            while (isActive) {
                tick()
                delay(TICK_MS)
            }
        }
    }

    fun stop() {
        player.removeListener(listener)
        ticker?.cancel()
        refreshJob?.cancel()
        saveLive()
        repository.setApplying(null)
    }

    private var lastSaveCheck = 0L

    /** Updates the live line, and saves finished songs (and the current one every 20 s). */
    private fun tick() {
        val live = repository.book.live
        val current = player.currentMediaItem?.mediaId
        repository.setApplying(
            if (config.enabled && player.isPlaying && live != null && live.songId == current) live.gainDb else null,
        )
        while (true) {
            val done = repository.book.finished.poll() ?: break
            save(done)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSaveCheck >= SAVE_EVERY_MS) {
            lastSaveCheck = now
            saveLive()
        }
    }

    private fun saveLive() {
        repository.book.live?.let(::save)
    }

    private fun save(live: LiveLoudness) {
        if (live.songId == null) return
        val duration = durationOf(live.songId)
        saveScope.launch {
            withContext(NonCancellable) { runCatching { repository.savePlayback(live, duration) } }
        }
    }

    /** The song's length in seconds, from the queue (0 = unknown). */
    private fun durationOf(songId: String): Float {
        if (player.currentMediaItem?.mediaId == songId && player.duration != C.TIME_UNSET) return player.duration / 1000f
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            if (item.mediaId == songId) return (item.mediaMetadata.durationMs ?: 0L) / 1000f
        }
        return 0f
    }

    companion object {
        private const val TICK_MS = 1_000L
        private const val SAVE_EVERY_MS = 20_000L
        private const val REFRESH_DELAY_MS = 350L

        /**
         * The final limiter's ceiling. The phone's equaliser works after the app hands the
         * sound over, so nothing in the app can come after it; while it boosts some bands we
         * leave a little room instead (half the biggest boost, at most 3 dB).
         */
        fun ceilingFor(s: AppSettings): Float {
            val eq = s.equalizer
            if (!eq.enabled) return -1f
            val bandBoostDb = (eq.bandLevels.maxOrNull() ?: 0).coerceAtLeast(0) / 100f
            val bassDb = eq.bassBoost * 6f
            val headroom = (maxOf(bandBoostDb, bassDb) * 0.5f).coerceAtMost(3f)
            return -1f - headroom
        }
    }
}
