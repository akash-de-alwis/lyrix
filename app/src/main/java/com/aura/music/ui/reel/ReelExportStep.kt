package com.aura.music.ui.reel

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.text.format.Formatter
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aura.music.R
import com.aura.music.data.reel.EncoderChoice
import com.aura.music.data.reel.HdrOutcome
import com.aura.music.data.reel.ReelExportState
import com.aura.music.data.reel.ReelProblem
import com.aura.music.data.reel.ReelResult
import com.aura.music.data.reel.RetrySetup
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// ───────────────────────────────────────────────────────────── 5. Export + done

@Composable
internal fun ExportStep(vm: ReelViewModel, onClose: () -> Unit) {
    val state by vm.exportState.collectAsStateWithLifecycle()
    when (val s = state) {
        is ReelExportState.Running -> Running(s, onCancel = vm::cancelExport)
        is ReelExportState.Done -> Done(s.result, onAnother = vm::createAnother, onDone = onClose)
        is ReelExportState.Failed -> Failed(s, onRetry = { vm.startExport(it) }, onBack = vm::backToFormat, onClose = onClose)
        ReelExportState.Cancelled, ReelExportState.Idle -> Message(
            title = stringResource(R.string.reel_cancelled_title),
            text = stringResource(R.string.reel_cancelled_text),
            primary = stringResource(R.string.reel_back_to_settings),
            onPrimary = if (vm.plan() != null) vm::backToFormat else onClose,
            secondary = stringResource(R.string.reel_close),
            onSecondary = onClose,
        )
    }
}

@Composable
private fun Running(s: ReelExportState.Running, onCancel: () -> Unit) {
    // The screen stays on while exporting (the export also continues with it off).
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = SystemClock.elapsedRealtime()
        }
    }
    val percent = (s.fraction * 100).roundToInt().coerceIn(0, 100)
    val elapsed = now - s.startedAtMs
    // Time left: only once there's enough to go on (5% and 3 s in).
    val leftMs = if (s.fraction > 0.05f && elapsed > 3000) ((elapsed / s.fraction) - elapsed).toLong().coerceAtLeast(0L) else null
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(24.dp),
    ) {
        Text(stringResource(R.string.reel_exporting_title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.reel_percent, percent), style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(
            progress = { s.fraction },
            color = AuraTheme.colors.accentLine,
            trackColor = Color.White.copy(alpha = 0.15f),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(
                when (s.stage) {
                    ReelExportState.Stage.Sound -> R.string.reel_stage_sound
                    ReelExportState.Stage.Video -> R.string.reel_stage_video
                    ReelExportState.Stage.Saving -> R.string.reel_stage_saving
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
        )
        Text(
            if (leftMs != null) stringResource(R.string.reel_time_left, formatReelTime(leftMs * 1000)) else stringResource(R.string.reel_time_working),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
        )
        if (s.warm) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.reel_warm), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.reel_exporting_hint), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textTertiary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        AuraButton(stringResource(R.string.action_cancel), onCancel, style = AuraButtonStyle.Secondary, modifier = Modifier.widthIn(min = 160.dp))
    }
}

@Composable
private fun Done(r: ReelResult, onAnother: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    val noShare = stringResource(R.string.reel_share_none)
    val shareTitle = stringResource(R.string.reel_share_title)
    Column(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 16.dp),
        ) {
            Text(stringResource(R.string.reel_done_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(16.dp))
            ResultPlayer(r.uri, r.width, r.height, Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.reel_done_info, r.width, r.height, formatReelTime(r.durationMs * 1000), Formatter.formatShortFileSize(context, r.sizeBytes)),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(if (r.savedToGallery) R.string.reel_saved_gallery else R.string.reel_not_saved_gallery),
                style = MaterialTheme.typography.bodySmall,
                color = if (r.savedToGallery) AuraTheme.colors.textSecondary else AuraTones.Error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            if (r.setup.hdr == HdrOutcome.ToSdr) Note(stringResource(R.string.reel_done_sdr))
            r.fallbackNote?.let { Note(it) }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            AuraButton(
                stringResource(R.string.reel_share),
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "video/mp4"
                        putExtra(Intent.EXTRA_STREAM, r.uri)
                        // ClipData lets Android's share sheet read the file too, so it shows
                        // the reel's name and a preview instead of a bare number.
                        clipData = ClipData.newRawUri(r.fileName, r.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        val chooser = Intent.createChooser(send, shareTitle).apply {
                            clipData = send.clipData
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(chooser)
                    } catch (e: ActivityNotFoundException) {
                        notices.show(noShare)
                    }
                },
                icon = AuraIcons.Share,
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            AuraButton(stringResource(R.string.reel_another), onAnother, style = AuraButtonStyle.Secondary, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth())
            AuraTextAction(stringResource(R.string.reel_done), onClick = onDone)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = AuraTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** Plays the finished file (looping, tap to pause). Its own small player, released on leaving. */
@Composable
private fun ResultPlayer(uri: Uri, width: Int, height: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    var playing by remember { mutableStateOf(false) }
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
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .heightIn(max = 380.dp)
                .aspectRatio(width.toFloat() / height.coerceAtLeast(1))
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx -> TextureView(ctx).also(player::setVideoTextureView) },
                modifier = Modifier.fillMaxSize(),
            )
            PlayBubble(
                playing = playing,
                onClick = { if (player.isPlaying) player.pause() else player.play() },
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun Failed(s: ReelExportState.Failed, onRetry: (RetrySetup) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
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
    Message(
        title = stringResource(R.string.reel_failed_title),
        text = text,
        primary = if (retry != null) stringResource(R.string.reel_try_again_lower) else stringResource(R.string.reel_back_to_settings),
        onPrimary = if (retry != null) ({ onRetry(retry) }) else onBack,
        secondary = if (retry != null) stringResource(R.string.reel_back_to_settings) else stringResource(R.string.reel_close),
        onSecondary = if (retry != null) onBack else onClose,
        error = true,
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

@Composable
private fun Message(
    title: String,
    text: String,
    primary: String,
    onPrimary: () -> Unit,
    secondary: String,
    onSecondary: () -> Unit,
    error: Boolean = false,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(24.dp),
    ) {
        Icon(
            if (error) AuraIcons.Warning else AuraIcons.Reel,
            contentDescription = null,
            tint = if (error) AuraTones.Error else Color.White,
            modifier = Modifier.size(AuraIconSize.XLarge),
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        AuraButton(primary, onPrimary, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth())
        AuraTextAction(secondary, onClick = onSecondary)
    }
}
