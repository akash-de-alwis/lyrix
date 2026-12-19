package com.aura.music.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.aura.music.AuraActivity
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.youtube.asMusicException
import com.aura.music.domain.model.ErrorKind
import com.aura.music.player.effects.EffectsRenderersFactory
import com.aura.music.player.effects.PlayerAudio
import com.aura.music.player.effects.SoundEffectsEngine
import com.aura.music.player.effects.PlatformEqualizer
import com.aura.music.domain.model.MusicException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.aura.music.data.LauncherIconSwitcher

/**
 * The background music player. It runs as an Android "media service", which is
 * what lets music keep playing with the screen off or the app closed, and what
 * gives us the notification, lock-screen and Bluetooth/headphone controls for free.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val graph by lazy { appGraph }

    /** Songs we already retried once after YouTube refused an old link, so we never loop forever. */
    private val retriedOnce = HashSet<String>()

    /** Background work that outlives a single call (saving play history). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listens = ListenTracker()
    private val handler = Handler(Looper.getMainLooper())

    /**
     * The main player's sound steps: volume normaliser → slowed + reverb → speed → final limiter
     * (see [PlayerAudio]). The normaliser settings and known song loudness are shared app-wide.
     */
    private val audio by lazy { PlayerAudio(graph.loudness.config, graph.loudness.book, main = true) }
    private val effectsProcessor get() = audio.effects
    private var effects: SoundEffectsEngine? = null
    private var loudness: LoudnessRunner? = null
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Phase 6 extras, all driven from here so they work with the screen off.
    private val equalizer = PlatformEqualizer()
    private var crossfader: Crossfader? = null
    private var sleepRunner: SleepTimerRunner? = null
    private var queueExtender: QueueExtender? = null

    override fun onCreate() {
        super.onCreate()

        // How audio bytes are fetched:
        //   ResolvingDataSource: swaps "aura-yt://<id>" for the downloaded file if there is one,
        //                        otherwise for a fresh YouTube link, right before loading
        //   DefaultDataSource:   reads files from the phone; hands web links on to…
        //   ChunkedDataSource:   downloads that link in 1 MB pieces (much faster from YouTube)
        //   OkHttpDataSource:    does the actual download, with YouTube's required headers added
        val http = OkHttpDataSource.Factory(graph.streamHttp)
        val chunked = ChunkedDataSource.Factory(http)
        val filesOrWeb = DefaultDataSource.Factory(this, chunked)
        val resolving = ResolvingDataSource.Factory(filesOrWeb) { spec ->
            if (spec.uri.scheme != YOUTUBE_SCHEME) return@Factory spec
            // Downloaded: play the saved file. No internet and no link lookup needed, and the
            // sound effects work the same (they sit after the decoder, whatever the source).
            graph.downloads.localFile(spec.uri.host.orEmpty())?.let { file ->
                return@Factory spec.withUri(android.net.Uri.fromFile(file))
            }
            // "Stream on Wi-Fi only": refuse to download music over mobile data.
            if (graph.settings.currentBlocking().wifiOnly && graph.network.isOnMobileData()) throw MusicException(ErrorKind.WifiOnly)
            val videoId = spec.uri.host.orEmpty()
            val audio = try {
                graph.streamResolver.resolveBlocking(videoId)
            } catch (e: Exception) {
                throw e.asMusicException(graph.network.isOnline())
            }
            android.util.Log.i("AuraStream", "$videoId: ${audio.bitrate / 1000} kbps ${if (audio.isOpus) "opus" else "m4a"}")
            spec.withUri(android.net.Uri.parse(audio.url))
        }

        // Music, so other apps lower their volume / pause properly; we pause for calls etc.
        val musicAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // The renderers factory adds our slowed + reverb processor to the audio chain.
        // ExoPlayer plays queued songs back to back with no gap ("gapless") by itself:
        // it starts loading the next song while the current one is still playing.
        val player = ExoPlayer.Builder(this, EffectsRenderersFactory(this, audio))
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(musicAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged / Bluetooth drops
            .setWakeMode(C.WAKE_MODE_NETWORK) // keep CPU + Wi-Fi awake while playing with the screen off
            .build()
        // Our own shuffle order, so "Play next" still plays next while shuffling.
        player.setShuffleOrder(QueueShuffleOrder(IntArray(0)))
        player.addListener(PlayerListener(player))

        // Tapping the notification opens the app.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, AuraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            // Covers of downloaded songs come from the phone, so they show offline too.
            .setBitmapLoader(CacheBitmapLoader(LocalArtworkBitmapLoader(this) { url -> graph.downloads.localArtworkFor(url) }))
            .setCallback(SessionCallback())
            .setMediaButtonPreferences(listOf(effectsButton(on = false)))
            .build()

        effects = SoundEffectsEngine(player, effectsProcessor, graph.soundEffects, mainScope) { on ->
            // The notification's extra button shows whether slowed + reverb is on.
            session?.setMediaButtonPreferences(listOf(effectsButton(on)))
        }.also { it.start() }

        // Volume normalising: follows the setting, saves what it measured.
        loudness = LoudnessRunner(player, graph.loudness, graph.settings, mainScope) { effects?.refreshChain() }
            .also { it.start() }

        startExtras(player) { helperAudio ->
            // The crossfade helper: a second, silent-until-needed player for the old song's
            // last seconds. Same download chain, normaliser and sound effects; it never takes audio focus.
            ExoPlayer.Builder(this, EffectsRenderersFactory(this, helperAudio))
                .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
                .setAudioAttributes(musicAttributes, /* handleAudioFocus = */ false)
                .build()
        }

        setMediaNotificationProvider(
            AccentNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )

        restoreSavedQueue(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Equalizer, crossfade, sleep timer and "keep playing", which all follow the saved settings. */
    private fun startExtras(player: ExoPlayer, buildHelper: (PlayerAudio) -> ExoPlayer) {
        val volume = PlayerVolume(player)
        equalizer.attach(player.audioSessionId)
        crossfader = Crossfader(
            main = player,
            mainEffects = effectsProcessor,
            volume = volume,
            scope = mainScope,
            seconds = { graph.settings.current.crossfadeSeconds },
            // "Stop at the end of this song" needs the song to really end.
            allowed = { graph.sleepTimer.state.value != SleepTimerState.EndOfSong },
            // The helper gets its own steps; its normaliser keeps the fading song's gain.
            buildHelper = {
                PlayerAudio(graph.loudness.config, graph.loudness.book, main = false).let { a -> buildHelper(a) to a.effects }
            },
        ).also { it.start() }
        sleepRunner = SleepTimerRunner(player, graph.sleepTimer, volume, mainScope).also { it.start() }
        queueExtender = QueueExtender(
            player = player,
            scope = mainScope,
            enabled = { graph.settings.current.keepPlaying },
            continuation = { graph.queueContinuation },
            toMediaItem = { it.toMediaItem() },
        ).also { it.start() }

        mainScope.launch {
            graph.settings.settings.filterNotNull().collect { settings ->
                equalizer.apply(settings.equalizer)
                crossfader?.settingsChanged()
            }
        }
        mainScope.launch { graph.sleepTimer.state.collect { crossfader?.settingsChanged() } }
        player.addListener(object : Player.Listener {
            // The equalizer is fastened to the audio session; follow it if it changes.
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizer.attach(audioSessionId)
                crossfader?.audioSessionChanged(audioSessionId)
            }
        })
    }

    /**
     * The app was swiped away from Recent apps: ALWAYS stop, even mid-song.
     * (Media3's own version keeps playing when music is on, so it is not called.)
     * Pressing Home or Back does not come here, so music keeps playing then.
     *
     * The manifest keeps `stopWithTask="false"`: with "true" Android would stop the
     * service by itself and this method would never run, so the queue would not be
     * saved and the player would not be shut down cleanly.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        // Switching the home-screen icon (Match app icon to palette) also removes the task from
        // Recents. That isn't the owner swiping LYRIX away: keep playing.
        if (LauncherIconSwitcher.taskRemovedBySwitch(this, rootIntent)) {
            Log.i("AuraIcon", "task removed by the icon switch: music keeps going")
            return
        }
        saveQueueNow()
        pauseAllPlayersAndStopSelf() // Media3: pause every player, then stopSelf()
        shutDown()
    }

    override fun onDestroy() {
        // Stopped some other way (not by a swipe): still remember where we were.
        if (!isShutDown) saveQueueNow()
        shutDown()
        scope.cancel()
        super.onDestroy()
    }

    private var isShutDown = false

    /**
     * Releases everything, once: sleep timer, crossfade helper, effects, equalizer,
     * the player (with its audio processors and audio focus) and the media session,
     * which takes the notification away. Downloads are not touched: they run in
     * WorkManager, separately from this service.
     */
    private fun shutDown() {
        if (isShutDown) return
        isShutDown = true
        handler.removeCallbacksAndMessages(null)
        graph.sleepTimer.cancel()
        sleepRunner?.stop()
        crossfader?.stop() // also releases the crossfade helper player
        effects?.stop()
        loudness?.stop()
        queueExtender?.stop()
        equalizer.release()
        mainScope.cancel()
        PlaybackErrors.clear()
        session?.let { s ->
            removeSession(s) // removes its notification
            s.player.stop()
            s.player.release() // gives back audio focus; resets our sound processors
            s.release() // disconnects the app's remote control and Bluetooth/lock-screen controls
        }
        session = null
        effectsProcessor.reset()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    /**
     * Saves the queue, song and position. Waits for it (at most 1.5 s) because the
     * app's process may be ended soon after a swipe.
     */
    private fun saveQueueNow() {
        val player = session?.player ?: return
        val saved = SavedQueue.capture(
            queue = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() },
            currentIndex = player.currentMediaItemIndex,
            positionMs = player.currentPosition,
            shuffle = player.shuffleModeEnabled,
            playOrder = (player as? ExoPlayer)?.shuffleOrder?.let(QueueShuffleOrder::playOrderOf).orEmpty(),
            repeatMode = player.repeatMode,
            source = graph.player.source.value,
        ) ?: return
        runBlocking {
            withTimeoutOrNull(1_500) { withContext(Dispatchers.IO) { runCatching { graph.lastQueue.save(saved) } } }
        }
    }

    /**
     * App opened again: put the saved queue back, paused at the saved spot. It is
     * not prepared, so nothing loads or plays and no notification appears until Play.
     */
    private fun restoreSavedQueue(player: ExoPlayer) {
        mainScope.launch {
            val saved = withContext(Dispatchers.IO) { graph.lastQueue.load() } ?: return@launch
            if (player.mediaItemCount > 0) return@launch // something was already started: leave it
            val songs = saved.toSongs()
            if (songs.isEmpty()) return@launch
            player.setMediaItems(songs.map { it.toMediaItem() }, saved.currentIndex.coerceIn(songs.indices), saved.positionMs)
            player.repeatMode = saved.repeatMode
            if (saved.shuffle) {
                player.shuffleModeEnabled = true // makes a fresh order…
                saved.validPlayOrder()?.let { player.setShuffleOrder(QueueShuffleOrder(it)) } // …then the saved one
            }
            graph.player.setSource(saved.source())
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        /** Lets our own app (and only it) use the extra queue commands. */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // The slowed + reverb button may be pressed from the notification / lock screen too.
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(EffectCommands.Toggle)
            if (controller.packageName == packageName) commands.add(QueueCommands.Move)
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                QueueCommands.ACTION_MOVE -> {
                    val player = session.player as ExoPlayer
                    moveInPlayOrder(player, args.getInt(QueueCommands.ARG_FROM, -1), args.getInt(QueueCommands.ARG_TO, -1))
                }
                EffectCommands.ACTION_TOGGLE -> effects?.toggle()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /**
         * Songs sent from the app (or Bluetooth / Android Auto) arrive without their
         * address, for security. We rebuild it from the song id.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { it.buildUpon().setUri(youtubeUri(it.mediaId)).build() }.toMutableList(),
        )
    }

    /** The extra notification button: a solid record with sound bars when slowed + reverb is on, an outlined one with echo arcs when off. */
    private fun effectsButton(on: Boolean): CommandButton =
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(if (on) R.drawable.ic_effect_on else R.drawable.ic_effect_off)
            .setDisplayName(getString(if (on) R.string.effects_notification_on else R.string.effects_notification_off))
            .setSessionCommand(EffectCommands.Toggle)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    /** Moves a song in the queue. Positions are in play order, as the queue screen shows them. */
    private fun moveInPlayOrder(player: ExoPlayer, from: Int, to: Int) {
        val count = player.mediaItemCount
        if (from !in 0 until count || to !in 0 until count || from == to) return
        if (!player.shuffleModeEnabled) {
            player.moveMediaItem(from, to)
            return
        }
        // Shuffling: the queue itself stays put; only the shuffled play order changes.
        val order = QueueShuffleOrder(QueueShuffleOrder.playOrderOf(player.shuffleOrder).toIntArray())
        player.setShuffleOrder(order.withMoved(from, to))
    }

    private inner class PlayerListener(private val player: ExoPlayer) : Player.Listener {

        /** Shuffle turned on: keep the current song playing, and mix up everything else. */
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) {
                player.setShuffleOrder(QueueShuffleOrder.startingWith(player.currentMediaItemIndex, player.mediaItemCount))
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            PlaybackErrors.clear()
            // Songs no longer loaded may use a new quality setting next time.
            val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).mediaId }
            graph.streamResolver.releaseStreamChoices(setOfNotNull(mediaItem?.mediaId, next))
            prefetchNext()
            // Repeat-one starts the same song again: that is a new play.
            trackListening(restarted = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        }

        override fun onEvents(player: Player, events: Player.Events) = trackListening()

        /**
         * Feeds the play-history counter. While music plays it re-checks every
         * few seconds, so a song is recorded soon after it passes the mark.
         */
        fun trackListening(restarted: Boolean = false) {
            val item = player.currentMediaItem
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (listens.update(item?.mediaId, player.isPlaying, duration, android.os.SystemClock.elapsedRealtime(), restarted)) {
                val song = item!!.toSong()
                scope.launch { runCatching { graph.library.recordPlay(song) } }
            }
            handler.removeCallbacks(tick)
            if (player.isPlaying) handler.postDelayed(tick, TRACK_EVERY_MS)
        }

        private val tick = Runnable { trackListening() }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            prefetchNext() // the queue changed, so "next" might be a different song now
        }

        /** Look up the next song's link early so it starts the moment this one ends. */
        private fun prefetchNext() {
            val next = player.nextMediaItemIndex
            if (next == C.INDEX_UNSET) return
            val id = player.getMediaItemAt(next).mediaId
            if (!graph.downloads.isDownloaded(id)) graph.streamResolver.prefetch(id)
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem
            val videoId = item?.mediaId

            // YouTube refused a link we had (it can go stale while paused for a long time).
            // Forget it and try once more with a fresh one, without bothering the user.
            val httpCode = generateSequence<Throwable>(error) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            if (videoId != null && httpCode == 403 && retriedOnce.add(videoId)) {
                graph.streamResolver.invalidate(videoId)
                player.prepare()
                player.play()
                return
            }

            videoId?.let(graph.streamResolver::invalidate) // "Try again" should fetch a fresh link
            val kind = error.asMusicException(graph.network.isOnline()).kind
            PlaybackErrors.report(
                PlaybackFailure(
                    // A link YouTube keeps refusing means the extractor's trick stopped working.
                    kind = if (httpCode == 403 && kind == ErrorKind.Unknown) ErrorKind.ExtractorFailed else kind,
                    songTitle = item?.mediaMetadata?.title?.toString(),
                ),
            )
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                player.currentMediaItem?.mediaId?.let(retriedOnce::remove)
                PlaybackErrors.clear()
                PlaybackErrors.playedOk()
            }
        }
    }
}

/** How often the play-history counter is checked while music plays. */
private const val TRACK_EVERY_MS = 3_000L
