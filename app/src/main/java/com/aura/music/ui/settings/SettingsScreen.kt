package com.aura.music.ui.settings

import com.aura.music.ui.components.auraSurface

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.AuraIconSize
import android.text.format.Formatter
import com.aura.music.ui.components.LocalNotices
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.StorageUsage
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.LoudnessLevel
import androidx.compose.animation.AnimatedVisibility
import com.aura.music.domain.model.AudioQuality
import com.aura.music.domain.model.DownloadLimits
import com.aura.music.player.SleepTimerState
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.UiState
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraSwitch
import com.aura.music.ui.components.AuraTextAction
import androidx.compose.ui.semantics.selected
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import kotlin.math.roundToInt
import com.aura.music.ui.components.AuraSlider
import com.aura.music.ui.components.TopBarColumn
import com.aura.music.ui.components.shimmer
import com.aura.music.ui.player.EqualizerSheet
import com.aura.music.ui.player.SleepTimerSheet
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.profile.ProfileAvatar
import com.aura.music.ui.profile.rememberProfile
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.delay

/** The groups of settings. Like the reference layout, Settings is a list of these and each opens its own page. */
enum class SettingsSection(val key: String, val title: Int, val hint: Int, val icon: ImageVector) {
    Display("display", R.string.settings_section_display, R.string.settings_hint_display, AuraIcons.Palette),
    Playback("playback", R.string.settings_section_playback, R.string.settings_hint_playback, AuraIcons.PlayCircle),
    Sound("sound", R.string.settings_section_sound, R.string.settings_hint_sound, AuraIcons.Tune),
    Streaming("streaming", R.string.settings_section_streaming, R.string.settings_hint_streaming, AuraIcons.Wifi),
    Downloads("downloads", R.string.settings_section_downloads, R.string.settings_hint_downloads, AuraIcons.Download),
    Library("library", R.string.settings_section_library, R.string.settings_hint_library, AuraIcons.LibraryOutlined),
    Storage("storage", R.string.settings_section_storage, R.string.settings_hint_storage, AuraIcons.Storage),
    Updates("updates", R.string.settings_section_updates, R.string.settings_hint_updates, AuraIcons.Update),
    ;

    companion object {
        fun of(key: String?): SettingsSection? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Settings. With no [sectionKey]: the list of groups (Look and feel, Playback, …, About).
 * With one: that group's own page — playback (crossfade, keep playing, sleep timer),
 * sound (equalizer), look and feel (colour palettes, see [LookAndFeel]), streaming (quality, data saver, Wi-Fi only), downloads,
 * your library (import, backup), storage (used, clear cache).
 * Every change is saved and applied straight away.
 */
@Composable
fun SettingsScreen(contentPadding: PaddingValues, sectionKey: String? = null) {
    val page = SettingsSection.of(sectionKey)
    val graph = LocalContext.current.appGraph
    val viewModel: SettingsViewModel = viewModel { SettingsViewModel(graph.settings, graph.storage, graph.downloads) }
    val deletingDownloads by viewModel.deletingDownloads.collectAsStateWithLifecycle()
    // Re-measure storage whenever a download finishes or is removed.
    val downloadCount = graph.downloads.all.collectAsStateWithLifecycle().value?.count { it.isDone }
    LaunchedEffect(downloadCount) { if (downloadCount != null) viewModel.refreshStorage() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val clearing by viewModel.clearing.collectAsStateWithLifecycle()
    val sleep by graph.sleepTimer.state.collectAsStateWithLifecycle()
    val applyingDb by graph.loudness.applying.collectAsStateWithLifecycle()
    val playback by graph.player.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    var sleepOpen by remember { mutableStateOf(false) }
    var equalizerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.downloadsDeleted.collect { notices.show(context.getString(R.string.settings_downloads_deleted)) }
    }
    LaunchedEffect(viewModel) {
        viewModel.cleared.collect { bytes ->
            notices.show(context.getString(R.string.storage_cleared, Formatter.formatShortFileSize(context, bytes)))
        }
    }

    TopBarColumn(
        topBar = { PageTopBar(title = stringResource(page?.title ?: R.string.settings_title), onBack = navigator.back) },
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) { topInset ->
        AnimatedContent(
            targetState = settings == null,
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
            label = "settingsLoad",
        ) { loading ->
            val s = settings
            if (loading || s == null) {
                SettingsLoading()
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = if (page == null) 0.dp else 16.dp,
                        end = if (page == null) 0.dp else 16.dp,
                        top = (if (page == null) 8.dp else 12.dp) + topInset,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (page == null) {
                        item(key = "profile") { ProfileCard(onClick = navigator.profile) }
                        items(SettingsSection.entries, key = { it.key }) { section ->
                            CategoryRow(
                                title = stringResource(section.title),
                                hint = stringResource(section.hint),
                                icon = section.icon,
                                onClick = { navigator.settingsSection(section.key) },
                            )
                        }
                        item(key = "setup") {
                            CategoryRow(
                                title = stringResource(R.string.setup_replay),
                                hint = stringResource(R.string.setup_replay_hint),
                                icon = AuraIcons.Refresh,
                                onClick = navigator.replaySetup,
                            )
                        }
                        item(key = "about") {
                            CategoryRow(
                                title = stringResource(R.string.about_title),
                                hint = stringResource(R.string.about_version, appVersion(context)),
                                icon = AuraIcons.Info,
                                onClick = navigator.about,
                            )
                        }
                    }
                    if (page == SettingsSection.Playback) item {
                        SettingsCard {
                            CrossfadeRow(s.crossfadeSeconds) { v -> viewModel.update { it.copy(crossfadeSeconds = v) } }
                            CardDivider()
                            NormalizeSection(s, applyingDb) { change -> viewModel.update(change) }
                            CardDivider()
                            SwitchRow(
                                icon = AuraIcons.AllInclusive,
                                title = stringResource(R.string.settings_keep_playing),
                                subtitle = stringResource(R.string.settings_keep_playing_hint),
                                checked = s.keepPlaying,
                                onChange = { on -> viewModel.update { it.copy(keepPlaying = on) } },
                            )
                            CardDivider()
                            NavRow(
                                icon = AuraIcons.Moon,
                                title = stringResource(R.string.sleep_title),
                                subtitle = sleepStatus(sleep),
                                onClick = { sleepOpen = true },
                            )
                        }
                    }
                    if (page == SettingsSection.Sound) item {
                        SettingsCard {
                            val eq = s.equalizer
                            NavRow(
                                icon = AuraIcons.Tune,
                                title = stringResource(R.string.eq_title),
                                subtitle = when {
                                    !eq.enabled -> stringResource(R.string.settings_off)
                                    eq.preset != null -> stringResource(R.string.settings_eq_on_preset, eq.preset)
                                    else -> stringResource(R.string.settings_eq_on_custom)
                                },
                                onClick = { equalizerOpen = true },
                            )
                        }
                    }
                    if (page == SettingsSection.Display) item {
                        LookAndFeel(s) { change -> viewModel.update(change) }
                    }
                    if (page == SettingsSection.Streaming) item {
                        SettingsCard {
                            QualityPicker(
                                selected = s.audioQuality,
                                title = stringResource(R.string.settings_quality),
                                hint = stringResource(R.string.settings_quality_hint),
                            ) { q -> viewModel.update { it.copy(audioQuality = q) } }
                            CardDivider()
                            SwitchRow(
                                icon = AuraIcons.GraphicEq,
                                title = stringResource(R.string.settings_save_data),
                                subtitle = stringResource(R.string.settings_save_data_hint),
                                checked = s.saveDataOnMobile,
                                onChange = { on -> viewModel.update { it.copy(saveDataOnMobile = on) } },
                            )
                            CardDivider()
                            SwitchRow(
                                icon = AuraIcons.Wifi,
                                title = stringResource(R.string.settings_wifi_only),
                                subtitle = stringResource(R.string.settings_wifi_only_hint),
                                checked = s.wifiOnly,
                                onChange = { on -> viewModel.update { it.copy(wifiOnly = on) } },
                            )
                        }
                    }
                    if (page == SettingsSection.Downloads) item {
                        SettingsCard {
                            SwitchRow(
                                icon = AuraIcons.Wifi,
                                title = stringResource(R.string.settings_download_wifi_only),
                                subtitle = stringResource(R.string.settings_download_wifi_only_hint),
                                checked = s.downloadWifiOnly,
                                onChange = { on -> viewModel.update { it.copy(downloadWifiOnly = on) } },
                            )
                            CardDivider()
                            QualityPicker(
                                selected = s.downloadQuality,
                                title = stringResource(R.string.settings_download_quality),
                                hint = stringResource(R.string.settings_download_quality_hint),
                                icon = AuraIcons.Download,
                            ) { q -> viewModel.update { it.copy(downloadQuality = q) } }
                            CardDivider()
                            DownloadLimitRow(s.downloadLimitBytes) { limit -> viewModel.update { it.copy(downloadLimitBytes = limit) } }
                            CardDivider()
                            DownloadsStorageRow(
                                storage = storage,
                                limitBytes = s.downloadLimitBytes,
                                deleting = deletingDownloads,
                                onDeleteAll = viewModel::deleteAllDownloads,
                            )
                        }
                    }
                    if (page == SettingsSection.Library) item {
                        SettingsCard {
                            NavRow(
                                icon = AuraIcons.Import,
                                title = stringResource(R.string.import_title),
                                subtitle = stringResource(R.string.import_settings_hint),
                                onClick = navigator.importer,
                            )
                            CardDivider()
                            BackupRows()
                        }
                    }
                    if (page == SettingsSection.Updates) item {
                        UpdateSettingsCard(s) { change -> viewModel.update(change) }
                    }
                    if (page == SettingsSection.Storage) item {
                        SettingsCard {
                            StorageSection(storage = storage, clearing = clearing, onClear = viewModel::clearCache, onRetry = viewModel::refreshStorage)
                        }
                    }
                }
            }
        }
    }

    if (sleepOpen) SleepTimerSheet(tint = null, hasSong = playback.current != null, onDismiss = { sleepOpen = false })
    if (equalizerOpen) EqualizerSheet(tint = null, onDismiss = { equalizerOpen = false })
}

/** The app's version name ("0.1.0"), read from the installed app. */
fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

@Composable
private fun sleepStatus(state: SleepTimerState): String = when (state) {
    SleepTimerState.Off -> stringResource(R.string.settings_off)
    SleepTimerState.EndOfSong -> stringResource(R.string.settings_sleep_end_of_song)
    is SleepTimerState.Timed -> {
        // Minutes left, refreshed every few seconds.
        var minutes by remember(state) { mutableStateOf(minutesLeft(state)) }
        LaunchedEffect(state) {
            while (true) {
                minutes = minutesLeft(state)
                delay(5_000)
            }
        }
        stringResource(R.string.settings_sleep_minutes_left, minutes)
    }
}

private fun minutesLeft(state: SleepTimerState.Timed) = ((state.remainingMs() + 59_999) / 60_000).toInt()

// ------------------------------------------------------------------- pieces

/** Top bar of the Settings and About pages, like the reference: back arrow on the left, the title centred. */
@Composable
fun PageTopBar(title: String, onBack: () -> Unit) {
    val haptics = rememberHaptics()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .bouncyClickable(pressedScale = 0.85f, onClickLabel = stringResource(R.string.action_back)) {
                    haptics.tap()
                    onBack()
                },
        ) {
            Icon(AuraIcons.ArrowBack, contentDescription = stringResource(R.string.action_back), modifier = Modifier.size(AuraIconSize.Medium))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
        )
    }
}

/** The top of Settings: avatar, nickname and "View profile". */
@Composable
private fun ProfileCard(onClick: () -> Unit) {
    val profile = rememberProfile()
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .auraSurface(MaterialTheme.shapes.large, AuraTheme.colors.surfaceRaised)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
    ) {
        ProfileAvatar(profile.nickname, profile.photo, 56.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                profile.nickname.ifEmpty { stringResource(R.string.profile_title) },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(stringResource(R.string.profile_view), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
        Icon(AuraIcons.ChevronRight, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
    }
}

/** One line of the Settings list: its icon, the group's name, what's inside, and a › arrow. */
@Composable
private fun CategoryRow(title: String, hint: String, icon: ImageVector, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Icon(AuraIcons.ChevronRight, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
    }
}

/** A rounded card that groups rows. */
@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.large, AuraTheme.colors.surfaceRaised)
            .animateContentSize(),
        content = content,
    )
}

@Composable
internal fun CardDivider() = HorizontalDivider(Modifier.padding(start = 60.dp), color = Color.White.copy(alpha = 0.06f))

@Composable
private fun RowIcon(icon: ImageVector) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f)),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
    }
}

@Composable
private fun RowTexts(title: String, subtitle: String?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Column(modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
    }
}

/** A row that opens something (a sheet or a page). */
@Composable
fun NavRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        RowIcon(icon)
        Spacer(Modifier.width(14.dp))
        RowTexts(title, subtitle, Modifier.weight(1f))
        Icon(AuraIcons.ChevronRight, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
    }
}

@Composable
internal fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, enabled = enabled, role = Role.Switch) {
                haptics.toggle(!checked)
                onChange(!checked)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        RowIcon(icon)
        Spacer(Modifier.width(14.dp))
        RowTexts(title, subtitle, Modifier.weight(1f), enabled)
        Spacer(Modifier.width(8.dp))
        AuraSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { on ->
                haptics.toggle(on)
                onChange(on)
            },
        )
    }
}

/** Crossfade: 0 (off, gapless) to 12 seconds, one-second steps with a tick each. */
@Composable
private fun CrossfadeRow(seconds: Int, onChange: (Int) -> Unit) {
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(AuraIcons.Crossfade)
            Spacer(Modifier.width(14.dp))
            RowTexts(
                title = stringResource(R.string.settings_crossfade),
                subtitle = stringResource(if (seconds == 0) R.string.settings_crossfade_off else R.string.settings_crossfade_on),
                modifier = Modifier.weight(1f),
            )
            AnimatedContent(
                targetState = seconds,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
                label = "crossfadeValue",
            ) { s ->
                Text(
                    if (s == 0) stringResource(R.string.settings_off) else stringResource(R.string.settings_seconds, s),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (s == 0) AuraTheme.colors.textSecondary else Color.White,
                )
            }
        }
        // The thin LYRIX slider, one mark per second; it ticks (haptic) as each second is passed.
        val crossfadeLabel = stringResource(R.string.settings_crossfade)
        val offText = stringResource(R.string.settings_off)
        val resources = LocalContext.current.resources
        AuraSlider(
            value = seconds.toFloat(),
            onValueChange = { v ->
                val s = v.roundToInt().coerceIn(0, AppSettings.MAX_CROSSFADE_SECONDS)
                if (s != seconds) onChange(s)
            },
            range = 0f..AppSettings.MAX_CROSSFADE_SECONDS.toFloat(),
            label = crossfadeLabel,
            valueText = { v -> v.roundToInt().let { if (it == 0) offText else resources.getString(R.string.settings_seconds, it) } },
            marks = (0..AppSettings.MAX_CROSSFADE_SECONDS).map { it.toFloat() },
            snap = { it.roundToInt().toFloat() },
            modifier = Modifier.padding(start = 46.dp),
        )
    }
}

/** Low / Normal / High, with an accent pill that slides to the chosen one. */
@Composable
private fun QualityPicker(
    selected: AudioQuality,
    title: String,
    hint: String,
    icon: ImageVector = AuraIcons.GraphicEq,
    onSelect: (AudioQuality) -> Unit,
) {
    val haptics = rememberHaptics()
    val labels = mapOf(
        AudioQuality.Low to stringResource(R.string.quality_low),
        AudioQuality.Normal to stringResource(R.string.quality_normal),
        AudioQuality.High to stringResource(R.string.quality_high),
    )
    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(icon)
            Spacer(Modifier.width(14.dp))
            RowTexts(title, hint, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        SegmentedPill(
            options = AudioQuality.entries,
            selected = selected,
            label = labels::getValue,
            onSelect = onSelect,
            modifier = Modifier.padding(start = 46.dp),
        )
        Spacer(Modifier.height(10.dp))
        AnimatedContent(
            targetState = selected,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
            label = "qualityNote",
            modifier = Modifier.padding(start = 46.dp),
        ) { q ->
            Text(
                stringResource(
                    when (q) {
                        AudioQuality.Low -> R.string.quality_low_hint
                        AudioQuality.Normal -> R.string.quality_normal_hint
                        AudioQuality.High -> R.string.quality_high_hint
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
            )
        }
    }
}

/**
 * A row of choices with an accent pill that slides to the chosen one (Low/Normal/High,
 * Quiet/Normal/Loud). [enabled] = false dims it and ignores taps.
 */
@Composable
private fun <T> SegmentedPill(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(PillShape)
            .background(Color.White.copy(alpha = 0.07f)),
    ) {
        val segment = maxWidth / options.size
        val offset by animateDpAsState(segment * options.indexOf(selected), spring(dampingRatio = 0.75f, stiffness = 420f), label = "segmentPill")
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .padding(3.dp)
                .clip(PillShape)
                .background(AuraTheme.colors.accent),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { option ->
                val text = label(option)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .bouncyClickable(pressedScale = 0.92f, role = Role.RadioButton, enabled = enabled) {
                            if (option != selected) {
                                haptics.tap()
                                onSelect(option)
                            }
                        }
                        .semantics {
                            contentDescription = text
                            this.selected = option == selected
                        },
                ) {
                    Text(text, style = MaterialTheme.typography.labelLarge, color = if (option == selected) AuraTheme.colors.onAccent else Color.White)
                }
            }
        }
    }
}

/**
 * Settings → Playback → Normalise volume: the switch, Quiet / Normal / Loud with a
 * note on what the chosen one means, and a live line with the gain on the song playing now.
 */
@Composable
private fun NormalizeSection(settings: AppSettings, applyingDb: Float?, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val on = settings.normalizeVolume
    SwitchRow(
        icon = AuraIcons.Speaker,
        title = stringResource(R.string.settings_normalize),
        subtitle = stringResource(R.string.settings_normalize_hint),
        checked = on,
        onChange = { value -> onChange { it.copy(normalizeVolume = value) } },
    )
    val labels = mapOf(
        LoudnessLevel.Quiet to stringResource(R.string.loudness_quiet),
        LoudnessLevel.Normal to stringResource(R.string.loudness_normal),
        LoudnessLevel.Loud to stringResource(R.string.loudness_loud),
    )
    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
        SegmentedPill(
            options = LoudnessLevel.entries,
            selected = settings.loudnessLevel,
            label = labels::getValue,
            onSelect = { level -> onChange { it.copy(loudnessLevel = level) } },
            enabled = on,
            modifier = Modifier.padding(start = 46.dp),
        )
        Spacer(Modifier.height(10.dp))
        AnimatedContent(
            targetState = settings.loudnessLevel,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
            label = "loudnessNote",
            modifier = Modifier.padding(start = 46.dp),
        ) { level ->
            Text(
                stringResource(
                    when (level) {
                        LoudnessLevel.Quiet -> R.string.loudness_quiet_hint
                        LoudnessLevel.Normal -> R.string.loudness_normal_hint
                        LoudnessLevel.Loud -> R.string.loudness_loud_hint
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
                modifier = Modifier.graphicsLayer { alpha = if (on) 1f else 0.5f },
            )
        }
        // "Applying +2.1 dB to this song": only while on and a song is playing.
        AnimatedVisibility(visible = on && applyingDb != null, modifier = Modifier.padding(start = 46.dp)) {
            val db = applyingDb ?: 0f
            Text(
                stringResource(R.string.settings_normalize_applying, String.format(java.util.Locale.US, "%+.1f", db)),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.accentOnDark,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// The storage chart: five colours that stay easy to tell apart, the same in every palette.
private val ImagesColor = Color(0xFF8D6BFF)
private val LyricsColor = Color(0xFFFFB938)
private val OtherColor = Color(0xFF1FB8E0)
private val LibraryColor = Color.White.copy(alpha = 0.35f)
private val DownloadsColor = Color(0xFF00B89C)

/** Storage used, as a coloured bar with a legend, and the "Clear cache" button. */
@Composable
private fun StorageSection(storage: UiState<StorageUsage>, clearing: Boolean, onClear: () -> Unit, onRetry: () -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(AuraIcons.Storage)
            Spacer(Modifier.width(14.dp))
            val total = (storage as? UiState.Success)?.data?.totalBytes
            RowTexts(
                stringResource(R.string.storage_title),
                if (total != null) stringResource(R.string.storage_total, size(total)) else null,
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(14.dp))
        when (storage) {
            UiState.Loading -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(12.dp).shimmer(PillShape))
                Box(Modifier.fillMaxWidth(0.6f).height(14.dp).shimmer())
                Box(Modifier.fillMaxWidth(0.5f).height(14.dp).shimmer())
            }
            is UiState.Error -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.storage_error), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, modifier = Modifier.weight(1f))
                AuraTextAction(text = stringResource(R.string.action_try_again), onClick = onRetry)
            }
            is UiState.Success -> {
                val u = storage.data
                StorageBar(u)
                Spacer(Modifier.height(12.dp))
                LegendRow(DownloadsColor, stringResource(R.string.storage_downloads), size(u.downloadsBytes))
                LegendRow(ImagesColor, stringResource(R.string.storage_images), size(u.imagesBytes))
                LegendRow(LyricsColor, stringResource(R.string.storage_lyrics), size(u.lyricsBytes))
                LegendRow(OtherColor, stringResource(R.string.storage_other), size(u.otherCacheBytes))
                LegendRow(LibraryColor, stringResource(R.string.storage_library), size(u.libraryBytes))
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.storage_clear_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textSecondary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    AnimatedContent(targetState = clearing, label = "clearing") { busy ->
                        if (busy) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            AuraButton(text = stringResource(R.string.storage_clear), onClick = { confirm = true }, style = AuraButtonStyle.Secondary, compact = true)
                        }
                    }
                }
                if (confirm) {
                    AuraDialog(
                        title = stringResource(R.string.storage_clear_title),
                        message = stringResource(R.string.storage_clear_message, size(u.cacheBytes)),
                        confirmLabel = stringResource(R.string.storage_clear),
                        onConfirm = {
                            confirm = false
                            onClear()
                        },
                        onDismiss = { confirm = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageBar(u: StorageUsage) {
    val total = u.totalBytes.coerceAtLeast(1).toFloat()
    // Each part grows to its share (a tiny minimum so non-empty parts stay visible).
    val parts = listOf(u.downloadsBytes to DownloadsColor, u.imagesBytes to ImagesColor, u.lyricsBytes to LyricsColor, u.otherCacheBytes to OtherColor, u.libraryBytes to LibraryColor)
    Row(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(PillShape)
            .background(Color.White.copy(alpha = 0.06f)),
    ) {
        parts.forEach { (bytes, color) ->
            val share by animateFloatAsState(if (bytes > 0) (bytes / total).coerceAtLeast(0.015f) else 0f, tween(700), label = "storageShare")
            if (share > 0f) Box(Modifier.weight(share).fillMaxHeight().background(color))
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, color = AuraTheme.colors.textSecondary)
    }
}

@Composable
private fun SettingsLoading() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(4) {
            Box(Modifier.fillMaxWidth(0.3f).height(12.dp).shimmer())
            Box(Modifier.fillMaxWidth().height(72.dp).shimmer(RoundedCornerShape(18.dp)))
        }
    }
}

/** "Storage limit for downloads": No limit / 1 / 2 / 5 / 10 / 20 GB, picked in a small dialog. */
@Composable
private fun DownloadLimitRow(limitBytes: Long, onChange: (Long) -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var open by remember { mutableStateOf(false) }
    fun label(bytes: Long) = if (bytes <= 0) context.getString(R.string.settings_download_limit_none) else Formatter.formatShortFileSize(context, bytes)
    NavRow(
        icon = AuraIcons.Storage,
        title = stringResource(R.string.settings_download_limit),
        subtitle = label(limitBytes),
        onClick = { open = true },
    )
    if (open) {
        // A list of choices: tapping one picks it and closes (so only Cancel is a button).
        AuraDialog(
            title = stringResource(R.string.settings_download_limit),
            message = stringResource(R.string.settings_download_limit_hint),
            onDismiss = { open = false },
            confirmLabel = null,
            onConfirm = {},
        ) { dialog ->
            DownloadLimits.choices.forEach { choice ->
                val selected = choice == limitBytes
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .bouncyClickable(pressedScale = 0.98f, role = Role.RadioButton) {
                            haptics.tap()
                            onChange(choice)
                            dialog.close { open = false }
                        }
                        .semantics { this.selected = selected },
                ) {
                    Text(
                        label(choice),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) AuraTheme.colors.accentOnDark else Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) Icon(AuraIcons.Check, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Small))
                }
            }
        }
    }
}

/** How much the downloads take (with a bar against the limit, if one is set) and "Delete all downloads". */
@Composable
private fun DownloadsStorageRow(storage: UiState<StorageUsage>, limitBytes: Long, deleting: Boolean, onDeleteAll: () -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val usage = (storage as? UiState.Success)?.data

    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(AuraIcons.DownloadDone)
            Spacer(Modifier.width(14.dp))
            if (usage == null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth(0.5f).height(14.dp).shimmer())
                    Box(Modifier.fillMaxWidth(0.35f).height(12.dp).shimmer())
                }
            } else {
                RowTexts(
                    stringResource(R.string.settings_downloads_used, size(usage.downloadsBytes)),
                    stringResource(R.string.settings_downloads_free, size(usage.freeBytes)),
                    Modifier.weight(1f),
                )
            }
        }
        if (usage != null && limitBytes > 0) {
            // How full the owner's limit is (turns red when nearly full).
            val share by animateFloatAsState((usage.downloadsBytes.toFloat() / limitBytes).coerceIn(0f, 1f), tween(700), label = "limitShare")
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .padding(start = 46.dp)
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(PillShape)
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(share)
                        .fillMaxHeight()
                        .clip(PillShape)
                        .background(if (share >= 0.95f) AuraTones.Error else AuraTheme.colors.accentLine),
                )
            }
        }
        if (usage != null && usage.downloadsBytes > 0) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.padding(start = 34.dp)) {
                AnimatedContent(targetState = deleting, label = "deletingDownloads") { busy ->
                    if (busy) {
                        CircularProgressIndicator(Modifier.padding(8.dp).size(22.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        AuraTextAction(
                            text = stringResource(R.string.settings_downloads_delete_all),
                            onClick = { confirm = true },
                            color = AuraTones.Error,
                            icon = AuraIcons.Delete,
                        )
                    }
                }
            }
        }
    }
    if (confirm && usage != null) {
        AuraDialog(
            title = stringResource(R.string.settings_downloads_delete_all_title),
            message = stringResource(R.string.settings_downloads_delete_all_message, size(usage.downloadsBytes)),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                confirm = false
                onDeleteAll()
            },
            onDismiss = { confirm = false },
        )
    }
}

/** Settings > Updates: the two switches and "Check for updates" (also on About). */
@Composable
internal fun UpdateSettingsCard(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val updates = LocalContext.current.appGraph.updates
    val checkedAt by updates.lastCheckedAt.collectAsStateWithLifecycle()
    SettingsCard {
        SwitchRow(
            icon = AuraIcons.Refresh,
            title = stringResource(R.string.update_auto_checks),
            subtitle = stringResource(R.string.update_auto_checks_hint),
            checked = s.autoUpdateChecks,
            onChange = { on -> onChange { it.copy(autoUpdateChecks = on) } },
        )
        CardDivider()
        SwitchRow(
            icon = AuraIcons.Wifi,
            title = stringResource(R.string.update_wifi_only),
            subtitle = stringResource(R.string.update_wifi_only_hint),
            checked = s.updateWifiOnly,
            onChange = { on -> onChange { it.copy(updateWifiOnly = on) } },
        )
        CardDivider()
        NavRow(
            icon = AuraIcons.Update,
            title = stringResource(R.string.update_check_now),
            subtitle = com.aura.music.ui.update.lastChecked(checkedAt),
            onClick = {
                updates.checkNow()
                updates.requestSheet()
            },
        )
    }
}
