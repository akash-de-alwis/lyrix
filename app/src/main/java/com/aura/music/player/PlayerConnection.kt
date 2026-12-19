package com.aura.music.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aura.music.data.youtube.StreamResolver
import com.aura.music.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class RepeatMode { Off, All, One }

/**
 * What the screens need to know about playback. The playing position is NOT in
 * here (see [PlaybackProgress]) so screens don't redraw everything twice a second.
 */
data class PlaybackState(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    /** True while waiting for the internet (finding the link, or buffering). */
    val isLoading: Boolean = false,
    val durationMs: Long = 0,
    /** The queue in the order it was built (the player's own list). */
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    /** Queue positions in the order they will play. Same as 0, 1, 2… unless shuffle is on. */
    val playOrder: List<Int> = emptyList(),
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.Off,
    /** What "next" / "previous" would switch to (null at the ends of the queue). */
    val nextSong: Song? = null,
    val previousSong: Song? = null,
)

/**
 * Where the song is, measured at a moment in time. Screens work out the exact
 * position for every frame from this, so the progress bar glides smoothly
 * instead of jumping each time the player reports in.
 */
data class PlaybackProgress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** True while the position is actually moving forward (playing, not buffering). */
    val isAdvancing: Boolean = false,
    val speed: Float = 1f,
    /** [System.nanoTime] when [positionMs] was read. */
    val measuredAtNanos: Long = 0,
) {
    fun positionAt(nowNanos: Long): Long {
        if (!isAdvancing) return positionMs
        val elapsedMs = ((nowNanos - measuredAtNanos).coerceAtLeast(0) / 1_000_000.0 * speed).toLong()
        val position = positionMs + elapsedMs
        return if (durationMs > 0) position.coerceAtMost(durationMs) else position
    }
}

/**
 * The app's remote control for [PlaybackService]. Screens call these methods;
 * the service does the actual playing, so it survives the app being closed.
 *
 * The queue is the player's own playlist:
 *  - [playNow]: put the song right after the current one and jump to it
 *  - [playNext]: put it right after the current one (plays when this song ends)
 *  - [addToQueue]: put it at the very end
 */
class PlayerConnection(
    private val context: Context,
    private val resolver: StreamResolver,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _source = MutableStateFlow<PlaySource?>(null)

    /** Where the queue came from ("Playing from …"); null when unknown. Kept while the app process lives. */
    val source: StateFlow<PlaySource?> = _source.asStateFlow()

    /** Remembers where the queue being started now came from. */
    fun setSource(source: PlaySource?) {
        _source.value = source
    }

    private var controller: MediaController? = null
    private var connecting: Job? = null
    private var ticker: Job? = null

    /** Connects to the service (starting it if needed). Safe to call many times. */
    fun connect() {
        if (controller != null || connecting?.isActive == true) return
        connecting = scope.launch { awaitController() }
    }

    private suspend fun awaitController(): MediaController {
        controller?.let { return it }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            // The player shut down (app swiped away from Recent apps): forget this remote control
            // so the next screen that needs the player starts it again and gets the saved queue.
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (this@PlayerConnection.controller !== controller) return
                    this@PlayerConnection.controller = null
                    ticker?.cancel()
                    _state.value = PlaybackState()
                    _progress.value = PlaybackProgress()
                    controller.release()
                }
            })
            .buildAsync()
        val built = suspendCancellableCoroutine { cont ->
            future.addListener(
                { runCatching { future.get() }.fold(cont::resume, cont::resumeWithException) },
                ContextCompat.getMainExecutor(context),
            )
            cont.invokeOnCancellation { future.cancel(true) }
        }
        controller?.let { built.release(); return it } // someone else won the race
        controller = built
        built.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = refresh()
        })
        refresh()
        return built
    }

    /** Runs [action] once connected. */
    private fun withPlayer(action: (MediaController) -> Unit) {
        scope.launch { runCatching { awaitController() }.onSuccess(action) }
    }

    /** After an error the player stops and waits; this wakes it up again. */
    private fun MediaController.wakeIfStopped() {
        if (playbackState == Player.STATE_IDLE) {
            PlaybackErrors.clear()
            prepare()
        }
    }

    fun playNow(song: Song) = withPlayer { p ->
        PlaybackErrors.clear()
        if (p.mediaItemCount == 0) {
            p.setMediaItem(song.toMediaItem())
        } else {
            val at = p.currentMediaItemIndex + 1
            p.addMediaItem(at, song.toMediaItem())
            p.seekToDefaultPosition(at)
        }
        p.prepare()
        p.play()
    }

    /**
     * Replaces the queue with a whole list (an album, a playlist, Liked Songs…)
     * and starts at [startIndex]. With [shuffle] the list plays in a random
     * order, starting from a random song.
     */
    fun playAll(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) = withPlayer { p ->
        if (songs.isEmpty()) return@withPlayer
        PlaybackErrors.clear()
        val start = if (shuffle) songs.indices.random() else startIndex.coerceIn(songs.indices)
        // Shuffle is switched off first so the new list's shuffle order is made fresh, starting at [start].
        p.shuffleModeEnabled = false
        p.setMediaItems(songs.map { it.toMediaItem() }, start, 0L)
        p.shuffleModeEnabled = shuffle
        p.prepare()
        p.play()
    }

    /**
     * "Start radio": [seed] followed by [songs]. If [seed] is the song playing right now it
     * simply keeps playing (no restart) and the rest of the queue is replaced by the radio.
     */
    fun playRadio(seed: Song, songs: List<Song>) = withPlayer { p ->
        if (p.currentMediaItem?.mediaId != seed.id) return@withPlayer playAll(listOf(seed) + songs, 0, false)
        PlaybackErrors.clear()
        p.shuffleModeEnabled = false
        val current = p.currentMediaItemIndex
        if (current + 1 < p.mediaItemCount) p.removeMediaItems(current + 1, p.mediaItemCount)
        if (current > 0) p.removeMediaItems(0, current)
        p.addMediaItems(songs.map { it.toMediaItem() })
        p.wakeIfStopped()
        p.play()
    }

    fun playNext(song: Song) = withPlayer { p ->
        if (p.mediaItemCount == 0) return@withPlayer playNow(song)
        p.addMediaItem(p.currentMediaItemIndex + 1, song.toMediaItem())
        resolver.prefetch(song.id)
    }

    fun addToQueue(song: Song) = withPlayer { p ->
        if (p.mediaItemCount == 0) return@withPlayer playNow(song)
        p.addMediaItem(song.toMediaItem())
    }
    fun togglePlayPause() = withPlayer { p ->
        // "Wants to play" includes still loading, so a tap while loading cancels it (the button shows pause then).
        val wantsToPlay = p.playWhenReady && p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED
        if (wantsToPlay) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
            p.play()
        }
    }

    fun seekTo(positionMs: Long) = withPlayer { p ->
        p.seekTo(positionMs.coerceAtLeast(0))
        p.wakeIfStopped()
    }

    /** The "next" button. */
    fun skipNext() = withPlayer { p ->
        p.seekToNext()
        p.wakeIfStopped()
    }

    /** The "previous" button: restarts the song if it's past the first few seconds, otherwise goes back one. */
    fun skipPrevious() = withPlayer { p ->
        p.seekToPrevious()
        p.wakeIfStopped()
    }

    /** Swiping the artwork always changes song (never just restarts it). */
    fun skipToNextSong() = withPlayer { p ->
        p.seekToNextMediaItem()
        p.wakeIfStopped()
    }

    fun skipToPreviousSong() = withPlayer { p ->
        p.seekToPreviousMediaItem()
        p.wakeIfStopped()
    }

    fun toggleShuffle() = withPlayer { p -> p.shuffleModeEnabled = !p.shuffleModeEnabled }

    /** Off → repeat the whole queue → repeat this one song → off. */
    fun cycleRepeat() = withPlayer { p ->
        p.repeatMode = when (p.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Jump to a song in the queue. [index] is its queue position (see [PlaybackState.queue]). */
    fun playQueueItem(index: Int) = withPlayer { p ->
        if (index !in 0 until p.mediaItemCount) return@withPlayer
        PlaybackErrors.clear()
        p.seekToDefaultPosition(index)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
    }

    /** Drag-to-reorder. Positions are in play order, as the queue sheet lists them. */
    fun moveInPlayOrder(from: Int, to: Int) = withPlayer { p ->
        if (from == to) return@withPlayer
        p.sendCustomCommand(QueueCommands.Move, QueueCommands.moveArgs(from, to))
    }

    /** Swipe-to-remove. The playing song can't be removed (skip it instead). */
    fun removeQueueItem(index: Int) = withPlayer { p ->
        if (index in 0 until p.mediaItemCount && index != p.currentMediaItemIndex) p.removeMediaItem(index)
    }

    /** Empties the queue except for the song playing right now. */
    fun clearQueue() = withPlayer { p ->
        val current = p.currentMediaItemIndex
        if (current == C.INDEX_UNSET || p.mediaItemCount == 0) return@withPlayer
        if (current + 1 < p.mediaItemCount) p.removeMediaItems(current + 1, p.mediaItemCount)
        if (current > 0) p.removeMediaItems(0, current)
    }

    /** "Try again" after an error: fetch a fresh link and pick up where it stopped. */
    fun retry() = withPlayer { p ->
        PlaybackErrors.clear()
        p.currentMediaItem?.mediaId?.let(resolver::invalidate)
        p.prepare()
        p.play()
    }

    private fun refresh() {
        val p = controller ?: return
        val queue = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).toSong() }
        val current = p.currentMediaItem?.toSong()
        if (queue.isEmpty()) _source.value = null
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: current?.durationMs ?: 0
        _state.value = PlaybackState(
            current = current,
            isPlaying = p.isPlaying,
            isLoading = p.playWhenReady && p.playbackState == Player.STATE_BUFFERING,
            durationMs = duration,
            queue = queue,
            currentIndex = p.currentMediaItemIndex,
            playOrder = playOrder(p.currentTimeline, p.shuffleModeEnabled),
            shuffleEnabled = p.shuffleModeEnabled,
            repeatMode = when (p.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.All
                Player.REPEAT_MODE_ONE -> RepeatMode.One
                else -> RepeatMode.Off
            },
            nextSong = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(queue::getOrNull),
            previousSong = p.previousMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(queue::getOrNull),
        )
        publishProgress(p, duration)

        // While music plays, re-check the real position once a second to correct any drift.
        if (p.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive && controller?.isPlaying == true) {
                    delay(1000)
                    controller?.let { c -> publishProgress(c, _state.value.durationMs) }
                }
            }
        }
    }

    private fun publishProgress(p: MediaController, durationMs: Long) {
        _progress.value = PlaybackProgress(
            positionMs = p.currentPosition,
            durationMs = durationMs,
            isAdvancing = p.isPlaying,
            speed = p.playbackParameters.speed,
            measuredAtNanos = System.nanoTime(),
        )
    }

    private fun playOrder(timeline: Timeline, shuffle: Boolean): List<Int> = buildList {
        if (timeline.isEmpty) return@buildList
        var index = timeline.getFirstWindowIndex(shuffle)
        while (index != C.INDEX_UNSET && size < timeline.windowCount) {
            add(index)
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle)
        }
    }
}
