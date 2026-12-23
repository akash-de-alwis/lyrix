package com.aura.music.domain.reel

import java.text.BreakIterator
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// All the reel's arithmetic, with no Android parts, so it is unit-tested on the PC.

/**
 * Two timelines:
 *  - SOURCE time: positions inside the song file (where the clip starts, how much of the song is used);
 *  - OUTPUT time: what the listener hears in the reel.
 * With slowed audio (speed 0.85) one second of song lasts 1 / 0.85 = 1.18 s in the reel, so a
 * 30-second reel uses 25.5 s of the song. Speed 1.0 (Normal) makes both the same.
 */
object ReelTiming {
    const val MAX_LENGTH_US = 180_000_000L // 3 minutes
    const val DEFAULT_LENGTH_US = 30_000_000L
    const val MIN_LENGTH_US = 1_000_000L

    /** The sound is made at 48 kHz (what the AAC encoder gets). */
    const val OUTPUT_SAMPLE_RATE = 48_000

    /** The anti-click ramps at the very start and end: 10 ms. */
    const val RAMP_US = 10_000L

    /** Song time used by [outputUs] of reel at [speed]. */
    fun sourceSpanUs(outputUs: Long, speed: Float): Long = (outputUs * speed.toDouble()).roundToLong()

    /** Reel time that [sourceUs] of song lasts at [speed]. */
    fun outputSpanUs(sourceUs: Long, speed: Float): Long = (sourceUs / speed.toDouble()).roundToLong()

    /** The longest reel the song allows from [clipStartUs] (the music must not run out). */
    fun maxByMusicUs(songDurationUs: Long, clipStartUs: Long, speed: Float): Long =
        outputSpanUs((songDurationUs - clipStartUs).coerceAtLeast(0L), speed)

    /**
     * The longest the reel may be: 3 minutes, no longer than the music lasts from the clip
     * start, and for a video no longer than its trimmed part.
     */
    fun maxLengthUs(kind: ReelMediaKind, trimmedVideoUs: Long, songDurationUs: Long, clipStartUs: Long, speed: Float): Long {
        var max = MAX_LENGTH_US
        if (songDurationUs > 0) max = minOf(max, maxByMusicUs(songDurationUs, clipStartUs, speed))
        if (kind == ReelMediaKind.Video) max = minOf(max, trimmedVideoUs)
        return max.coerceAtLeast(0L)
    }

    /** A wanted length kept within 1 s … [maxUs] (or [maxUs] itself if even that is shorter). */
    fun clampLengthUs(wantedUs: Long, maxUs: Long): Long =
        if (maxUs < MIN_LENGTH_US) maxUs.coerceAtLeast(0L) else wantedUs.coerceIn(MIN_LENGTH_US, maxUs)

    /** First length offered: 30 s for a photo; the whole trimmed part for a video; never past the music. */
    fun defaultLengthUs(kind: ReelMediaKind, trimmedVideoUs: Long, maxUs: Long): Long {
        val wanted = if (kind == ReelMediaKind.Video) trimmedVideoUs else DEFAULT_LENGTH_US
        return clampLengthUs(wanted, maxUs)
    }

    /** The latest the clip may start so a reel of [lengthUs] still has music to the end. */
    fun latestClipStartUs(songDurationUs: Long, lengthUs: Long, speed: Float): Long =
        (songDurationUs - sourceSpanUs(lengthUs, speed)).coerceAtLeast(0L)

    /** Exactly how many sound frames the reel has (rounded to the nearest frame). */
    fun outputFrames(lengthUs: Long, sampleRate: Int = OUTPUT_SAMPLE_RATE): Long =
        (lengthUs * sampleRate + 500_000L) / 1_000_000L

    /** Frames in one 10 ms ramp. */
    fun rampFrames(sampleRate: Int = OUTPUT_SAMPLE_RATE): Int = (RAMP_US * sampleRate / 1_000_000L).toInt()
}

/** Pixel sizes and the crop/fit maths. All sizes come out as even numbers (encoders need that). */
object ReelGeometry {
    data class Size(val width: Int, val height: Int) {
        val shortSide: Int get() = minOf(width, height)
        val longSide: Int get() = maxOf(width, height)
        val pixels: Long get() = width.toLong() * height
        override fun toString() = "${width}×$height"
    }

    /** A rectangle as fractions (0..1) of a picture: left, top, right, bottom. */
    data class Frac(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top

        companion object {
            val Whole = Frac(0f, 0f, 1f, 1f)
        }
    }

    private fun even(v: Double): Int = (v / 2.0).roundToInt().coerceAtLeast(1) * 2

    /** The shape (width : height) the reel will have. */
    fun aspectOf(aspect: ReelAspect, mediaWidth: Int, mediaHeight: Int): Pair<Int, Int> =
        if (aspect == ReelAspect.Original) mediaWidth to mediaHeight else aspect.w to aspect.h

    /** Output size: the chosen shape with its SHORT side = the resolution (1080p 9:16 → 1080×1920). */
    fun outputSize(aspect: ReelAspect, resolution: ReelResolution, mediaWidth: Int, mediaHeight: Int): Size =
        outputSize(aspect, resolution.shortSide, mediaWidth, mediaHeight)

    fun outputSize(aspect: ReelAspect, shortSide: Int, mediaWidth: Int, mediaHeight: Int): Size {
        val (aw, ah) = aspectOf(aspect, mediaWidth, mediaHeight)
        return if (aw <= ah) {
            Size(even(shortSide.toDouble()), even(shortSide.toDouble() * ah / aw))
        } else {
            Size(even(shortSide.toDouble() * aw / ah), even(shortSide.toDouble()))
        }
    }

    /** True when the picture already has the reel's shape (within half a percent): nothing to fit or fill. */
    fun sameShape(mediaWidth: Int, mediaHeight: Int, outWidth: Int, outHeight: Int): Boolean {
        val a = mediaWidth.toDouble() / mediaHeight
        val b = outWidth.toDouble() / outHeight
        return abs(a - b) / b < 0.005
    }

    /**
     * Fill: the part of the picture that is kept (the largest rectangle with the reel's shape),
     * moved by [offset] from the centre. Only one direction can move (the other is the whole side).
     */
    fun fillCrop(mediaWidth: Int, mediaHeight: Int, outWidth: Int, outHeight: Int, offset: CropOffset): Frac {
        val media = mediaWidth.toDouble() / mediaHeight
        val out = outWidth.toDouble() / outHeight
        return if (media > out) {
            // Picture is wider: keep the full height, a slice of the width.
            val w = (out / media).toFloat()
            val free = 1f - w
            val left = free / 2f * (1f + offset.x.coerceIn(-1f, 1f))
            Frac(left, 0f, left + w, 1f)
        } else {
            val h = (media / out).toFloat()
            val free = 1f - h
            val top = free / 2f * (1f + offset.y.coerceIn(-1f, 1f))
            Frac(0f, top, 1f, top + h)
        }
    }

    /** Fit: where the whole picture sits inside the reel (the rest is plain black). */
    fun fitBox(mediaWidth: Int, mediaHeight: Int, outWidth: Int, outHeight: Int): Frac {
        val media = mediaWidth.toDouble() / mediaHeight
        val out = outWidth.toDouble() / outHeight
        return if (media > out) {
            val h = (out / media).toFloat()
            Frac(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
        } else {
            val w = (media / out).toFloat()
            Frac((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
        }
    }

    /**
     * A crop as Media3's Crop effect wants it: left, right, bottom, top in −1..1, with y
     * pointing UP (so the picture's top row is +1).
     */
    fun toNdc(frac: Frac): FloatArray = floatArrayOf(
        frac.left * 2f - 1f,
        frac.right * 2f - 1f,
        1f - frac.bottom * 2f,
        1f - frac.top * 2f,
    )

    /** Which way the Fill crop can be moved by dragging (null = it already fits exactly). */
    fun dragAxis(mediaWidth: Int, mediaHeight: Int, outWidth: Int, outHeight: Int): Char? = when {
        sameShape(mediaWidth, mediaHeight, outWidth, outHeight) -> null
        mediaWidth.toDouble() / mediaHeight > outWidth.toDouble() / outHeight -> 'x'
        else -> 'y'
    }
}

/** Which sizes, frame rates and codecs may be offered. */
object ReelRules {
    /** Photos become 30 fps videos. Videos keep their own rate, up to 60. */
    const val PHOTO_FPS = 30
    const val MAX_FPS = 60

    fun outputFrameRate(media: ReelMedia): Float = when {
        media.kind == ReelMediaKind.Photo -> PHOTO_FPS.toFloat()
        media.frameRate <= 0f -> 30f
        else -> minOf(media.frameRate, MAX_FPS.toFloat())
    }

    /** A video faster than 60 fps (slow-motion recordings) needs every other frame or so dropped. */
    fun needsFrameDrop(media: ReelMedia): Boolean = media.isVideo && media.frameRate > MAX_FPS + 0.5f

    /**
     * Resolutions that may be offered: the encoder must handle the size at the frame rate
     * ([encoderSupports]), and a video is never made bigger than it is (no upscaling: the
     * short side may not pass the video's). A photo may go up to the chosen size.
     */
    fun allowedResolutions(
        media: ReelMedia,
        aspect: ReelAspect,
        encoderSupports: (width: Int, height: Int, fps: Float) -> Boolean,
    ): List<ReelResolution> {
        val fps = outputFrameRate(media)
        return ReelResolution.entries.filter { res ->
            if (media.isVideo && res.shortSide > media.shortSide) return@filter false
            val size = ReelGeometry.outputSize(aspect, res, media.width, media.height)
            encoderSupports(size.width, size.height, fps)
        }
    }

    /**
     * What to pick first: 1080p if allowed; otherwise the biggest allowed below it; for a video
     * smaller than 720p, its own size (the list is then empty and [nativeShortSide] is used).
     */
    fun defaultResolution(allowed: List<ReelResolution>): ReelResolution? =
        allowed.lastOrNull { it.shortSide <= ReelResolution.P1080.shortSide } ?: allowed.firstOrNull()

    /**
     * "Original quality" (no re-encoding of the picture) is only possible when nothing about
     * the picture changes: a video, its own shape, its own size (the chosen resolution equals
     * the video's short side, or nothing smaller was picked), its own frame rate.
     */
    fun canKeepOriginal(media: ReelMedia, aspect: ReelAspect, resolution: ReelResolution?): Boolean =
        media.isVideo &&
            aspect == ReelAspect.Original &&
            (resolution == null || resolution.shortSide == media.shortSide) &&
            !needsFrameDrop(media)
}

/** How many bits per second the video gets. */
object ReelBitrate {
    /** 1080p at 30 fps with H.264: 14 Mbps (high: phones record 1080p30 at ~12–17 Mbps). */
    const val BASE_1080P30 = 14_000_000.0
    const val AUDIO_BITRATE = 256_000
    const val MIN_VIDEO = 2_000_000
    const val MAX_VIDEO = 120_000_000

    /**
     * Scaled by picture area (power 0.85: bigger pictures need less per pixel) and frame rate
     * (power 0.8: 60 fps ≈ 1.75×, the frames in between are alike). HEVC needs about 35% less.
     * 720p30 ≈ 7.1, 1440p30 ≈ 22.8, 4K30 ≈ 45.6, 1080p60 ≈ 24.4 Mbps.
     */
    fun video(width: Int, height: Int, fps: Float, codec: ReelCodec): Int {
        val area = width.toDouble() * height / (1920.0 * 1080.0)
        val rate = (fps.coerceIn(1f, 120f) / 30.0).pow(0.8)
        val codecFactor = if (codec == ReelCodec.Hevc) 0.65 else 1.0
        val bps = BASE_1080P30 * area.pow(0.85) * rate * codecFactor
        return bps.roundToInt().coerceIn(MIN_VIDEO, MAX_VIDEO)
    }

    /** Fits [wanted] into the encoder's own range (if known). */
    fun clampToEncoder(wanted: Int, encoderRange: IntRange?): Int =
        if (encoderRange == null) wanted else wanted.coerceIn(encoderRange.first, encoderRange.last)
}

/** File names: "LYRIX_<song>_<date>_<time>.mp4"; the song part keeps any language's letters. */
object ReelNames {
    private val Stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    const val MAX_TITLE_CHARS = 32

    fun fileName(songTitle: String?, now: LocalDateTime): String {
        val title = songTitle?.let(::slug).orEmpty()
        val stamp = Stamp.format(now)
        return if (title.isEmpty()) "LYRIX_$stamp.mp4" else "LYRIX_${title}_$stamp.mp4"
    }

    /**
     * Letters and digits of any language (Sinhala vowel signs and the joiner used in Sinhala
     * conjuncts included); everything else becomes "_" (one at a time, none at the ends).
     * At most [MAX_TITLE_CHARS] whole characters (a Sinhala letter + its signs counts once).
     */
    fun slug(text: String): String {
        val sb = StringBuilder()
        var lastWasGap = true
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val keep = Character.isLetterOrDigit(cp) ||
                Character.getType(cp) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(cp) == Character.COMBINING_SPACING_MARK.toInt() ||
                (cp == 0x200D && !lastWasGap) // zero-width joiner, only inside a word
            if (keep) {
                sb.appendCodePoint(cp)
                lastWasGap = false
            } else if (!lastWasGap) {
                sb.append('_')
                lastWasGap = true
            }
            i += Character.charCount(cp)
        }
        var s = sb.toString().trimEnd('_', '\u200D')
        // Cut at a whole character (grapheme), never inside one.
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        var count = 0
        var end = 0
        while (count < MAX_TITLE_CHARS) {
            val next = it.next()
            if (next == BreakIterator.DONE) break
            end = next
            count++
        }
        if (end < s.length) s = s.substring(0, end).trimEnd('_', '\u200D')
        return s
    }
}

/** Storage needed before an export starts. */
object ReelStorage {
    /** Always left free (like downloads leave 150 MB; less here because the files are short-lived). */
    const val MARGIN_BYTES = 100L * 1024 * 1024

    /** Size of the finished reel, roughly (bitrates × length, plus 5% for the container). */
    fun estimateOutputBytes(videoBitrate: Int, lengthUs: Long): Long =
        ((videoBitrate.toLong() + ReelBitrate.AUDIO_BITRATE) * lengthUs / 8 / 1_000_000L) * 105 / 100

    /** The made-up sound file (48 kHz, stereo, 16-bit). */
    fun soundFileBytes(lengthUs: Long): Long = ReelTiming.outputFrames(lengthUs) * 4 + 44

    /**
     * Space needed at the peak: the sound file + the reel in the app's own folder + its copy in
     * the gallery (until the app's copy is deleted) + [MARGIN_BYTES].
     */
    fun neededBytes(videoBitrate: Int, lengthUs: Long, keepOriginalSourceBytes: Long = 0L): Long {
        val out = if (keepOriginalSourceBytes > 0) keepOriginalSourceBytes else estimateOutputBytes(videoBitrate, lengthUs)
        return soundFileBytes(lengthUs) + out * 2 + MARGIN_BYTES
    }

    fun fits(neededBytes: Long, usableBytes: Long): Boolean = usableBytes >= neededBytes
}

/** "0:30", "1:05", "3:00". */
fun formatReelTime(us: Long): String {
    val totalSeconds = ((us + 500_000L) / 1_000_000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** "0:30.5" (tenths), for the clip and trim handles. */
fun formatReelTimeTenths(us: Long): String {
    val tenths = ((us + 50_000L) / 100_000L).coerceAtLeast(0L)
    val seconds = tenths / 10
    return "%d:%02d.%d".format(seconds / 60, seconds % 60, tenths % 10)
}
