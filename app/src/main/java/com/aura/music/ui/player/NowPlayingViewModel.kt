package com.aura.music.ui.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.appGraph
import com.aura.music.data.recommend.RadioFilter
import com.aura.music.data.recommend.RadioRepository
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackErrors
import com.aura.music.player.PlaybackFailure
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import com.aura.music.domain.model.ArtistAbout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.aura.music.R
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Lyrics
import com.aura.music.domain.model.musicErrorKind
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Connects the mini-player, the full player and the song lists to the real
 * background player. It forwards taps to the player and passes its state back.
 */
class NowPlayingViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = application.appGraph
    private val player = graph.player
    private val likes = graph.library

    val state: StateFlow<PlaybackState> = player.state
    val progress: StateFlow<PlaybackProgress> = player.progress
    val error: StateFlow<PlaybackFailure?> = PlaybackErrors.current

    /** Where the queue came from ("Playing from …" in the full player). */
    val source: StateFlow<PlaySource?> = player.source

    /** Whether the song playing now has its heart filled in. Follows song changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val isCurrentLiked: StateFlow<Boolean> = state
        .map { it.current?.id }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(false) else likes.isLiked(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val soundEffects = graph.soundEffects

    /** Slowed + reverb: the saved settings, and whether it's on for the song playing now. */
    val effects: StateFlow<EffectsUiState> = combine(
        soundEffects.settings,
        state.map { it.current?.id }.distinctUntilChanged(),
    ) { settings, songId -> EffectsUiState(settings, settings?.isOnFor(songId) == true, hasSong = songId != null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, EffectsUiState())

    private val lyricsRepo = graph.lyrics
    private val lyricsRetry = MutableStateFlow(0)

    /**
     * Lyrics of the song playing now. Looked up as soon as a song starts (while the
     * app is open), so they are ready when the lyrics panel opens.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lyrics: StateFlow<LyricsUiState> = combine(state.map { it.current }.distinctUntilChangedBy { it?.id }, lyricsRetry, ::Pair)
        .transformLatest { (song, _) ->
            if (song == null) {
                emit(LyricsUiState.None)
                return@transformLatest
            }
            emit(LyricsUiState.Loading)
            // The player's own length is the most exact; wait a moment for it.
            val playerDuration = withTimeoutOrNull(2_000) {
                state.first { it.current?.id != song.id || it.durationMs > 0 }.takeIf { it.current?.id == song.id }?.durationMs
            }
            val result = try {
                val found = lyricsRepo.lyricsFor(song, playerDuration ?: song.durationMs)
                if (found == null) LyricsUiState.NotFound else LyricsUiState.Found(found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LyricsUiState.Error(e.musicErrorKind() ?: ErrorKind.Unknown)
            }
            emit(result)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LyricsUiState.None)

    /**
     * "About the artist" for the song playing now. Waits a moment after a song change
     * (skipping through songs shouldn't fire a lookup for each), only looks online,
     * and simply shows nothing if nothing useful is found.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val artistAbout: StateFlow<ArtistAboutUiState> = combine(
        state.map { it.current?.artist }.distinctUntilChanged(),
        graph.network.online,
        ::Pair,
    )
        .transformLatest { (artist, online) ->
            if (artist.isNullOrBlank()) {
                emit(ArtistAboutUiState.None)
                return@transformLatest
            }
            val repo = graph.artistAbout
            if (!repo.isKnown(artist)) {
                if (!online) {
                    emit(ArtistAboutUiState.None)
                    return@transformLatest
                }
                emit(ArtistAboutUiState.Loading)
                delay(1_200)
            }
            val about = try {
                repo.aboutArtistOf(artist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            emit(about?.let { ArtistAboutUiState.Found(it) } ?: ArtistAboutUiState.None)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ArtistAboutUiState.None)

    fun retryLyrics() {
        lyricsRetry.value++
    }

    init {
        player.connect()
    }

    private fun currentSongId() = state.value.current?.id
    private fun updateEffects(transform: (EffectSettings) -> EffectSettings) = soundEffects.update(transform)

    fun effectsActions() = SoundEffectsActions(
        toggle = { updateEffects { it.toggledFor(currentSongId()) } },
        setEnabled = { on -> updateEffects { it.withEnabled(on, currentSongId()) } },
        selectPreset = { preset -> updateEffects { it.withPreset(preset) } },
        setSpeed = { v -> updateEffects { it.withSliders(speed = v) } },
        setReverb = { v -> updateEffects { it.withSliders(reverb = v) } },
        setSpeedAndReverb = { speed, reverb -> updateEffects { it.withSliders(speed = speed, reverb = reverb) } },
        setRoomSize = { v -> updateEffects { it.withSliders(roomSize = v) } },
        setDamping = { v -> updateEffects { it.withSliders(damping = v) } },
        setWidth = { v -> updateEffects { it.withSliders(width = v) } },
        reset = { updateEffects { it.reset() } },
        setScope = { scope -> updateEffects { it.withScope(scope, currentSongId()) } },
    )

    // ---------------------------------------------------------------- offline
    // With no internet only downloaded songs can play. Instead of starting a song that
    // is sure to fail, say why in a short message.

    private val network = graph.network
    private val downloads = graph.downloads
    private val _notices = MutableSharedFlow<Int>(extraBufferCapacity = 2)

    /** Short messages to show (string resources), e.g. "Not downloaded…" when offline. */
    val notices: SharedFlow<Int> = _notices.asSharedFlow()

    private fun canPlay(song: Song) = network.online.value || downloads.isDownloaded(song.id)

    private inline fun ifPlayable(song: Song, action: () -> Unit) {
        if (canPlay(song)) action() else _notices.tryEmit(R.string.offline_not_downloaded)
    }

    fun play(song: Song, from: PlaySource? = null) = ifPlayable(song) {
        player.setSource(from)
        player.playNow(song)
    }

    /** Offline, a list plays only its downloaded songs (starting from the tapped one). */
    fun playAll(songs: List<Song>, startIndex: Int, shuffle: Boolean, from: PlaySource? = null) {
        if (network.online.value) {
            player.setSource(from)
            return player.playAll(songs, startIndex, shuffle)
        }
        val tapped = songs.getOrNull(startIndex)
        if (!shuffle && tapped != null && !canPlay(tapped)) {
            _notices.tryEmit(R.string.offline_not_downloaded)
            return
        }
        val playable = songs.filter(::canPlay)
        if (playable.isEmpty()) {
            _notices.tryEmit(R.string.offline_nothing_downloaded)
            return
        }
        val start = tapped?.let { t -> playable.indexOfFirst { it.id == t.id } }?.coerceAtLeast(0) ?: 0
        player.setSource(from)
        player.playAll(playable, start, shuffle)
    }

    /**
     * "Start radio": a new queue of [song] followed by songs like it (YouTube Music's radio
     * for it). The radio is fetched first (about a second) and the whole queue is set in one
     * go, so autoplay doesn't add the same songs a second time. Autoplay keeps the radio
     * going after these run out. If the radio can't be fetched, the song plays on its own.
     */
    fun startRadio(song: Song) {
        if (!network.online.value) {
            _notices.tryEmit(R.string.offline_needs_internet)
            return
        }
        viewModelScope.launch {
            val more = try {
                RadioFilter.fresh(graph.radio.songsLike(song), listOf(song), RadioRepository.START_RADIO_SIZE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notices.tryEmit(R.string.radio_failed)
                emptyList()
            }
            player.setSource(PlaySource(SourceKind.Radio, song.title))
            player.playRadio(song, more)
        }
    }

    fun playNext(song: Song) = ifPlayable(song) { player.playNext(song) }
    fun addToQueue(song: Song) = ifPlayable(song) { player.addToQueue(song) }
    fun togglePlayPause() = player.togglePlayPause()
    fun next() = player.skipNext()
    fun previous() = player.skipPrevious()
    fun swipeNext() = player.skipToNextSong()
    fun swipePrevious() = player.skipToPreviousSong()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)
    fun toggleShuffle() = player.toggleShuffle()
    fun cycleRepeat() = player.cycleRepeat()
    fun playQueueItem(index: Int) = player.playQueueItem(index)
    fun moveInQueue(from: Int, to: Int) = player.moveInPlayOrder(from, to)
    fun removeFromQueue(index: Int) = player.removeQueueItem(index)
    fun clearQueue() = player.clearQueue()
    fun retry() = player.retry()
    fun dismissError() = PlaybackErrors.clear()

    fun toggleLike() {
        val song = state.value.current ?: return
        val likedNow = isCurrentLiked.value
        viewModelScope.launch { likes.setLiked(song, !likedNow) }
    }

    /** All the player's buttons and gestures, bundled for the player screens. */
    fun playerActions() = PlayerActions(
        togglePlayPause = ::togglePlayPause,
        next = ::next,
        previous = ::previous,
        swipeNext = ::swipeNext,
        swipePrevious = ::swipePrevious,
        seekTo = ::seekTo,
        toggleShuffle = ::toggleShuffle,
        cycleRepeat = ::cycleRepeat,
        toggleLike = ::toggleLike,
        playQueueItem = ::playQueueItem,
        moveInQueue = ::moveInQueue,
        removeFromQueue = ::removeFromQueue,
        clearQueue = ::clearQueue,
        retry = ::retry,
        dismissError = ::dismissError,
        startRadio = ::startRadio,
        effects = effectsActions(),
    )
}

/** The lyrics panel's state. */
sealed interface LyricsUiState {
    /** Nothing is playing. */
    data object None : LyricsUiState
    data object Loading : LyricsUiState
    data class Found(val lyrics: Lyrics) : LyricsUiState
    data object NotFound : LyricsUiState
    data class Error(val kind: ErrorKind) : LyricsUiState
}

/** The full player's "About the artist" card. [None] hides the card (nothing found, offline, or no song). */
sealed interface ArtistAboutUiState {
    data object None : ArtistAboutUiState
    data object Loading : ArtistAboutUiState
    data class Found(val about: ArtistAbout) : ArtistAboutUiState
}

/** What the effect button, badge and sheet show. */
data class EffectsUiState(
    /** null while the saved settings are still loading. */
    val settings: EffectSettings? = null,
    /** Heard right now on the song that's playing. */
    val isOn: Boolean = false,
    val hasSong: Boolean = false,
)

/** Everything the slowed + reverb controls can change. */
data class SoundEffectsActions(
    val toggle: () -> Unit = {},
    val setEnabled: (Boolean) -> Unit = {},
    val selectPreset: (EffectPreset) -> Unit = {},
    val setSpeed: (Float) -> Unit = {},
    val setReverb: (Float) -> Unit = {},
    /** The sound pad moves both at once (one change, so the player hears them together). */
    val setSpeedAndReverb: (Float, Float) -> Unit = { _, _ -> },
    val setRoomSize: (Float) -> Unit = {},
    val setDamping: (Float) -> Unit = {},
    val setWidth: (Float) -> Unit = {},
    val reset: () -> Unit = {},
    val setScope: (EffectScope) -> Unit = {},
)
