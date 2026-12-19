package com.aura.music.domain.model

import kotlinx.serialization.Serializable

/** How good (and how big) the YouTube audio is. */
@Serializable
enum class AudioQuality {
    /** About 50 kbps: the smallest stream. Uses roughly 1.5 MB per 4-minute song. */
    Low,

    /** About 70 kbps: sounds fine on most earphones. Roughly 2.5 MB per song. */
    Normal,

    /** The best YouTube offers (about 130–160 kbps). Roughly 5 MB per song. */
    High,
}

/**
 * How loud "Normalise volume" makes every song (integrated loudness, LUFS).
 * Normal (−14) is what most streaming services use; Quiet leaves more room for
 * dynamic music; Loud suits noisy places but squeezes loud peaks a little more.
 */
@Serializable
enum class LoudnessLevel(val targetLufs: Float) {
    Quiet(-19f),
    Normal(-14f),
    Loud(-11f),
}

/** The app's overall look (Phase 12). Independent of the colour palette. */
@Serializable
enum class AppStyle {
    /** The original dark, solid look (default). */
    Classic,

    /** Frosted glass panels, bars and cards over soft gradients. */
    Glass,
}

/** How strong the Glass look is: more blur and a lighter tint from Subtle to Strong. */
@Serializable
enum class GlassIntensity { Subtle, Medium, Strong }

/**
 * The owner's choices from the Settings screen (everything except slowed + reverb,
 * which has its own [EffectSettings]). Plain data, saved on the phone.
 */
@Serializable
data class AppSettings(
    /** Seconds the end of one song overlaps the start of the next. 0 = off (songs play gapless). */
    val crossfadeSeconds: Int = 0,
    val audioQuality: AudioQuality = AudioQuality.High,
    /** On mobile data, always use [AudioQuality.Low]. */
    val saveDataOnMobile: Boolean = false,
    /** Refuse to stream music unless the phone is on Wi-Fi (or another unmetered network). */
    val wifiOnly: Boolean = false,
    /** When the queue runs out, keep going with similar songs (the switch arrives with autoplay). */
    val keepPlaying: Boolean = true,
    val equalizer: EqualizerSettings = EqualizerSettings(),
    /** Only download songs on Wi-Fi (or another unmetered network); otherwise they wait. */
    val downloadWifiOnly: Boolean = false,
    /** Quality of downloaded songs (separate from streaming, since a download is kept). */
    val downloadQuality: AudioQuality = AudioQuality.High,
    /** Most space downloads may use, in bytes. 0 = no limit (only the phone's free space). */
    val downloadLimitBytes: Long = 0L,
    /** Tone motion down: no list entrances, bass glow, pulsing glows or slow-motion ripple; quicker, simpler transitions. */
    val reduceAnimations: Boolean = false,
    /** The colour palette's id (see AuraPalettes). Unknown ids show the default one. */
    val paletteId: String = DEFAULT_PALETTE,
    /** Pure black page background, for OLED screens. */
    val pureBlack: Boolean = false,
    /** The player uses the palette's accent instead of the cover's colours. */
    val paletteInPlayer: Boolean = false,
    /** The home-screen icon takes the palette's colours (switched when the app goes to the background). */
    val matchIconToPalette: Boolean = false,
    /** The explanation for [matchIconToPalette] was shown once (it appears the first time it is turned on). */
    val iconSwitchExplained: Boolean = false,
    /** Play every song at about the same loudness (Phase 11A). */
    val normalizeVolume: Boolean = true,
    val loudnessLevel: LoudnessLevel = LoudnessLevel.Normal,
    /** Classic or Glass (Phase 12). */
    val appStyle: AppStyle = AppStyle.Classic,
    val glassIntensity: GlassIntensity = GlassIntensity.Subtle,
    /** Glass panels become solid, with no blur. */
    val reduceTransparency: Boolean = false,
    /** Look for new versions of LYRIX on start (at most every 12 h) and once a day in the background. */
    val autoUpdateChecks: Boolean = true,
    /** Only download updates on Wi-Fi (the owner can still choose mobile data for one update). */
    val updateWifiOnly: Boolean = true,
) {
    /** The quality to use right now. [onMobileData] = the phone is on a metered connection. */
    fun qualityFor(onMobileData: Boolean): AudioQuality =
        if (onMobileData && saveDataOnMobile) AudioQuality.Low else audioQuality

    companion object {
        const val MAX_CROSSFADE_SECONDS = 12
        const val DEFAULT_PALETTE = "aura"
    }
}

/**
 * The phone's built-in equalizer, bass boost and loudness boost.
 * Band levels are in millibels (100 mB = 1 dB), one per band, lowest band first.
 */
@Serializable
data class EqualizerSettings(
    val enabled: Boolean = false,
    /** Name of the phone's preset in use ("Rock", "Pop"…), or null for the owner's own curve. */
    val preset: String? = null,
    val bandLevels: List<Int> = emptyList(),
    /** 0 = no extra bass, 1 = the most the phone allows. */
    val bassBoost: Float = 0f,
    /** 0 = normal loudness, 1 = the loudest boost we allow (see [MAX_LOUDNESS_MB]). */
    val loudness: Float = 0f,
) {
    companion object {
        /** 8 dB: loud enough to help quiet songs, not so loud everything distorts. */
        const val MAX_LOUDNESS_MB = 800
    }
}
