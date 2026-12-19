package com.aura.music.domain.model

import kotlinx.serialization.Serializable

/** The ready-made sounds in the effects sheet. [Custom] is whatever the sliders were moved to. */
@Serializable
enum class EffectPreset { SlowedReverb, Nightcore, DeepBass, EightD, Custom }

/** "Apply to all songs" or "Only for this song". */
@Serializable
enum class EffectScope { AllSongs, ThisSong }

/**
 * Everything that shapes the sound. All numbers are 0…1 unless noted.
 *
 * @param speed playback speed AND pitch together (0.85 = 15% slower and lower, like a slowed record).
 * @param reverb how much echo is mixed in (0 = none, 1 = very wet).
 * @param roomSize how big the "room" sounds, i.e. how long the echo rings (1 = huge hall).
 * @param damping how quickly the echo loses its treble (higher = softer, darker echo).
 * @param width how wide the echo spreads between left and right.
 * @param bassBoostDb extra bass, in decibels (0 = none; 6 dB is clearly heavier).
 * @param panDepth 8D effect: how far the sound swings between the ears (0 = off).
 * @param panPeriodSeconds 8D effect: seconds for one full left → right → left swing.
 */
data class EffectSound(
    val speed: Float,
    val reverb: Float,
    val roomSize: Float,
    val damping: Float,
    val width: Float,
    val bassBoostDb: Float = 0f,
    val panDepth: Float = 0f,
    val panPeriodSeconds: Float = 10f,
)

object EffectPresets {
    const val MIN_SPEED = 0.5f
    const val MAX_SPEED = 1.25f

    // ── The numbers behind each preset chip. Tweak these to change how a preset sounds. ──
    /** The classic "slowed + reverb" edit: slower, lower, big soft room, fairly wet. */
    val SlowedReverb = EffectSound(speed = 0.85f, reverb = 0.65f, roomSize = 0.86f, damping = 0.55f, width = 1f)

    /** Faster and higher, with just a touch of room. */
    val Nightcore = EffectSound(speed = 1.25f, reverb = 0.18f, roomSize = 0.45f, damping = 0.4f, width = 0.9f)

    /** Slowed a bit more, with heavy bass and a darker, medium room. */
    val DeepBass = EffectSound(speed = 0.8f, reverb = 0.42f, roomSize = 0.74f, damping = 0.7f, width = 1f, bassBoostDb = 7f)

    /** Normal speed; the sound slowly circles from ear to ear (best with headphones). */
    val EightD = EffectSound(
        speed = 1f, reverb = 0.45f, roomSize = 0.8f, damping = 0.5f, width = 1f,
        panDepth = 0.85f, panPeriodSeconds = 10f,
    )

    fun sound(preset: EffectPreset): EffectSound = when (preset) {
        EffectPreset.SlowedReverb, EffectPreset.Custom -> SlowedReverb
        EffectPreset.Nightcore -> Nightcore
        EffectPreset.DeepBass -> DeepBass
        EffectPreset.EightD -> EightD
    }
}

/**
 * The saved effect settings (kept between songs and app restarts).
 *
 * [speed], [reverb], [roomSize], [damping] and [width] are the sliders; picking a
 * preset copies its values into them. Moving a slider switches to [EffectPreset.Custom],
 * which keeps the other qualities (bass, 8D) of [basePreset].
 */
@Serializable
data class EffectSettings(
    val enabled: Boolean = false,
    val scope: EffectScope = EffectScope.AllSongs,
    /** With [EffectScope.ThisSong]: the song it was switched on for. */
    val songId: String? = null,
    val preset: EffectPreset = EffectPreset.SlowedReverb,
    val basePreset: EffectPreset = EffectPreset.SlowedReverb,
    val speed: Float = EffectPresets.SlowedReverb.speed,
    val reverb: Float = EffectPresets.SlowedReverb.reverb,
    val roomSize: Float = EffectPresets.SlowedReverb.roomSize,
    /** How soft/dark the echo is (Fine-tune). */
    val damping: Float = EffectPresets.SlowedReverb.damping,
    /** How wide the echo spreads left/right (Fine-tune, "Stereo width"). */
    val width: Float = EffectPresets.SlowedReverb.width,
) {
    /** Whether the effect should be heard on the song with this id. */
    fun isOnFor(currentSongId: String?): Boolean =
        enabled && (scope == EffectScope.AllSongs || (currentSongId != null && songId == currentSongId))

    /**
     * The speed (and pitch) the player must use for this song. Exactly 1.0 whenever the
     * effect is off for it: the slider value is only remembered for the next time it's on.
     */
    fun playbackSpeedFor(currentSongId: String?): Float = if (isOnFor(currentSongId)) sound().speed else 1f

    /** The full sound to play. */
    fun sound(): EffectSound {
        val base = EffectPresets.sound(if (preset == EffectPreset.Custom) basePreset else preset)
        return base.copy(speed = speed, reverb = reverb, roomSize = roomSize, damping = damping, width = width)
    }

    /** The one-tap button: off if it's on for this song, otherwise on (for this song, if that's the scope). */
    fun toggledFor(currentSongId: String?): EffectSettings =
        if (isOnFor(currentSongId)) copy(enabled = false) else copy(enabled = true, songId = currentSongId)

    fun withEnabled(on: Boolean, currentSongId: String?): EffectSettings =
        if (on) copy(enabled = true, songId = currentSongId) else copy(enabled = false)

    fun withPreset(newPreset: EffectPreset): EffectSettings {
        if (newPreset == EffectPreset.Custom) {
            return if (preset == EffectPreset.Custom) this else copy(preset = EffectPreset.Custom, basePreset = preset)
        }
        val s = EffectPresets.sound(newPreset)
        return copy(
            preset = newPreset, basePreset = newPreset,
            speed = s.speed, reverb = s.reverb, roomSize = s.roomSize, damping = s.damping, width = s.width,
        )
    }

    /** The sheet's "Reset": back to the Slowed + reverb preset's own values (on/off and scope stay). */
    fun reset(): EffectSettings = withPreset(EffectPreset.SlowedReverb)

    /** Already at the Slowed + reverb defaults (nothing for "Reset" to do). */
    val isDefault: Boolean get() = reset() == this

    /** A slider moved: becomes Custom (built on the preset that was chosen). */
    fun withSliders(
        speed: Float = this.speed,
        reverb: Float = this.reverb,
        roomSize: Float = this.roomSize,
        damping: Float = this.damping,
        width: Float = this.width,
    ): EffectSettings = withPreset(EffectPreset.Custom).copy(
        speed = speed.coerceIn(EffectPresets.MIN_SPEED, EffectPresets.MAX_SPEED),
        reverb = reverb.coerceIn(0f, 1f),
        roomSize = roomSize.coerceIn(0f, 1f),
        damping = damping.coerceIn(0f, 1f),
        width = width.coerceIn(0f, 1f),
    )

    /** Changing scope keeps the effect on for the song playing now. */
    fun withScope(newScope: EffectScope, currentSongId: String?): EffectSettings =
        copy(scope = newScope, songId = currentSongId ?: songId)
}
