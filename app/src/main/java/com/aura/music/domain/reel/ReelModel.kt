package com.aura.music.domain.reel

import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.model.Song

// ─────────────────────────────────────────────────────────────────────────────
// The reel creator: ONE photo or ONE video + a part of a song (with a sound option)
// → one video file. No visual effects at all: the picture is only trimmed, cropped or
// fitted to the chosen shape, and scaled to the chosen size.
// ─────────────────────────────────────────────────────────────────────────────

enum class ReelMediaKind { Photo, Video }

/** HDR kind of a video (photos are always treated as standard range). */
enum class HdrKind { None, Hlg, Pq }

/**
 * What we know about the chosen photo or video. [width]/[height] are as the picture is
 * SEEN (a phone video recorded upright is stored sideways with a "turn 90°" note; here it
 * is already upright).
 */
data class ReelMedia(
    val uri: String,
    val kind: ReelMediaKind,
    val width: Int,
    val height: Int,
    /** Video only: 0, 90, 180 or 270 (how the stored frames must be turned to be upright). */
    val rotation: Int = 0,
    /** Video only: frames per second (0 for a photo). */
    val frameRate: Float = 0f,
    /** Video only. */
    val durationUs: Long = 0L,
    val hasAudio: Boolean = false,
    val hdr: HdrKind = HdrKind.None,
    /** Video only, e.g. "video/avc". */
    val videoMime: String? = null,
    val sizeBytes: Long = 0L,
) {
    val isVideo: Boolean get() = kind == ReelMediaKind.Video
    val shortSide: Int get() = minOf(width, height)
}

/** The reel's shape. [Original] keeps the photo's or video's own shape. */
enum class ReelAspect(val w: Int, val h: Int) {
    Story(9, 16),
    Portrait(4, 5),
    Square(1, 1),
    Original(0, 0),
}

/** When the picture's shape differs from the reel's: plain black bars, or a centre crop the user can move. */
enum class ReelFit { Fit, Fill }

/** Output size by its short side (720p = 720 px on the short side, whatever the shape). */
enum class ReelResolution(val shortSide: Int, val label: String) {
    P720(720, "720p"),
    P1080(1080, "1080p"),
    P1440(1440, "1440p"),
    P2160(2160, "4K"),
}

enum class ReelCodec(val mime: String) {
    H264("video/avc"),
    Hevc("video/hevc"),
}

/**
 * The six sound choices of the Sound step. [Normal] = the song as it is; the others are the
 * SAME presets as the player's Sound effects sheet.
 */
enum class ReelSound(val preset: EffectPreset?) {
    Normal(null),
    SlowedReverb(EffectPreset.SlowedReverb),
    Nightcore(EffectPreset.Nightcore),
    DeepBass(EffectPreset.DeepBass),
    EightD(EffectPreset.EightD),
    Custom(EffectPreset.Custom),
}

/** Which ReelSound a set of effect settings is (off = Normal). */
fun EffectSettings.asReelSound(): ReelSound =
    if (!enabled) ReelSound.Normal else ReelSound.entries.first { it.preset == preset }

/** Where the Fill crop sits: −1 = far left/top, 0 = centre, 1 = far right/bottom. */
data class CropOffset(val x: Float = 0f, val y: Float = 0f)

/** Everything chosen in the flow: enough to make the reel. */
data class ReelPlan(
    val media: ReelMedia,
    /** Video only: where the trimmed part starts and ends in the video (µs). */
    val trimStartUs: Long,
    val trimEndUs: Long,
    val song: Song,
    /** Where the music clip starts in the song (µs, song time). */
    val clipStartUs: Long,
    /** How long the reel is (µs, OUTPUT time = what the listener hears). */
    val lengthUs: Long,
    /** The sound option; `enabled = false` = Normal. Scope is ignored here. */
    val effects: EffectSettings,
    val normalize: Boolean,
    /** Video with sound only: mix the video's own sound under the music. */
    val originalSound: Boolean,
    /** 0..1. */
    val originalVolume: Float,
    val aspect: ReelAspect,
    val fit: ReelFit,
    val offset: CropOffset,
    val resolution: ReelResolution,
    val codec: ReelCodec,
    /** Keep the video stream untouched (only allowed when [ReelRules.canKeepOriginal]). */
    val keepOriginal: Boolean,
) {
    /** Speed (and pitch) the music plays at: exactly 1.0 with Normal. */
    val speed: Float get() = if (effects.enabled) effects.sound().speed else 1f
}
