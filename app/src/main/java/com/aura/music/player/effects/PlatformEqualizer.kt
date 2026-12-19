package com.aura.music.player.effects

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import com.aura.music.domain.model.EqualizerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One of the phone's built-in equalizer presets, with its band levels (millibels). */
data class EqualizerPreset(val name: String, val levels: List<Int>)

/** What this phone's equalizer offers. Phones differ (usually 5 bands, ±15 dB). */
data class EqualizerInfo(
    /** Centre frequency of each band, lowest first, in Hz. */
    val bandCentersHz: List<Int>,
    val minLevel: Int,
    val maxLevel: Int,
    val presets: List<EqualizerPreset>,
    val bassSupported: Boolean,
    val loudnessSupported: Boolean,
) {
    val bandCount: Int get() = bandCentersHz.size

    /** The levels [settings] stand for on this phone (flat if they don't fit). */
    fun levelsFor(settings: EqualizerSettings): List<Int> {
        settings.preset?.let { name -> presets.firstOrNull { it.name == name }?.let { return it.levels } }
        return if (settings.bandLevels.size == bandCount) settings.bandLevels.map { it.coerceIn(minLevel, maxLevel) } else List(bandCount) { 0 }
    }
}

/**
 * Reads what the phone's equalizer can do, for the settings screen. It opens a
 * throw-away equalizer on a fresh, unused audio session, so it works even when
 * nothing is playing. The answer is remembered.
 */
class EqualizerCatalog(context: Context) {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    private val lock = Mutex()
    private var cached: EqualizerInfo? = null

    /** Throws if this phone has no equalizer for apps. */
    suspend fun info(): EqualizerInfo = lock.withLock {
        cached ?: withContext(Dispatchers.Default) { probe() }.also { cached = it }
    }

    private fun probe(): EqualizerInfo {
        val session = audio?.generateAudioSessionId()?.takeIf { it > 0 } ?: error("No audio session")
        val eq = Equalizer(0, session)
        try {
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val centers = (0 until bands).map { eq.getCenterFreq(it.toShort()) / 1000 }
            val presets = (0 until eq.numberOfPresets).map { p ->
                eq.usePreset(p.toShort())
                EqualizerPreset(eq.getPresetName(p.toShort()), (0 until bands).map { eq.getBandLevel(it.toShort()).toInt() })
            }
            val bass = runCatching { BassBoost(0, session).let { b -> b.strengthSupported.also { b.release() } } }.getOrDefault(false)
            val loudness = runCatching { LoudnessEnhancer(session).release(); true }.getOrDefault(false)
            return EqualizerInfo(centers, range[0].toInt(), range[1].toInt(), presets, bass, loudness)
        } finally {
            eq.release()
        }
    }
}

/**
 * The phone's equalizer, bass boost and loudness boost, fastened onto the
 * player's audio session (so they only change LYRIX's sound, not other apps').
 * Each effect is optional: a phone that lacks one just skips it.
 * Used on the main thread by the player service.
 */
class PlatformEqualizer {
    private var session = 0
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null
    private var last: EqualizerSettings? = null

    fun attach(sessionId: Int) {
        if (sessionId == session || sessionId <= 0) return
        release()
        session = sessionId
        eq = create("equalizer") { Equalizer(0, sessionId) }
        bass = create("bass boost") { BassBoost(0, sessionId) }
        loudness = create("loudness") { LoudnessEnhancer(sessionId) }
        last?.let { apply(it, force = true) }
    }

    fun apply(settings: EqualizerSettings, force: Boolean = false) {
        if (!force && settings == last) return
        last = settings
        eq?.let { e ->
            runCatching {
                if (settings.enabled) {
                    val bands = e.numberOfBands.toInt()
                    val presetIndex = settings.preset?.let { name -> (0 until e.numberOfPresets).firstOrNull { e.getPresetName(it.toShort()) == name } }
                    if (presetIndex != null) {
                        e.usePreset(presetIndex.toShort())
                    } else {
                        val range = e.bandLevelRange
                        for (band in 0 until bands) {
                            val level = settings.bandLevels.getOrNull(band) ?: 0
                            e.setBandLevel(band.toShort(), level.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                        }
                    }
                }
                e.enabled = settings.enabled
            }.onFailure { Log.w(TAG, "equalizer", it) }
        }
        bass?.let { b ->
            runCatching {
                val on = settings.enabled && settings.bassBoost > 0.005f && b.strengthSupported
                if (on) b.setStrength((settings.bassBoost * 1000).toInt().coerceIn(0, 1000).toShort())
                b.enabled = on
            }.onFailure { Log.w(TAG, "bass boost", it) }
        }
        loudness?.let { l ->
            runCatching {
                val on = settings.enabled && settings.loudness > 0.005f
                if (on) l.setTargetGain((settings.loudness * EqualizerSettings.MAX_LOUDNESS_MB).toInt())
                l.enabled = on
            }.onFailure { Log.w(TAG, "loudness", it) }
        }
    }

    fun release() {
        eq?.release()
        bass?.release()
        loudness?.release()
        eq = null
        bass = null
        loudness = null
        session = 0
    }

    private fun <T> create(what: String, make: () -> T): T? =
        runCatching(make).onFailure { Log.w(TAG, "This phone has no $what for apps", it) }.getOrNull()

    private companion object {
        const val TAG = "AuraEqualizer"
    }
}
