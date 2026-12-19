package com.aura.music.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Where more songs come from when the queue is about to run out and "Keep
 * playing when the queue ends" is on: the last song's radio (see
 * [com.aura.music.data.recommend.RadioRepository.autoplay]).
 */
fun interface QueueContinuation {
    /** Songs to add after [lastSong]. [recent] are the queue's songs (newest last), to avoid repeats. */
    suspend fun moreSongs(lastSong: Song, recent: List<Song>): List<Song>

    companion object {
        val None = QueueContinuation { _, _ -> emptyList() }
    }
}

/**
 * Lives in the background player. When the last song in the queue starts (and
 * repeat is off), it asks [continuation] for more songs and adds them to the end,
 * so they follow on gaplessly (or with the crossfade) instead of the music stopping.
 */
class QueueExtender(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    private val continuation: () -> QueueContinuation,
    private val toMediaItem: (Song) -> MediaItem,
) {
    private var job: Job? = null
    private var askedFor: String? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = check()
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = check()
        override fun onRepeatModeChanged(repeatMode: Int) = check()
    }

    fun start() = player.addListener(listener)

    fun stop() {
        player.removeListener(listener)
        job?.cancel()
    }

    private fun check() {
        val current = player.currentMediaItem ?: return
        val isLast = player.nextMediaItemIndex == C.INDEX_UNSET && player.repeatMode == Player.REPEAT_MODE_OFF
        if (!isLast || !enabled() || askedFor == current.mediaId || job?.isActive == true) return
        askedFor = current.mediaId
        val recent = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() }
        job = scope.launch {
            val more = runCatching { continuation().moreSongs(current.toSong(), recent) }.getOrDefault(emptyList())
            // Only if this song is still playing AND still last: if the queue was refilled
            // meanwhile (e.g. by "Start radio"), these songs would be repeats.
            val stillLast = player.nextMediaItemIndex == C.INDEX_UNSET
            if (more.isNotEmpty() && stillLast && player.currentMediaItem?.mediaId == current.mediaId) {
                player.addMediaItems(more.map(toMediaItem))
            }
        }
    }
}
