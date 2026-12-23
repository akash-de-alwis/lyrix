package com.aura.music

import com.aura.music.data.reel.EncoderChoice
import com.aura.music.data.reel.PcmSink
import com.aura.music.data.reel.PcmSource
import com.aura.music.data.reel.ReelAudioPlan
import com.aura.music.data.reel.ReelAudioRenderer
import com.aura.music.data.reel.SongAnalyzer
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.reel.CropOffset
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelBitrate
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelMediaKind
import com.aura.music.domain.reel.ReelNames
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelRules
import com.aura.music.domain.reel.ReelSound
import com.aura.music.domain.reel.ReelStorage
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.domain.reel.asReelSound
import com.aura.music.domain.reel.formatReelTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Reel creator: timing, sizes, crop/fit, bitrate, file names, storage and the sound renderer. */
class ReelCreatorTest {

    private fun assertNear(expected: Long, actual: Long, tolerance: Long) =
        assertTrue("expected $expected ± $tolerance, was $actual", abs(expected - actual) <= tolerance)

    // ───────────────────────────────────────────── clip length: output vs source timeline

    @Test
    fun slowedReel_usesLessOfTheSong_nightcoreMore() {
        // 30 s heard at 0.85× = 25.5 s of the song; at 1.25× = 37.5 s; Normal = the same.
        assertNear(25_500_000L, ReelTiming.sourceSpanUs(30_000_000L, 0.85f), 1_000L)
        assertNear(37_500_000L, ReelTiming.sourceSpanUs(30_000_000L, 1.25f), 1_000L)
        assertEquals(30_000_000L, ReelTiming.sourceSpanUs(30_000_000L, 1f))
        // And back: 25.5 s of song lasts 30 s slowed.
        assertNear(30_000_000L, ReelTiming.outputSpanUs(25_500_000L, 0.85f), 1_000L)
    }

    @Test
    fun maxLength_isTheShortestOfThreeMinutesMusicAndTrimmedVideo() {
        val song = 200_000_000L // 3:20
        // Photo, slowed, clip from 2:00: 80 s of song left → 94.1 s of reel.
        assertNear(94_117_647L, ReelTiming.maxLengthUs(ReelMediaKind.Photo, 0, song, 120_000_000L, 0.85f), 1_000L)
        // Photo from the start: capped at 3 minutes (slowed would be 3:55).
        assertEquals(ReelTiming.MAX_LENGTH_US, ReelTiming.maxLengthUs(ReelMediaKind.Photo, 0, song, 0, 0.85f))
        // Video trimmed to 12 s: never longer than the video.
        assertEquals(12_000_000L, ReelTiming.maxLengthUs(ReelMediaKind.Video, 12_000_000L, song, 0, 1f))
        // Nightcore near the end: the music runs out first (20 s of song = 16 s at 1.25×).
        assertEquals(16_000_000L, ReelTiming.maxLengthUs(ReelMediaKind.Video, 60_000_000L, song, 180_000_000L, 1.25f))
    }

    @Test
    fun defaultAndClampedLengths() {
        assertEquals(30_000_000L, ReelTiming.defaultLengthUs(ReelMediaKind.Photo, 0, ReelTiming.MAX_LENGTH_US))
        assertEquals(12_000_000L, ReelTiming.defaultLengthUs(ReelMediaKind.Video, 12_000_000L, 12_000_000L))
        assertEquals(20_000_000L, ReelTiming.defaultLengthUs(ReelMediaKind.Photo, 0, 20_000_000L))
        assertEquals(ReelTiming.MIN_LENGTH_US, ReelTiming.clampLengthUs(100_000L, 60_000_000L))
        assertEquals(60_000_000L, ReelTiming.clampLengthUs(90_000_000L, 60_000_000L))
        // A very short video (0.6 s): the reel is that long, not stretched to 1 s.
        assertEquals(600_000L, ReelTiming.clampLengthUs(30_000_000L, 600_000L))
    }

    @Test
    fun latestClipStart_leavesEnoughMusic() {
        // 3:20 song, 30 s slowed reel needs 25.5 s of song → start at 2:54.5 at the latest.
        assertNear(174_500_000L, ReelTiming.latestClipStartUs(200_000_000L, 30_000_000L, 0.85f), 1_000L)
        assertEquals(0L, ReelTiming.latestClipStartUs(10_000_000L, 30_000_000L, 1f))
    }

    @Test
    fun soundFrames_areExactAt48kHz() {
        assertEquals(1_440_000L, ReelTiming.outputFrames(30_000_000L))
        assertEquals(8_640_000L, ReelTiming.outputFrames(ReelTiming.MAX_LENGTH_US))
        assertEquals(48L, ReelTiming.outputFrames(1_000L)) // 1 ms
        assertEquals(480, ReelTiming.rampFrames()) // 10 ms
        assertEquals("0:30", formatReelTime(30_000_000L))
        assertEquals("3:00", formatReelTime(ReelTiming.MAX_LENGTH_US))
    }

    // ───────────────────────────────────────────── sizes and resolutions

    @Test
    fun outputSizes_shortSideIsTheResolution() {
        fun size(a: ReelAspect, r: ReelResolution, w: Int = 1920, h: Int = 1080) = ReelGeometry.outputSize(a, r, w, h).toString()
        assertEquals("1080×1920", size(ReelAspect.Story, ReelResolution.P1080))
        assertEquals("1080×1350", size(ReelAspect.Portrait, ReelResolution.P1080))
        assertEquals("1080×1080", size(ReelAspect.Square, ReelResolution.P1080))
        assertEquals("720×1280", size(ReelAspect.Story, ReelResolution.P720))
        assertEquals("2160×3840", size(ReelAspect.Story, ReelResolution.P2160))
        assertEquals("1280×720", size(ReelAspect.Original, ReelResolution.P720))
        // An odd shape still gives even numbers (encoders need them): 1000×1333 at 720p.
        assertEquals("720×960", size(ReelAspect.Original, ReelResolution.P720, 1000, 1333))
    }

    private fun video(w: Int, h: Int, fps: Float = 30f) =
        ReelMedia("content://v", ReelMediaKind.Video, w, h, frameRate = fps, durationUs = 20_000_000L, hasAudio = true)

    private fun photo(w: Int, h: Int) = ReelMedia("content://p", ReelMediaKind.Photo, w, h)

    @Test
    fun allowedResolutions_noUpscaleForVideo_encoderDecides() {
        val any = { _: Int, _: Int, _: Float -> true }
        assertEquals(listOf(ReelResolution.P720, ReelResolution.P1080), ReelRules.allowedResolutions(video(1920, 1080), ReelAspect.Story, any))
        assertEquals(listOf(ReelResolution.P720), ReelRules.allowedResolutions(video(1280, 720), ReelAspect.Story, any))
        // A vertical 4K phone video: every size.
        assertEquals(ReelResolution.entries, ReelRules.allowedResolutions(video(2160, 3840), ReelAspect.Story, any))
        // A photo may be made bigger, up to what the encoder can do (here up to 1920 on the long side).
        val upTo1920 = { w: Int, h: Int, _: Float -> maxOf(w, h) <= 1920 }
        assertEquals(listOf(ReelResolution.P720, ReelResolution.P1080), ReelRules.allowedResolutions(photo(640, 480), ReelAspect.Story, upTo1920))
        // 4K at 60 fps not supported by this "encoder", at 30 it is.
        val no4k60 = { w: Int, h: Int, fps: Float -> !(maxOf(w, h) > 3000 && fps > 31f) }
        assertFalse(ReelResolution.P2160 in ReelRules.allowedResolutions(video(3840, 2160, 60f), ReelAspect.Original, no4k60))
        assertTrue(ReelResolution.P2160 in ReelRules.allowedResolutions(video(3840, 2160, 30f), ReelAspect.Original, no4k60))
        assertEquals(ReelResolution.P1080, ReelRules.defaultResolution(ReelResolution.entries))
        assertEquals(ReelResolution.P720, ReelRules.defaultResolution(listOf(ReelResolution.P720)))
    }

    @Test
    fun frameRate_keepsSourceUpTo60_photos30() {
        assertEquals(30f, ReelRules.outputFrameRate(photo(100, 100)))
        assertEquals(29.97f, ReelRules.outputFrameRate(video(1920, 1080, 29.97f)))
        assertEquals(60f, ReelRules.outputFrameRate(video(1920, 1080, 60f)))
        assertEquals(60f, ReelRules.outputFrameRate(video(1920, 1080, 120f)))
        assertTrue(ReelRules.needsFrameDrop(video(1920, 1080, 120f)))
        assertFalse(ReelRules.needsFrameDrop(video(1920, 1080, 60f)))
    }

    @Test
    fun keepOriginal_onlyWhenNothingAboutThePictureChanges() {
        val v = video(1920, 1080)
        assertTrue(ReelRules.canKeepOriginal(v, ReelAspect.Original, ReelResolution.P1080))
        assertFalse(ReelRules.canKeepOriginal(v, ReelAspect.Story, ReelResolution.P1080))
        assertFalse(ReelRules.canKeepOriginal(v, ReelAspect.Original, ReelResolution.P720))
        assertFalse(ReelRules.canKeepOriginal(photo(1920, 1080), ReelAspect.Original, ReelResolution.P1080))
        assertFalse(ReelRules.canKeepOriginal(video(1920, 1080, 120f), ReelAspect.Original, ReelResolution.P1080))
    }

    // ───────────────────────────────────────────── fit and fill

    @Test
    fun fillCrop_landscapeIntoStory_movesSideways() {
        // 16:9 into 9:16 keeps 31.6% of the width.
        val c = ReelGeometry.fillCrop(1920, 1080, 1080, 1920, CropOffset())
        assertEquals(0.31640625f, c.width, 1e-5f)
        assertEquals(1f, c.height, 1e-6f)
        assertEquals((1f - c.width) / 2f, c.left, 1e-5f)
        val left = ReelGeometry.fillCrop(1920, 1080, 1080, 1920, CropOffset(x = -1f))
        assertEquals(0f, left.left, 1e-6f)
        val right = ReelGeometry.fillCrop(1920, 1080, 1080, 1920, CropOffset(x = 1f))
        assertEquals(1f, right.right, 1e-5f)
        // Dragging up/down does nothing here.
        assertEquals(c, ReelGeometry.fillCrop(1920, 1080, 1080, 1920, CropOffset(y = 1f)))
        assertEquals('x', ReelGeometry.dragAxis(1920, 1080, 1080, 1920))
    }

    @Test
    fun fillCrop_storyIntoSquare_movesUpDown_andKeepsTheShape() {
        val c = ReelGeometry.fillCrop(1080, 1920, 1080, 1080, CropOffset(y = -1f))
        assertEquals(0f, c.top, 1e-6f)
        assertEquals(0.5625f, c.height, 1e-5f)
        // The kept part really has the reel's shape: 1080 wide × (0.5625 × 1920 = 1080) high.
        assertEquals(1f, (c.width * 1080) / (c.height * 1920), 1e-4f)
        assertEquals('y', ReelGeometry.dragAxis(1080, 1920, 1080, 1080))
        assertEquals(null, ReelGeometry.dragAxis(1080, 1920, 720, 1280))
    }

    @Test
    fun fitBox_andCropInGlCoordinates() {
        val f = ReelGeometry.fitBox(1920, 1080, 1080, 1920)
        assertEquals(0f, f.left, 1e-6f)
        assertEquals(1f, f.right, 1e-6f)
        assertEquals(0.31640625f, f.height, 1e-5f)
        assertEquals(0.5f, (f.top + f.bottom) / 2f, 1e-6f)
        // Left half of the picture, full height → left −1, right 0, bottom −1, top 1.
        val ndc = ReelGeometry.toNdc(ReelGeometry.Frac(0f, 0f, 0.5f, 1f))
        assertEquals(listOf(-1f, 0f, -1f, 1f), ndc.toList())
        // Top quarter → bottom 0.5, top 1.
        val top = ReelGeometry.toNdc(ReelGeometry.Frac(0f, 0f, 1f, 0.25f))
        assertEquals(0.5f, top[2], 1e-6f)
        assertEquals(1f, top[3], 1e-6f)
        assertTrue(ReelGeometry.sameShape(1080, 1920, 1080, 1920))
        assertTrue(ReelGeometry.sameShape(1084, 1920, 1080, 1920)) // within 0.5%
        assertFalse(ReelGeometry.sameShape(1080, 1350, 1080, 1920))
    }

    // ───────────────────────────────────────────── bitrate

    @Test
    fun bitrate_highByDefault_scaledBySizeAndFrameRate() {
        val b1080 = ReelBitrate.video(1080, 1920, 30f, ReelCodec.H264)
        assertEquals(14_000_000, b1080)
        assertTrue(b1080 in 12_000_000..16_000_000)
        assertEquals(b1080, ReelBitrate.video(1920, 1080, 30f, ReelCodec.H264)) // same area
        val b720 = ReelBitrate.video(720, 1280, 30f, ReelCodec.H264)
        val b1440 = ReelBitrate.video(1440, 2560, 30f, ReelCodec.H264)
        val b4k = ReelBitrate.video(2160, 3840, 30f, ReelCodec.H264)
        val b1080p60 = ReelBitrate.video(1080, 1920, 60f, ReelCodec.H264)
        assertEquals(7.1, b720 / 1e6, 0.2)
        assertEquals(22.8, b1440 / 1e6, 0.3)
        assertEquals(45.6, b4k / 1e6, 0.5)
        assertEquals(24.4, b1080p60 / 1e6, 0.3)
        assertTrue(b720 < b1080 && b1080 < b1440 && b1440 < b4k)
        assertEquals(9_100_000, ReelBitrate.video(1080, 1920, 30f, ReelCodec.Hevc))
        assertEquals(20_000_000, ReelBitrate.clampToEncoder(45_000_000, 64_000..20_000_000))
        assertEquals(256_000, ReelBitrate.AUDIO_BITRATE)
    }

    // ───────────────────────────────────────────── file names

    @Test
    fun fileNames_keepAnyLanguage_dropSymbols_andAreShort() {
        val now = LocalDateTime.of(2026, 12, 23, 14, 30, 5)
        assertEquals("LYRIX_Blinding_Lights_20261223_143005.mp4", ReelNames.fileName("Blinding Lights", now))
        assertEquals("LYRIX_Don_t_Start_Now_20261223_143005.mp4", ReelNames.fileName("Don't Start Now!", now))
        assertEquals("LYRIX_20261223_143005.mp4", ReelNames.fileName("  ?!  ", now))
        assertEquals("LYRIX_20261223_143005.mp4", ReelNames.fileName(null, now))
        // Sinhala keeps its vowel signs, virama and joiner: "හඳුනා ගන්න" → "හඳුනා_ගන්න".
        val sinhala = "\u0DC4\u0DB3\u0DD4\u0DB1\u0DCF \u0D9C\u0DB1\u0DCA\u0DB1"
        assertEquals("LYRIX_\u0DC4\u0DB3\u0DD4\u0DB1\u0DCF_\u0D9C\u0DB1\u0DCA\u0DB1_20261223_143005.mp4", ReelNames.fileName(sinhala, now))
        // Long titles: at most 32 whole characters, never cut inside one.
        val long = ReelNames.slug("A".repeat(50))
        assertEquals(32, long.length)
        val longSinhala = ReelNames.slug("\u0DC4\u0DB3\u0DD4".repeat(20)) // "හඳු" ×20 = 40 characters
        assertTrue(longSinhala.endsWith("\u0DD4")) // ends on a whole letter + its sign
        assertFalse(ReelNames.fileName("a/b\\c:d*e", now).contains(Regex("[/\\\\:*]")))
    }

    // ───────────────────────────────────────────── storage

    @Test
    fun storage_estimateAndCheck() {
        // 30 s at 14 Mbps + 256 kbps = 53.46 MB, +5% ≈ 56.1 MB.
        val out = ReelStorage.estimateOutputBytes(14_000_000, 30_000_000L)
        assertNear(56_133_000L, out, 100L)
        assertEquals(1_440_000L * 4 + 44, ReelStorage.soundFileBytes(30_000_000L))
        val need = ReelStorage.neededBytes(14_000_000, 30_000_000L)
        assertEquals(1_440_000L * 4 + 44 + out * 2 + ReelStorage.MARGIN_BYTES, need)
        assertTrue(ReelStorage.fits(need, need))
        assertFalse(ReelStorage.fits(need, need - 1))
    }

    @Test
    fun soundChoice_followsTheEffectSettings() {
        assertEquals(ReelSound.Normal, EffectSettings(enabled = false).asReelSound())
        assertEquals(ReelSound.SlowedReverb, EffectSettings(enabled = true).asReelSound())
        assertEquals(ReelSound.Nightcore, EffectSettings(enabled = true).withPreset(EffectPreset.Nightcore).asReelSound())
        assertEquals(ReelSound.Custom, EffectSettings(enabled = true).withSliders(speed = 0.7f).asReelSound())
    }

    // ───────────────────────────────────────────── the sound renderer

    /** A sine tone, handed out in pieces of 4096 frames; counts what was read. */
    private class Tone(
        override val sampleRate: Int,
        override val channels: Int,
        private val seconds: Double,
        private val amplitude: Float = 0.25f,
        private val hz: Double = 440.0,
    ) : PcmSource {
        var framesRead = 0L
        private val total = (seconds * sampleRate).toLong()
        private val buffer = ByteBuffer.allocateDirect(4096 * channels * 2).order(ByteOrder.nativeOrder())
        override fun read(): ByteBuffer? {
            if (framesRead >= total) return null
            buffer.clear()
            val n = minOf(4096L, total - framesRead).toInt()
            for (i in 0 until n) {
                val v = (amplitude * sin(2 * PI * hz * (framesRead + i) / sampleRate) * 32767).toInt().toShort()
                repeat(channels) { buffer.putShort(v) }
            }
            framesRead += n
            buffer.flip()
            return buffer
        }
    }

    private class Capture : PcmSink {
        val left = ArrayList<Float>()
        val right = ArrayList<Float>()
        override fun write(samples: ShortArray, frames: Int) {
            for (i in 0 until frames) {
                left += samples[i * 2] / 32768f
                right += samples[i * 2 + 1] / 32768f
            }
        }
        fun rms(from: Int, to: Int): Double = sqrt((from until to).sumOf { (left[it] * left[it]).toDouble() } / (to - from))
    }

    private fun plan(effects: EffectSettings = EffectSettings(enabled = false), lengthUs: Long = 2_500_000L, normalize: Boolean = false, lufs: Float = Float.NaN, original: Float = 0f) =
        ReelAudioPlan("song", lufs, normalize, -14f, effects, lengthUs, original)

    @Test
    fun render_normal_exactFrameCount_rampsAndSameLevel() {
        val music = Tone(44_100, 2, 10.0)
        val out = Capture()
        val written = ReelAudioRenderer().render(music, null, plan(), out)
        assertEquals(120_000L, written) // 2.5 s × 48 000
        assertEquals(120_000, out.left.size)
        assertEquals(0f, out.left.first(), 1e-4f) // fades in from silence
        assertEquals(0f, out.left.last(), 1e-3f) // and out to silence
        // Normal = only resampled to 48 kHz: the level is unchanged (0.25 sine → RMS 0.177).
        assertEquals(0.25 / sqrt(2.0), out.rms(10_000, 110_000), 0.005)
        // Normal reads (about) as much song as it plays.
        assertEquals(2.5, music.framesRead / 44_100.0, 0.15)
    }

    @Test
    fun render_slowedAndNightcore_useTheRightAmountOfSong() {
        val slowed = Tone(48_000, 2, 10.0)
        ReelAudioRenderer().render(slowed, null, plan(EffectSettings(enabled = true), lengthUs = 4_000_000L), Capture())
        // 4 s of reel at 0.85× needs 3.4 s of song (plus the pieces read ahead).
        assertEquals(3.4, slowed.framesRead / 48_000.0, 0.12)

        val fast = Tone(48_000, 2, 10.0)
        val out = Capture()
        val n = ReelAudioRenderer().render(fast, null, plan(EffectSettings(enabled = true).withPreset(EffectPreset.Nightcore), lengthUs = 4_000_000L), out)
        assertEquals(192_000L, n)
        assertEquals(5.0, fast.framesRead / 48_000.0, 0.12)
    }

    @Test
    fun render_slowed_lowersThePitchByTheSpeed() {
        // A 1 kHz tone slowed to 0.85 must come out at 850 Hz (vinyl: speed = pitch).
        val music = Tone(48_000, 1, 6.0, hz = 1000.0)
        val out = Capture()
        val effects = EffectSettings(enabled = true).withSliders(reverb = 0f) // just the speed change, no echo
        ReelAudioRenderer().render(music, null, plan(effects, lengthUs = 3_000_000L), out)
        var crossings = 0
        for (i in 48_001 until 144_000) if (out.left[i - 1] < 0f && out.left[i] >= 0f) crossings++
        assertEquals(850.0, crossings / 2.0, 6.0)
    }

    @Test
    fun render_monoSource_comesOutStereo_effectsKeepTheLength() {
        for (preset in listOf(EffectPreset.SlowedReverb, EffectPreset.DeepBass, EffectPreset.EightD)) {
            val out = Capture()
            val n = ReelAudioRenderer().render(Tone(44_100, 1, 8.0), null, plan(EffectSettings(enabled = true).withPreset(preset), lengthUs = 1_234_567L, normalize = true, lufs = -9f), out)
            assertEquals("$preset", ReelTiming.outputFrames(1_234_567L), n)
            assertEquals(out.left.size, out.right.size)
            assertTrue("$preset never clips", out.left.all { abs(it) <= 0.95f } && out.right.all { abs(it) <= 0.95f })
        }
    }

    @Test
    fun render_normalise_appliesTheSongsGainFromTheFirstSample() {
        // Song measured at −9 LUFS, target −14 → 5 dB quieter from the very start.
        val plain = Capture()
        ReelAudioRenderer().render(Tone(48_000, 2, 5.0), null, plan(), plain)
        val normalised = Capture()
        ReelAudioRenderer().render(Tone(48_000, 2, 5.0), null, plan(normalize = true, lufs = -9f), normalised)
        val db = 20 * log10(normalised.rms(2_000, 20_000) / plain.rms(2_000, 20_000))
        assertEquals(-5.0, db, 0.2)
        assertEquals(plain.left.size, normalised.left.size)
    }

    @Test
    fun render_originalSound_isMixedUnderTheMusic() {
        val silence = Tone(48_000, 2, 5.0, amplitude = 0f)
        val video = Tone(44_100, 1, 5.0, amplitude = 0.4f)
        val out = Capture()
        ReelAudioRenderer().render(silence, video, plan(lengthUs = 2_000_000L, original = 0.5f), out)
        // 0.4 tone at half volume = 0.2 peak → RMS 0.141.
        assertEquals(0.2 / sqrt(2.0), out.rms(5_000, 90_000), 0.005)
        assertEquals(out.left[50_000], out.right[50_000], 1e-6f) // mono video sound → both sides
    }

    @Test
    fun render_musicShorterThanTheReel_isPaddedWithSilence_stillExact() {
        val out = Capture()
        val n = ReelAudioRenderer().render(Tone(48_000, 2, 1.0), null, plan(lengthUs = 2_000_000L), out)
        assertEquals(96_000L, n)
        assertEquals(0.0, out.rms(60_000, 90_000), 1e-6)
    }

    @Test
    fun retryAfterAnEncoderFailure_namesALowerSetting() {
        val m = ReelMedia("x", ReelMediaKind.Video, 3840, 2160, 0, 30f, 10_000_000L, true, com.aura.music.domain.reel.HdrKind.None, "video/avc", 1L)
        val p = com.aura.music.domain.reel.ReelPlan(
            m, 0L, 10_000_000L, com.aura.music.domain.model.Song("s", "t", "a", 60_000L), 0L, 10_000_000L,
            EffectSettings(enabled = false), true, false, 0f, ReelAspect.Story, com.aura.music.domain.reel.ReelFit.Fill, CropOffset(),
            ReelResolution.P2160, ReelCodec.Hevc, false,
        )
        val r = com.aura.music.data.reel.ReelExporter
        // Hardware first: same size, H.264, the backup encoder.
        assertEquals(com.aura.music.data.reel.RetrySetup(ReelResolution.P2160, ReelCodec.H264, EncoderChoice.Software, 1), r.retryAfter(p, EncoderChoice.Preferred, 0, firstIsHardware = true))
        // Only a software encoder: straight to one size lower.
        assertEquals(com.aura.music.data.reel.RetrySetup(ReelResolution.P1440, ReelCodec.H264, EncoderChoice.Preferred, 1), r.retryAfter(p, EncoderChoice.Preferred, 0, firstIsHardware = false))
        assertEquals(ReelResolution.P1080, r.retryAfter(p.copy(resolution = ReelResolution.P1440), EncoderChoice.Software, 1, firstIsHardware = true)!!.resolution)
        // Nothing below 720p.
        assertEquals(null, r.retryAfter(p.copy(resolution = ReelResolution.P720), EncoderChoice.Software, 2, firstIsHardware = true))
    }

    @Test
    fun waveform_showsTheSongsShape_evenWhenItIsLoudThroughout() {
        // A loud master: verse at -12 dB, chorus at -6 dB, a silent gap. Peaks would all be near 1.
        val levels = listOf(-12.0, -12.0, -6.0, -6.0, -200.0, -12.0)
        val energy = DoubleArray(levels.size) { Math.pow(10.0, levels[it] / 10.0) * 100 }
        val counts = LongArray(levels.size) { 100 }
        val w = SongAnalyzer.waveformFrom(energy, counts)
        assertEquals(1f, w[2], 1e-4f)                // loudest part reaches the top
        assertTrue(w[0] < w[2] - 0.3f)               // the verse is clearly lower
        assertEquals(0.03f, w[4], 1e-6f)             // silence is a thin line
        assertTrue(w.all { it in 0f..1f })
        // All silent / empty: thin lines, no crash.
        assertTrue(SongAnalyzer.waveformFrom(DoubleArray(4), LongArray(4)).all { it == 0.03f })
    }
}
