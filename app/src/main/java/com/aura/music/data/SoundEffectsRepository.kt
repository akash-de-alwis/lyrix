package com.aura.music.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.soundEffectsStore by preferencesDataStore(
    name = "sound_effects",
    // A damaged settings file just goes back to the defaults instead of crashing.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * The slowed + reverb settings. There is one live copy in memory that the
 * screens and the background player both watch, so a tap or a slider move is
 * heard instantly; it is saved to the phone in the background (at most a few
 * times a second while a slider is being dragged).
 */
class SoundEffectsRepository(context: Context) {

    private val store = context.applicationContext.soundEffectsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow<EffectSettings?>(null)

    /** null for the few milliseconds until the saved settings have been read. */
    val settings: StateFlow<EffectSettings?> = _settings.asStateFlow()

    init {
        scope.launch {
            val saved = runCatching { fromPreferences(store.data.first()) }.getOrNull() ?: EffectSettings()
            _settings.compareAndSet(null, saved)
            var lastSaved = saved
            _settings.filterNotNull().conflate().collect { latest ->
                if (latest != lastSaved) {
                    runCatching { store.edit { it.write(latest) } }
                    lastSaved = latest
                    delay(SAVE_EVERY_MS) // newer changes wait (conflate keeps only the newest)
                }
            }
        }
    }

    /** Changes the settings (ignored in the moment before they've loaded). */
    fun update(transform: (EffectSettings) -> EffectSettings) {
        _settings.update { current -> current?.let(transform) }
    }

    private fun MutablePreferences.write(s: EffectSettings) {
        this[Enabled] = s.enabled
        this[Scope] = s.scope.name
        if (s.songId != null) this[SongId] = s.songId else remove(SongId)
        this[Preset] = s.preset.name
        this[BasePreset] = s.basePreset.name
        this[Speed] = s.speed
        this[Reverb] = s.reverb
        this[RoomSize] = s.roomSize
        this[Damping] = s.damping
        this[Width] = s.width
    }

    internal companion object {
        private const val SAVE_EVERY_MS = 250L
        private val Enabled = booleanPreferencesKey("enabled")
        private val Scope = stringPreferencesKey("scope")
        private val SongId = stringPreferencesKey("song_id")
        private val Preset = stringPreferencesKey("preset")
        private val BasePreset = stringPreferencesKey("base_preset")
        private val Speed = floatPreferencesKey("speed")
        private val Reverb = floatPreferencesKey("reverb")
        private val RoomSize = floatPreferencesKey("room_size")
        private val Damping = floatPreferencesKey("damping")
        private val Width = floatPreferencesKey("width")

        /** Reads the saved settings. Anything missing (first start) means the effect is OFF. */
        internal fun fromPreferences(prefs: Preferences): EffectSettings = with(prefs) {
            val preset = enumOr(this[Preset], EffectPreset.SlowedReverb)
            val basePreset = enumOr(this[BasePreset], EffectPreset.SlowedReverb)
            // Settings saved before Damping / Stereo width were sliders: use the chosen preset's own values.
            val presetSound = EffectPresets.sound(if (preset == EffectPreset.Custom) basePreset else preset)
            EffectSettings(
                enabled = this[Enabled] ?: false,
                scope = enumOr(this[Scope], EffectScope.AllSongs),
                songId = this[SongId],
                preset = preset,
                basePreset = basePreset,
                speed = (this[Speed] ?: EffectPresets.SlowedReverb.speed).coerceIn(EffectPresets.MIN_SPEED, EffectPresets.MAX_SPEED),
                reverb = (this[Reverb] ?: EffectPresets.SlowedReverb.reverb).coerceIn(0f, 1f),
                roomSize = (this[RoomSize] ?: EffectPresets.SlowedReverb.roomSize).coerceIn(0f, 1f),
                damping = (this[Damping] ?: presetSound.damping).coerceIn(0f, 1f),
                width = (this[Width] ?: presetSound.width).coerceIn(0f, 1f),
            )
        }

        private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
            name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: fallback
    }
}
