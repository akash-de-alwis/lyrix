package com.aura.music.ui.importer

import com.aura.music.ui.components.auraSurface

import com.aura.music.ui.components.TopBarColumn

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.AuraIconSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.LocalNotices
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.ImportItem
import com.aura.music.domain.model.ImportStatus
import com.aura.music.domain.model.MatchCandidate
import com.aura.music.domain.model.MatchStatus
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.UiState
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ShimmerListRow
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.settings.PageTopBar
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape
import com.aura.music.util.formatDuration

/**
 * Checking one imported playlist before saving it: the unsure songs first (pick one of
 * the top 3, or skip), then the songs with no match, then the clear matches (which can
 * still be changed). Each YouTube result has a play button to listen before choosing.
 */
@Composable
fun ImportReviewScreen(jobId: Long, contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: ImportReviewViewModel = viewModel(key = "import-$jobId") { ImportReviewViewModel(graph.imports, jobId) }
    val jobState by viewModel.job.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    val job = (jobState as? UiState.Success)?.data
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    if (name == null && job != null) name = job.name

    LaunchedEffect(viewModel) {
        viewModel.saved.collect { (playlistId, savedName) ->
            notices.show(context.getString(R.string.import_saved_toast, savedName))
            navigator.back()
            navigator.playlist(playlistId)
        }
    }

    TopBarColumn(
        topBar = { PageTopBar(title = stringResource(R.string.import_review), onBack = navigator.back) },
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) { topInset ->
        val list = items
        when {
            jobState is UiState.Loading || (job != null && list == null) -> Column(Modifier.padding(16.dp).padding(top = topInset)) { repeat(6) { ShimmerListRow() } }
            job == null || list == null -> EmptyState(
                icon = AuraIcons.Import,
                title = stringResource(R.string.import_not_found_job),
                message = "",
            )
            else -> {
                val pending = list.count { it.status == MatchStatus.Pending }
                val toCheck = list.count { it.needsCheck }
                val failed = list.count { it.lookupFailed }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset, bottom = 16.dp)) {
                    item(key = "header") {
                        ReviewHeader(
                            name = name.orEmpty(),
                            onName = { if (it.length <= 100) name = it },
                            items = list,
                            pending = pending,
                            failed = failed,
                            onRetryFailed = viewModel::retryFailed,
                        )
                    }
                    section(
                        key = "check", title = R.string.import_section_check, hint = R.string.import_section_check_hint,
                        items = list.filter { it.needsCheck && it.status == MatchStatus.Uncertain },
                        onChoose = viewModel::choose,
                    )
                    section(
                        key = "missing", title = R.string.import_section_missing, hint = R.string.import_section_missing_hint,
                        items = list.filter { it.needsCheck && it.status == MatchStatus.NotFound },
                        onChoose = viewModel::choose,
                    )
                    section(
                        key = "matched", title = R.string.import_section_matched, hint = null,
                        items = list.filter { !it.needsCheck && it.status != MatchStatus.Pending },
                        onChoose = viewModel::choose,
                    )
                    if (pending > 0) {
                        item(key = "waiting") {
                            Text(
                                stringResource(R.string.import_section_waiting) + " · " + pluralStringResource(R.plurals.song_count, pending, pending),
                                style = MaterialTheme.typography.titleSmall,
                                color = AuraTheme.colors.textSecondary,
                                modifier = Modifier.padding(top = 20.dp, start = 4.dp),
                            )
                        }
                    }
                }
                SaveBar(
                    toCheck = toCheck,
                    pending = pending,
                    saved = job.status == ImportStatus.Saved,
                    saving = saving,
                    bottomPadding = contentPadding.calculateBottomPadding(),
                    onUseGuesses = viewModel::useBestGuesses,
                    onSave = {
                        // Already saved: open that playlist instead of making a second copy.
                        val existing = job.playlistId
                        if (job.status == ImportStatus.Saved && existing != null) navigator.playlist(existing)
                        else viewModel.save(name.orEmpty().ifBlank { job.name })
                    },
                )
            }
        }
    }
}

@Composable
private fun ReviewHeader(name: String, onName: (String) -> Unit, items: List<ImportItem>, pending: Int, failed: Int, onRetryFailed: () -> Unit) {
    val matched = items.count { !it.needsCheck && it.chosenId != null && it.status != MatchStatus.Pending }
    val toCheck = items.count { it.needsCheck && it.status == MatchStatus.Uncertain }
    val missing = items.count { it.needsCheck && it.status == MatchStatus.NotFound }
    Column(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
        Text(
            stringResource(R.string.import_playlist_name),
            style = MaterialTheme.typography.labelMedium,
            color = AuraTheme.colors.textSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        AuraTextField(
            value = name,
            onValueChange = onName,
            placeholder = stringResource(R.string.import_playlist_name),
            error = if (name.isBlank()) stringResource(R.string.playlist_name_empty) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.import_review_summary, matched, toCheck, missing),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
        )
        if (pending > 0) {
            Text(stringResource(R.string.import_still_matching), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
        if (failed > 0 && pending == 0) {
            AuraTextAction(text = pluralStringResource(R.plurals.import_retry_failed, failed, failed), onClick = onRetryFailed)
        }
    }
}

private fun LazyListScope.section(
    key: String,
    title: Int,
    hint: Int?,
    items: List<ImportItem>,
    onChoose: (Int, String?) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "title-$key") {
        Column(Modifier.padding(top = 20.dp, bottom = 8.dp, start = 4.dp)) {
            Text("${stringResource(title)} · ${items.size}", style = MaterialTheme.typography.titleMedium)
            if (hint != null) Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
    }
    items(items, key = { "$key-${it.position}" }) { item ->
        ImportItemCard(item, onChoose = { id -> onChoose(item.position, id) }, modifier = Modifier.animateItem())
    }
}

/**
 * One Spotify song. Songs that need checking show the choices straight away; decided
 * songs show what was picked, with "Change" to see the choices again.
 */
@Composable
private fun ImportItemCard(item: ImportItem, onChoose: (String?) -> Unit, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(item.position) { mutableStateOf(false) }
    val open = item.needsCheck || expanded
    Column(
        modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.large, AuraTheme.colors.surfaceRaised)
            .animateContentSize()
            .padding(12.dp),
    ) {
        val track = item.track
        Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(
                R.string.import_spotify_line,
                track.artists.joinToString(", "),
                if (track.durationMs > 0) formatDuration(track.durationMs) else "–",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = AuraTheme.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        if (open) {
            if (item.lookupFailed) {
                Text(stringResource(R.string.import_lookup_failed), style = MaterialTheme.typography.bodySmall, color = AuraTones.Error)
            }
            item.candidates.forEach { c ->
                CandidateRow(c, selected = item.reviewed && item.chosenId == c.id || (!item.needsCheck && item.chosenId == c.id)) {
                    onChoose(c.id)
                    expanded = false
                }
            }
            SkipRow(selected = item.reviewed && item.chosenId == null) {
                onChoose(null)
                expanded = false
            }
        } else {
            val chosen = item.chosen
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (chosen != null) {
                        CandidateRow(chosen, selected = true, onClick = { expanded = true })
                    } else {
                        Text(stringResource(R.string.import_skipped), style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)
                    }
                }
                AuraTextAction(text = stringResource(R.string.import_change), onClick = { expanded = true })
            }
        }
    }
}

/** One YouTube result: cover (tap ▶ to listen), title, artist, length, and "Official audio". */
@Composable
private fun CandidateRow(c: MatchCandidate, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val actions = LocalSongActions.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(vertical = 3.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) AuraTheme.colors.accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) AuraTheme.colors.accentOnDark else Color.White.copy(alpha = 0.06f), MaterialTheme.shapes.medium)
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .bouncyClickable(pressedScale = 0.85f) {
                    haptics.tap()
                    actions.play(c.toSong())
                },
        ) {
            SongArtwork(c.artworkUrl, c.id, Modifier.size(48.dp))
            Box(Modifier.size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(AuraIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                c.artist + " · " + formatDuration(c.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (c.official) {
                Text(stringResource(R.string.import_official), style = MaterialTheme.typography.labelSmall, color = AuraTheme.colors.accentOnDark)
            }
        }
        if (selected) Icon(AuraIcons.Check, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Medium))
    }
}

@Composable
private fun SkipRow(selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(top = 3.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        Icon(AuraIcons.RemoveCircle, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.import_skip), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (selected) Icon(AuraIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
    }
}

/** "Use best guesses for the rest" and the Save button (greyed until every song is decided). */
@Composable
private fun SaveBar(
    toCheck: Int,
    pending: Int,
    saved: Boolean,
    saving: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onUseGuesses: () -> Unit,
    onSave: () -> Unit,
) {
    val haptics = rememberHaptics()
    val ready = saved || (toCheck == 0 && pending == 0 && !saving)
    Column(
        Modifier
            .fillMaxWidth()
            .background(AuraTheme.colors.background)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 8.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (toCheck > 0 && !saved) {
            AuraTextAction(text = stringResource(R.string.import_use_guesses), onClick = onUseGuesses)
        }
        // Not ready yet: a plain grey pill with clearly readable text (fading the whole button made
        // the words hard to read). Ready: the solid accent fades in.
        val colors = AuraTheme.colors
        val glow by animateFloatAsState(if (ready) 1f else 0f, tween(300), label = "saveReady")
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .bouncyClickable(enabled = ready) {
                    haptics.confirm()
                    onSave()
                }
                .auraSurface(PillShape, AuraTheme.colors.surfaceHigh)
                .drawBehind { drawRect(colors.accent, alpha = glow) }
                .padding(vertical = 14.dp),
        ) {
            if (saving) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                Text(
                    when {
                        saved -> stringResource(R.string.import_open_playlist)
                        pending > 0 -> stringResource(R.string.import_save_wait)
                        toCheck > 0 -> pluralStringResource(R.plurals.import_save_needs_check, toCheck, toCheck)
                        else -> stringResource(R.string.import_save)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (ready) colors.onAccent else AuraTheme.colors.textSecondary,
                )
            }
        }
    }
}
