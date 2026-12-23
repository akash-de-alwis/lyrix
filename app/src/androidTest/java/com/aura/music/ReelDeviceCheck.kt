package com.aura.music

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.data.reel.ReelExportState
import com.aura.music.data.reel.ReelMediaProbe
import com.aura.music.data.reel.ReelSong
import com.aura.music.data.reel.SongAnalyzer
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.CropOffset
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelPlan
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelSound
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Reel creator on-device check (not part of the normal test run). Makes one reel through the
 * REAL exporter, from files copied into the app's own `files/reeltest/` folder:
 *
 *   adb shell run-as com.aura.music.dev mkdir -p files/reeltest
 *   adb shell run-as com.aura.music.dev cp /data/local/tmp/<file> files/reeltest/
 *   adb shell am instrument -w -e class com.aura.music.ReelDeviceCheck#export \
 *       -e media v1080p30.mp4 -e song song.m4a [-e sound SlowedReverb] [-e aspect Story|Portrait|Square|Original]
 *       [-e fit Fill|Fit] [-e res P720|P1080|P1440|P2160] [-e codec H264|Hevc] [-e keep true]
 *       [-e length 15] [-e clip 20] [-e trim 2,12] [-e original 0.5] [-e normalize off] [-e cancelAfter 3]
 *       com.aura.music.dev.test/androidx.test.runner.AndroidJUnitRunner
 *
 * Logs one line (tag AuraReelCheck) with the outcome, size, time and the file's place.
 */
@RunWith(AndroidJUnit4::class)
class ReelDeviceCheck {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val args get() = InstrumentationRegistry.getArguments()

    @Test
    fun export() = runBlocking {
        val dir = File(context.filesDir, "reeltest")
        val mediaFile = File(dir, args.getString("media")!!)
        val songFile = File(dir, args.getString("song") ?: "song.m4a")
        val media = ReelMediaProbe.probe(context, Uri.fromFile(mediaFile))
        Log.i(TAG, "media ${mediaFile.name}: $media")
        val analysis = SongAnalyzer.analyze(songFile, 0L)
        val song = Song("reeltest-${songFile.nameWithoutExtension}", "Reel test ${songFile.nameWithoutExtension}", "LYRIX", analysis.durationUs / 1000)
        val reelSong = ReelSong(song, songFile, isDownload = true, analysis = analysis)

        val sound = ReelSound.valueOf(args.getString("sound") ?: "Normal")
        val effects = if (sound == ReelSound.Normal) EffectSettings(enabled = false) else EffectSettings().withPreset(sound.preset!!).copy(enabled = true)
        val trim = args.getString("trim")?.split(',')?.map { (it.toDouble() * 1_000_000).toLong() }
        val trimStart = if (media.isVideo) trim?.get(0) ?: 0L else 0L
        val trimEnd = if (media.isVideo) trim?.get(1) ?: minOf(media.durationUs, 180_000_000L) else 0L
        val length = args.getString("length")?.toDouble()?.let { (it * 1_000_000).toLong() }
            ?: if (media.isVideo) trimEnd - trimStart else 15_000_000L
        val plan = ReelPlan(
            media = media,
            trimStartUs = trimStart,
            trimEndUs = trimEnd,
            song = song,
            clipStartUs = ((args.getString("clip")?.toDouble() ?: 10.0) * 1_000_000).toLong(),
            lengthUs = length,
            effects = effects,
            normalize = args.getString("normalize") != "off",
            originalSound = args.getString("original") != null && media.hasAudio,
            originalVolume = args.getString("original")?.toFloat() ?: 0f,
            aspect = ReelAspect.valueOf(args.getString("aspect") ?: "Story"),
            fit = ReelFit.valueOf(args.getString("fit") ?: "Fill"),
            offset = CropOffset(),
            resolution = ReelResolution.valueOf(args.getString("res") ?: "P1080"),
            codec = ReelCodec.valueOf(args.getString("codec") ?: "H264"),
            keepOriginal = args.getString("keep") == "true",
        )
        val exporter = context.appGraph.reelExporter
        exporter.acknowledge()
        instrumentation.runOnMainSync { exporter.start(plan, reelSong, -14f) }
        val cancelAfter = args.getString("cancelAfter")?.toDouble()
        val began = System.currentTimeMillis()
        while (true) {
            val s = exporter.state.value
            if (cancelAfter != null && s is ReelExportState.Running && System.currentTimeMillis() - began > cancelAfter * 1000) {
                instrumentation.runOnMainSync { exporter.cancel() }
                Log.i(TAG, "cancel asked at ${(s.fraction * 100).toInt()}% (${s.stage})")
            }
            when (s) {
                is ReelExportState.Done -> {
                    val r = s.result
                    Log.i(
                        TAG,
                        "DONE ${r.fileName} ${r.width}x${r.height} ${r.durationMs} ms ${r.sizeBytes} B in ${r.exportMs} ms " +
                            "encoder=${r.videoEncoder} setup=${r.setup} gallery=${r.savedToGallery} uri=${r.uri} note=${r.fallbackNote}",
                    )
                    break
                }
                is ReelExportState.Failed -> {
                    Log.i(TAG, "FAILED ${s.problem} retry=${s.retry} detail=${s.detail}")
                    break
                }
                ReelExportState.Cancelled -> {
                    Thread.sleep(1500)
                    val left = File(context.cacheDir, "reels").walkTopDown().filter { it.isFile && !it.path.contains("music") }.map { it.name }.toList()
                    Log.i(TAG, "CANCELLED, files left in cache/reels: $left")
                    break
                }
                else -> Thread.sleep(250)
            }
        }
        exporter.acknowledge()
    }

    /** Logs which sizes the phone's encoders allow for each test file (what the Format step offers). */
    @Test
    fun capabilities() {
        val dir = File(context.filesDir, "reeltest")
        for (codec in ReelCodec.entries) {
            Log.i(TAG, "$codec encoder present=${com.aura.music.data.reel.ReelEncoders.hasCodec(codec)} hardware=${com.aura.music.data.reel.ReelEncoders.isHardware(codec)} bitrates=${com.aura.music.data.reel.ReelEncoders.bitrateRange(codec)}")
        }
        dir.listFiles().orEmpty().filter { it.extension in setOf("mp4", "jpg") }.sorted().forEach { f ->
            val m = runCatching { ReelMediaProbe.probe(context, Uri.fromFile(f)) }.getOrElse { e -> Log.i(TAG, "${f.name}: $e"); return@forEach }
            for (codec in ReelCodec.entries) {
                val list = com.aura.music.domain.reel.ReelRules.allowedResolutions(m, ReelAspect.Story) { w, h, fps -> com.aura.music.data.reel.ReelEncoders.supports(codec, w, h, fps) }
                Log.i(TAG, "${f.name} ${m.width}x${m.height}@${m.frameRate} $codec 9:16 -> ${list.map { it.label }}")
            }
        }
    }

    private companion object {
        const val TAG = "AuraReelCheck"
    }
}
