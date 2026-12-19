package com.aura.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.EffectSound
import com.aura.music.player.effects.DspParams
import com.aura.music.player.effects.EffectsDsp
import com.aura.music.player.effects.SoundEffectsProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class Phase5EffectsTest {

    private val block = 512

    /** Runs [seconds] of sound made by [source] (sample index → left/right) through [dsp]. */
    private fun run(
        dsp: EffectsDsp,
        rate: Int,
        seconds: Float,
        startIndex: Int = 0,
        source: (Int) -> Pair<Float, Float>,
    ): Pair<FloatArray, FloatArray> {
        val total = (seconds * rate).toInt()
        val outL = FloatArray(total)
        val outR = FloatArray(total)
        val inL = FloatArray(block)
        val inR = FloatArray(block)
        val bl = FloatArray(block)
        val br = FloatArray(block)
        var done = 0
        while (done < total) {
            val n = minOf(block, total - done)
            for (i in 0 until n) {
                val (l, r) = source(startIndex + done + i)
                inL[i] = l
                inR[i] = r
            }
            dsp.process(inL, inR, bl, br, n)
            System.arraycopy(bl, 0, outL, done, n)
            System.arraycopy(br, 0, outR, done, n)
            done += n
        }
        return outL to outR
    }

    private fun onDsp(sound: EffectSound = EffectPresets.SlowedReverb, rate: Int = 44_100) = EffectsDsp().apply {
        params = DspParams.of(sound, on = true)
        prepare(rate)
    }

    private fun rms(a: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += a[i].toDouble() * a[i]
        return sqrt(sum / (to - from))
    }

    // ── The three asked-for checks ──────────────────────────────────────────

    @Test
    fun silenceInGivesSilenceOut() {
        for (rate in intArrayOf(44_100, 48_000)) {
            for (sound in listOf(EffectPresets.SlowedReverb, EffectPresets.Nightcore, EffectPresets.DeepBass, EffectPresets.EightD)) {
                val dsp = onDsp(sound, rate)
                val (l, r) = run(dsp, rate, 3f) { 0f to 0f }
                assertTrue("left not silent ($sound @ $rate)", l.all { it == 0f })
                assertTrue("right not silent ($sound @ $rate)", r.all { it == 0f })
            }
        }
    }

    @Test
    fun neverGoesAboveFullScale() {
        // The loudest, nastiest input: full-scale square wave + full-scale noise, with every knob at maximum.
        val extreme = EffectSound(speed = 1f, reverb = 1f, roomSize = 1f, damping = 0f, width = 1f, bassBoostDb = 12f, panDepth = 1f)
        val random = Random(7)
        for (sound in listOf(extreme, EffectPresets.SlowedReverb, EffectPresets.DeepBass)) {
            val dsp = onDsp(sound)
            val (l, r) = run(dsp, 44_100, 4f) { i ->
                val square = if ((i / 50) % 2 == 0) 1f else -1f
                (if (i % 3 == 0) square else random.nextFloat() * 2 - 1) to -square
            }
            val peak = maxOf(l.maxOf { abs(it) }, r.maxOf { abs(it) })
            assertTrue("peak $peak is above full scale", peak <= 1f)
            assertFalse(l.any { it.isNaN() } || r.any { it.isNaN() })
        }
    }

    @Test
    fun reverbTailDecaysToSilence() {
        val rate = 44_100
        for ((sound, seconds) in listOf(EffectPresets.SlowedReverb to 10f, EffectPresets.SlowedReverb.copy(roomSize = 1f, damping = 0f) to 25f)) {
            val dsp = onDsp(sound, rate)
            // Let the 200 ms fade-in finish first, then one loud click, then silence.
            run(dsp, rate, 0.3f) { 0f to 0f }
            val (l, _) = run(dsp, rate, seconds) { i -> (if (i == 0) 1f else 0f) to (if (i == 0) 1f else 0f) }
            val window = rate / 2
            val levels = (0 until (l.size / window)).map { rms(l, it * window, (it + 1) * window) }
            assertTrue("there should be an echo after the click", levels[0] > 1e-4)
            // Each half-second is quieter than an earlier one (allowing a little wobble), and it ends near silent.
            for (i in 2 until levels.size) assertTrue("tail grew at ${i / 2.0}s: ${levels[i]} vs ${levels[i - 2]}", levels[i] <= levels[i - 2] * 1.05 + 1e-12)
            assertTrue("tail still ${levels.last()} after ${seconds}s", levels.last() < levels[0] * 1e-3)
        }
    }

    // ── Click-free switching and pass-through ───────────────────────────────

    @Test
    fun whenOffTheSongPassesThroughUntouched() {
        val dsp = EffectsDsp().apply { prepare(48_000) } // off by default
        val random = Random(3)
        val input = FloatArray(48_000) { random.nextFloat() * 2 - 1 }
        val (l, r) = run(dsp, 48_000, 1f) { i -> input[i] to -input[i] }
        for (i in input.indices) {
            assertEquals(input[i], l[i], 0f)
            assertEquals(-input[i], r[i], 0f)
        }
        assertTrue(dsp.isBypassed)
    }

    @Test
    fun switchingOnAndOffCrossFadesWithoutAJump() {
        val rate = 44_100
        val sine = { i: Int -> (0.5f * sin(2 * PI * 220 * i / rate).toFloat()).let { it to it } }
        val dsp = EffectsDsp().apply { prepare(rate) }
        run(dsp, rate, 0.5f, 0, sine)
        dsp.params = DspParams.of(EffectPresets.SlowedReverb, on = true)
        val (switchingOn, _) = run(dsp, rate, 0.4f, rate / 2, sine)
        val (steadyOn, _) = run(dsp, rate, 1f, rate / 2 + (0.4f * rate).toInt(), sine)
        dsp.params = DspParams.of(EffectPresets.SlowedReverb, on = false)
        val (switchingOff, _) = run(dsp, rate, 0.4f, rate / 2 + (1.4f * rate).toInt(), sine)

        fun maxJump(a: FloatArray) = (1 until a.size).maxOf { abs(a[it] - a[it - 1]) }
        val normal = maxOf(maxJump(steadyOn), 2 * PI.toFloat() * 220 / rate * 0.5f)
        assertTrue("click when switching on: ${maxJump(switchingOn)} vs $normal", maxJump(switchingOn) <= normal * 1.5f)
        assertTrue("click when switching off: ${maxJump(switchingOff)} vs $normal", maxJump(switchingOff) <= normal * 1.5f)

        // The fade really takes ~200 ms: just after switching on it still sounds almost dry,
        // a little later it clearly doesn't.
        val dry = FloatArray(switchingOn.size) { sine(rate / 2 + it).first }
        val earlyDiff = (0 until 200).maxOf { abs(switchingOn[it] - dry[it]) }
        val lateDiff = (8_000 until 9_000).maxOf { abs(switchingOn[it] - dry[it]) }
        assertTrue("faded in too fast: $earlyDiff", earlyDiff < 0.05f)
        assertTrue("never faded in: $lateDiff", lateDiff > 0.05f)
        // After switching off (and the fade) it is back to the untouched song.
        assertTrue(dsp.isBypassed || (switchingOff.size - 100 until switchingOff.size).all { abs(switchingOff[it] - sine(rate / 2 + (1.4f * rate).toInt() + it).first) < 1e-6f })
    }

    @Test
    fun aSeekClearsTheOldEcho() {
        val rate = 44_100
        val dsp = onDsp(rate = rate)
        run(dsp, rate, 1f) { i -> (if (i % 4410 < 2000) 0.8f else -0.8f) to 0.5f } // build up a loud echo
        // Without a seek the echo keeps ringing into the silence…
        val ringing = onDsp(rate = rate)
        run(ringing, rate, 1f) { i -> (if (i % 4410 < 2000) 0.8f else -0.8f) to 0.5f }
        val (keptL, _) = run(ringing, rate, 1f) { 0f to 0f }
        // …but after a seek it is gone within ~50 ms (only filter crumbs a million times quieter remain).
        dsp.clearTail()
        val (l, r) = run(dsp, rate, 1f) { 0f to 0f }
        val window = (0.05f * rate).toInt()
        val before = rms(keptL, window, keptL.size)
        assertTrue("no echo to compare with", before > 1e-3)
        assertTrue("echo still ringing after a seek: ${rms(l, window, l.size)} vs $before", rms(l, window, l.size) < before * 1e-4)
        assertTrue(rms(r, window, r.size) < before * 1e-4)
    }

    // ── The Media3 processor around it ──────────────────────────────────────

    @Test
    fun processorKeepsMono16BitAsMonoOfTheSameLength() {
        val processor = SoundEffectsProcessor()
        processor.setParams(DspParams.of(EffectPresets.SlowedReverb, on = true))
        val format = AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT)
        val out = processor.configure(format)
        assertEquals(format, out)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertTrue(processor.isActive())

        val frames = 3000 // bigger than one inner block, and not a multiple of it
        val input = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.nativeOrder())
        repeat(frames) { input.putShort(Short.MAX_VALUE) }
        input.flip()
        processor.queueInput(input)
        val output = processor.getOutput()
        assertEquals(frames * 2, output.remaining())
        assertFalse(input.hasRemaining())
    }

    @Test
    fun processorPreservesFormatAndFrameCountFor44kAnd48kMonoAndStereo() {
        val frames = 2500
        for (rate in intArrayOf(44_100, 48_000)) {
            for (channels in intArrayOf(1, 2)) {
                for (encoding in intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
                    val processor = SoundEffectsProcessor()
                    processor.setParams(DspParams.of(EffectPresets.SlowedReverb, on = true))
                    val inputFormat = AudioProcessor.AudioFormat(rate, channels, encoding)
                    val outFormat = processor.configure(inputFormat)
                    assertEquals("format mismatch for $rate Hz ${channels}ch enc=$encoding", inputFormat, outFormat)
                    processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
                    assertTrue(processor.isActive())

                    val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
                    val byteCount = frames * channels * bytesPerSample
                    val input = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
                    for (i in 0 until frames * channels) {
                        if (encoding == C.ENCODING_PCM_FLOAT) input.putFloat(0.25f) else input.putShort(8000)
                    }
                    input.flip()
                    processor.queueInput(input)
                    val output = processor.getOutput()
                    assertEquals("frame/byte count mismatch for $rate Hz ${channels}ch enc=$encoding", byteCount, output.remaining())
                    assertFalse(input.hasRemaining())
                }
            }
        }
    }

    @Test
    fun processorWhenOffIsInactiveAndBitExactPassThrough() {
        val random = Random(42)
        for (rate in intArrayOf(44_100, 48_000)) {
            for (channels in intArrayOf(1, 2)) {
                for (encoding in intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
                    val processor = SoundEffectsProcessor()
                    val format = AudioProcessor.AudioFormat(rate, channels, encoding)
                    // When off from the start, configure returns NOT_SET and isActive() is false.
                    assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format))
                    processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
                    assertFalse("processor must be inactive when effect is off", processor.isActive())

                    // Even if configured while on and then switched off, queueInput passes bytes through untouched.
                    processor.setParams(DspParams.of(EffectPresets.SlowedReverb, on = true))
                    assertEquals(format, processor.configure(format))
                    processor.setParams(DspParams.Off)
                    processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
                    assertFalse(processor.isActive())

                    val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
                    val frames = 1500
                    val byteCount = frames * channels * bytesPerSample
                    val raw = ByteArray(byteCount).also { random.nextBytes(it) }
                    val input = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder()).apply {
                        put(raw)
                        flip()
                    }
                    processor.queueInput(input)
                    val output = processor.getOutput()
                    assertEquals(byteCount, output.remaining())
                    val outBytes = ByteArray(byteCount)
                    output.get(outBytes)
                    assertTrue("output must equal input byte-for-byte when effect is off", raw.contentEquals(outBytes))
                }
            }
        }
    }

    @Test
    fun processorWithEffectOnPreservesDuration() {
        for (rate in intArrayOf(44_100, 48_000)) {
            for (channels in intArrayOf(1, 2)) {
                val processor = SoundEffectsProcessor()
                processor.setParams(DspParams.of(EffectPresets.SlowedReverb, on = true))
                val format = AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)
                val outFormat = processor.configure(format)
                assertEquals(rate, outFormat.sampleRate)
                processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

                // Feed 1 second in 20 ms chunks and verify total output frames == 1 second.
                val chunkFrames = rate / 50
                var totalOutBytes = 0
                repeat(50) {
                    val input = ByteBuffer.allocateDirect(chunkFrames * channels * 2).order(ByteOrder.nativeOrder())
                    repeat(chunkFrames * channels) { input.putShort(1234) }
                    input.flip()
                    processor.queueInput(input)
                    totalOutBytes += processor.getOutput().remaining()
                }
                val outFrames = totalOutBytes / (channels * 2)
                assertEquals("duration changed for $rate Hz ${channels}ch", rate, outFrames)
            }
        }
    }

    @Test
    fun processorFloatOutputStaysInRangeAndSilenceStaysSilent() {
        val processor = SoundEffectsProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.setParams(DspParams.of(EffectPresets.DeepBass.copy(bassBoostDb = 12f, reverb = 1f), on = true))
        repeat(50) { chunk ->
            val loud = chunk < 25
            val input = ByteBuffer.allocateDirect(960 * 2 * 4).order(ByteOrder.nativeOrder())
            repeat(960 * 2) { input.putFloat(if (loud) (if (it % 200 < 100) 1f else -1f) else 0f) }
            input.flip()
            processor.queueInput(input)
            val output = processor.getOutput()
            while (output.hasRemaining()) {
                val v = output.getFloat()
                assertTrue("sample $v out of range", v in -1f..1f)
            }
        }
        // Silence in from the start = silence out.
        val quiet = SoundEffectsProcessor()
        quiet.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        quiet.flush(AudioProcessor.StreamMetadata.DEFAULT)
        quiet.setParams(DspParams.of(EffectPresets.SlowedReverb, on = true))
        val zeros = ByteBuffer.allocateDirect(4800 * 2 * 4).order(ByteOrder.nativeOrder())
        quiet.queueInput(zeros)
        val output = quiet.getOutput()
        while (output.hasRemaining()) assertEquals(0f, output.getFloat(), 0f)
    }

    @Test
    fun unusualFormatsPlayWithoutTheEffect() {
        val processor = SoundEffectsProcessor()
        val surround = processor.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, surround)
        assertFalse(processor.isActive())
    }

    @Test
    fun speedChangeKeepsTheEchoButSeeksAndNewSongsClearIt() {
        val song = Any()
        val rate = 48_000
        fun check(offsetUs: Long, uid: Any?, lastOffsetUs: Long, frames: Long) =
            SoundEffectsProcessor.isContinuousFlush(offsetUs, uid, lastOffsetUs, song, frames, rate)
        // A speed change 10 s after a flush at 5 s: continuous.
        assertTrue(check(offsetUs = 15_000_000, uid = song, lastOffsetUs = 5_000_000, frames = 10L * rate))
        // A speed change after a seek (seek flushes say position 0): can't check, keep the echo.
        assertTrue(check(offsetUs = 4_000_000, uid = song, lastOffsetUs = 0, frames = rate.toLong()))
        // A seek: position 0.
        assertFalse(check(offsetUs = 0, uid = song, lastOffsetUs = 5_000_000, frames = rate.toLong()))
        // A different song.
        assertFalse(check(offsetUs = 6_000_000, uid = Any(), lastOffsetUs = 5_000_000, frames = rate.toLong()))
        // Same song but the position jumped.
        assertFalse(check(offsetUs = 60_000_000, uid = song, lastOffsetUs = 5_000_000, frames = rate.toLong()))
    }

    // ── Settings logic ───────────────────────────────────────────────────────

    @Test
    fun allSongsVersusOnlyThisSong() {
        val all = EffectSettings().toggledFor("a")
        assertTrue(all.isOnFor("a"))
        assertTrue(all.isOnFor("b"))
        assertFalse(all.toggledFor("b").isOnFor("a"))

        val one = EffectSettings(scope = EffectScope.ThisSong).toggledFor("a")
        assertTrue(one.isOnFor("a"))
        assertFalse(one.isOnFor("b"))
        assertFalse(one.isOnFor(null))
        // Tapping on another song turns it on for that one instead.
        val moved = one.toggledFor("b")
        assertTrue(moved.isOnFor("b"))
        assertFalse(moved.isOnFor("a"))
        // Switching to "only this song" while on keeps it on for the playing song.
        val narrowed = all.withScope(EffectScope.ThisSong, "c")
        assertTrue(narrowed.isOnFor("c"))
        assertFalse(narrowed.isOnFor("a"))
    }

    @Test
    fun presetsAndCustom() {
        val defaults = EffectSettings()
        assertEquals(0.85f, defaults.sound().speed, 0f)
        assertEquals(0.85f, defaults.speed, 0f)

        val nightcore = defaults.withPreset(EffectPreset.Nightcore)
        assertEquals(1.25f, nightcore.sound().speed, 0f)
        assertTrue(nightcore.sound().reverb < 0.3f)

        // Moving a slider on Deep bass becomes Custom but keeps the bass.
        val custom = defaults.withPreset(EffectPreset.DeepBass).withSliders(speed = 0.7f)
        assertEquals(EffectPreset.Custom, custom.preset)
        assertEquals(EffectPreset.DeepBass, custom.basePreset)
        assertEquals(0.7f, custom.sound().speed, 0f)
        assertEquals(EffectPresets.DeepBass.bassBoostDb, custom.sound().bassBoostDb, 0f)
        assertEquals(EffectPresets.DeepBass.reverb, custom.sound().reverb, 0f)

        // Sliders can't go outside their ranges.
        assertEquals(0.5f, defaults.withSliders(speed = 0.1f).speed, 0f)
        assertEquals(1.25f, defaults.withSliders(speed = 3f).speed, 0f)

        // 8D pans, the others don't.
        assertTrue(defaults.withPreset(EffectPreset.EightD).sound().panDepth > 0.5f)
        assertEquals(0f, defaults.sound().panDepth, 0f)
    }
}
