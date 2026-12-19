package com.aura.music.ui.update

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.update.ChangelogEntry
import com.aura.music.data.update.UpdateManifest
import com.aura.music.data.update.UpdateProblem
import com.aura.music.data.update.UpdateStatus
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraLogo
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.components.auraSurface
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.PillShape

// ─────────────────────────────────────────────────────────────────────────────
// In-app updates (Phase 10): the update sheet, "What's new" after an update and the banners.
// All the work is done by UpdateRepository; these only show its state.
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Lives in the app's frame. Opens the update sheet whenever something asks
 * (notification, banner, About), and shows "What's new in <version>" once after an update.
 */
@Composable
fun UpdateHost() {
    val updates = LocalContext.current.appGraph.updates
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(updates) { updates.sheetRequests.collect { open = true } }
    val whatsNew by updates.whatsNew.collectAsStateWithLifecycle()
    if (open) {
        UpdateSheet(onDismiss = { open = false })
    } else {
        whatsNew?.let { entry -> WhatsNewSheet(entry, onDismiss = updates::whatsNewShown) }
    }
}

/** The update sheet: version, size, notes, then Update now / Later / Skip this version, and every step after. */
@Composable
fun UpdateSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val updates = context.appGraph.updates
    val status by updates.status.collectAsStateWithLifecycle()
    val checkedAt by updates.lastCheckedAt.collectAsStateWithLifecycle()
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f

    AuraBottomSheet(onDismiss = onDismiss) { sheet ->
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
        ) {
            val manifest = status.manifest()
            if (manifest == null) {
                // Opened before a check finished (e.g. from a notification): show the check itself.
                CheckState(status, checkedAt, onCheck = updates::checkNow, onRetry = { updates.retry() })
                return@Column
            }
            UpdateHeader(manifest)
            Spacer(Modifier.height(16.dp))
            if (manifest.releaseNotes.isNotEmpty()) {
                SectionLabel(stringResource(R.string.update_whats_new))
                Notes(manifest.releaseNotes)
                Spacer(Modifier.height(20.dp))
            }
            AnimatedContent(
                targetState = status,
                contentKey = { it::class },
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                label = "updateStep",
            ) { s ->
                Column {
                    when (s) {
                        is UpdateStatus.Available, is UpdateStatus.UpToDate, UpdateStatus.Idle, UpdateStatus.Checking -> {
                            Text(stringResource(R.string.update_safety_note), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
                            Spacer(Modifier.height(16.dp))
                            AuraButton(stringResource(R.string.update_now), onClick = { updates.startUpdate(manifest) }, modifier = Modifier.fillMaxWidth(), icon = AuraIcons.Update)
                            Spacer(Modifier.height(8.dp))
                            AuraButton(
                                stringResource(R.string.update_later),
                                onClick = { updates.later(); sheet.close() },
                                modifier = Modifier.fillMaxWidth(),
                                style = AuraButtonStyle.Secondary,
                            )
                            AuraTextAction(
                                stringResource(R.string.update_skip),
                                onClick = { sheet.close { updates.skip(manifest) } },
                                color = AuraTheme.colors.textSecondary,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                        }
                        is UpdateStatus.Downloading -> {
                            ProgressLine(s.done, s.total)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.update_downloading, size(context, s.done), size(context, s.total)),
                                style = MaterialTheme.typography.bodySmall,
                                color = AuraTheme.colors.textSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            AuraButton(
                                stringResource(R.string.update_cancel_download),
                                onClick = updates::cancelDownload,
                                modifier = Modifier.fillMaxWidth(),
                                style = AuraButtonStyle.Secondary,
                            )
                        }
                        is UpdateStatus.Verifying -> BusyLine(stringResource(R.string.update_verifying))
                        is UpdateStatus.ReadyToInstall -> {
                            AndroidAsksNote()
                            AuraButton(stringResource(R.string.update_install), onClick = { updates.install(manifest) }, modifier = Modifier.fillMaxWidth())
                        }
                        is UpdateStatus.Installing -> {
                            AndroidAsksNote()
                            BusyLine(stringResource(R.string.update_installing))
                        }
                        is UpdateStatus.NeedsPermission -> {
                            Text(stringResource(R.string.update_permission_title), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(R.string.update_permission_body), style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)
                            Spacer(Modifier.height(16.dp))
                            AuraButton(
                                stringResource(R.string.update_permission_open),
                                onClick = { runCatching { context.startActivity(updates.permissionSettingsIntent()) } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        is UpdateStatus.Failed -> {
                            ProblemCard(s.problem)
                            Spacer(Modifier.height(16.dp))
                            if (s.problem == UpdateProblem.PermissionDenied) {
                                AuraButton(
                                    stringResource(R.string.update_permission_open),
                                    onClick = { runCatching { context.startActivity(updates.permissionSettingsIntent()) } },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            AuraButton(stringResource(R.string.update_retry), onClick = { updates.retry() }, modifier = Modifier.fillMaxWidth(), icon = AuraIcons.Refresh)
                            if (s.problem == UpdateProblem.WifiOnly) {
                                Spacer(Modifier.height(8.dp))
                                AuraButton(
                                    stringResource(R.string.update_use_mobile_data),
                                    onClick = { updates.retry(allowMobileData = true) },
                                    modifier = Modifier.fillMaxWidth(),
                                    style = AuraButtonStyle.Secondary,
                                )
                            }
                            AuraTextAction(
                                stringResource(R.string.update_later),
                                onClick = { sheet.close() },
                                color = AuraTheme.colors.textSecondary,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The manifest the sheet is about, if any. */
fun UpdateStatus.manifest(): UpdateManifest? = when (this) {
    is UpdateStatus.Available -> manifest
    is UpdateStatus.Downloading -> manifest
    is UpdateStatus.Verifying -> manifest
    is UpdateStatus.ReadyToInstall -> manifest
    is UpdateStatus.NeedsPermission -> manifest
    is UpdateStatus.Installing -> manifest
    is UpdateStatus.Failed -> manifest
    else -> null
}

@Composable
private fun ColumnScope.CheckState(status: UpdateStatus, checkedAt: Long, onCheck: () -> Unit, onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AuraLogo(40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when (status) {
                    UpdateStatus.Checking -> stringResource(R.string.update_checking)
                    is UpdateStatus.Failed -> stringResource(R.string.update_check_now)
                    else -> stringResource(R.string.update_up_to_date)
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(lastChecked(checkedAt), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
    }
    Spacer(Modifier.height(20.dp))
    when (status) {
        UpdateStatus.Checking -> BusyLine(stringResource(R.string.update_checking))
        is UpdateStatus.Failed -> {
            ProblemCard(status.problem)
            Spacer(Modifier.height(16.dp))
            AuraButton(stringResource(R.string.update_retry), onClick = onRetry, modifier = Modifier.fillMaxWidth(), icon = AuraIcons.Refresh)
        }
        else -> AuraButton(stringResource(R.string.update_check_now), onClick = onCheck, modifier = Modifier.fillMaxWidth(), style = AuraButtonStyle.Secondary)
    }
}

@Composable
private fun UpdateHeader(m: UpdateManifest) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        AuraLogo(48.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.update_sheet_title, m.versionName), style = MaterialTheme.typography.titleLarge)
            val date = publishedDate(m.publishedAt)
            Text(
                if (date != null) stringResource(R.string.update_sheet_size_date, size(context, m.sizeBytes), date)
                else stringResource(R.string.update_sheet_size, size(context, m.sizeBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.textSecondary,
        letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** Release notes as short bullets. */
@Composable
fun Notes(lines: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { line ->
            Row {
                Box(
                    Modifier
                        .padding(top = 9.dp, end = 12.dp)
                        .size(5.dp)
                        .clip(PillShape)
                        .background(AuraTheme.colors.accentOnDark),
                )
                Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AndroidAsksNote() {
    Row(Modifier.padding(bottom = 16.dp)) {
        Icon(AuraIcons.Info, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.padding(top = 2.dp).size(AuraIconSize.Small))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.update_android_asks), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
    }
}

@Composable
private fun BusyLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        androidx.compose.material3.CircularProgressIndicator(color = AuraTheme.colors.accentOnDark, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A slim progress line in the accent colour. */
@Composable
private fun ProgressLine(done: Long, total: Long) {
    val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val shown by animateFloatAsState(fraction, tween(150), label = "updateProgress")
    val track = Color.White.copy(alpha = 0.12f)
    val fill = AuraTheme.colors.accentLine
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }
            .drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                drawRoundRect(fill, size = size.copy(width = size.width * shown), cornerRadius = r)
            },
    )
}

@Composable
private fun ProblemCard(problem: UpdateProblem) {
    Row(
        Modifier
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceHigh, tier = GlassTier.Floating)
            .padding(14.dp),
    ) {
        Icon(
            if (problem == UpdateProblem.NoInternet) AuraIcons.CloudOff else AuraIcons.Warning,
            contentDescription = null,
            tint = AuraTones.Error,
            modifier = Modifier.size(AuraIconSize.Medium),
        )
        Spacer(Modifier.width(12.dp))
        Text(problemText(problem), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
fun problemText(problem: UpdateProblem): String = stringResource(
    when (problem) {
        UpdateProblem.NoInternet -> R.string.update_problem_no_internet
        UpdateProblem.WifiOnly -> R.string.update_problem_wifi_only
        UpdateProblem.LowStorage -> R.string.update_problem_low_storage
        UpdateProblem.HashMismatch -> R.string.update_problem_hash
        UpdateProblem.SignatureMismatch -> R.string.update_problem_signature
        UpdateProblem.InstallCancelled -> R.string.update_problem_cancelled
        UpdateProblem.PermissionDenied -> R.string.update_problem_permission
        UpdateProblem.ServerProblem -> R.string.update_problem_server
        UpdateProblem.InstallFailed -> R.string.update_problem_install
    },
)

/** "What's new in 1.0.1", shown once after an update. */
@Composable
fun WhatsNewSheet(entry: ChangelogEntry, onDismiss: () -> Unit) {
    AuraBottomSheet(onDismiss = onDismiss) { sheet ->
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraLogo(48.dp)
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.whats_new_title, entry.versionName), style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(16.dp))
            if (entry.notes.isEmpty()) {
                Text(stringResource(R.string.about_no_notes), color = AuraTheme.colors.textSecondary)
            } else {
                Notes(entry.notes, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
            }
            Spacer(Modifier.height(20.dp))
            AuraButton(stringResource(R.string.whats_new_done), onClick = { sheet.close() }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * A slim card that asks for something to be done (update needed, playback trouble).
 * Not blocking: the rest of the screen keeps working. [onDismiss] = null means it stays.
 */
@Composable
fun UpdateBanner(
    icon: ImageVector,
    title: String,
    body: String?,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceHigh, tier = GlassTier.Floating)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        AuraTextAction(text = action, onClick = onAction, color = AuraTheme.colors.accentOnDark)
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) {
                Icon(AuraIcons.Close, contentDescription = stringResource(R.string.action_dismiss), modifier = Modifier.size(AuraIconSize.Small))
            }
        }
    }
}

// ------------------------------------------------------------------ small helpers

fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

/** "Last checked 5 minutes ago" / "Not checked yet". */
@Composable
fun lastChecked(at: Long): String = if (at <= 0L) {
    stringResource(R.string.update_never_checked)
} else if (System.currentTimeMillis() - at in 0 until 60_000L) {
    stringResource(R.string.update_last_checked, stringResource(R.string.update_just_now))
} else {
    stringResource(
        R.string.update_last_checked,
        DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase(),
    )
}

/** "19 Dec 2026" from the manifest's ISO date, or null. */
private fun publishedDate(iso: String): String? = runCatching {
    val instant = java.time.Instant.parse(iso)
    java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy").withZone(java.time.ZoneId.systemDefault()).format(instant)
}.getOrNull()
