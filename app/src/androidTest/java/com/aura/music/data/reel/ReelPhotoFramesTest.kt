package com.aura.music.data.reel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.appGraph
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.CropOffset
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelPlan
import com.aura.music.domain.reel.ReelResolution
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.sin

/**
 * Photo reels must show the photo from the very first frame (black-frame bug, fixed 2026-12-23).
 *
 * Exports a short photo reel through the REAL exporter (a 3:4 photo into a 9:16 reel, so the
 * crop + scale path runs), then decodes frames 0, 1, 2, 5, 10 and 30 (and every frame in between)
 * and compares each with the photo, cropped and scaled the same way on the CPU.
 *
 * "Matches" = mean absolute difference ≤ [MAX_MEAN_DIFF] (0..255 per colour) AND at most
 * [MAX_BLACK_PERCENT] % near-black pixels (the photo has none). A correct frame measured
 * 1–5 on the emulator (compression + GPU vs CPU scaling); a broken one 30–140.
 *
 * Run on LYRIX Dev (it saves to and then deletes from the gallery):
 *   ./gradlew assembleDev assembleDevAndroidTest -PtestDev, install both, then
 *   adb shell am instrument -w -e class com.aura.music.data.reel.ReelPhotoFramesTest com.aura.music.dev.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class ReelPhotoFramesTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val dir by lazy { File(context.cacheDir, "reel-frames-test").apply { mkdirs() } }
    private var saved: Uri? = null

    @After
    fun cleanUp() {
        saved?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        dir.deleteRecursively()
    }

    @Test
    fun photoReel_everyEarlyFrameIsThePhoto() {
        val photoFile = File(dir, "photo.jpg")
        val photo = testPhoto(1500, 2000)
        photoFile.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val songFile = File(dir, "tone.wav").also { writeTone(it, seconds = 8) }

        val media = ReelMediaProbe.probe(context, Uri.fromFile(photoFile))
        val analysis = SongAnalyzer.analyze(songFile, 0L)
        val song = Song("frames-test", "Frames test", "LYRIX", analysis.durationUs / 1000)
        val plan = ReelPlan(
            media = media, trimStartUs = 0L, trimEndUs = 0L, song = song, clipStartUs = 0L,
            lengthUs = 2_000_000L, effects = EffectSettings(enabled = false), normalize = true,
            originalSound = false, originalVolume = 0f, aspect = ReelAspect.Story, fit = ReelFit.Fill,
            offset = CropOffset(), resolution = ReelResolution.P720, codec = ReelCodec.H264, keepOriginal = false,
        )
        val exporter = context.appGraph.reelExporter
        exporter.acknowledge()
        instrumentation.runOnMainSync { exporter.start(plan, ReelSong(song, songFile, isDownload = true, analysis = analysis), -14f) }
        val deadline = System.currentTimeMillis() + 120_000
        var state = exporter.state.value
        while (state !is ReelExportState.Done && state !is ReelExportState.Failed && System.currentTimeMillis() < deadline) {
            Thread.sleep(200)
            state = exporter.state.value
        }
        assertTrue("export finished: $state", state is ReelExportState.Done)
        val result = (state as ReelExportState.Done).result
        saved = result.uri.takeIf { result.savedToGallery }
        exporter.acknowledge()
        assertEquals(720, result.width)
        assertEquals(1280, result.height)

        val reference = centreCrop(photo, 720, 1280)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, result.uri)
            val checked = (0..30).toList() // includes the named frames 0, 1, 2, 5, 10, 30
            val bad = mutableListOf<String>()
            for (i in checked) {
                val frame = retriever.getFrameAtIndex(i) ?: error("frame $i missing")
                val (diff, black) = compare(frame, reference)
                Log.i(TAG, "frame $i: mean diff %.2f, black %.2f%%".format(diff, black))
                if (diff > MAX_MEAN_DIFF || black > MAX_BLACK_PERCENT) bad += "frame $i (diff %.1f, black %.1f%%)".format(diff, black)
            }
            assertTrue("frames that are not the photo: $bad", bad.isEmpty())
        } finally {
            retriever.release()
        }
    }

    /** Smooth, bright, colourful picture with no black anywhere (so black = broken frame). */
    private fun testPhoto(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), 0f, Color.rgb(230, 80, 60), Color.rgb(60, 120, 230), Shader.TileMode.CLAMP) })
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.argb(0, 255, 255, 255), Color.argb(150, 240, 230, 60), Shader.TileMode.CLAMP) })
        c.drawCircle(w * 0.5f, h * 0.55f, w * 0.25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(90, 200, 120) })
        return b
    }

    /** The middle part with the reel's shape, scaled to the reel's size (what the exporter does on the GPU). */
    private fun centreCrop(src: Bitmap, outW: Int, outH: Int): Bitmap {
        val want = outW.toFloat() / outH
        val cropW: Int
        val cropH: Int
        if (src.width.toFloat() / src.height > want) { cropH = src.height; cropW = (src.height * want).toInt() } else { cropW = src.width; cropH = (src.width / want).toInt() }
        val cut = Bitmap.createBitmap(src, (src.width - cropW) / 2, (src.height - cropH) / 2, cropW, cropH)
        return Bitmap.createScaledBitmap(cut, outW, outH, true)
    }

    /** Mean absolute difference over R, G, B (0..255) and the % of near-black pixels in [frame]. */
    private fun compare(frame: Bitmap, ref: Bitmap): Pair<Double, Double> {
        val f = if (frame.width == ref.width && frame.height == ref.height) frame else Bitmap.createScaledBitmap(frame, ref.width, ref.height, true)
        val n = ref.width * ref.height
        val a = IntArray(n).also { f.getPixels(it, 0, f.width, 0, 0, f.width, f.height) }
        val r = IntArray(n).also { ref.getPixels(it, 0, ref.width, 0, 0, ref.width, ref.height) }
        var sum = 0L
        var black = 0
        for (i in 0 until n) {
            val p = a[i]
            val q = r[i]
            sum += abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) + abs(Color.blue(p) - Color.blue(q))
            if (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114 < 16_000) black++
        }
        return sum / (3.0 * n) to black * 100.0 / n
    }

    /** A plain 44.1 kHz stereo 16-bit WAV with a soft two-tone sound (the reel needs a song). */
    private fun writeTone(file: File, seconds: Int) {
        val rate = 44_100
        val frames = rate * seconds
        val data = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val l = (sin(2 * Math.PI * 220 * t) * 8000).toInt()
            val rr = (sin(2 * Math.PI * 330 * t) * 8000).toInt()
            data[i * 4] = l.toByte(); data[i * 4 + 1] = (l shr 8).toByte()
            data[i * 4 + 2] = rr.toByte(); data[i * 4 + 3] = (rr shr 8).toByte()
        }
        RandomAccessFile(file, "rw").use { f ->
            fun int(v: Int) { f.write(v and 0xff); f.write((v shr 8) and 0xff); f.write((v shr 16) and 0xff); f.write((v shr 24) and 0xff) }
            fun short(v: Int) { f.write(v and 0xff); f.write((v shr 8) and 0xff) }
            f.setLength(0)
            f.writeBytes("RIFF"); int(36 + data.size); f.writeBytes("WAVE")
            f.writeBytes("fmt "); int(16); short(1); short(2); int(rate); int(rate * 4); short(4); short(16)
            f.writeBytes("data"); int(data.size); f.write(data)
        }
    }

    private companion object {
        const val TAG = "ReelPhotoFramesTest"
        const val MAX_MEAN_DIFF = 8.0
        const val MAX_BLACK_PERCENT = 0.5
    }
}
