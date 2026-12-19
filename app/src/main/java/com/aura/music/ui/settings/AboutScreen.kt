package com.aura.music.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.update.Changelog
import com.aura.music.data.update.UpdateConfig
import com.aura.music.data.update.UpdateStatus
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraLogo
import com.aura.music.ui.components.AuraLogoAssemble
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.TopBarColumn
import com.aura.music.ui.components.auraSurface
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.update.Notes
import com.aura.music.ui.update.lastChecked
import com.aura.music.ui.update.manifest
import com.aura.music.ui.update.problemText
import com.aura.music.util.AppInfo
import com.aura.music.util.DeveloperInfo

/**
 * About LYRIX (Phase 10): the logo and version, who made it, updates, what's new, highlights,
 * privacy, credits and licences, the legal notice and "Copy app info". Every card is an
 * [auraSurface], so it looks right in Classic and Glass and follows the palette.
 * Tapping the version number 7 times shows the hidden Developer options.
 */
@Composable
fun AboutScreen(contentPadding: PaddingValues) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val graph = context.appGraph
    val updates = graph.updates
    val notices = LocalNotices.current
    val devOptions by updates.developerOptions.collectAsStateWithLifecycle()
    val changelog = remember { Changelog.load(context) }
    val versionName = remember { AppInfo.versionName(context) }
    val versionCode = remember { AppInfo.versionCode(context) }
    var replay by remember { mutableIntStateOf(0) }
    var taps by remember { mutableIntStateOf(0) }

    TopBarColumn(
        topBar = { PageTopBar(title = stringResource(R.string.about_title), onBack = navigator.back) },
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) { topInset ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp + topInset, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        ) {
            // ── Hero ──
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                AuraLogoAssemble(
                    96.dp,
                    replay = replay,
                    modifier = Modifier.bouncyClickable(pressedScale = 0.94f) { replay++ },
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                // Tap 7 times: hidden Developer options (to move the update address later).
                val haptics = rememberHaptics()
                Text(
                    stringResource(R.string.about_version_build, versionName, versionCode.toString()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTheme.colors.textSecondary,
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .bouncyClickable(pressedScale = 0.97f, role = Role.Button) {
                            haptics.tap()
                            if (devOptions) return@bouncyClickable
                            taps++
                            when {
                                taps >= 7 -> {
                                    updates.setDeveloperOptions(true)
                                    notices.show(context.getString(R.string.about_dev_unlocked))
                                }
                                taps >= 4 -> notices.show(context.getString(R.string.about_dev_taps_left, 7 - taps))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.about_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }

            DeveloperCard()
            UpdatesCard()
            WhatsNewCard(changelog, versionName)

            SectionTitle(stringResource(R.string.about_highlights))
            Highlights()

            AboutCard {
                CardHeading(AuraIcons.Privacy, stringResource(R.string.about_privacy))
                BodyText(stringResource(R.string.about_privacy_body))
                Spacer(Modifier.height(10.dp))
                BodyText(stringResource(R.string.about_privacy_contacts))
                Spacer(Modifier.height(6.dp))
                Notes(
                    listOf(
                        stringResource(R.string.about_privacy_youtube),
                        stringResource(R.string.about_privacy_lrclib),
                        stringResource(R.string.about_privacy_wikipedia),
                        stringResource(R.string.about_privacy_updates),
                    ),
                )
            }

            CreditsCard(onLicenses = navigator.licenses)

            OpenSourceCard()

            AboutCard {
                CardHeading(AuraIcons.Legal, stringResource(R.string.about_legal))
                BodyText(stringResource(R.string.about_legal_body))
            }

            if (devOptions) DeveloperOptionsCard()

            // ── Footer ──
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(
                    stringResource(R.string.about_made_by, DeveloperInfo.NAME),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTheme.colors.textSecondary,
                )
                Spacer(Modifier.height(12.dp))
                AuraButton(
                    stringResource(R.string.about_copy_info),
                    onClick = {
                        copyToClipboard(context, AppInfo.summary(context))
                        notices.show(context.getString(R.string.about_copied))
                    },
                    style = AuraButtonStyle.Secondary,
                    icon = AuraIcons.Copy,
                    compact = true,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ cards

/** A rounded card (solid in Classic, the same content surface in Glass). */
@Composable
private fun AboutCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.large, AuraTheme.colors.surfaceRaised)
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.textSecondary,
        letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}

@Composable
private fun CardHeading(icon: ImageVector, text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Icon(icon, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
private fun BodyText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)

@Composable
private fun DeveloperCard() {
    val context = LocalContext.current
    AboutCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Avatar: the LYRIX mark in a soft circle.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
            ) { AuraLogo(30.dp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.about_developer).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = AuraTheme.colors.textSecondary,
                    letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
                )
                Text(DeveloperInfo.NAME, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.about_copyright, DeveloperInfo.COPYRIGHT_YEAR.toString(), DeveloperInfo.NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textSecondary,
                )
            }
        }
        // Only the links that are filled in (DeveloperInfo); none for now.
        val links = listOf(
            Triple(AuraIcons.Website, R.string.about_link_website, DeveloperInfo.WEBSITE),
            Triple(AuraIcons.GitHub, R.string.about_link_github, DeveloperInfo.GITHUB),
            Triple(AuraIcons.Instagram, R.string.about_link_instagram, DeveloperInfo.INSTAGRAM),
            Triple(AuraIcons.Email, R.string.about_link_email, DeveloperInfo.EMAIL),
        ).filter { it.third.isNotBlank() }
        if (links.isNotEmpty()) Spacer(Modifier.height(8.dp))
        links.forEach { (icon, label, value) ->
            LinkRow(icon, stringResource(label), value.removePrefix("https://").removePrefix("mailto:")) {
                val uri = if (label == R.string.about_link_email) Uri.parse("mailto:$value") else Uri.parse(value)
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .bouncyClickable(pressedScale = 0.98f) { haptics.tap(); onClick() },
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(AuraIconSize.Small))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(104.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(AuraIcons.ExternalLink, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(16.dp))
    }
}

/** Up to date + last check + Check for updates + the automatic switch, or the available update. */
@Composable
private fun UpdatesCard() {
    val context = LocalContext.current
    val graph = context.appGraph
    val updates = graph.updates
    val status by updates.status.collectAsStateWithLifecycle()
    val checkedAt by updates.lastCheckedAt.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val known by updates.latestKnown.collectAsStateWithLifecycle()
    // After a restart nothing is "happening", but the last check may still have found a newer version.
    val manifest = (status.manifest() ?: known.takeIf { status is UpdateStatus.Idle })
        ?.takeIf { it.versionCode > updates.installedVersionCode }

    AboutCard {
        if (manifest != null) {
            // An update takes over the card.
            CardHeading(AuraIcons.Update, stringResource(R.string.update_available_short, manifest.versionName))
            if (status is UpdateStatus.Failed) {
                BodyText(problemText((status as UpdateStatus.Failed).problem))
                Spacer(Modifier.height(12.dp))
            }
            AuraButton(stringResource(R.string.update_view), onClick = updates::requestSheet, modifier = Modifier.fillMaxWidth(), icon = AuraIcons.Update)
            return@AboutCard
        }
        val checking = status is UpdateStatus.Checking
        // "Up to date" only once a check has really answered; before that the card just says "Updates".
        val confirmed = status is UpdateStatus.UpToDate || (status is UpdateStatus.Idle && checkedAt > 0L)
        CardHeading(
            when {
                status is UpdateStatus.Failed -> AuraIcons.Warning
                confirmed -> AuraIcons.Verified
                else -> AuraIcons.Update
            },
            when {
                status is UpdateStatus.Checking -> stringResource(R.string.update_checking)
                confirmed -> stringResource(R.string.update_up_to_date)
                else -> stringResource(R.string.about_updates)
            },
        )
        if (status is UpdateStatus.Failed) {
            BodyText(problemText((status as UpdateStatus.Failed).problem))
            Spacer(Modifier.height(4.dp))
        }
        Text(lastChecked(checkedAt), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        Spacer(Modifier.height(12.dp))
        AuraButton(
            stringResource(if (status is UpdateStatus.Failed) R.string.update_retry else R.string.update_check_now),
            onClick = updates::checkNow,
            modifier = Modifier.fillMaxWidth(),
            style = AuraButtonStyle.Secondary,
            loading = checking,
            icon = AuraIcons.Refresh,
        )
        settings?.let { s ->
            Spacer(Modifier.height(4.dp))
            Box(Modifier.bleed(14.dp)) {
                SwitchRow(
                    icon = AuraIcons.Refresh,
                    title = stringResource(R.string.update_auto_checks),
                    subtitle = stringResource(R.string.update_auto_checks_hint),
                    checked = s.autoUpdateChecks,
                    onChange = { on -> graph.settings.update { it.copy(autoUpdateChecks = on) } },
                )
            }
        }
    }
}

/** The installed version's notes (bundled CHANGELOG.md), and earlier versions folded away. */
@Composable
private fun WhatsNewCard(changelog: List<com.aura.music.data.update.ChangelogEntry>, versionName: String) {
    val current = Changelog.notesFor(changelog, versionName)
    val earlier = changelog.filter { it.versionName != versionName }
    var showEarlier by rememberSaveable { mutableStateOf(false) }
    AboutCard {
        CardHeading(AuraIcons.Info, stringResource(R.string.about_whats_new), trailing = {
            Text(versionName, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        })
        if (current == null || current.notes.isEmpty()) BodyText(stringResource(R.string.about_no_notes)) else Notes(current.notes)
        if (earlier.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            ExpandRow(stringResource(R.string.about_earlier_versions), showEarlier) { showEarlier = !showEarlier }
            AnimatedVisibility(showEarlier, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                    earlier.forEach { e ->
                        Column {
                            Text(
                                listOfNotNull(e.versionName, e.date).joinToString(" · "),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                            if (e.notes.isEmpty()) BodyText(stringResource(R.string.about_no_notes)) else Notes(e.notes)
                        }
                    }
                }
            }
        }
    }
}

/** A "show more" line with a turning arrow. */
@Composable
private fun ExpandRow(label: String, open: Boolean, onToggle: () -> Unit) {
    val haptics = rememberHaptics()
    val turn by animateFloatAsState(if (open) 180f else 0f, if (LocalReduceMotion.current) tween(0) else tween(200), label = "expandArrow")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .bouncyClickable(pressedScale = 0.98f, role = Role.Button) { haptics.tap(); onToggle() },
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = AuraTheme.colors.accentOnDark, modifier = Modifier.weight(1f))
        Icon(AuraIcons.ChevronDown, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Small).rotate(turn))
    }
}

/** Six small cards, two per row, each with an icon that shows what the feature does. */
@Composable
private fun Highlights() {
    val items = listOf(
        Triple(AuraIcons.SlowedReverbOn, R.string.about_hl_slowed, R.string.about_hl_slowed_hint),
        Triple(AuraIcons.Lyrics, R.string.about_hl_lyrics, R.string.about_hl_lyrics_hint),
        Triple(AuraIcons.Languages, R.string.about_hl_sinhala, R.string.about_hl_sinhala_hint),
        Triple(AuraIcons.DownloadDone, R.string.about_hl_offline, R.string.about_hl_offline_hint),
        Triple(AuraIcons.Speaker, R.string.about_hl_volume, R.string.about_hl_volume_hint),
        Triple(AuraIcons.Palette, R.string.about_hl_themes, R.string.about_hl_themes_hint),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (icon, title, hint) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceRaised)
                            .padding(14.dp),
                    ) {
                        Icon(icon, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Medium))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 2, minLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditsCard(onLicenses: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    AboutCard {
        CardHeading(AuraIcons.Code, stringResource(R.string.about_credits))
        ExpandRow(stringResource(R.string.about_sources), open) { open = !open }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Credit(stringResource(R.string.about_music), stringResource(R.string.about_music_detail))
                Credit(stringResource(R.string.about_lyrics), stringResource(R.string.about_lyrics_detail))
                Credit(stringResource(R.string.about_fonts), stringResource(R.string.about_fonts_detail))
                Credit(stringResource(R.string.about_icons), stringResource(R.string.about_icons_detail))
                Credit(stringResource(R.string.about_built_with), stringResource(R.string.about_built_with_detail))
            }
        }
        Box(Modifier.bleed(14.dp)) {
            NavRow(
                icon = AuraIcons.Code,
                title = stringResource(R.string.about_licenses),
                subtitle = stringResource(R.string.about_licenses_hint),
                onClick = onLicenses,
            )
        }
    }
}

/** Licence (GPL-3.0), where the source code lives, and the NewPipe Extractor credit. */
@Composable
private fun OpenSourceCard() {
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    AboutCard {
        CardHeading(AuraIcons.Legal, stringResource(R.string.about_open_source))
        BodyText(stringResource(R.string.about_open_source_body))
        Spacer(Modifier.height(8.dp))
        LinkRow(AuraIcons.Legal, stringResource(R.string.about_licence_label), stringResource(R.string.about_licence_value)) {
            open(UpdateConfig.LICENSE_URL)
        }
        LinkRow(AuraIcons.GitHub, stringResource(R.string.about_source_label), UpdateConfig.SOURCE_CODE_URL.removePrefix("https://")) {
            open(UpdateConfig.SOURCE_CODE_URL)
        }
        Spacer(Modifier.height(8.dp))
        Credit(stringResource(R.string.about_newpipe), stringResource(R.string.about_newpipe_detail))
    }
}

@Composable
private fun Credit(title: String, detail: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
    }
}

/** Hidden: another address for update.json (if hosting ever moves). */
@Composable
private fun DeveloperOptionsCard() {
    val context = LocalContext.current
    val updates = context.appGraph.updates
    val notices = LocalNotices.current
    val saved by updates.manifestOverride.collectAsStateWithLifecycle()
    var text by rememberSaveable(saved) { mutableStateOf(saved.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    val badUrl = stringResource(R.string.about_dev_url_bad)
    val focus = LocalFocusManager.current
    AboutCard {
        CardHeading(AuraIcons.Wrench, stringResource(R.string.about_dev_title))
        Text(stringResource(R.string.about_dev_url), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.about_dev_url_hint), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        AuraTextField(
            value = text,
            onValueChange = { text = it; error = null },
            placeholder = UpdateConfig.DEFAULT_MANIFEST_URL,
            error = error,
            singleLine = false,
            textStyle = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuraButton(
                stringResource(R.string.about_dev_save),
                onClick = {
                    focus.clearFocus() // closes the keyboard
                    if (updates.setManifestOverride(text)) notices.show(context.getString(R.string.about_dev_saved)) else error = badUrl
                },
                compact = true,
            )
            AuraButton(
                stringResource(R.string.about_dev_reset),
                onClick = { focus.clearFocus(); text = ""; updates.setManifestOverride(null); notices.show(context.getString(R.string.about_dev_saved)) },
                style = AuraButtonStyle.Secondary,
                compact = true,
            )
        }
        AuraTextAction(
            stringResource(R.string.about_dev_hide),
            onClick = { updates.setDeveloperOptions(false) },
            color = AuraTheme.colors.textSecondary,
        )
    }
}

/** Lets a row (which has its own 14 dp side padding) reach the card's edges. */
private fun Modifier.bleed(by: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val wide = if (constraints.hasBoundedWidth) constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra) else constraints
    val placeable = measurable.measure(wide)
    layout(placeable.width - extra, placeable.height) { placeable.place(-extra / 2, 0) }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("LYRIX app info", text))
}
