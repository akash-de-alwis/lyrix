package com.aura.music.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.EqualizerSettings
import com.aura.music.domain.model.LoudnessLevel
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private val Context.appSettingsStore by preferencesDataStore(
    name = "app_settings",
    // A damaged settings file just goes back to the defaults instead of crashing.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * The Settings screen's choices. Like the sound-effect settings, one live copy
 * sits in memory (screens and the background player both read it, so changes
 * apply instantly) and is saved to the phone in the background.
 */
class SettingsRepository(context: Context) {

    private val store = context.applicationContext.appSettingsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _settings = MutableStateFlow<AppSettings?>(null)

    /** null for the few milliseconds until the saved settings have been read. */
    val settings: StateFlow<AppSettings?> = _settings.asStateFlow()

    /** The settings, or the defaults if they haven't loaded yet (for code that can't wait). */
    val current: AppSettings get() = _settings.value ?: AppSettings()

    /**
     * The settings for background threads that may block: on a cold start (e.g. the
     * player woken by headphones) it waits a moment for them to load, so "Wi-Fi only"
     * and the quality choice are respected even for the very first song.
     */
    fun currentBlocking(): AppSettings = _settings.value
        ?: runBlocking { withTimeoutOrNull(LOAD_WAIT_MS) { settings.filterNotNull().first() } }
        ?: AppSettings()

    init {
        scope.launch {
            val saved = runCatching { store.data.first().toSettings() }.getOrNull() ?: AppSettings()
            _settings.compareAndSet(null, saved)
            var lastSaved = saved
            _settings.filterNotNull().conflate().collect { latest ->
                if (latest != lastSaved) {
                    runCatching { store.edit { it.write(latest) } }
                    lastSaved = latest
                    delay(SAVE_EVERY_MS) // sliders: save at most a few times a second
                }
            }
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        _settings.update { current -> current?.let(transform) }
    }

    fun updateEqualizer(transform: (EqualizerSettings) -> EqualizerSettings) =
        update { it.copy(equalizer = transform(it.equalizer)) }

    private fun Preferences.toSettings() = AppSettings(
        crossfadeSeconds = (this[Crossfade] ?: 0).coerceIn(0, AppSettings.MAX_CROSSFADE_SECONDS),
        audioQuality = AudioQuality.entries.firstOrNull { it.name == this[Quality] } ?: AudioQuality.High,
        saveDataOnMobile = this[SaveData] ?: false,
        wifiOnly = this[WifiOnly] ?: false,
        keepPlaying = this[KeepPlaying] ?: true,
        equalizer = EqualizerSettings(
            enabled = this[EqEnabled] ?: false,
            preset = this[EqPreset],
            bandLevels = this[EqBands]?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty(),
            bassBoost = (this[EqBass] ?: 0f).coerceIn(0f, 1f),
            loudness = (this[EqLoudness] ?: 0f).coerceIn(0f, 1f),
        ),
        downloadWifiOnly = this[DownloadWifiOnly] ?: false,
        downloadQuality = AudioQuality.entries.firstOrNull { it.name == this[DownloadQuality] } ?: AudioQuality.High,
        downloadLimitBytes = (this[DownloadLimit] ?: 0L).coerceAtLeast(0L),
        reduceAnimations = this[ReduceAnimations] ?: false,
        paletteId = this[PaletteId] ?: AppSettings.DEFAULT_PALETTE,
        pureBlack = this[PureBlack] ?: false,
        paletteInPlayer = this[PaletteInPlayer] ?: false,
        matchIconToPalette = this[MatchIcon] ?: false,
        iconSwitchExplained = this[IconExplained] ?: false,
        normalizeVolume = this[NormalizeVolume] ?: true,
        loudnessLevel = LoudnessLevel.entries.firstOrNull { it.name == this[LoudnessLevelKey] } ?: LoudnessLevel.Normal,
        appStyle = AppStyle.entries.firstOrNull { it.name == this[AppStyleKey] } ?: AppStyle.Classic,
        glassIntensity = GlassIntensity.entries.firstOrNull { it.name == this[GlassIntensityKey] } ?: GlassIntensity.Subtle,
        reduceTransparency = this[ReduceTransparency] ?: false,
        autoUpdateChecks = this[AutoUpdateChecks] ?: true,
        updateWifiOnly = this[UpdateWifiOnly] ?: true,
    )

    private fun MutablePreferences.write(s: AppSettings) {
        this[Crossfade] = s.crossfadeSeconds
        this[Quality] = s.audioQuality.name
        this[SaveData] = s.saveDataOnMobile
        this[WifiOnly] = s.wifiOnly
        this[KeepPlaying] = s.keepPlaying
        this[EqEnabled] = s.equalizer.enabled
        if (s.equalizer.preset != null) this[EqPreset] = s.equalizer.preset else remove(EqPreset)
        this[EqBands] = s.equalizer.bandLevels.joinToString(",")
        this[EqBass] = s.equalizer.bassBoost
        this[EqLoudness] = s.equalizer.loudness
        this[DownloadWifiOnly] = s.downloadWifiOnly
        this[DownloadQuality] = s.downloadQuality.name
        this[DownloadLimit] = s.downloadLimitBytes
        this[ReduceAnimations] = s.reduceAnimations
        this[PaletteId] = s.paletteId
        this[PureBlack] = s.pureBlack
        this[PaletteInPlayer] = s.paletteInPlayer
        this[MatchIcon] = s.matchIconToPalette
        this[IconExplained] = s.iconSwitchExplained
        this[NormalizeVolume] = s.normalizeVolume
        this[LoudnessLevelKey] = s.loudnessLevel.name
        this[AppStyleKey] = s.appStyle.name
        this[GlassIntensityKey] = s.glassIntensity.name
        this[ReduceTransparency] = s.reduceTransparency
        this[AutoUpdateChecks] = s.autoUpdateChecks
        this[UpdateWifiOnly] = s.updateWifiOnly
    }

    private companion object {
        const val SAVE_EVERY_MS = 250L
        const val LOAD_WAIT_MS = 2_000L
        val Crossfade = intPreferencesKey("crossfade_seconds")
        val Quality = stringPreferencesKey("audio_quality")
        val SaveData = booleanPreferencesKey("save_data_on_mobile")
        val WifiOnly = booleanPreferencesKey("wifi_only")
        val KeepPlaying = booleanPreferencesKey("keep_playing")
        val EqEnabled = booleanPreferencesKey("eq_enabled")
        val EqPreset = stringPreferencesKey("eq_preset")
        val EqBands = stringPreferencesKey("eq_bands")
        val EqBass = floatPreferencesKey("eq_bass")
        val EqLoudness = floatPreferencesKey("eq_loudness")
        val DownloadWifiOnly = booleanPreferencesKey("download_wifi_only")
        val DownloadQuality = stringPreferencesKey("download_quality")
        val DownloadLimit = longPreferencesKey("download_limit_bytes")
        val ReduceAnimations = booleanPreferencesKey("reduce_animations")
        val PaletteId = stringPreferencesKey("palette_id")
        val PureBlack = booleanPreferencesKey("pure_black")
        val PaletteInPlayer = booleanPreferencesKey("palette_in_player")
        val MatchIcon = booleanPreferencesKey("match_icon_to_palette")
        val IconExplained = booleanPreferencesKey("icon_switch_explained")
        val NormalizeVolume = booleanPreferencesKey("normalize_volume")
        val LoudnessLevelKey = stringPreferencesKey("loudness_level")
        val AppStyleKey = stringPreferencesKey("app_style")
        val GlassIntensityKey = stringPreferencesKey("glass_intensity")
        val ReduceTransparency = booleanPreferencesKey("reduce_transparency")
        val AutoUpdateChecks = booleanPreferencesKey("auto_update_checks")
        val UpdateWifiOnly = booleanPreferencesKey("update_wifi_only")
    }
}
