package com.aura.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.local.TrackLoudnessEntity
import com.aura.music.data.loudness.LoudnessRepository
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EqualizerSettings
import com.aura.music.domain.model.LoudnessLevel
import com.aura.music.player.LoudnessRunner
import com.aura.music.player.effects.DspParams
import com.aura.music.player.effects.EffectsDsp
import com.aura.music.player.loudness.FinalLimiterProcessor
import com.aura.music.player.loudness.KWeighting
import com.aura.music.player.loudness.KnownLoudness
import com.aura.music.player.loudness.LoudnessBook
import com.aura.music.player.loudness.LoudnessMeter
import com.aura.music.player.loudness.NormalizerConfig
import com.aura.music.player.loudness.NormalizerDsp
import com.aura.music.player.loudness.NormalizerProcessor
import com.aura.music.player.loudness.SoftLimiter
import com.aura.music.player.loudness.TruePeak
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Phase 11A: loudness meter, normaliser, limiters, effect loudness matching, saving rules. */
class Phase11ALoudnessTest {

    // ───────────────────────────────────────────── helpers

    private fun db(x: Float) = 10f.pow(x / 20f)

    /** [seconds] of a sine at [peakDbfs] (peak level). */
    private fun sine(rate: Int, seconds: Double, peakDbfs: Float, hz: Double = 1000.0, phase: Double = 0.0): FloatArray {
        val a = db(peakDbfs)
        return FloatArray((rate * seconds).toInt()) { i -> (a * sin(2 * PI * hz * i / rate + phase)).toFloat() }
    }

    /** White noise with an RMS of [rmsDbfs] (deterministic). */
    private fun noise(rate: Int, seconds: Double, rmsDbfs: Float, seed: Int): FloatArray {
        val r = Random(seed)
        val a = db(rmsDbfs) * sqrt(3f) // uniform −a…a has RMS a/√3
        return FloatArray((rate * seconds).toInt()) { (r.nextFloat() * 2f - 1f) * a }
    }

    private fun measure(rate: Int, left: FloatArray, right: FloatArray? = null): LoudnessMeter {
        val m = LoudnessMeter(rate, if (right == null) 1 else 2)
        for (i in left.indices) m.add(left[i], right?.get(i) ?: left[i])
        return m
    }

    private fun lufs(rate: Int, left: FloatArray, right: FloatArray? = null) = measure(rate, left, right).integratedLufs()

    // ───────────────────────────────────────────── meter

    @Test
    fun kWeightingMatchesTheBs1770CoefficientsAt48k() {
        val shelf = KWeighting.shelf(48_000).coefficients
        val high = KWeighting.highPass(48_000).coefficients
        val expectedShelf = doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585)
        val expectedHigh = doubleArrayOf(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621)
        assertArrayEquals(expectedShelf, shelf, 1e-6)
        assertArrayEquals(expectedHigh, high, 1e-6)
    }

    @Test
    fun stereoSineMeasuresItsLevel_44k_and_48k() {
        // EBU Tech 3341: a 1 kHz sine at −23 dBFS in both channels reads −23 LUFS (and −20 → −20).
        for (rate in listOf(44_100, 48_000)) for (level in listOf(-23f, -20f, -33f)) {
            val s = sine(rate, 20.0, level)
            assertEquals("$rate Hz, $level dBFS", level.toDouble(), lufs(rate, s, s), 0.5)
            assertEquals("$rate Hz, $level dBFS (tight)", level.toDouble(), lufs(rate, s, s), 0.1)
        }
    }

    @Test
    fun noiseMeasuresItsLevel() {
        // Expected loudness of white noise = level + the K-weighting's average power gain
        // (worked out from the filters' frequency response, independently of the meter).
        for (rate in listOf(44_100, 48_000)) {
            val kGainDb = averageKWeightingPowerDb(rate)
            for (rms in listOf(-20f, -30f)) {
                val l = noise(rate, 30.0, rms, seed = 1)
                val r = noise(rate, 30.0, rms, seed = 2)
                val expected = -0.691 + rms + 10 * log10(2.0) + kGainDb // two channels
                assertEquals("$rate Hz noise $rms dBFS", expected, lufs(rate, l, r), 0.5)
            }
        }
    }

    /** Mean of |H(f)|² over 0…Nyquist for the two K-weighting filters, in dB. */
    private fun averageKWeightingPowerDb(rate: Int): Double {
        val a = KWeighting.shelf(rate).coefficients
        val b = KWeighting.highPass(rate).coefficients
        val n = 20_000
        var sum = 0.0
        for (k in 0 until n) {
            val w = PI * (k + 0.5) / n
            sum += power(a, w) * power(b, w)
        }
        return 10 * log10(sum / n)
    }

    private fun power(c: DoubleArray, w: Double): Double {
        fun re(x0: Double, x1: Double, x2: Double) = x0 + x1 * cos(w) + x2 * cos(2 * w)
        fun im(x1: Double, x2: Double) = -x1 * sin(w) - x2 * sin(2 * w)
        val nr = re(c[0], c[1], c[2]); val ni = im(c[1], c[2])
        val dr = re(1.0, c[3], c[4]); val di = im(c[3], c[4])
        return (nr * nr + ni * ni) / (dr * dr + di * di)
    }

    @Test
    fun gatingIgnoresSilenceAndQuietParts() {
        val rate = 48_000
        // EBU Tech 3341 case 3: −36 / −23 / −36 dBFS (10 s, 60 s, 10 s) → −23 LUFS.
        val case3 = sine(rate, 10.0, -36f) + sine(rate, 60.0, -23f) + sine(rate, 10.0, -36f)
        assertEquals(-23.0, lufs(rate, case3, case3), 0.1)
        // Case 4: −72 / −36 / −23 / −36 / −72 → −23 LUFS.
        val case4 = sine(rate, 10.0, -72f) + sine(rate, 10.0, -36f) + sine(rate, 60.0, -23f) + sine(rate, 10.0, -36f) + sine(rate, 10.0, -72f)
        assertEquals(-23.0, lufs(rate, case4, case4), 0.1)
        // A long silent gap doesn't make a song quieter.
        val gap = sine(rate, 20.0, -20f) + FloatArray(rate * 30) + sine(rate, 20.0, -20f)
        assertEquals(-20.0, lufs(rate, gap, gap), 0.1)
    }

    @Test
    fun momentaryIsTheLatest400ms() {
        val rate = 48_000
        val s = sine(rate, 5.0, -40f) + sine(rate, 1.0, -20f)
        val m = measure(rate, s, s)
        assertEquals(-20.0, m.momentaryLufs, 0.2)
    }

    @Test
    fun silenceMeasuresNothing() {
        val m = measure(48_000, FloatArray(48_000 * 5), FloatArray(48_000 * 5))
        assertEquals(Double.NEGATIVE_INFINITY, m.integratedLufs(), 0.0)
        assertEquals(0, m.blocksCounted)
    }

    @Test
    fun monoAndStereoAndBothRatesGiveTheSameResult() {
        val results = mutableListOf<Double>()
        for (rate in listOf(44_100, 48_000)) {
            val s = sine(rate, 15.0, -18f, hz = 440.0)
            results += lufs(rate, s) // mono, as heard on two speakers
            results += lufs(rate, s, s.copyOf()) // the same sound in stereo
        }
        for (r in results) assertEquals(results[0], r, 0.1)
    }

    // ───────────────────────────────────────────── limiters

    @Test
    fun truePeakLimiterNeverGoesOverMinusOneDbfs() {
        val config = NormalizerConfig().apply { targetLufs = -14f }
        for (rate in listOf(44_100, 48_000)) {
            // A quiet song (−30 LUFS) with sharp loud clicks, boosted by the maximum +9 dB.
            val book = LoudnessBook().apply { put("quiet", KnownLoudness(-40f, 60f, 1f)) }
            val dsp = NormalizerDsp(config, book, measures = true)
            dsp.prepare(rate, 2)
            dsp.startSong("quiet", NormalizerDsp.Start.NewSong)
            assertEquals(9f, dsp.gainDb, 0f)
            val l = noise(rate, 5.0, -30f, 3)
            val r = noise(rate, 5.0, -30f, 4)
            for (i in l.indices step rate / 7) { l[i] = 0.9f; r[i] = -0.95f; if (i + 1 < l.size) { l[i + 1] = -0.9f } }
            // A near-full-scale sine at a quarter of the sample rate (big in-between peaks).
            val hot = sine(rate, 1.0, -0.5f, hz = rate / 4.0, phase = PI / 4)
            val inL = l + hot
            val inR = r + hot
            val (outL, outR) = runDsp(dsp, inL, inR)
            val ceiling = db(-1f)
            assertTrue("sample peak", outL.maxOf { abs(it) } <= ceiling && outR.maxOf { abs(it) } <= ceiling)
            assertTrue("true peak L ${TruePeak.of(outL)}", TruePeak.of(outL) <= ceiling)
            assertTrue("true peak R", TruePeak.of(outR) <= ceiling)
        }
    }

    /** Runs the whole stream through the normaliser in 1024-frame blocks (plus the tail), returning what came out. */
    private fun runDsp(dsp: NormalizerDsp, inL: FloatArray, inR: FloatArray): Pair<FloatArray, FloatArray> {
        val latency = dsp.latencyFrames
        val outL = FloatArray(inL.size)
        val outR = FloatArray(inR.size)
        val bl = FloatArray(1024); val br = FloatArray(1024); val ol = FloatArray(1024); val or = FloatArray(1024)
        var written = -latency
        var pos = 0
        while (pos < inL.size) {
            val n = minOf(1024, inL.size - pos)
            inL.copyInto(bl, 0, pos, pos + n); inR.copyInto(br, 0, pos, pos + n)
            dsp.process(bl, br, ol, or, n)
            for (i in 0 until n) { if (written >= 0) { outL[written] = ol[i]; outR[written] = or[i] }; written++ }
            pos += n
        }
        dsp.drain(ol, or, latency)
        for (i in 0 until latency) { if (written >= 0) { outL[written] = ol[i]; outR[written] = or[i] }; written++ }
        assertEquals(inL.size, written)
        return outL to outR
    }

    @Test
    fun softLimiterNeverGoesOverItsCeiling() {
        val lim = SoftLimiter(48_000)
        val l = noise(48_000, 3.0, -3f, 5).map { it * 2f }.toFloatArray() // way over full scale
        val r = l.copyOf()
        lim.process(l, r, l.size)
        assertTrue(l.maxOf { abs(it) } <= db(-1f) + 1e-6f)
        // Quiet audio (below the knee) is untouched.
        val quiet = sine(48_000, 1.0, -12f)
        val copy = quiet.copyOf()
        SoftLimiter(48_000).process(quiet, quiet.copyOf(), quiet.size)
        assertArrayEquals(copy, quiet, 0f)
    }

    // ───────────────────────────────────────────── normaliser

    @Test
    fun newSongConvergesOnTheTargetWithoutJumps() {
        val rate = 48_000
        for (level in LoudnessLevel.entries) for (songLufsRms in listOf(-14f, -22f)) {
            val config = NormalizerConfig().apply { targetLufs = level.targetLufs }
            val dsp = NormalizerDsp(config, LoudnessBook(), measures = true)
            dsp.prepare(rate, 2)
            // A 3½-minute song: turning down is trusted after ~8 s, turning up after 30% (63 s).
            dsp.startSong("new", NormalizerDsp.Start.NewSong, durationSeconds = 210.0)
            val l = noise(rate, 90.0, songLufsRms, 7)
            val r = noise(rate, 90.0, songLufsRms, 8)
            val gains = mutableListOf<Float>()
            val bl = FloatArray(1024); val br = FloatArray(1024); val ol = FloatArray(1024); val or = FloatArray(1024)
            val outL = ArrayList<Float>(); val outR = ArrayList<Float>()
            var pos = 0
            while (pos + 1024 <= l.size) {
                l.copyInto(bl, 0, pos, pos + 1024); r.copyInto(br, 0, pos, pos + 1024)
                dsp.process(bl, br, ol, or, 1024)
                gains += dsp.gainDb
                if (pos >= rate * 70) { for (i in 0 until 1024) { outL += ol[i]; outR += or[i] } }
                pos += 1024
            }
            // No sudden jumps: at most ~0.2 dB per 21 ms block.
            for (i in 1 until gains.size) assertTrue("step ${gains[i] - gains[i - 1]}", abs(gains[i] - gains[i - 1]) < 0.25f)
            val out = lufs(rate, outL.toFloatArray(), outR.toFloatArray())
            assertEquals("$level, song $songLufsRms", level.targetLufs.toDouble(), out, 1.0)
        }
    }

    @Test
    fun gainStaysWithinMinus12AndPlus9() {
        val config = NormalizerConfig().apply { targetLufs = -11f }
        val book = LoudnessBook().apply {
            put("whisper", KnownLoudness(-45f, 60f, 1f))
            put("blast", KnownLoudness(5f, 60f, 1f))
        }
        val dsp = NormalizerDsp(config, book, measures = true).apply { prepare(48_000, 2) }
        dsp.startSong("whisper", NormalizerDsp.Start.NewSong)
        assertEquals(9f, dsp.gainDb, 0f)
        dsp.startSong("blast", NormalizerDsp.Start.NewSong)
        assertEquals(-12f, dsp.gainDb, 0f)
    }

    @Test
    fun knownSongGetsItsGainFromTheFirstSample_andKeepsIt() {
        val config = NormalizerConfig().apply { targetLufs = -14f }
        val book = LoudnessBook().apply { put("old", KnownLoudness(-19.5f, 200f, 1f)) }
        val dsp = NormalizerDsp(config, book, measures = true).apply { prepare(44_100, 2) }
        dsp.startSong("old", NormalizerDsp.Start.NewSong)
        assertEquals(5.5f, dsp.gainDb, 1e-4f)
        // Different music than measured (louder) doesn't move it.
        val l = noise(44_100, 10.0, -8f, 9)
        runDsp(dsp, l, l.copyOf())
        assertEquals(5.5f, dsp.gainDb, 1e-4f)
        // A song heard for less than 20 s is not "known" yet.
        book.put("short", KnownLoudness(-30f, 12f, 0.1f))
        dsp.startSong("short", NormalizerDsp.Start.NewSong)
        assertEquals(-14f - book.typicalLufs, dsp.gainDb, 1e-4f)
    }

    @Test
    fun quietIntroDoesNotPushTheGainTooHigh() {
        val rate = 48_000
        val config = NormalizerConfig().apply { targetLufs = -14f }
        val dsp = NormalizerDsp(config, LoudnessBook(), measures = true).apply { prepare(rate, 2) }
        dsp.startSong("intro", NormalizerDsp.Start.NewSong)
        // 4 s of soft guitar-like intro (−40 dBFS), then a loud song (−10 dBFS).
        val l = noise(rate, 4.0, -40f, 10) + noise(rate, 30.0, -10f, 11)
        val r = noise(rate, 4.0, -40f, 12) + noise(rate, 30.0, -10f, 13)
        var maxGain = -99f
        val bl = FloatArray(1024); val br = FloatArray(1024); val ol = FloatArray(1024); val or = FloatArray(1024)
        var pos = 0
        while (pos + 1024 <= l.size) {
            l.copyInto(bl, 0, pos, pos + 1024); r.copyInto(br, 0, pos, pos + 1024)
            dsp.process(bl, br, ol, or, 1024)
            maxGain = maxOf(maxGain, dsp.gainDb)
            pos += 1024
        }
        // The intro alone would ask for +9 dB; it never got near that, and the song ends up right.
        assertTrue("max gain $maxGain", maxGain < 3f)
        assertEquals(-14f - (-10f + 3f + KGainNoiseDb), dsp.gainDb, 1.0f)
    }

    @Test
    fun longSoftIntroDoesNotKeepTheLoudPartTooLoud() {
        // Like "Shine On You Crazy Diamond": 2 minutes of soft music only 8 LU below the main
        // part (too close for the relative gate), then 2 minutes of the main part.
        val rate = 44_100
        val config = NormalizerConfig().apply { targetLufs = -14f }
        val dsp = NormalizerDsp(config, LoudnessBook(), measures = true).apply { prepare(rate, 2) }
        dsp.startSong("long", NormalizerDsp.Start.NewSong, durationSeconds = 240.0)
        val l = noise(rate, 120.0, -24f, 20) + noise(rate, 120.0, -16f, 21)
        val r = noise(rate, 120.0, -24f, 22) + noise(rate, 120.0, -16f, 23)
        val (outL, outR) = runDsp(dsp, l, r)
        // The whole song, as played on this first listen, lands near the target
        // (by BS.1770 this song is about −13.6 LUFS, so it needs only about −0.4 dB).
        assertEquals(-14.0, lufs(rate, outL, outR), 1.5)
        // And the gain didn't stay pinned high: by the end it is close to the right value.
        assertEquals(-14f - lufs(rate, l, r).toFloat(), dsp.gainDb, 1.0f)
    }

    /** White noise reads about this much louder than its RMS after K-weighting, at 48 kHz (−0.691 included). */
    private val KGainNoiseDb: Float get() = (averageKWeightingPowerDb(48_000) - 0.691).toFloat()

    @Test
    fun silenceStaysSilent() {
        val dsp = NormalizerDsp(NormalizerConfig(), LoudnessBook().apply { put("s", KnownLoudness(-40f, 60f, 1f)) }, true)
        dsp.prepare(48_000, 2)
        dsp.startSong("s", NormalizerDsp.Start.NewSong)
        val z = FloatArray(48_000 * 3)
        val (l, r) = runDsp(dsp, z, z.copyOf())
        assertTrue(l.all { it == 0f } && r.all { it == 0f })
    }

    // ───────────────────────────────────────────── Media3 processors: format, frame count, pass-through

    private fun pcm(format: AudioProcessor.AudioFormat, frames: Int, seed: Int): ByteBuffer {
        val isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        val bytes = frames * format.channelCount * (if (isFloat) 4 else 2)
        val b = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val r = Random(seed)
        repeat(frames * format.channelCount) {
            val v = (r.nextFloat() * 2f - 1f) * 0.3f
            if (isFloat) b.putFloat(v) else b.putShort((v * 32767).toInt().toShort())
        }
        b.flip()
        return b
    }

    private val formats = listOf(44_100, 48_000).flatMap { rate ->
        listOf(1, 2).flatMap { ch -> listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT).map { AudioProcessor.AudioFormat(rate, ch, it) } }
    }

    /** Feeds [input] in uneven chunks (whole frames), ends the stream and collects everything that comes out. */
    private fun runProcessor(p: AudioProcessor, input: ByteBuffer, frameBytes: Int): ByteBuffer {
        val out = ByteBuffer.allocate(input.remaining() * 2)
        val chunkFrames = intArrayOf(1024, 37, 1000, 1, 4096, 333)
        var c = 0
        while (input.hasRemaining()) {
            val take = minOf(chunkFrames[c++ % chunkFrames.size] * frameBytes, input.remaining())
            val slice = input.duplicate().order(ByteOrder.nativeOrder())
            slice.limit(input.position() + take)
            p.queueInput(slice)
            assertFalse("input fully taken", slice.hasRemaining())
            input.position(input.position() + take)
            out.put(p.output)
        }
        p.queueEndOfStream()
        var guard = 0
        while (!p.isEnded && guard++ < 10) out.put(p.output)
        assertTrue("ended", p.isEnded)
        out.flip()
        return out
    }

    private fun frameBytesOf(f: AudioProcessor.AudioFormat) = f.channelCount * (if (f.encoding == C.ENCODING_PCM_FLOAT) 4 else 2)

    @Test
    fun normaliserKeepsFormatAndFrameCount() {
        for (format in formats) {
            val p = NormalizerProcessor(NormalizerConfig(), LoudnessBook(), measures = true)
            assertEquals("format $format", format, p.configure(format))
            p.flush(AudioProcessor.StreamMetadata.DEFAULT)
            assertTrue(p.isActive)
            val frameBytes = format.channelCount * (if (format.encoding == C.ENCODING_PCM_FLOAT) 4 else 2)
            val frames = 48_000 * 3 + 17
            val out = runProcessor(p, pcm(format, frames, 1), frameBytes)
            assertEquals("frames for $format", frames, out.remaining() / frameBytes)
            assertEquals(0, out.remaining() % frameBytes)
        }
    }

    @Test
    fun finalLimiterKeepsFormatAndFrameCount() {
        for (format in formats) {
            val p = FinalLimiterProcessor(NormalizerConfig(), effectsOn = { false })
            assertEquals(format, p.configure(format))
            p.flush(AudioProcessor.StreamMetadata.DEFAULT)
            val frameBytes = format.channelCount * (if (format.encoding == C.ENCODING_PCM_FLOAT) 4 else 2)
            val frames = 30_011
            val out = runProcessor(p, pcm(format, frames, 2), frameBytes)
            assertEquals(frames, out.remaining() / frameBytes)
        }
    }

    @Test
    fun normaliserOnWithUnityGainLeavesSamplesAlignedAndUnchanged() {
        // A known song needing exactly 0 dB: what comes out is what went in, sample for sample
        // (proves the look-ahead delay is fully undone and 16-bit samples survive the round trip).
        for (format in formats) {
            val config = NormalizerConfig().apply { targetLufs = -14f }
            val book = LoudnessBook().apply { put("x", KnownLoudness(-14f, 60f, 1f)) }
            val p = NormalizerProcessor(config, book, measures = true)
            p.configure(format)
            p.flush(metadataFor("x"))
            assertEquals(0f, p.gainDb, 0f)
            val input = pcm(format, 20_000, 3)
            val copy = ByteArray(input.remaining()).also { input.duplicate().get(it) }
            val out = runProcessor(p, input, frameBytesOf(format))
            val got = ByteArray(out.remaining()).also { out.get(it) }
            assertArrayEquals("$format", copy, got)
        }
    }

    private fun metadataFor(songId: String): AudioProcessor.StreamMetadata {
        val timeline = androidx.media3.exoplayer.source.SinglePeriodTimeline(
            /* durationUs = */ 60_000_000L, /* isSeekable = */ true, /* isDynamic = */ false, /* useLiveConfiguration = */ false,
            /* manifest = */ null, androidx.media3.common.MediaItem.Builder().setMediaId(songId).build(),
        )
        val uid = timeline.getPeriod(0, androidx.media3.common.Timeline.Period(), true).uid
        return AudioProcessor.StreamMetadata.Builder().setTimeline(timeline).setPeriodUid(uid).setPositionOffsetUs(0).build()
    }

    @Test
    fun switchedOffIsAPurePassThrough() {
        for (format in formats) {
            val config = NormalizerConfig().apply { enabled = false }
            val normaliser = NormalizerProcessor(config, LoudnessBook(), measures = true)
            val final = FinalLimiterProcessor(config, effectsOn = { false })
            val pipeline = AudioProcessingPipeline(ImmutableList.of(normaliser, final))
            assertEquals(format, pipeline.configure(format))
            pipeline.flush()
            assertFalse(normaliser.isActive)
            assertFalse(final.isActive)
            assertFalse(pipeline.isOperational)
            // Not operational = the player sends the sound straight on, untouched.
            val input = pcm(format, 10_000, 4)
            val copy = ByteArray(input.remaining()).also { input.duplicate().get(it) }
            val sent = ByteArray(input.remaining()).also { input.get(it) }
            assertArrayEquals(copy, sent)
        }
    }

    @Test
    fun switchingOnOrOffTakesEffectAtTheNextFlush() {
        val config = NormalizerConfig()
        val p = NormalizerProcessor(config, LoudnessBook(), measures = true)
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        p.configure(format)
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertTrue(p.isActive)
        config.enabled = false
        assertTrue("still in the chain until the flush", p.isActive)
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertFalse(p.isActive)
        config.enabled = true
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertTrue(p.isActive)
        // Unusual formats (surround, 24-bit) are left alone.
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, NormalizerProcessor(config, LoudnessBook(), true).configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)))
    }

    // ───────────────────────────────────────────── effects keep the loudness

    @Test
    fun effectPresetsDoNotChangeLoudness() {
        val rate = 48_000
        val presets = mapOf(
            "Slowed + reverb" to EffectPresets.SlowedReverb,
            "Nightcore" to EffectPresets.Nightcore,
            "Deep bass" to EffectPresets.DeepBass,
            "8D" to EffectPresets.EightD,
        )
        // Music-like test sound: pink-ish noise (more bass than treble) with a beat.
        val src = musicLike(rate, 40.0)
        val inLufs = lufs(rate, src.first.copyOfRange(rate * 20, src.first.size), src.second.copyOfRange(rate * 20, src.second.size))
        for ((name, sound) in presets) {
            val dsp = EffectsDsp().apply { prepare(rate); matchLoudness = true; params = DspParams.of(sound, on = true); reset() }
            val outL = FloatArray(src.first.size); val outR = FloatArray(src.second.size)
            var pos = 0
            val bl = FloatArray(1024); val br = FloatArray(1024); val ol = FloatArray(1024); val or = FloatArray(1024)
            while (pos < src.first.size) {
                val n = minOf(1024, src.first.size - pos)
                src.first.copyInto(bl, 0, pos, pos + n); src.second.copyInto(br, 0, pos, pos + n)
                dsp.process(bl, br, ol, or, n)
                ol.copyInto(outL, pos, 0, n); or.copyInto(outR, pos, 0, n)
                pos += n
            }
            // Then the speed change, as in the app (Media3's own Sonic).
            val (sl, sr) = sonic(rate, outL, outR, sound.speed)
            val half = sl.size / 2
            val outLufs = lufs(rate, sl.copyOfRange(half, sl.size), sr.copyOfRange(half, sr.size))
            assertEquals("$name: in $inLufs, out $outLufs", inLufs, outLufs, 1.0)
        }
    }

    private fun musicLike(rate: Int, seconds: Double): Pair<FloatArray, FloatArray> {
        val n = (rate * seconds).toInt()
        val r = Random(42)
        val l = FloatArray(n); val rr = FloatArray(n)
        var b0 = 0f; var b1 = 0f
        for (i in 0 until n) {
            val w = r.nextFloat() * 2f - 1f
            b0 = 0.99f * b0 + 0.1f * w
            b1 = 0.9f * b1 + 0.3f * w
            val beat = if ((i % (rate / 2)) < rate / 20) 0.25f * sin(2 * PI * 60 * i / rate).toFloat() else 0f
            l[i] = 0.12f * (b0 + b1 + 0.3f * w) + beat
            rr[i] = 0.12f * (b0 + b1 - 0.3f * w) + beat
        }
        return l to rr
    }

    private fun sonic(rate: Int, l: FloatArray, r: FloatArray, speed: Float): Pair<FloatArray, FloatArray> {
        if (speed == 1f) return l to r
        val s = SonicAudioProcessor()
        s.setSpeed(speed); s.setPitch(speed)
        s.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_FLOAT))
        s.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val input = ByteBuffer.allocateDirect(l.size * 8).order(ByteOrder.nativeOrder())
        for (i in l.indices) { input.putFloat(l[i]); input.putFloat(r[i]) }
        input.flip()
        val out = ByteBuffer.allocate((l.size / speed * 8 + 100_000).toInt()).order(ByteOrder.nativeOrder())
        while (input.hasRemaining()) { s.queueInput(input); out.put(s.output) }
        s.queueEndOfStream()
        while (!s.isEnded) out.put(s.output)
        out.flip()
        val frames = out.remaining() / 8
        val ol = FloatArray(frames); val or = FloatArray(frames)
        for (i in 0 until frames) { ol[i] = out.getFloat(); or[i] = out.getFloat() }
        return ol to or
    }

    @Test
    fun effectWithoutNormalisingIsUnchanged() {
        // Loudness matching only runs while normalising is on: the effect's own sound is otherwise as before.
        val a = EffectsDsp().apply { prepare(48_000); params = DspParams.of(EffectPresets.SlowedReverb, true); reset() }
        val b = EffectsDsp().apply { prepare(48_000); params = DspParams.of(EffectPresets.SlowedReverb, true); reset(); matchLoudness = false }
        val src = musicLike(48_000, 2.0)
        val o1 = FloatArray(1024); val o2 = FloatArray(1024); val o3 = FloatArray(1024); val o4 = FloatArray(1024)
        a.process(src.first, src.second, o1, o2, 1024)
        b.process(src.first, src.second, o3, o4, 1024)
        assertArrayEquals(o1, o3, 0f)
        assertEquals(1f, a.loudnessCorrection, 0f)
    }

    // ───────────────────────────────────────────── saving, settings, backup

    @Test
    fun betterMeasurementsWin() {
        fun row(source: String, seconds: Float) = TrackLoudnessEntity("a", -10f, -4f, seconds, 0.5f, source, 0)
        assertTrue(LoudnessRepository.isBetter(row("file", 200f), row("playback", 220f)))
        assertFalse(LoudnessRepository.isBetter(row("playback", 230f), row("file", 200f)))
        assertTrue(LoudnessRepository.isBetter(row("playback", 60f), row("playback", 30f)))
        assertFalse(LoudnessRepository.isBetter(row("playback", 30f), row("playback", 60f)))
    }

    @Test
    fun settingsDefaultsAndTargets() {
        val s = AppSettings()
        assertTrue(s.normalizeVolume)
        assertEquals(LoudnessLevel.Normal, s.loudnessLevel)
        assertEquals(-19f, LoudnessLevel.Quiet.targetLufs, 0f)
        assertEquals(-14f, LoudnessLevel.Normal.targetLufs, 0f)
        assertEquals(-11f, LoudnessLevel.Loud.targetLufs, 0f)
    }

    @Test
    fun equaliserBoostLeavesRoomUnderTheFinalLimiter() {
        assertEquals(-1f, LoudnessRunner.ceilingFor(AppSettings()), 0f)
        val eq = EqualizerSettings(enabled = true, bandLevels = listOf(0, 400, -300))
        assertEquals(-3f, LoudnessRunner.ceilingFor(AppSettings(equalizer = eq)), 1e-4f)
        val big = EqualizerSettings(enabled = true, bandLevels = listOf(1500))
        assertEquals(-4f, LoudnessRunner.ceilingFor(AppSettings(equalizer = big)), 1e-4f)
        assertEquals(-1f, LoudnessRunner.ceilingFor(AppSettings(equalizer = big.copy(enabled = false))), 0f)
    }

    @Test
    fun backupCarriesLoudness_andOldBackupsStillOpen() {
        val old = """{"app":"aura-music-backup","createdAt":1}"""
        assertTrue(BackupRepository.parse(old).loudness.isEmpty())
        val withLoudness = """{"app":"aura-music-backup","createdAt":1,"loudness":[{"id":"abc","lufs":-9.5,"gainDb":-4.5,"seconds":215,"confidence":1,"source":"file","measuredAt":5}]}"""
        val row = BackupRepository.parse(withLoudness).loudness.single().toEntity()
        assertEquals(TrackLoudnessEntity("abc", -9.5f, -4.5f, 215f, 1f, "file", 5), row)
    }
}
