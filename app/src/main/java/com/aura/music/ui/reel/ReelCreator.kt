package com.aura.music.ui.reel

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.reel.UnsupportedMediaException
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraNotices
import com.aura.music.ui.components.AuraSnackbarHost
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.pageBackground
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import kotlin.math.roundToInt

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** The four choosing steps (Export is the screen after them). */
private val ChoosingSteps = listOf(ReelStep.Media, ReelStep.Music, ReelStep.Sound, ReelStep.Format)

/**
 * The reel creator: one photo or video + part of a song + a sound option → a video file.
 * Covers the whole app (like the setup); the music player and the app's place underneath are
 * untouched. Steps slide sideways; Back goes one step back, and on the first step closes.
 *
 * [preselected] = the song from "Make a reel with this song".
 */
@Composable
fun ReelCreator(round: Int, preselected: Song?, onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val vm = viewModel(key = "reel-$round") { ReelViewModel(graph, context, preselected) }
    val step by vm.step.collectAsStateWithLifecycle()
    val reduce = LocalReduceMotion.current
    val notices = remember { AuraNotices() }

    val close = {
        vm.finishedAndClose()
        onClose()
    }
    val goBack = { if (!vm.back()) close() }
    BackHandler { goBack() }

    CompositionLocalProvider(LocalNotices provides notices) {
        Box(Modifier.fillMaxSize().pageBackground()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (step != ReelStep.Export) ReelTopBar(step, onBack = goBack)
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val forward = targetState > initialState
                        if (reduce) {
                            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                        } else {
                            (slideInHorizontally(tween(380, easing = Emphasized)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(260, delayMillis = 60))) togetherWith
                                (slideOutHorizontally(tween(380, easing = Emphasized)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(160)))
                        }
                    },
                    label = "reelStep",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { shown ->
                    when (shown) {
                        ReelStep.Media -> MediaStep(vm)
                        ReelStep.Music -> MusicStep(vm)
                        ReelStep.Sound -> SoundStep(vm)
                        ReelStep.Format -> FormatStep(vm)
                        ReelStep.Export -> ExportStep(vm, onClose = close)
                    }
                }
            }
            AuraSnackbarHost(notices, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 96.dp))
        }
    }
}

/** Back arrow (✕ on the first step) and four short lines, filled up to the current step. */
@Composable
private fun ReelTopBar(step: ReelStep, onBack: () -> Unit) {
    val haptics = rememberHaptics()
    val index = ChoosingSteps.indexOf(step)
    val progress = stringResource(R.string.reel_step, index + 1, ChoosingSteps.size)
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .bouncyClickable(pressedScale = 0.85f) {
                    haptics.tap()
                    onBack()
                },
        ) {
            Icon(
                if (index == 0) AuraIcons.Close else AuraIcons.ArrowBack,
                contentDescription = stringResource(if (index == 0) R.string.reel_close else R.string.action_back),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(Alignment.Center)
                .clearAndSetSemantics { contentDescription = progress },
        ) {
            repeat(ChoosingSteps.size) { i ->
                val color by animateColorAsState(
                    if (i <= index) AuraTheme.colors.accentLine else Color.White.copy(alpha = 0.18f),
                    tween(if (LocalReduceMotion.current) 0 else 250),
                    label = "reelProgress",
                )
                Box(Modifier.size(width = 28.dp, height = 4.dp).clip(PillShape).background(color))
            }
        }
    }
}

/** A step: heading + a line, scrolling content, and the main button fixed at the bottom. */
@Composable
internal fun ReelStepPage(
    title: String,
    text: String?,
    button: String?,
    onButton: () -> Unit,
    enabled: Boolean = true,
    scroll: Boolean = true,
    second: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(top = 4.dp, bottom = 12.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth().semantics { heading() },
            )
            if (text != null) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTheme.colors.textSecondary,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp).fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))
            content()
        }
        if (button != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            ) {
                AuraButton(button, onButton, Modifier.widthIn(max = 480.dp).fillMaxWidth(), enabled = enabled)
                second?.invoke()
            }
        }
    }
}

// ───────────────────────────────────────────────────────────── 1. Pick media

@Composable
private fun MediaStep(vm: ReelViewModel) {
    val state by vm.media.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val thumbs by vm.thumbs.collectAsStateWithLifecycle()
    val notices = LocalNotices.current
    val noPicker = stringResource(R.string.reel_no_picker)
    // Android's Photo Picker: no storage permission; the app only ever sees the one chosen file.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), vm::mediaPicked)
    val pick = {
        try {
            launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        } catch (e: ActivityNotFoundException) {
            notices.show(noPicker)
        }
    }
    val ready = state as? MediaState.Ready
    ReelStepPage(
        title = stringResource(R.string.reel_media_title),
        text = stringResource(R.string.reel_media_text),
        button = if (ready != null) stringResource(R.string.setup_next) else null,
        onButton = vm::next,
        enabled = ready != null && (!ready.media.isVideo || draft.trimmedUs >= 300_000L),
    ) {
        when (val s = state) {
            MediaState.Empty -> PickArea(onPick = pick)
            MediaState.Reading -> Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AuraTheme.colors.accentLine, strokeWidth = 3.dp)
            }
            is MediaState.Failed -> {
                PickArea(onPick = pick)
                Text(
                    stringResource(
                        when (s.reason) {
                            UnsupportedMediaException.Reason.TooBig -> R.string.reel_media_too_big
                            UnsupportedMediaException.Reason.NoPicture -> R.string.reel_media_no_picture
                            UnsupportedMediaException.Reason.Unreadable -> R.string.reel_media_unreadable
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = com.aura.music.ui.theme.AuraTones.Error,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
            is MediaState.Ready -> {
                val m = s.media
                ReelPictureBox(
                    vm = vm,
                    media = m,
                    aspectW = m.width,
                    aspectH = m.height,
                    fill = false,
                    maxHeight = 340.dp,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Text(
                    mediaInfo(m),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                )
                if (m.isVideo) {
                    TrimBar(
                        durationUs = m.durationUs,
                        startUs = draft.trimStartUs,
                        endUs = draft.trimEndUs,
                        thumbs = thumbs,
                        onChange = vm::setTrim,
                        progress = vm.preview.progress,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                    Text(
                        stringResource(R.string.reel_trim_summary, formatReelTime(draft.trimStartUs), formatReelTime(draft.trimEndUs), formatReelTime(draft.trimmedUs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                    if (m.durationUs > com.aura.music.domain.reel.ReelTiming.MAX_LENGTH_US) {
                        Text(
                            stringResource(R.string.reel_trim_max_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = AuraTheme.colors.textTertiary,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
                AuraTextAction(
                    stringResource(R.string.reel_media_change),
                    onClick = pick,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun PickArea(onPick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .heightIn(min = 260.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AuraTheme.colors.surfaceRaised)
            .bouncyClickable(pressedScale = 0.98f, onClick = onPick)
            .padding(24.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(AuraIcons.Photo, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.XLarge))
            Icon(AuraIcons.VideoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.XLarge))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.reel_media_pick_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.reel_media_pick_text),
            style = MaterialTheme.typography.bodySmall,
            color = AuraTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
        )
        AuraButton(stringResource(R.string.reel_media_pick_button), onPick, style = AuraButtonStyle.Secondary, compact = true)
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
