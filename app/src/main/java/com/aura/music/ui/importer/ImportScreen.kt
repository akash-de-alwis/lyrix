package com.aura.music.ui.importer

import com.aura.music.ui.components.auraSurface

import com.aura.music.ui.components.TopBarColumn

import com.aura.music.ui.theme.AuraTones
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.ImportJob
import com.aura.music.domain.model.ImportStatus
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.UiState
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.ShimmerListRow
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.downloads.ProgressRing
import com.aura.music.ui.settings.PageTopBar
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.mix
import kotlin.math.ceil
import com.aura.music.ui.components.AuraLogo
import com.aura.music.ui.components.AuraLogoLoader

private const val EXPORTIFY_URL = "https://exportify.app"

/**
 * Import from Spotify, as a full page: a small drawing (playlists flowing into LYRIX), a
 * heading, the three steps as a timeline (step 1 opens exportify.app), then every import
 * with its progress ring. "Choose CSV files" stays fixed at the bottom.
 */
@Composable
fun ImportScreen(contentPadding: PaddingValues) {
    val viewModel: ImportViewModel = viewModel()
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    var removing by remember { mutableStateOf<ImportJob?>(null) }

    // Android's own file picker. Any file type is allowed, because phones label .csv files
    // differently ("text/csv", "text/comma-separated-values", or not at all); the content is checked instead.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> viewModel.addFiles(uris) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { notices.show(it, long = true) }
    }
    val noBrowser = stringResource(R.string.import_no_browser)
    val openExportify = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EXPORTIFY_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            notices.show(noBrowser)
        }
    }
    val bottomPadding = contentPadding.calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        TopBarColumn(
            topBar = { PageTopBar(title = stringResource(R.string.import_title), onBack = navigator.back) },
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
        ) { topInset ->
            LazyColumn(
                // Room at the bottom for the fixed button (48 dp + its margins).
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = topInset, bottom = bottomPadding + 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "hero") { ImportHero() }
                item(key = "steps") { StepsTimeline(onOpenExportify = openExportify) }

                val list = (jobs as? UiState.Success)?.data
                when {
                    list == null -> items(2) { ShimmerListRow() }
                    list.isNotEmpty() -> {
                        item(key = "title") {
                            Text(
                                stringResource(R.string.import_recent),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 20.dp, bottom = 2.dp).semantics { heading() },
                            )
                        }
                        items(list, key = { it.id }) { job ->
                            ImportJobCard(
                                job = job,
                                waiting = waiting.takeIf { job.status == ImportStatus.Matching },
                                onReview = { navigator.importReview(job.id) },
                                onOpenPlaylist = { job.playlistId?.let(navigator.playlist) },
                                onRemove = { removing = job },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    // No imports yet: the steps above are the empty state.
                }
            }
        }
        // Fixed at the bottom, just above the mini-player and tab bar.
        AuraButton(
            text = stringResource(if (reading) R.string.import_reading else R.string.import_pick),
            onClick = { picker.launch(arrayOf("*/*")) },
            loading = reading,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = bottomPadding + 16.dp)
                .fillMaxWidth(),
        )
    }

    removing?.let { job ->
        AuraDialog(
            title = stringResource(R.string.import_remove_title),
            message = stringResource(R.string.import_remove_message),
            confirmLabel = stringResource(R.string.action_remove),
            destructive = true,
            onConfirm = {
                viewModel.delete(job.id)
                removing = null
            },
            onDismiss = { removing = null },
        )
    }
}

/** The drawing, the heading and one short line. */
@Composable
private fun ImportHero() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)) {
        PlaylistsIntoAura(Modifier.fillMaxWidth().height(132.dp))
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.import_hero_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.import_hero_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/**
 * Three playlist cards fanned out on the left, an arrow, and the LYRIX mark on the right:
 * "your playlists go into LYRIX". Drawn in code (no Spotify logo or artwork).
 */
@Composable
private fun PlaylistsIntoAura(modifier: Modifier) {
    val colors = AuraTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier.clearAndSetSemantics {},
    ) {
        Canvas(Modifier.size(width = 196.dp, height = 132.dp)) {
            val card = Size(76.dp.toPx(), 76.dp.toPx())
            val corner = CornerRadius(10.dp.toPx())
            val cx = 54.dp.toPx()
            val cy = size.height / 2
            // Back to front: each card a lighter step of the raised surface, fanned out a little.
            val back = colors.surfaceHigh
            listOf(Triple(-14f, -10.dp.toPx(), back), Triple(-4f, -3.dp.toPx(), mix(back, Color.White, 0.052f)), Triple(7f, 6.dp.toPx(), mix(back, Color.White, 0.122f)))
                .forEach { (angle, dx, color) ->
                    rotate(angle, pivot = Offset(cx + dx, cy)) {
                        val topLeft = Offset(cx + dx - card.width / 2, cy - card.height / 2)
                        drawRoundRect(color, topLeft, card, corner)
                        // A tiny cover square and two "song" lines on each card.
                        val pad = 10.dp.toPx()
                        drawRoundRect(Color.White.copy(alpha = 0.14f), topLeft + Offset(pad, pad), Size(22.dp.toPx(), 22.dp.toPx()), CornerRadius(4.dp.toPx()))
                        for (i in 0..1) {
                            val y = topLeft.y + 44.dp.toPx() + i * 11.dp.toPx()
                            drawLine(
                                Color.White.copy(alpha = 0.22f),
                                Offset(topLeft.x + pad, y),
                                Offset(topLeft.x + card.width - pad - i * 14.dp.toPx(), y),
                                strokeWidth = 4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            // The arrow into LYRIX.
            translate(left = 112.dp.toPx(), top = cy) {
                val len = 34.dp.toPx()
                val head = 8.dp.toPx()
                val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, 0f), Offset(len, 0f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                val tip = Path().apply {
                    moveTo(len - head, -head)
                    lineTo(len, 0f)
                    lineTo(len - head, head)
                }
                drawPath(tip, Color.White.copy(alpha = 0.7f), style = stroke)
            }
        }
        // The LYRIX logo on a raised circle.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(64.dp).clip(CircleShape).background(AuraTheme.colors.surfaceRaised),
        ) {
            AuraLogo(36.dp)
        }
    }
}

/** The three steps, as numbered circles joined by a thin line. Step 1 has the Exportify button. */
@Composable
private fun StepsTimeline(onOpenExportify: () -> Unit) {
    val steps = listOf(
        R.string.import_step1_title to R.string.import_step1_text,
        R.string.import_step2_title to R.string.import_step2_text,
        R.string.import_step3_title to R.string.import_step3_text,
    )
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        steps.forEachIndexed { i, (title, text) ->
            val last = i == steps.lastIndex
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                // The number, with the connecting line running down to the next one.
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(32.dp).fillMaxHeight()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(28.dp).clip(CircleShape).background(AuraTheme.colors.surfaceHigh),
                    ) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    }
                    if (!last) {
                        Box(Modifier.width(1.dp).weight(1f).background(Color.White.copy(alpha = 0.16f)))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).padding(top = 3.dp, bottom = if (last) 0.dp else 22.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)
                    if (i == 0) {
                        Spacer(Modifier.height(12.dp))
                        AuraButton(
                            text = stringResource(R.string.import_open_exportify),
                            onClick = onOpenExportify,
                            style = AuraButtonStyle.Secondary,
                            trailingIcon = AuraIcons.ExternalLink,
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}

/**
 * One imported playlist: a ring showing how far it got, its name, "34 of 120 found",
 * and what to do next (Review when some songs need a check, Open playlist once saved).
 */
@Composable
private fun ImportJobCard(
    job: ImportJob,
    waiting: ErrorKind?,
    onReview: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val found = when (job.status) {
        ImportStatus.Matching -> job.done
        ImportStatus.Ready -> job.total - job.toCheck
        ImportStatus.Saved -> job.total
    }
    val progress by animateFloatAsState(
        targetValue = if (job.total == 0) 0f else found.toFloat() / job.total,
        animationSpec = tween(600),
        label = "importProgress",
    )
    Column(
        modifier
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceRaised)
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                if (job.status == ImportStatus.Saved) onOpenPlaylist() else onReview()
            }
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                ProgressRing(progress, Modifier.fillMaxSize(), stroke = 3.dp)
                if (job.status == ImportStatus.Matching) {
                    // Still finding songs: the logo works inside the ring (the count is written beside it).
                    AuraLogoLoader(working = true, size = 22.dp)
                } else if (job.status == ImportStatus.Saved) {
                    Icon(AuraIcons.Check, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(18.dp))
                } else {
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(job.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.import_matched_of, found, job.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textSecondary,
                )
                Text(
                    detailLine(job, waiting),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (waiting != null) AuraTones.Error else AuraTheme.colors.textTertiary,
                    maxLines = 2,
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.85f, onClickLabel = stringResource(R.string.import_remove)) {
                        haptics.tap()
                        onRemove()
                    },
            ) {
                Icon(AuraIcons.Close, contentDescription = stringResource(R.string.import_remove), tint = AuraTheme.colors.textSecondary)
            }
        }
        if (job.status != ImportStatus.Matching) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.padding(start = 58.dp)) {
                when {
                    job.status == ImportStatus.Saved ->
                        AuraButton(stringResource(R.string.import_open_playlist), onOpenPlaylist, style = AuraButtonStyle.Secondary, compact = true)
                    // Some songs need a look: the main action.
                    job.toCheck > 0 -> AuraButton(stringResource(R.string.import_review), onReview, compact = true)
                    else -> AuraButton(stringResource(R.string.import_review), onReview, style = AuraButtonStyle.Secondary, compact = true)
                }
            }
        }
    }
}

/** The second line: time left / why it's waiting, how many to check, or "Saved". */
@Composable
private fun detailLine(job: ImportJob, waiting: ErrorKind?): String = when (job.status) {
    ImportStatus.Matching -> when (waiting) {
        ErrorKind.NoInternet -> stringResource(R.string.import_waiting_internet)
        ErrorKind.BlockedByYouTube -> stringResource(R.string.import_waiting_youtube)
        else -> etaText(job.total - job.done)
    }
    ImportStatus.Ready -> if (job.toCheck > 0) {
        pluralStringResource(R.plurals.import_to_check, job.toCheck, job.toCheck)
    } else {
        stringResource(R.string.import_status_ready)
    }
    ImportStatus.Saved -> stringResource(R.string.import_status_saved)
}

/** About 1.5 s per song (one or two lookups plus the pause), plus a short rest every 25 songs. */
@Composable
private fun etaText(remaining: Int): String {
    val minutes = ceil(remaining * SECONDS_PER_SONG / 60.0).toInt()
    return if (minutes <= 1) stringResource(R.string.import_eta_soon) else stringResource(R.string.import_eta, minutes)
}

private const val SECONDS_PER_SONG = 2.0
