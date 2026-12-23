package com.aura.music.ui.reel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.AppGraph
import com.aura.music.data.reel.EncoderChoice
import com.aura.music.data.reel.NoInternetForSongException
import com.aura.music.data.reel.ReelEncoders
import com.aura.music.data.reel.ReelExportState
import com.aura.music.data.reel.ReelExporter
import com.aura.music.data.reel.ReelMediaProbe
import com.aura.music.data.reel.ReelSong
import com.aura.music.data.reel.RetrySetup
import com.aura.music.data.reel.SongPrep
import com.aura.music.data.reel.UnsupportedMediaException
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.CropOffset
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelMediaKind
import com.aura.music.domain.reel.ReelPlan
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelRules
import com.aura.music.domain.reel.ReelSound
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.ui.player.SoundEffectsActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The three screens of the reel maker. */
enum class ReelScreen { Start, Studio, Export }

sealed interface MediaState {
    data object Empty : MediaState
    data object Reading : MediaState
    data class Ready(val media: ReelMedia) : MediaState
    data class Failed(val reason: UnsupportedMediaException.Reason) : MediaState
}

sealed interface SongState {
    data object Empty : SongState
    data class Preparing(val song: Song, val prep: SongPrep) : SongState
    data class Ready(val song: ReelSong) : SongState
    data class Failed(val song: Song, val noInternet: Boolean) : SongState
}

/** Every choice made so far (the parts that aren't loaded things). */
data class ReelDraft(
    val trimStartUs: Long = 0L,
    val trimEndUs: Long = 0L,
    val clipStartUs: Long = 0L,
    val lengthUs: Long = ReelTiming.DEFAULT_LENGTH_US,
    /** Normal = `enabled = false`. The other choices keep the player sheet's preset values. */
    val effects: EffectSettings = EffectSettings(enabled = false),
    val normalize: Boolean = true,
    val originalSound: Boolean = false,
    val originalVolume: Float = 0.5f,
    val aspect: ReelAspect = ReelAspect.Story,
    val fit: ReelFit = ReelFit.Fill,
    val offset: CropOffset = CropOffset(),
    val resolution: ReelResolution? = null,
    val codec: ReelCodec = ReelCodec.H264,
    val keepOriginal: Boolean = false,
) {
    val speed: Float get() = if (effects.enabled) effects.sound().speed else 1f
    val trimmedUs: Long get() = (trimEndUs - trimStartUs).coerceAtLeast(0L)
}

/**
 * What survives Android closing LYRIX in the background (process death): the picture's
 * address, the song and every choice. Kept as one small JSON text in the saved state.
 */
@Serializable
internal data class SavedReel(
    val mediaUri: String? = null,
    val persisted: Boolean = false,
    val songId: String? = null,
    val songTitle: String = "",
    val songArtist: String = "",
    val songDurationMs: Long = 0L,
    val songArtwork: String? = null,
    val trimStartUs: Long = 0L,
    val trimEndUs: Long = 0L,
    val clipStartUs: Long = 0L,
    val lengthUs: Long = ReelTiming.DEFAULT_LENGTH_US,
    val effects: EffectSettings = EffectSettings(enabled = false),
    val normalize: Boolean = true,
    val originalSound: Boolean = false,
    val originalVolume: Float = 0.5f,
    val aspect: ReelAspect = ReelAspect.Story,
    val fit: ReelFit = ReelFit.Fill,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val resolution: ReelResolution? = null,
    val codec: ReelCodec = ReelCodec.H264,
    val keepOriginal: Boolean = false,
) {
    fun draft() = ReelDraft(
        trimStartUs, trimEndUs, clipStartUs, lengthUs, effects, normalize, originalSound, originalVolume,
        aspect, fit, CropOffset(offsetX, offsetY), resolution, codec, keepOriginal,
    )

    fun song(): Song? = songId?.let { Song(it, songTitle, songArtist, songDurationMs, songArtwork) }

    companion object {
        fun of(mediaUri: String?, persisted: Boolean, song: Song?, d: ReelDraft) = SavedReel(
            mediaUri, persisted, song?.id, song?.title.orEmpty(), song?.artist.orEmpty(), song?.durationMs ?: 0L, song?.artworkUrl,
            d.trimStartUs, d.trimEndUs, d.clipStartUs, d.lengthUs, d.effects, d.normalize, d.originalSound, d.originalVolume,
            d.aspect, d.fit, d.offset.x, d.offset.y, d.resolution, d.codec, d.keepOriginal,
        )
    }
}

private val SavedJson = Json { ignoreUnknownKeys = true }
private const val SAVED_KEY = "reel"

/** The reel creator's state. One per opening of the flow. */
class ReelViewModel(
    private val graph: AppGraph,
    context: Context,
    preselected: Song?,
    private val saved: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val app = context.applicationContext
    private val exporter: ReelExporter = graph.reelExporter

    val preview = ReelPreview(app)

    /** True while the export / result screen shows (the export may also run with the screen closed). */
    private val _exportShown = MutableStateFlow(exporter.state.value !is ReelExportState.Idle)
    val exportShown: StateFlow<Boolean> = _exportShown.asStateFlow()

    private val _media = MutableStateFlow<MediaState>(MediaState.Empty)
    val media: StateFlow<MediaState> = _media.asStateFlow()

    private val _thumbs = MutableStateFlow<List<ImageBitmap>>(emptyList())
    val thumbs: StateFlow<List<ImageBitmap>> = _thumbs.asStateFlow()

    private val _song = MutableStateFlow<SongState>(SongState.Empty)
    val song: StateFlow<SongState> = _song.asStateFlow()

    private val _draft = MutableStateFlow(ReelDraft())
    val draft: StateFlow<ReelDraft> = _draft.asStateFlow()

    /** Resolutions this phone can make for the chosen media and shape. */
    private val _resolutions = MutableStateFlow<List<ReelResolution>>(emptyList())
    val resolutions: StateFlow<List<ReelResolution>> = _resolutions.asStateFlow()

    /** True when this phone's HEVC encoder can make at least one size for the chosen media. */
    private val _hevcAvailable = MutableStateFlow(false)
    val hevcAvailable: StateFlow<Boolean> = _hevcAvailable.asStateFlow()

    /** A still of the reel for the export screen (a video's frame at the trim start; photos are drawn from their file). */
    private val _exportFrame = MutableStateFlow<ImageBitmap?>(null)
    val exportFrame: StateFlow<ImageBitmap?> = _exportFrame.asStateFlow()

    val exportState: StateFlow<ReelExportState> = exporter.state

    /** The song chosen from the player / a song menu. */
    val preselectedSong: Song? = preselected

    private var songJob: Job? = null

    /** The picture's address while it's being read again after a restart (so saving keeps it). */
    private var restoringUri: String? = null

    /** True when LYRIX holds a lasting read permission for the chosen picture (to give back later). */
    private var persisted = false

    init {
        exporter.cleanUpLeftovers()
        val restored = saved.get<String>(SAVED_KEY)?.let { runCatching { SavedJson.decodeFromString<SavedReel>(it) }.getOrNull() }
        if (restored != null) restore(restored) else preselected?.let { chooseSong(it) }
        if (_exportShown.value) loadExportFrame(exporter.activePlan)
    }

    // ───────────────────────────────────────────── restart (process death)

    private fun restore(s: SavedReel) {
        _draft.value = s.draft()
        persisted = s.persisted
        s.song()?.let { chooseSong(it, keepClipUs = s.clipStartUs) }
        val uri = s.mediaUri ?: return
        restoringUri = uri
        _media.value = MediaState.Reading
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ReelMediaProbe.probe(app, Uri.parse(uri)) } }
            restoringUri = null
            result.onSuccess { m ->
                _media.value = MediaState.Ready(m)
                if (m.isVideo) loadThumbnails(m)
                refreshResolutions()
                settle()
            }.onFailure {
                // The permission to read it didn't survive: start again from the picker.
                _media.value = MediaState.Empty
                persist()
            }
        }
    }

    /** Writes the current choices to the saved state (cheap; called after every change). */
    private fun persist() {
        val uri = readyMedia()?.uri ?: restoringUri
        val song = when (val s = _song.value) {
            is SongState.Preparing -> s.song
            is SongState.Ready -> s.song.song
            is SongState.Failed -> s.song
            SongState.Empty -> null
        }
        saved[SAVED_KEY] = SavedJson.encodeToString(SavedReel.serializer(), SavedReel.of(uri, persisted, song, _draft.value))
    }

    // ───────────────────────────────────────────── screens

    fun screen(media: MediaState, exportShown: Boolean): ReelScreen = when {
        exportShown -> ReelScreen.Export
        media is MediaState.Ready -> ReelScreen.Studio
        else -> ReelScreen.Start
    }

    // ───────────────────────────────────────────── 1. media

    fun mediaPicked(uri: Uri?) {
        if (uri == null) return
        preview.pause()
        val old = readyMedia()?.uri
        _media.value = MediaState.Reading
        _thumbs.value = emptyList()
        viewModelScope.launch {
            // Keep the right to read it after Android closes LYRIX in the background (the Photo Picker allows it).
            val took = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
            }
            if (old != null && old != uri.toString()) releaseUri(old)
            persisted = took
            val result = withContext(Dispatchers.IO) {
                runCatching { ReelMediaProbe.probe(app, uri) }
            }
            result.onSuccess { m ->
                _media.value = MediaState.Ready(m)
                _draft.update {
                    it.copy(
                        trimStartUs = 0L,
                        trimEndUs = if (m.isVideo) minOf(m.durationUs, ReelTiming.MAX_LENGTH_US) else 0L,
                        offset = CropOffset(),
                        aspect = ReelAspect.Story,
                        fit = ReelFit.Fill,
                        keepOriginal = false,
                        originalSound = false,
                        resolution = null,
                    )
                }
                if (m.isVideo) {
                    _draft.update { d -> d.copy(lengthUs = d.trimmedUs) }
                    loadThumbnails(m)
                }
                refreshResolutions()
                settle()
            }.onFailure { e ->
                _media.value = MediaState.Failed((e as? UnsupportedMediaException)?.reason ?: UnsupportedMediaException.Reason.Unreadable)
                persist()
            }
        }
    }

    private fun releaseUri(uri: String) {
        if (!persisted) return
        runCatching { app.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        persisted = false
    }

    /**
     * The video's trim handles. The reel is as long as the kept part (there is no separate length
     * control in the Studio: the end handle IS the length), within the music's limit.
     */
    fun setTrim(startUs: Long, endUs: Long) {
        val m = readyMedia() ?: return
        val start = startUs.coerceIn(0L, m.durationUs)
        val end = endUs.coerceIn(start, m.durationUs)
        _draft.update { it.copy(trimStartUs = start, trimEndUs = end, lengthUs = end - start) }
        settle()
    }

    private fun loadThumbnails(m: ReelMedia) {
        viewModelScope.launch(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            val list = mutableListOf<ImageBitmap>()
            try {
                retriever.setDataSource(app, Uri.parse(m.uri))
                val count = 10
                for (i in 0 until count) {
                    val t = m.durationUs * i / count + m.durationUs / (count * 2)
                    frameAt(retriever, t, 160)?.let { list += it.asImageBitmap() }
                    _thumbs.value = list.toList()
                }
            } catch (e: Exception) {
                // No thumbnails is fine: the trim bar still works.
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun frameAt(retriever: MediaMetadataRetriever, us: Long, size: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
        } else {
            retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { Bitmap.createScaledBitmap(it, size, size * it.height / it.width.coerceAtLeast(1), true) }
        }

    fun readyMedia(): ReelMedia? = (_media.value as? MediaState.Ready)?.media

    // ───────────────────────────────────────────── 2. music

    /** [keepClipUs]: after a restart, the part that was chosen (otherwise a third of the way in). */
    fun chooseSong(song: Song, keepClipUs: Long? = null) {
        preview.pause()
        songJob?.cancel()
        _song.value = SongState.Preparing(song, SongPrep.Reading)
        persist()
        songJob = viewModelScope.launch {
            try {
                val ready = graph.reelMusic.prepare(song) { prep -> _song.value = SongState.Preparing(song, prep) }
                _song.value = SongState.Ready(ready)
                // A sensible first clip: a third of the way in (often the chorus is near), or the start.
                val d = _draft.value
                val songUs = ready.durationUs
                val start = keepClipUs ?: (songUs / 3).coerceAtMost(ReelTiming.latestClipStartUs(songUs, d.lengthUs, d.speed))
                _draft.update { it.copy(clipStartUs = start.coerceAtLeast(0L)) }
                settle()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _song.value = SongState.Failed(song, noInternet = e is NoInternetForSongException || e is java.io.IOException)
                persist()
            }
        }
    }

    fun clearSong() {
        songJob?.cancel()
        _song.value = SongState.Empty
        preview.setMusic(null, 0, 0)
        persist()
    }

    fun setClipStart(us: Long) {
        _draft.update { it.copy(clipStartUs = us) }
        settle()
    }

    /** A photo reel's length (the end handle of its picture block). */
    fun setLength(us: Long) {
        _draft.update { it.copy(lengthUs = us) }
        settle()
    }

    fun readySong(): ReelSong? = (_song.value as? SongState.Ready)?.song

    /** The longest the reel may be right now. */
    fun maxLengthUs(d: ReelDraft = _draft.value): Long {
        val m = readyMedia() ?: return ReelTiming.MAX_LENGTH_US
        val songUs = readySong()?.durationUs ?: 0L
        return ReelTiming.maxLengthUs(m.kind, d.trimmedUs, songUs, d.clipStartUs, d.speed)
    }

    /**
     * The "Up to" shown on the timeline: the longest reel the picture and the song allow, whatever
     * part is chosen (a video can't be longer than itself, the music must last the whole reel).
     */
    fun lengthLimitUs(d: ReelDraft = _draft.value): Long {
        val m = readyMedia() ?: return ReelTiming.MAX_LENGTH_US
        val byMusic = readySong()?.let { ReelTiming.maxByMusicUs(it.durationUs, 0L, d.speed) } ?: ReelTiming.MAX_LENGTH_US
        val byPicture = if (m.isVideo) minOf(m.durationUs, ReelTiming.MAX_LENGTH_US) else ReelTiming.MAX_LENGTH_US
        return minOf(byMusic, byPicture).coerceAtLeast(ReelTiming.MIN_LENGTH_US)
    }

    // ───────────────────────────────────────────── 3. sound

    fun chooseSound(sound: ReelSound) {
        _draft.update { d ->
            val e = d.effects
            val next = when (sound) {
                ReelSound.Normal -> e.copy(enabled = false)
                else -> e.withPreset(sound.preset!!).copy(enabled = true)
            }
            d.copy(effects = next)
        }
        settle()
    }

    /** The same actions as the player's Sound effects sheet, on the reel's own copy of the settings. */
    val effectActions = SoundEffectsActions(
        selectPreset = { p -> updateEffects { it.withPreset(p).copy(enabled = true) } },
        setSpeed = { v -> updateEffects { it.withSliders(speed = v) } },
        setReverb = { v -> updateEffects { it.withSliders(reverb = v) } },
        setSpeedAndReverb = { s, r -> updateEffects { it.withSliders(speed = s, reverb = r) } },
        setRoomSize = { v -> updateEffects { it.withSliders(roomSize = v) } },
        setDamping = { v -> updateEffects { it.withSliders(damping = v) } },
        setWidth = { v -> updateEffects { it.withSliders(width = v) } },
        reset = { updateEffects { it.reset() } },
    )

    private fun updateEffects(change: (EffectSettings) -> EffectSettings) {
        _draft.update { it.copy(effects = change(it.effects)) }
        settle()
    }

    fun setNormalize(on: Boolean) {
        _draft.update { it.copy(normalize = on) }
        settle()
    }

    fun setOriginalSound(on: Boolean) {
        _draft.update { it.copy(originalSound = on) }
        settle()
    }

    fun setOriginalVolume(v: Float) {
        _draft.update { it.copy(originalVolume = v.coerceIn(0f, 1f)) }
        settle()
    }

    // ───────────────────────────────────────────── 4. shape + quality

    fun setAspect(aspect: ReelAspect) {
        _draft.update { it.copy(aspect = aspect, offset = CropOffset(), keepOriginal = if (aspect != ReelAspect.Original) false else it.keepOriginal) }
        refreshResolutions()
        persist()
    }

    fun setFit(fit: ReelFit) {
        _draft.update { it.copy(fit = fit) }
        persist()
    }

    fun setOffset(offset: CropOffset) {
        _draft.update { it.copy(offset = CropOffset(offset.x.coerceIn(-1f, 1f), offset.y.coerceIn(-1f, 1f))) }
        persist()
    }

    fun setResolution(r: ReelResolution) {
        _draft.update { it.copy(resolution = r, keepOriginal = false) }
        persist()
    }

    fun setCodec(c: ReelCodec) {
        _draft.update { it.copy(codec = c) }
        refreshResolutions()
        persist()
    }

    fun setKeepOriginal(on: Boolean) {
        _draft.update { it.copy(keepOriginal = on) }
        persist()
    }

    /** Can "Original quality" be offered for what's chosen now? */
    fun canKeepOriginal(d: ReelDraft = _draft.value): Boolean {
        val m = readyMedia() ?: return false
        // Original quality overrides the size choice ("same as your video"), so no resolution is checked here.
        return ReelRules.canKeepOriginal(m, d.aspect, null)
    }

    private fun refreshResolutions() {
        val m = readyMedia() ?: return
        val d = _draft.value
        fun allowed(codec: ReelCodec) = ReelRules.allowedResolutions(m, d.aspect) { w, h, fps -> ReelEncoders.supports(codec, w, h, fps) }
        val hevc = ReelEncoders.hasCodec(ReelCodec.Hevc) && allowed(ReelCodec.Hevc).isNotEmpty()
        _hevcAvailable.value = hevc
        if (!hevc && d.codec == ReelCodec.Hevc) {
            _draft.update { it.copy(codec = ReelCodec.H264) }
            return refreshResolutions()
        }
        val list = allowed(d.codec)
        _resolutions.value = list
        val keep = d.resolution?.takeIf { it in list }
        _draft.update { it.copy(resolution = keep ?: ReelRules.defaultResolution(list)) }
    }

    // ───────────────────────────────────────────── consistency + preview

    /**
     * After any change: the clip must start early enough for the music to last the whole reel
     * (a slower sound needs less song, a faster one more), and the length must stay within the
     * limits. Then the preview follows.
     */
    private fun settle() {
        val songReady = readySong()
        _draft.update { d ->
            var x = d
            val maxLen = maxLengthUs(x.copy(clipStartUs = 0L))
            x = x.copy(lengthUs = ReelTiming.clampLengthUs(x.lengthUs, maxLen))
            if (songReady != null) {
                val latest = ReelTiming.latestClipStartUs(songReady.durationUs, x.lengthUs, x.speed)
                x = x.copy(clipStartUs = x.clipStartUs.coerceIn(0L, latest))
            }
            x
        }
        val d = _draft.value
        val m = readyMedia()
        preview.setPicture(m, d.trimStartUs, d.trimEndUs)
        preview.setMusic(songReady, d.clipStartUs, d.lengthUs)
        preview.setLength(d.lengthUs)
        preview.setSound(d.effects, d.normalize, if (d.originalSound && m?.hasAudio == true) d.originalVolume else 0f)
        persist()
    }

    /** "Preview from start": the reel from its first moment, playing. */
    fun previewFromStart() {
        preview.restart()
        preview.play()
    }

    // ───────────────────────────────────────────── export

    /** Ready to export: a picture, a ready song and something the phone can make. */
    fun canExport(d: ReelDraft = _draft.value): Boolean =
        readyMedia() != null && readySong() != null && (_resolutions.value.isNotEmpty() || (d.keepOriginal && canKeepOriginal(d)))

    fun plan(): ReelPlan? {
        val m = readyMedia() ?: return null
        val s = readySong() ?: return null
        val d = _draft.value
        return ReelPlan(
            media = m,
            trimStartUs = d.trimStartUs,
            trimEndUs = d.trimEndUs,
            song = s.song,
            clipStartUs = d.clipStartUs,
            lengthUs = d.lengthUs,
            effects = d.effects,
            normalize = d.normalize,
            originalSound = d.originalSound && m.hasAudio,
            originalVolume = d.originalVolume,
            aspect = d.aspect,
            fit = d.fit,
            offset = d.offset,
            resolution = d.resolution ?: ReelResolution.P1080,
            codec = d.codec,
            keepOriginal = d.keepOriginal && canKeepOriginal(d),
        )
    }

    /** Space needed vs free; null when it fits. */
    fun missingSpace(): Long? {
        val p = plan() ?: return null
        val need = ReelExporter.neededBytes(p)
        val free = exporter.usableBytes()
        return if (free >= need) null else need - free
    }

    /** A retry of the last export is possible (the choices are still here). */
    val canRetry: Boolean get() = readySong() != null && (exporter.activePlan != null || plan() != null)

    fun startExport(retry: RetrySetup? = null) {
        val s = readySong() ?: return
        var p = (if (retry != null) (exporter.state.value as? ReelExportState.Failed)?.plan else plan()) ?: return
        var encoder = EncoderChoice.Preferred
        if (retry != null) {
            p = p.copy(resolution = retry.resolution, codec = retry.codec, keepOriginal = false)
            encoder = retry.encoder
        }
        preview.pause()
        val target = runCatching { graph.settings.currentBlocking().loudnessLevel.targetLufs }.getOrDefault(-14f)
        exporter.acknowledge()
        exporter.start(p, s, target, encoder, attempt = retry?.attempt ?: 0)
        loadExportFrame(p)
        _exportShown.value = true
    }

    /** The still for the export screen: a video's frame where the reel starts. */
    private fun loadExportFrame(p: ReelPlan?) {
        if (p == null || !p.media.isVideo) return
        viewModelScope.launch(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(app, Uri.parse(p.media.uri))
                _exportFrame.value = frameAt(retriever, p.trimStartUs, 720)?.asImageBitmap()
            } catch (e: Exception) {
                // No still: the screen shows the reel icon instead.
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    /** What the export screen shows: the plan being made (also after the screen was closed and opened again). */
    fun exportingPlan(): ReelPlan? = exporter.activePlan ?: plan()

    fun cancelExport() = exporter.cancel()

    /** "Create another": start again from the picker; the song is kept off. */
    fun createAnother() {
        exporter.acknowledge()
        preview.pause()
        readyMedia()?.uri?.let { if (!exporter.isRunning) releaseUri(it) }
        _media.value = MediaState.Empty
        _thumbs.value = emptyList()
        _exportFrame.value = null
        _draft.value = ReelDraft()
        clearSong()
        preview.setPicture(null, 0, 0)
        _exportShown.value = false
        persist()
    }

    /** After a failure or a cancel: back to the Studio with everything kept. */
    fun backToStudio() {
        exporter.acknowledge()
        _exportShown.value = false
    }

    fun finishedAndClose() {
        if (!exporter.isRunning) {
            exporter.acknowledge()
            readyMedia()?.uri?.let(::releaseUri)
        }
        saved.remove<String>(SAVED_KEY)
    }

    override fun onCleared() {
        preview.release()
        // Fetched songs (never downloads) are only kept while the flow is open; not during an export.
        if (!exporter.isRunning) graph.reelMusic.clearCache()
        super.onCleared()
    }

    /** Shape of the reel and the picture's box inside it, for the previews. */
    fun outputSize(d: ReelDraft = _draft.value): ReelGeometry.Size? {
        val m = readyMedia() ?: return null
        return ReelGeometry.outputSize(d.aspect, d.resolution ?: ReelResolution.P1080, m.width, m.height)
    }

    val isPhoto: Boolean get() = readyMedia()?.kind == ReelMediaKind.Photo
}
