package com.aura.music.ui.reel

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.text.format.Formatter
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.reel.EncoderChoice
import com.aura.music.data.reel.HdrOutcome
import com.aura.music.data.reel.ReelExportState
import com.aura.music.data.reel.ReelGallery
import com.aura.music.data.reel.ReelProblem
import com.aura.music.data.reel.ReelResult
import com.aura.music.data.reel.RetrySetup
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelPlan
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraLogo
import com.aura.music.ui.components.AuraLogoWorking
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/** Export progress, then the finished reel (or what went wrong, with the fix and Retry). */
@Composable
internal fun ReelExportScreen(vm: ReelViewModel, onClose: () -> Unit) {
    val state by vm.exportState.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (val s = state) {
            is ReelExportState.Running -> Running(vm, s, onCancel = vm::cancelExport)
            is ReelExportState.Done -> Done(s.result, onAnother = vm::createAnother, onDone = onClose)
            is ReelExportState.Failed -> Failed(vm, s, onClose = onClose)
            ReelExportState.Cancelled, ReelExportState.Idle -> Problem(
                title = stringResource(R.string.reel_cancelled_title),
                text = stringResource(R.string.reel_cancelled_text),
                error = false,
                onRetry = if (vm.canRetry) ({ vm.startExport() }) else null,
                onBack = if (vm.readyMedia() != null) vm::backToStudio else null,
                onClose = onClose,
            )
        }
    }
}

// ───────────────────────────────────────────────────────────── progress

@Composable
private fun Running(vm: ReelViewModel, s: ReelExportState.Running, onCancel: () -> Unit) {
    // The screen stays on while exporting (the export also continues with it off).
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000)
            now = SystemClock.elapsedRealtime()
        }
    }
    val plan = vm.exportingPlan()
    val frame by vm.exportFrame.collectAsStateWithLifecycle()
    val percent = (s.fraction * 100).roundToInt().coerceIn(0, 100)
    val elapsed = now - s.startedAtMs
    // Time left: only once there's enough to go on (5% and 3 s in).
    val leftMs = if (s.fraction > 0.05f && elapsed > 3000) ((elapsed / s.fraction) - elapsed).toLong().coerceAtLeast(0L) else null
    val ring by animateFloatAsState(s.fraction, if (LocalReduceMotion.current) tween(0) else tween(400), label = "exportRing")

    // Centred on the screen; still scrolls on a small phone or with large text.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 16.dp, vertical = 24.dp),
        ) {
            Text(
                stringResource(R.string.reel_exporting_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(20.dp))
            // The reel's picture, with the progress ring over it.
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(260.dp)) {
                if (plan != null) ReelStill(plan, frame, Modifier.fillMaxSize(), dim = true)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(112.dp)
                        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(s.fraction, 0f..1f) },
                ) {
                    val track = Color.White.copy(alpha = 0.22f)
                    val accent = AuraTheme.colors.accentLine
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 6.dp.toPx()
                        val inset = stroke / 2
                        drawCircle(Color.Black.copy(alpha = 0.35f), radius = size.minDimension / 2 - inset)
                        drawArc(track, 0f, 360f, false, Offset(inset, inset), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                        drawArc(accent, -90f, 360f * ring, false, Offset(inset, inset), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    // The LYRIX logo loader while the sound is prepared; then the logo stands still.
                    if (s.stage == ReelExportState.Stage.Sound) AuraLogoWorking(44.dp) else AuraLogo(44.dp)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.reel_percent, percent), style = MaterialTheme.typography.displaySmall)
            plan?.song?.let { song ->
                Spacer(Modifier.height(8.dp))
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(
                    when (s.stage) {
                        ReelExportState.Stage.Sound -> R.string.reel_stage_sound
                        ReelExportState.Stage.Video -> R.string.reel_stage_video
                        ReelExportState.Stage.Saving -> R.string.reel_stage_saving
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (leftMs != null) stringResource(R.string.reel_time_left, formatReelTime(leftMs * 1000)) else stringResource(R.string.reel_time_working),
                style = MaterialTheme.typography.bodyMedium,
                color = AuraTheme.colors.textSecondary,
            )
            if (s.warm) {
                Spacer(Modifier.height(8.dp))
                CentredNote(stringResource(R.string.reel_warm))
            }
            Spacer(Modifier.height(24.dp))
            AuraButton(stringResource(R.string.action_cancel), onCancel, style = AuraButtonStyle.Secondary, modifier = Modifier.widthIn(min = 160.dp))
            Spacer(Modifier.height(12.dp))
            CentredNote(stringResource(R.string.reel_exporting_hint), color = AuraTheme.colors.textTertiary)
        }
    }
}

/** A still of the reel (its shape and crop), for the progress screen. */
@Composable
private fun ReelStill(plan: ReelPlan, frame: androidx.compose.ui.graphics.ImageBitmap?, modifier: Modifier, dim: Boolean) {
    val m = plan.media
    val (aw, ah) = previewShape(plan.aspect, m.width, m.height)
    ReelFrame(
        mediaWidth = m.width,
        mediaHeight = m.height,
        aspectW = aw,
        aspectH = ah,
        fill = plan.fit == ReelFit.Fill,
        offset = plan.offset,
        modifier = modifier,
        overlay = { if (dim) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) },
    ) {
        when {
            !m.isVideo -> AsyncImage(model = Uri.parse(m.uri), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            frame != null -> Image(frame, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            else -> Box(Modifier.fillMaxSize().background(AuraTheme.colors.surfaceHigh))
        }
    }
}

// ───────────────────────────────────────────────────────────── result

@Composable
private fun Done(r: ReelResult, onAnother: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    val haptics = rememberHaptics()
    val noShare = stringResource(R.string.reel_share_none)
    val shareTitle = stringResource(R.string.reel_share_title)
    val alreadySaved = stringResource(R.string.reel_result_already_saved)
    val saveFailed = stringResource(R.string.reel_result_save_failed)
    val savedNow = stringResource(R.string.reel_result_saved)
    val noViewer = stringResource(R.string.reel_result_no_viewer)
    // Saved again by hand after the automatic save failed: where it is now.
    var galleryUri by remember(r.uri) { mutableStateOf(if (r.savedToGallery) r.uri else null) }
    // One light buzz when it's done (not again after a rotation).
    var buzzed by rememberSaveable(r.uri.toString()) { mutableStateOf(false) }
    LaunchedEffect(r.uri) {
        if (!buzzed) {
            haptics.confirm()
            buzzed = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Text(stringResource(R.string.reel_done_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(16.dp))
            ResultPlayer(galleryUri ?: r.uri, r.width, r.height)
            Spacer(Modifier.height(16.dp))
            Text(r.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.reel_done_info, r.width, r.height, formatReelTime(r.durationMs * 1000), Formatter.formatShortFileSize(context, r.sizeBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            // Where it is: a clear confirmation (or why it isn't there).
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (galleryUri != null) {
                    Icon(AuraIcons.DownloadDone, contentDescription = null, tint = AuraTheme.colors.accentOnDark, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reel_result_saved), style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(AuraIcons.Warning, contentDescription = null, tint = AuraTones.Error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reel_not_saved_gallery), style = MaterialTheme.typography.bodySmall, color = AuraTones.Error, textAlign = TextAlign.Center)
                }
            }
            if (r.setup.hdr == HdrOutcome.ToSdr) CentredNote(stringResource(R.string.reel_done_sdr), Modifier.padding(top = 6.dp))
            r.fallbackNote?.let { CentredNote(it, Modifier.padding(top = 4.dp)) }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        ) {
            AuraButton(
                stringResource(R.string.reel_share),
                onClick = { share(context, galleryUri ?: r.uri, r.fileName, shareTitle) { notices.show(noShare) } },
                icon = AuraIcons.Share,
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                AuraButton(
                    stringResource(R.string.reel_result_save),
                    onClick = {
                        if (galleryUri != null) {
                            // It's saved automatically; just say where.
                            notices.show(alreadySaved)
                        } else {
                            val file = r.localFile
                            val uri = file?.let { ReelGallery.save(context, it, r.fileName) }
                            if (uri != null) {
                                galleryUri = uri
                                haptics.confirm()
                                notices.show(savedNow)
                            } else {
                                notices.show(saveFailed)
                            }
                        }
                    },
                    style = AuraButtonStyle.Secondary,
                    icon = if (galleryUri != null) AuraIcons.Check else null,
                    modifier = Modifier.weight(1f),
                )
                AuraButton(stringResource(R.string.reel_another), onAnother, style = AuraButtonStyle.Secondary, modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (galleryUri != null) {
                    AuraTextAction(
                        stringResource(R.string.reel_result_open_gallery),
                        onClick = { openVideo(context, galleryUri!!) { notices.show(noViewer) } },
                        icon = AuraIcons.ExternalLink,
                    )
                }
                AuraTextAction(stringResource(R.string.reel_done), onClick = onDone)
            }
        }
    }
}

private fun share(context: Context, uri: Uri, name: String, title: String, onNone: () -> Unit) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        // ClipData lets Android's share sheet read the file too, so it shows
        // the reel's name and a preview instead of a bare number.
        clipData = ClipData.newRawUri(name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        val chooser = Intent.createChooser(send, title).apply {
            clipData = send.clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        onNone()
    }
}

/** Opens the reel in the phone's own gallery / video player. */
private fun openVideo(context: Context, uri: Uri, onNone: () -> Unit) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(view)
    } catch (e: ActivityNotFoundException) {
        onNone()
    }
}

/**
 * Plays the finished file in a rounded box: tap to play / pause, a thin line shows where it is,
 * and the time. Its own small player, released on leaving. Loops.
 */
@Composable
private fun ResultPlayer(uri: Uri, width: Int, height: Int) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var positionMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, playing) {
        while (playing && isActive) {
            val d = player.duration.takeIf { it > 0 } ?: 1L
            positionMs = player.currentPosition
            position = (player.currentPosition.toFloat() / d).coerceIn(0f, 1f)
            delay(100)
        }
    }
    val toggle = { if (player.isPlaying) player.pause() else player.play() }
    ReelFrame(
        mediaWidth = width,
        mediaHeight = height,
        aspectW = width,
        aspectH = height,
        fill = false,
        onTap = toggle,
        modifier = Modifier.fillMaxWidth().height((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).dp),
        overlay = {
            AnimatedVisibility(visible = !playing, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
                PlayBubble(playing = playing, onClick = toggle)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                OverlayPill(formatReelTime(positionMs * 1000), Modifier.align(Alignment.End).padding(end = 10.dp, bottom = 8.dp))
                val accent = AuraTheme.colors.accentLine
                Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                    drawRect(Color.White.copy(alpha = 0.25f))
                    drawRect(accent, size = Size(size.width * position, size.height))
                }
            }
        },
    ) {
        AndroidView(
            factory = { ctx -> TextureView(ctx).also(player::setVideoTextureView) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// ───────────────────────────────────────────────────────────── problems

@Composable
private fun Failed(vm: ReelViewModel, s: ReelExportState.Failed, onClose: () -> Unit) {
    val retry = s.retry
    val text = when (s.problem) {
        ReelProblem.NoSpace -> stringResource(R.string.reel_failed_space)
        ReelProblem.EncoderFailed -> if (retry != null) {
            stringResource(R.string.reel_failed_encoder_retry, retryDescription(retry))
        } else {
            stringResource(R.string.reel_failed_encoder)
        }
        ReelProblem.MediaUnreadable -> stringResource(R.string.reel_failed_media)
        ReelProblem.SongUnreadable -> stringResource(R.string.reel_failed_song)
        ReelProblem.TooHot -> stringResource(R.string.reel_failed_hot)
        ReelProblem.Unknown -> stringResource(R.string.reel_failed_unknown)
    }
    Problem(
        title = stringResource(R.string.reel_failed_title),
        text = text,
        error = true,
        onRetry = when {
            retry != null -> ({ vm.startExport(retry) })
            vm.canRetry -> ({ vm.startExport() })
            else -> null
        },
        onBack = if (vm.readyMedia() != null) vm::backToStudio else null,
        onClose = onClose,
    )
}

/** "720p, H.264, on the phone's slower built-in maker" etc. */
@Composable
private fun retryDescription(r: RetrySetup): String {
    val codec = stringResource(if (r.codec == ReelCodec.H264) R.string.reel_format_h264 else R.string.reel_format_hevc)
    return if (r.encoder == EncoderChoice.Software) {
        stringResource(R.string.reel_retry_software, r.resolution.label, codec)
    } else {
        stringResource(R.string.reel_retry_plain, r.resolution.label, codec)
    }
}

/** A friendly message with the exact fix, Retry, and a way back to the Studio. */
@Composable
private fun Problem(
    title: String,
    text: String,
    error: Boolean,
    onRetry: (() -> Unit)?,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(if (error) AuraTones.Error.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f)),
        ) {
            Icon(
                if (error) AuraIcons.Warning else AuraIcons.Reel,
                contentDescription = null,
                tint = if (error) AuraTones.Error else Color.White,
                modifier = Modifier.size(AuraIconSize.XLarge),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (onRetry != null) {
            AuraButton(stringResource(R.string.reel_retry), onRetry, icon = AuraIcons.Refresh, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        if (onBack != null) {
            AuraButton(stringResource(R.string.reel_back_to_studio), onBack, style = AuraButtonStyle.Secondary, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth())
        }
        AuraTextAction(stringResource(R.string.reel_close_short), onClick = onClose)
    }
}
