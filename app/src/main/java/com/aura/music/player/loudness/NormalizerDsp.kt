package com.aura.music.player.loudness

import kotlin.math.exp
import kotlin.math.pow

/**
 * The volume normaliser itself (no Android or Media3 parts, so it can be tested on a PC).
 *
 *   song ─→ measure ─→ × gain ─→ true-peak limiter (−1 dBFS) ─→ out
 *
 * For every song it decides one gain (how much louder or quieter to play it) so that
 * the song lands on the chosen target loudness:
 *  - Known song (measured before for at least [MinSavedSeconds], or its file was scanned):
 *    the saved gain is used from the very first sample and stays put.
 *  - New song: it starts from a typical gain and is measured while it plays. As the
 *    measurement firms up (about 8 seconds of non-silent music), the gain moves towards
 *    the right value: turning down takes ~1.5 s, turning up ~4 s, so there are no sudden
 *    jumps and no "pumping". Silence never moves it, and the measurement ignores quiet
 *    parts (the relative gate). A long soft intro can still look like "a quiet song" until
 *    the music gets going, so the song is never treated as quieter than its loudest
 *    30 seconds so far minus [LoudPartAllowance]: once the loud part starts, the gain comes
 *    down within seconds instead of minutes. (For ordinary songs this changes nothing:
 *    their loudest half-minute is only 1–2 LU above their average.) And turning a song UP
 *    beyond the starting guess is trusted only gradually, over the first 30% of the song
 *    ([upTrustSeconds]), while turning DOWN is trusted after ~8 s: a quiet start can't
 *    drag the gain up early, and a truly quiet song still reaches its gain within a minute or so.
 * The gain always stays between −12 dB and +9 dB. When the gain makes a peak too loud,
 * the limiter turns just that moment down a little (see [TruePeakLimiter]).
 *
 * [measures] = true for the main player (it measures, and publishes [LoudnessBook.live]);
 * false for the crossfade helper, which only replays the song that is fading out and
 * takes over the gain the main player had for it.
 *
 * Not thread-safe: call [prepare], [startSong], [process] and [drain] from the audio thread.
 */
class NormalizerDsp(
    private val config: NormalizerConfig,
    private val book: LoudnessBook,
    private val measures: Boolean,
) {
    /** Why the stream starts again (a flush). */
    enum class Start {
        /** A different song (or the very first). */
        NewSong,

        /** The same song: a seek, a speed change, a pause and resume. */
        SameSong,

        /** The normaliser was just switched on in the middle of a song: glide from untouched. */
        Enabled,
    }

    private var meter: LoudnessMeter? = null
    private var limiter: TruePeakLimiter? = null
    private var sampleRate = 0
    private var channels = 0

    private var songId: String? = null
    private var savedLufs = Float.NaN
    private var helperGainDb = Float.NaN
    private var startLufs = LoudnessBook.DefaultTypicalLufs
    private var upTrustSeconds = DefaultUpTrustSeconds
    private var integrated = Double.NEGATIVE_INFINITY
    private var loudestRecent = Double.NEGATIVE_INFINITY
    private var countedBlocks = -1

    /** The gain in use right now, in dB. */
    var gainDb = 0f
        private set

    /** How late the sound comes out (the limiter's look-ahead), in frames. */
    val latencyFrames: Int get() = limiter?.latencyFrames ?: 0

    val isPrepared: Boolean get() = sampleRate > 0

    /** Sets up for a format. Allocates, so only call it when the format changes. */
    fun prepare(sampleRate: Int, channels: Int) {
        if (sampleRate == this.sampleRate && channels == this.channels) return
        this.sampleRate = sampleRate
        this.channels = channels
        meter = LoudnessMeter(sampleRate, channels.coerceIn(1, 2))
        limiter = TruePeakLimiter(sampleRate)
        integrated = Double.NEGATIVE_INFINITY
        loudestRecent = Double.NEGATIVE_INFINITY
        countedBlocks = -1
    }

    /** Starts (again) after a flush. [songId] = the song the next sound belongs to, if known. */
    fun startSong(songId: String?, start: Start, durationSeconds: Double = 0.0) {
        val m = meter ?: return
        limiter?.reset()
        val isNew = start == Start.NewSong || songId != this.songId
        if (isNew) {
            // Hand the song we're leaving to the saver (only worth it once it's long enough).
            val last = book.live
            if (measures && last != null && last.songId != null && last.songId == this.songId && last.seconds >= MinSavedSeconds) {
                book.finished.add(last)
            }
            this.songId = songId
            m.reset()
            integrated = Double.NEGATIVE_INFINITY
            loudestRecent = Double.NEGATIVE_INFINITY
            countedBlocks = -1
            val known = book.known(songId)
            savedLufs = if (known != null && known.seconds >= MinSavedSeconds) known.lufs else Float.NaN
            // The crossfade helper replays the main player's song: keep the gain it had.
            val live = book.live
            helperGainDb = if (!measures && savedLufs.isNaN() && live != null && live.songId == songId && songId != null) live.gainDb else Float.NaN
            startLufs = book.typicalLufs
            upTrustSeconds = if (durationSeconds > 0) maxOf(ConfidentSeconds, durationSeconds * UpTrustShare) else DefaultUpTrustSeconds
        }
        when {
            start == Start.Enabled -> gainDb = 0f // glide from untouched to the right gain
            isNew -> gainDb = desiredDb() // a new song gets its gain from the first sample
        }
        publish()
    }

    /**
     * Processes [count] frames ([count] ≤ the arrays' size). [outL]/[outR] receive the
     * sound from [latencyFrames] earlier (the first ones after a flush are silence).
     */
    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, count: Int) {
        val m = meter
        val lim = limiter
        if (m == null || lim == null || count <= 0) return
        if (measures) {
            m.add(inL, inR, count)
            if (m.blocksCounted != countedBlocks) {
                countedBlocks = m.blocksCounted
                integrated = m.integratedLufs()
                loudestRecent = maxOf(loudestRecent, m.recentLufs())
                publish()
            }
        }
        val from = gainDb
        val to = nextGainDb(count)
        gainDb = to
        val g0 = dbToGain(from)
        val g1 = dbToGain(to)
        if (g0 == g1) {
            for (i in 0 until count) {
                inL[i] *= g0
                inR[i] *= g0
            }
        } else {
            // Slide the gain sample by sample across the block: no zipper noise, no clicks.
            val step = (g1 - g0) / count
            var g = g0
            for (i in 0 until count) {
                g += step
                inL[i] *= g
                inR[i] *= g
            }
        }
        lim.process(inL, inR, outL, outR, count)
    }

    /** Collects [count] frames still inside the limiter (end of the stream). */
    fun drain(outL: FloatArray, outR: FloatArray, count: Int) {
        limiter?.drain(outL, outR, count)
    }

    /** The gain this song should have now (dB). */
    private fun desiredDb(): Float {
        if (!config.enabled) return 0f
        val target = config.targetLufs
        if (!savedLufs.isNaN()) return clampGain(target - savedLufs)
        if (!helperGainDb.isNaN()) return helperGainDb
        val start = clampGain(target - startLufs)
        val m = meter
        if (!measures || m == null || integrated == Double.NEGATIVE_INFINITY) return start
        // How loud the song is, for this decision: never quieter than its loudest part allows.
        val estimate = maxOf(integrated, loudestRecent - LoudPartAllowance)
        val measured = clampGain(target - estimate.toFloat())
        // Trust the measurement more as more of the song is heard (down quickly, up slowly).
        val trustAfter = if (measured < start) ConfidentSeconds else upTrustSeconds
        val confidence = (m.audibleSeconds / trustAfter).toFloat().coerceIn(0f, 1f)
        return start + confidence * (measured - start)
    }

    private fun nextGainDb(count: Int): Float {
        val want = desiredDb()
        if (want == gainDb) return want
        val fixed = !savedLufs.isNaN() || !helperGainDb.isNaN() || !config.enabled
        val m = meter
        // Silence (or near it): leave the gain alone.
        if (!fixed && m != null && m.momentaryLufs < SilenceLufs && m.frames > 0) return gainDb
        val tau = when {
            fixed -> GlideSeconds
            want < gainDb -> AttackSeconds
            else -> ReleaseSeconds
        }
        val k = 1f - exp(-count.toFloat() / (sampleRate * tau))
        val next = gainDb + (want - gainDb) * k
        return if (kotlin.math.abs(want - next) < 0.005f) want else next
    }

    private fun publish() {
        if (!measures) return
        val m = meter ?: return
        book.live = LiveLoudness(
            songId = songId,
            gainDb = gainDb,
            measuredLufs = if (integrated == Double.NEGATIVE_INFINITY) Float.NaN else integrated.toFloat(),
            seconds = m.seconds.toFloat(),
            audibleSeconds = m.audibleSeconds.toFloat(),
            fromSaved = !savedLufs.isNaN(),
        )
    }

    companion object {
        const val MinGainDb = -12f
        const val MaxGainDb = 9f

        /** A song measured for at least this long is "known": its gain is used straight away next time. */
        const val MinSavedSeconds = 20f

        /** Seconds of non-silent music after which the measurement is fully trusted. */
        const val ConfidentSeconds = 8.0

        /** Turning up is fully trusted after this share of the song (unknown length: [DefaultUpTrustSeconds]). */
        const val UpTrustShare = 0.3
        const val DefaultUpTrustSeconds = 60.0
        /** See the class notes: the song counts as at least (loudest 30 s − this) loud. */
        const val LoudPartAllowance = 2.0
        const val AttackSeconds = 1.5f
        const val ReleaseSeconds = 4f

        /** Known gains and on/off glide this fast (also covers a Quiet/Normal/Loud change). */
        const val GlideSeconds = 0.25f

        /** Quieter than this (LUFS) counts as silence: the gain doesn't move. */
        const val SilenceLufs = -50.0

        fun clampGain(db: Float): Float = db.coerceIn(MinGainDb, MaxGainDb)

        fun dbToGain(db: Float): Float = 10f.pow(db / 20f)
    }
}
