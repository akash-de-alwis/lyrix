package com.aura.music.data.reel

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.TransformationRequest
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.aura.music.domain.reel.HdrKind
import com.aura.music.domain.reel.ReelBitrate
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelNames
import com.aura.music.domain.reel.ReelPlan
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelRules
import com.aura.music.domain.reel.ReelStorage
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.domain.reel.ReelAspect
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Which kind of video encoder to use. */
enum class EncoderChoice { Preferred, Software }

/** How the picture part of an export was decided (shown on the Done screen). */
data class ReelVideoSetup(
    val width: Int,
    val height: Int,
    val fps: Float,
    val codec: ReelCodec,
    val bitrate: Int,
    /** The video stream was copied untouched (no re-encoding). */
    val keptOriginal: Boolean,
    /** HDR kept, turned into standard (SDR), or there was none. */
    val hdr: HdrOutcome,
)

enum class HdrOutcome { None, Kept, ToSdr }

/** A finished reel. */
data class ReelResult(
    /** Where it can be played and shared from (the gallery's copy, or the app's own if saving failed). */
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val savedToGallery: Boolean,
    /** The app's own copy, kept only while the gallery copy is missing. */
    val localFile: File?,
    val setup: ReelVideoSetup,
    val exportMs: Long,
    /** Transformer had to change something (e.g. a lower bitrate the encoder accepts). */
    val fallbackNote: String?,
    val videoEncoder: String?,
)

/** Why an export stopped. */
enum class ReelProblem { NoSpace, EncoderFailed, MediaUnreadable, SongUnreadable, TooHot, Unknown }

sealed interface ReelExportState {
    data object Idle : ReelExportState

    data class Running(
        val stage: Stage,
        /** 0..1 over the whole export. */
        val fraction: Float,
        val startedAtMs: Long,
        /** The phone reports it's getting hot: it may go slower. */
        val warm: Boolean = false,
    ) : ReelExportState

    data class Done(val result: ReelResult) : ReelExportState

    data class Failed(
        val problem: ReelProblem,
        val plan: ReelPlan,
        /** What a retry would use instead (for an encoder failure), or null. */
        val retry: RetrySetup?,
        val detail: String? = null,
    ) : ReelExportState

    data object Cancelled : ReelExportState

    enum class Stage { Sound, Video, Saving }
}

/** A gentler set-up offered after the encoder failed. */
data class RetrySetup(val resolution: ReelResolution, val codec: ReelCodec, val encoder: EncoderChoice, val attempt: Int)

/**
 * Makes the reel file. One at a time; the state is shared so the screen (and the
 * notification) can follow it, even after the reel screen was closed.
 *
 *   1. the sound (see [ReelAudioRenderer]) → `cache/reels/work/sound-<id>.wav`
 *   2. Transformer: sequence 1 = the photo (a still for the whole length) or the trimmed video
 *      (its own sound removed: it's already mixed into the WAV); sequence 2 = the WAV.
 *      Picture changes: only crop, fit/scale (Presentation) and, for videos over 60 fps, frame
 *      dropping to 60. No other effect.
 *   3. copied into the gallery (Movies/LYRIX); the app's copy is then deleted.
 *
 * Temporary files are deleted when it finishes, fails or is cancelled.
 */
@OptIn(UnstableApi::class)
class ReelExporter(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow<ReelExportState>(ReelExportState.Idle)
    val state: StateFlow<ReelExportState> = _state.asStateFlow()

    private val workDir = File(context.cacheDir, "reels/work")
    val outDir = File(context.cacheDir, "reels/out")
    private var job: Job? = null
    private val main = Handler(Looper.getMainLooper())

    val isRunning: Boolean get() = _state.value is ReelExportState.Running

    /** What the current (or last) export is making: only read by the screens (the picture and song they show). */
    @Volatile var activePlan: ReelPlan? = null
        private set

    /** Bytes free where the work happens. */
    fun usableBytes(): Long = context.cacheDir.usableSpace

    fun start(wanted: ReelPlan, song: ReelSong, targetLufs: Float, encoder: EncoderChoice = EncoderChoice.Preferred, attempt: Int = 0) {
        if (isRunning) return
        val started = SystemClock.elapsedRealtime()
        activePlan = wanted
        _state.value = ReelExportState.Running(ReelExportState.Stage.Sound, 0f, started)
        ContextCompat.startForegroundService(context, ReelExportService.startIntent(context))
        job = scope.launch {
            val id = System.currentTimeMillis()
            val wav = File(workDir, "sound-$id.wav")
            val out = File(outDir, "reel-$id.mp4")
            val watcher = ThermalWatch(context) { hot -> _state.update { if (it is ReelExportState.Running) it.copy(warm = hot) else it } }
            // Copying the video untouched can only start on a key frame: start there (a moment
            // earlier at most), and make the sound from the same moment so both stay together.
            // If the key frame can't be found, the video is re-encoded instead (never a copy that
            // starts on a frame that can't be shown on its own).
            val plan = if (wanted.keepOriginal && wanted.trimStartUs > 0) {
                val key = withContext(Dispatchers.IO) { keyFrameAtOrBefore(Uri.parse(wanted.media.uri), wanted.trimStartUs) }
                if (key != null) wanted.copy(trimStartUs = key) else wanted.copy(keepOriginal = false)
            } else {
                wanted
            }
            try {
                workDir.mkdirs()
                outDir.mkdirs()
                watcher.start()
                // ── 1. sound ──
                renderSound(plan, song, targetLufs, wav) { f -> progress(ReelExportState.Stage.Sound, f * SoundShare, started) }
                // ── 2. picture + sound → MP4 ──
                val setup = videoSetup(plan)
                val (result, fallback) = runTransformer(plan, setup, wav, out, encoder, watcher) { f ->
                    progress(ReelExportState.Stage.Video, SoundShare + f * VideoShare, started)
                }
                wav.delete()
                // What the file really holds, as seen upright (a safety check: it must be what was chosen).
                val (realW, realH) = withContext(Dispatchers.IO) { uprightSize(out) } ?: (setup.width to setup.height)
                if (realW != setup.width || realH != setup.height) Log.w(TAG, "made ${realW}x$realH, planned ${setup.width}x${setup.height}")
                // ── 3. gallery ──
                progress(ReelExportState.Stage.Saving, SoundShare + VideoShare, started)
                val name = ReelNames.fileName(plan.song.title, LocalDateTime.now())
                val saved = withContext(Dispatchers.IO) { ReelGallery.save(context, out, name) }
                val uri = saved ?: ReelFileProvider.uriFor(context, out)
                if (saved != null) out.delete()
                _state.value = ReelExportState.Done(
                    ReelResult(
                        uri = uri,
                        fileName = name,
                        sizeBytes = result.fileSizeBytes.takeIf { it > 0 } ?: out.length(),
                        // As seen (upright), whatever way the file stores it.
                        width = realW,
                        height = realH,
                        durationMs = result.durationMs,
                        savedToGallery = saved != null,
                        localFile = if (saved == null) out else null,
                        setup = setup,
                        exportMs = SystemClock.elapsedRealtime() - started,
                        fallbackNote = fallback,
                        videoEncoder = result.videoEncoderName,
                    ),
                )
                Log.i(TAG, "done ${setup.width}x${setup.height} ${setup.codec} ${result.durationMs} ms ${result.fileSizeBytes} B enc=${result.videoEncoderName} in ${SystemClock.elapsedRealtime() - started} ms")
            } catch (e: CancellationException) {
                wav.delete()
                out.delete()
                if (_state.value is ReelExportState.Running) _state.value = ReelExportState.Cancelled
                throw e
            } catch (e: Throwable) {
                wav.delete()
                out.delete()
                Log.w(TAG, "export failed", e)
                val problem = problemOf(e, watcher)
                val retry = if (problem == ReelProblem.EncoderFailed) retryAfter(wanted, encoder, attempt) else null
                _state.value = ReelExportState.Failed(problem, wanted, retry, e.message)
            } finally {
                watcher.stop()
            }
        }
    }

    fun cancel() {
        if (!isRunning) return
        _state.value = ReelExportState.Cancelled
        job?.cancel()
    }

    /** Back to Idle once the screen has shown the outcome. Deletes a leftover app copy. */
    fun acknowledge() {
        if (isRunning) return
        _state.value = ReelExportState.Idle
    }

    /** Leftovers from an export cut off by the app being killed. */
    fun cleanUpLeftovers() {
        if (isRunning) return
        workDir.deleteRecursively()
    }

    private fun progress(stage: ReelExportState.Stage, fraction: Float, started: Long) {
        _state.update { if (it is ReelExportState.Running) it.copy(stage = stage, fraction = fraction.coerceIn(0f, 1f)) else ReelExportState.Running(stage, fraction, started) }
    }

    // ───────────────────────────────────────────────────────────────── sound

    private suspend fun renderSound(plan: ReelPlan, song: ReelSong, targetLufs: Float, wav: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val music = try {
                MediaPcmSource.open(null, null, song.file, plan.clipStartUs)
            } catch (e: Exception) {
                throw SongReadException(e)
            } ?: throw SongReadException(null)
            val original = if (plan.originalSound && plan.media.hasAudio && plan.originalVolume > 0f) {
                runCatching { MediaPcmSource.open(context, Uri.parse(plan.media.uri), null, plan.trimStartUs) }.getOrNull()
            } else {
                null
            }
            val audioPlan = ReelAudioPlan(
                songId = plan.song.id,
                songLufs = song.analysis.lufs,
                normalize = plan.normalize,
                targetLufs = targetLufs,
                effects = plan.effects,
                lengthUs = plan.lengthUs,
                originalVolume = if (original != null) plan.originalVolume else 0f,
            )
            music.use {
                original.use {
                    WavWriter(wav, ReelTiming.OUTPUT_SAMPLE_RATE).use { sink ->
                        val ctx = coroutineContext
                        ReelAudioRenderer().render(music, original, audioPlan, sink, shouldStop = { !ctx.isActive }, onProgress = onProgress)
                    }
                }
            }
        }

    // ───────────────────────────────────────────────────────────────── picture

    private fun videoSetup(plan: ReelPlan): ReelVideoSetup {
        val media = plan.media
        val fps = ReelRules.outputFrameRate(media)
        if (plan.keepOriginal && ReelRules.canKeepOriginal(media, plan.aspect, null)) {
            return ReelVideoSetup(
                media.width, media.height, fps, codecOf(media.videoMime) ?: plan.codec, 0,
                keptOriginal = true, hdr = if (media.hdr != HdrKind.None) HdrOutcome.Kept else HdrOutcome.None,
            )
        }
        val size = ReelGeometry.outputSize(plan.aspect, plan.resolution, media.width, media.height)
        val bitrate = ReelBitrate.clampToEncoder(ReelBitrate.video(size.width, size.height, fps, plan.codec), ReelEncoders.bitrateRange(plan.codec))
        val hdr = when {
            media.hdr == HdrKind.None -> HdrOutcome.None
            ReelEncoders.canKeepHdr(plan.codec, media.hdr) -> HdrOutcome.Kept
            else -> HdrOutcome.ToSdr
        }
        return ReelVideoSetup(size.width, size.height, fps, plan.codec, bitrate, keptOriginal = false, hdr = hdr)
    }

    /** The picture changes, and nothing else: crop or fit, scale, (frame rate cap). */
    internal fun videoEffects(plan: ReelPlan, setup: ReelVideoSetup): List<Effect> {
        if (setup.keptOriginal) return emptyList()
        val media = plan.media
        val effects = mutableListOf<Effect>()
        if (ReelRules.needsFrameDrop(media)) effects += FrameDropEffect.createDefaultFrameDropEffect(ReelRules.MAX_FPS.toFloat())
        val w = setup.width
        val h = setup.height
        val same = ReelGeometry.sameShape(media.width, media.height, w, h)
        if (!same && plan.fit == ReelFit.Fill && plan.aspect != ReelAspect.Original) {
            val crop = ReelGeometry.toNdc(ReelGeometry.fillCrop(media.width, media.height, w, h, plan.offset))
            effects += Crop(crop[0], crop[1], crop[2], crop[3])
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)
        } else {
            // Same shape: plain scaling. Fit: scaled to fit inside, plain black around it.
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        return effects
    }

    private suspend fun runTransformer(
        plan: ReelPlan,
        setup: ReelVideoSetup,
        wav: File,
        out: File,
        encoder: EncoderChoice,
        watcher: ThermalWatch,
        onProgress: (Float) -> Unit,
    ): Pair<ExportResult, String?> = withContext(Dispatchers.Main) {
        val media = plan.media
        val lengthMs = plan.lengthUs / 1000
        val picture = if (media.isVideo) {
            val item = MediaItem.Builder()
                .setUri(media.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionUs(plan.trimStartUs)
                        .setEndPositionUs(plan.trimStartUs + plan.lengthUs)
                        // Original quality: the start was moved onto a key frame in start(). Media3
                        // re-encodes any clip that doesn't start at 0 unless it is told this, so
                        // without it "Original quality" was silently re-encoded (found 2026-12-23).
                        .setStartsAtKeyFrame(setup.keptOriginal)
                        .build(),
                )
                .build()
            EditedMediaItem.Builder(item)
                .setRemoveAudio(true) // its sound (if wanted) is already mixed into the WAV
                .setEffects(Effects(emptyList(), videoEffects(plan, setup)))
                .build()
        } else {
            val item = MediaItem.Builder().setUri(media.uri).setImageDurationMs(lengthMs).build()
            EditedMediaItem.Builder(item)
                .setDurationUs(plan.lengthUs)
                .setFrameRate(ReelRules.PHOTO_FPS)
                .setEffects(Effects(emptyList(), videoEffects(plan, setup)))
                .build()
        }
        val sound = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(wav))).build()
        val composition = Composition.Builder(
            EditedMediaItemSequence.Builder(picture).build(),
            EditedMediaItemSequence.Builder(sound).build(),
        )
            .setTransmuxVideo(setup.keptOriginal)
            .setHdrMode(
                if (setup.hdr == HdrOutcome.ToSdr) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR,
            )
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().apply { if (setup.bitrate > 0) setBitrate(setup.bitrate) }.build(),
            )
            .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(ReelBitrate.AUDIO_BITRATE).build())
            .setVideoEncoderSelector(selectorFor(encoder))
            // Never quietly make something smaller or different from what was chosen: if the
            // phone can't make it, the export fails and the owner is offered a named lower setting.
            .setEnableFallback(false)
            .build()

        var fallbackNote: String? = null
        suspendCancellableCoroutine { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(setup.codec.mime)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                // A tall reel is stored tall (not sideways + a "turn" note, which some apps ignore)
                // when the phone's encoder can make that size as it is.
                .setPortraitEncodingEnabled(
                    !setup.keptOriginal && setup.height > setup.width &&
                        ReelEncoders.supportsAsIs(setup.codec, setup.width, setup.height, setup.fps),
                )
                .setLooper(Looper.getMainLooper())
                .experimentalSetMaxFramesInEncoder(FRAMES_IN_ENCODER)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(exportResult to fallbackNote)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }

                    override fun onFallbackApplied(composition: Composition, originalRequest: TransformationRequest, fallbackRequest: TransformationRequest) {
                        // Only small details can change here (fallback is off); just for the log.
                        Log.i(TAG, "fallback: ${originalRequest.outputHeight}p ${originalRequest.videoMimeType} -> ${fallbackRequest.outputHeight}p ${fallbackRequest.videoMimeType}")
                    }
                })
                .build()
            transformer.start(composition, out.path)
            // Progress, about 4 times a second; also stops an export the phone's heat makes unsafe.
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    if (watcher.critical) {
                        transformer.cancel()
                        cont.resumeWithException(TooHotException())
                        return
                    }
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    main.postDelayed(this, 250)
                }
            }
            main.post(poll)
            cont.invokeOnCancellation {
                main.removeCallbacks(poll)
                main.post { transformer.cancel() }
            }
        }
    }

    /** The video's key frame at or before [us] (where an untouched copy can begin). */
    private fun keyFrameAtOrBefore(uri: Uri, us: Long): Long? {
        val extractor = android.media.MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(track)
            extractor.seekTo(us, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            extractor.sampleTime.takeIf { it >= 0 && (extractor.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0 }
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun selectorFor(choice: EncoderChoice): EncoderSelector = when (choice) {
        EncoderChoice.Preferred -> EncoderSelector.DEFAULT
        EncoderChoice.Software -> EncoderSelector { mime ->
            val all = EncoderUtil.getSupportedEncoders(mime)
            val software = all.filter { !EncoderUtil.isHardwareAccelerated(it, mime) }
            ImmutableList.copyOf(software.ifEmpty { all })
        }
    }

    private fun codecOf(mime: String?): ReelCodec? = ReelCodec.entries.firstOrNull { it.mime == mime }

    // ───────────────────────────────────────────────────────────────── problems

    private class SongReadException(cause: Throwable?) : Exception("Song unreadable", cause)
    private class TooHotException : Exception("Phone too hot")

    private fun problemOf(e: Throwable, watcher: ThermalWatch): ReelProblem = when {
        e is TooHotException || watcher.critical -> ReelProblem.TooHot
        e is SongReadException -> ReelProblem.SongUnreadable
        isDiskFull(e) -> ReelProblem.NoSpace
        e is ExportException -> when (e.errorCode) {
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
            ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
            -> ReelProblem.EncoderFailed
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_NO_PERMISSION,
            ExportException.ERROR_CODE_DECODER_INIT_FAILED,
            ExportException.ERROR_CODE_DECODING_FAILED,
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> ReelProblem.MediaUnreadable
            else -> ReelProblem.Unknown
        }
        else -> ReelProblem.Unknown
    }

    private fun isDiskFull(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8).any {
        val m = it.message.orEmpty()
        m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true)
    }

    companion object {
        private const val TAG = "AuraReel"
        private const val SoundShare = 0.12f
        private const val VideoShare = 0.84f

        /**
         * The video encoder may hold only ONE frame at a time (fix of 2026-12-23).
         *
         * Why: Media3 draws each frame into the encoder's input picture with the GPU, starting with
         * a clear to black. Without a limit it draws ahead as fast as it can, and on the emulator
         * the encoder was sometimes still copying a picture while the GPU cleared and redrew it:
         * frames with a black lower part (a staircase with a diagonal edge = the two triangles of a
         * half-drawn rectangle), at different frames on every run. Photo reels (one picture redrawn,
         * nothing to wait for) showed 2–8 of their first 60 frames broken; video reels the same
         * fault, less often (their decoder slows the drawing down). Pre-scaling the photo on the
         * CPU did not help, Media3 1.11.2 did not help; with this limit Media3 draws the next frame
         * only after the encoder has finished the previous one: 0 broken frames. Clean frames come
         * out bit-identical to before. Unused when the video is copied untouched.
         */
        internal const val FRAMES_IN_ENCODER = 1

        /**
         * After an encoder failure: first the same size with H.264 on the other kind of encoder
         * (software); then one size smaller each time; nothing below 720p.
         */
        /**
         * What to offer after the video maker failed: first the same size in H.264 with the other
         * encoder (only if the phone's first choice is a hardware one; otherwise both are the same
         * slow one), then one size lower each time. Null when nothing lower is left.
         */
        fun retryAfter(plan: ReelPlan, encoder: EncoderChoice, attempt: Int, firstIsHardware: Boolean = ReelEncoders.isHardware(plan.codec)): RetrySetup? {
            if (plan.keepOriginal) return RetrySetup(plan.resolution, ReelCodec.H264, EncoderChoice.Preferred, attempt + 1)
            if (attempt == 0 && firstIsHardware && encoder == EncoderChoice.Preferred) {
                return RetrySetup(plan.resolution, ReelCodec.H264, EncoderChoice.Software, 1)
            }
            val lower = ReelResolution.entries.lastOrNull { it.shortSide < plan.resolution.shortSide } ?: return null
            return RetrySetup(lower, ReelCodec.H264, encoder, attempt + 1)
        }

        /** The video's picture size as players show it (turned upright), or null if unreadable. */
        fun uprightSize(file: File): Pair<Int, Int>? = runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(file.path)
                val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
                val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
                val turn = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (turn % 180 != 0) h to w else w to h
            } finally {
                r.release()
            }
        }.getOrNull()

        /** Storage the export needs, for the check before starting. */
        fun neededBytes(plan: ReelPlan): Long {
            val media = plan.media
            if (plan.keepOriginal) {
                val share = if (media.durationUs > 0) plan.lengthUs.toDouble() / media.durationUs else 1.0
                return ReelStorage.neededBytes(0, plan.lengthUs, keepOriginalSourceBytes = (media.sizeBytes * share).toLong().coerceAtLeast(1L))
            }
            val size = ReelGeometry.outputSize(plan.aspect, plan.resolution, media.width, media.height)
            val bitrate = ReelBitrate.video(size.width, size.height, ReelRules.outputFrameRate(media), plan.codec)
            return ReelStorage.neededBytes(bitrate, plan.lengthUs)
        }
    }
}

/**
 * Follows the phone's heat (Android 10+). "Severe" = tell the user it may slow down;
 * "critical" or worse = stop the export (the phone would throttle hard or shut things down).
 */
private class ThermalWatch(context: Context, private val onWarm: (Boolean) -> Unit) {
    private val appContext = context.applicationContext
    private val power = context.getSystemService(PowerManager::class.java)
    @Volatile var critical = false
        private set
    private var listener: Any? = null

    fun start() {
        if (Build.VERSION.SDK_INT < 29 || power == null) return
        val l = PowerManager.OnThermalStatusChangedListener { status ->
            critical = status >= PowerManager.THERMAL_STATUS_CRITICAL
            onWarm(status >= PowerManager.THERMAL_STATUS_SEVERE)
        }
        listener = l
        power.addThermalStatusListener(ContextCompat.getMainExecutor(appContext), l)
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < 29) return
        (listener as? PowerManager.OnThermalStatusChangedListener)?.let { runCatching { power?.removeThermalStatusListener(it) } }
        listener = null
    }

}
