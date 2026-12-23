package com.aura.music.ui.reel

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.reel.UnsupportedMediaException
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraNotices
import com.aura.music.ui.components.AuraSnackbarHost
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.pageBackground
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import kotlin.math.roundToInt

/**
 * The reel maker ("Reel Studio"): one photo or video + part of a song + a sound option → a video
 * file. Three screens: Start (pick the photo or video), Studio (everything else on one screen)
 * and Export (progress, then the result). Covers the whole app (like the setup); the music player
 * and the app's place underneath are untouched.
 *
 * Back: in the Studio it closes an open panel first, then asks before throwing the reel away.
 * The screen stays upright (portrait) while the reel maker is open; its state also survives
 * rotation and Android closing LYRIX in the background.
 *
 * [preselected] = the song from "Make a reel with this song".
 */
@Composable
fun ReelCreator(round: Int, preselected: Song?, onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val vm = viewModel(key = "reel-$round") { ReelViewModel(graph, context, preselected, createSavedStateHandle()) }
    val media by vm.media.collectAsStateWithLifecycle()
    val exportShown by vm.exportShown.collectAsStateWithLifecycle()
    val screen = vm.screen(media, exportShown)
    val reduce = LocalReduceMotion.current
    val notices = remember { AuraNotices() }
    var askDiscard by rememberSaveable { mutableStateOf(false) }

    KeepUpright()

    val close = {
        vm.finishedAndClose()
        onClose()
    }
    // Back (the Studio's own panel Back is registered later, so it comes first).
    BackHandler {
        when (screen) {
            ReelScreen.Studio -> askDiscard = true
            ReelScreen.Start -> close()
            // Leaving while it exports is fine: it keeps going (notification) and the screen comes back on reopening.
            ReelScreen.Export -> close()
        }
    }

    CompositionLocalProvider(LocalNotices provides notices) {
        Box(Modifier.fillMaxSize().pageBackground()) {
            AnimatedContent(
                targetState = screen,
                transitionSpec = { fadeIn(tween(if (reduce) 120 else 220)) togetherWith fadeOut(tween(if (reduce) 90 else 160)) },
                label = "reelScreen",
                modifier = Modifier.fillMaxSize(),
            ) { shown ->
                when (shown) {
                    ReelScreen.Start -> ReelStart(vm, onClose = close)
                    ReelScreen.Studio -> ReelStudio(vm, onClose = { askDiscard = true })
                    ReelScreen.Export -> ReelExportScreen(vm, onClose = close)
                }
            }
            AuraSnackbarHost(notices, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 88.dp))
        }
    }

    if (askDiscard) {
        AuraDialog(
            title = stringResource(R.string.reel_discard_title),
            message = stringResource(R.string.reel_discard_text),
            onDismiss = { askDiscard = false },
            confirmLabel = stringResource(R.string.reel_discard),
            destructive = true,
            onConfirm = {
                askDiscard = false
                close()
            },
        )
    }
}

/** Keeps the screen upright while the reel maker is open, and gives the phone's own setting back after. */
@Composable
private fun KeepUpright() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        onDispose { activity.requestedOrientation = before }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

// ───────────────────────────────────────────────────────────── 1. Start: pick the photo or video

@Composable
private fun ReelStart(vm: ReelViewModel, onClose: () -> Unit) {
    val state by vm.media.collectAsStateWithLifecycle()
    val song by vm.song.collectAsStateWithLifecycle()
    val notices = LocalNotices.current
    val haptics = rememberHaptics()
    val noPicker = stringResource(R.string.reel_no_picker)
    // Android's Photo Picker: no storage permission; the app only ever sees the one chosen file.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), vm::mediaPicked)
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    fun pick(video: Boolean) {
        picking = if (video) "video" else "photo"
        val type = if (video) ActivityResultContracts.PickVisualMedia.VideoOnly else ActivityResultContracts.PickVisualMedia.ImageOnly
        try {
            launcher.launch(PickVisualMediaRequest(type))
        } catch (e: ActivityNotFoundException) {
            notices.show(noPicker)
        }
    }
    val reading = state is MediaState.Reading

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
            val closeLabel = stringResource(R.string.reel_close)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.85f, onClickLabel = closeLabel) {
                        haptics.tap()
                        onClose()
                    }
                    .semantics { contentDescription = closeLabel },
            ) { Icon(AuraIcons.Close, contentDescription = null) }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.reel_start_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
            )
            Text(
                stringResource(R.string.reel_start_text),
                style = MaterialTheme.typography.bodyMedium,
                color = AuraTheme.colors.textSecondary,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            ) {
                MediaKindCard(
                    icon = AuraIcons.Photo,
                    title = stringResource(R.string.reel_start_photo),
                    hint = stringResource(R.string.reel_start_photo_hint),
                    busy = reading && picking == "photo",
                    enabled = !reading,
                    onClick = { pick(video = false) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                MediaKindCard(
                    icon = AuraIcons.VideoCamera,
                    title = stringResource(R.string.reel_start_video),
                    hint = stringResource(R.string.reel_start_video_hint),
                    busy = reading && picking == "video",
                    enabled = !reading,
                    onClick = { pick(video = true) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            (state as? MediaState.Failed)?.let { f ->
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 16.dp)) {
                    Icon(AuraIcons.Warning, contentDescription = null, tint = AuraTones.Error, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            when (f.reason) {
                                UnsupportedMediaException.Reason.TooBig -> R.string.reel_media_too_big
                                UnsupportedMediaException.Reason.NoPicture -> R.string.reel_media_no_picture
                                UnsupportedMediaException.Reason.Unreadable -> R.string.reel_media_unreadable
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AuraTones.Error,
                    )
                }
            }
            val chosen = when (val s = song) {
                is SongState.Preparing -> s.song
                is SongState.Ready -> s.song.song
                is SongState.Failed -> s.song
                SongState.Empty -> null
            }
            if (chosen != null) {
                Spacer(Modifier.height(20.dp))
                SongChip(chosen, onRemove = vm::clearSong)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.reel_start_private),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textTertiary,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A big tappable card: Photo or Video. */
@Composable
private fun MediaKindCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    hint: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val colors = AuraTheme.colors
    Column(
        modifier
            .heightIn(min = 168.dp)
            .bouncyClickable(pressedScale = 0.96f, enabled = enabled, role = Role.Button) {
                haptics.tap()
                onClick()
            }
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceRaised)
            .padding(16.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(56.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.18f)),
        ) {
            if (busy) {
                CircularProgressIndicator(color = colors.accentOnDark, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
            } else {
                Icon(icon, contentDescription = null, tint = colors.accentOnDark, modifier = Modifier.size(AuraIconSize.Large))
            }
        }
        Spacer(Modifier.weight(1f).heightIn(min = 16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (busy) stringResource(R.string.reel_start_reading) else hint,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** The song already chosen ("Make a reel with this song"), as a small chip with ✕. */
@Composable
private fun SongChip(song: Song, onRemove: () -> Unit) {
    val haptics = rememberHaptics()
    val removeLabel = stringResource(R.string.reel_start_remove_song)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = 480.dp)
            .clip(PillShape)
            .background(AuraTheme.colors.surfaceHigh)
            .padding(start = 6.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        SongArtwork(url = song.artworkUrl, seed = song.id, modifier = Modifier.size(32.dp), shape = CircleShape)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false).padding(vertical = 6.dp)) {
            Text(
                stringResource(R.string.reel_start_with_song),
                style = MaterialTheme.typography.labelSmall,
                color = AuraTheme.colors.textSecondary,
            )
            Text(
                "${song.title} · ${song.artist}",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .bouncyClickable(pressedScale = 0.85f, onClickLabel = removeLabel) {
                    haptics.tap()
                    onRemove()
                }
                .semantics { contentDescription = removeLabel },
        ) {
            Icon(AuraIcons.Close, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
        }
    }
}

/** "Video · 1920 × 1080 · 30 fps · 0:42" / "Photo · 4032 × 3024". */
@Composable
internal fun mediaInfo(m: ReelMedia): String = if (m.isVideo) {
    val fps = if (m.frameRate % 1f == 0f) m.frameRate.roundToInt().toString() else "%.2f".format(m.frameRate)
    val base = stringResource(R.string.reel_media_info_video, m.width, m.height, fps, formatReelTime(m.durationUs))
    val extras = buildList {
        if (!m.hasAudio) add(stringResource(R.string.reel_media_no_sound))
        if (m.hdr != com.aura.music.domain.reel.HdrKind.None) add("HDR")
    }
    (listOf(base) + extras).joinToString(" · ")
} else {
    stringResource(R.string.reel_media_info_photo, m.width, m.height)
}

/** Text centred under a heading (export messages). */
@Composable
internal fun CentredNote(text: String, modifier: Modifier = Modifier, color: Color = AuraTheme.colors.textSecondary) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.Center, modifier = modifier)
}
