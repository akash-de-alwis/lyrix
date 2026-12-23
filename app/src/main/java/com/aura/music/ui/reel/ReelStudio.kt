package com.aura.music.ui.reel

import android.Manifest
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.data.reel.ReelGallery
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.components.SheetHandle
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.glassSurface
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.GlassPanelText
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape

/** The Studio's four panels. Icons: outline when idle, filled when open (like the bottom bar). */
internal enum class StudioTab(val label: Int, val icon: () -> ImageVector, val iconOn: () -> ImageVector) {
    Music(R.string.reel_tab_music, { AuraIcons.MusicNote }, { AuraIcons.MusicNoteFilled }),
    Sound(R.string.reel_tab_sound, { AuraIcons.Waveform }, { AuraIcons.WaveformFilled }),
    Shape(R.string.reel_tab_shape, { AuraIcons.Crop }, { AuraIcons.CropFilled }),
    Quality(R.string.reel_tab_quality, { AuraIcons.Quality }, { AuraIcons.QualityFilled }),
}

/**
 * The Reel Studio: one editor screen.
 *
 *   top bar      ✕ · New reel · Export
 *   preview      the reel's exact shape, ~half the screen; tap = play/pause with the real sound
 *   timeline     Picture track (trim bar / photo block: its end handle = the reel's length)
 *                and Music track (waveform with the part used)
 *   panel        the open tab's controls, under the timeline (the preview shrinks to make room)
 *   tab bar      Music · Sound · Shape · Quality
 *
 * Nothing is ever cut off: the preview gives way first, then the panel scrolls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReelStudio(vm: ReelViewModel, onClose: () -> Unit) {
    val mediaState by vm.media.collectAsStateWithLifecycle()
    val media = (mediaState as? MediaState.Ready)?.media ?: return
    val draft by vm.draft.collectAsStateWithLifecycle()
    val songState by vm.song.collectAsStateWithLifecycle()
    val reduce = LocalReduceMotion.current
    // No song yet: start with the Music panel open. Remembered for this session.
    var tab by rememberSaveable { mutableStateOf(StudioTab.Music) }
    var panelOpen by rememberSaveable { mutableStateOf(true) }
    // Dragged up: the panel takes the whole editor area (small phones, the Custom sound pad).
    var panelBig by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = panelOpen) { if (panelBig) panelBig = false else panelOpen = false }
    val typing = WindowInsets.isImeVisible

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        StudioTopBar(
            vm = vm,
            onClose = onClose,
            onNeedSong = {
                tab = StudioTab.Music
                panelOpen = true
            },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val area = maxHeight
            val density = LocalDensity.current
            var timelinePx by remember { mutableIntStateOf(0) }
            val timeline = with(density) { timelinePx.toDp() }
            val screen = LocalConfiguration.current.screenHeightDp.dp
            // Closed: about 54% of the screen. Open: smaller, so the panel gets at least ~150 dp.
            val closedHeight = min(screen * 0.54f, area - timeline - 8.dp).coerceAtLeast(96.dp)
            val openHeight = min(max(area * 0.36f, 150.dp), area - timeline - 180.dp).coerceAtLeast(96.dp)
            val previewHeight by animateDpAsState(
                if (panelOpen) openHeight else closedHeight,
                if (reduce) tween(0) else spring(dampingRatio = 0.9f, stiffness = 420f),
                label = "previewHeight",
            )
            Column(Modifier.fillMaxSize()) {
                // Typing a search: the preview and timeline step aside so the results have room.
                AnimatedVisibility(
                    visible = !((typing || panelBig) && panelOpen),
                    enter = if (reduce) fadeIn(tween(120)) else fadeIn(tween(180)) + expandVertically(tween(220)),
                    exit = if (reduce) fadeOut(tween(90)) else fadeOut(tween(120)) + shrinkVertically(tween(200)),
                ) {
                    Column {
                        StudioPreview(vm, media, compact = previewHeight < 170.dp, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(previewHeight))
                        StudioTimeline(
                            vm = vm,
                            media = media,
                            onAddSong = {
                                tab = StudioTab.Music
                                panelOpen = true
                            },
                            modifier = Modifier.onSizeChanged { timelinePx = it.height },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = panelOpen,
                    enter = if (reduce) fadeIn(tween(120)) else fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 5 },
                    exit = if (reduce) fadeOut(tween(90)) else fadeOut(tween(140)) + slideOutVertically(tween(200)) { it / 5 },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    StudioPanel(
                        tab = tab,
                        vm = vm,
                        big = panelBig,
                        onBig = { panelBig = it },
                        onCollapse = {
                            panelBig = false
                            panelOpen = false
                        },
                    )
                }
            }
        }
        if (!typing) {
            StudioTabBar(
                selected = tab.takeIf { panelOpen },
                onSelect = { t ->
                    if (panelOpen && t == tab) {
                        panelOpen = false
                        panelBig = false
                    } else {
                        tab = t
                        panelOpen = true
                    }
                },
            )
        }
    }
}

// ───────────────────────────────────────────────────────────── top bar + export

@Composable
private fun StudioTopBar(vm: ReelViewModel, onClose: () -> Unit, onNeedSong: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val notices = LocalNotices.current
    val draft by vm.draft.collectAsStateWithLifecycle()
    val songState by vm.song.collectAsStateWithLifecycle()
    val resolutions by vm.resolutions.collectAsStateWithLifecycle()
    val ready = songState is SongState.Ready && vm.canExport(draft)
    var noSpace by remember { mutableStateOf<Long?>(null) }
    val needSong = stringResource(R.string.reel_export_needs_song)
    val songNotReady = stringResource(R.string.reel_export_song_not_ready)
    val noSize = stringResource(R.string.reel_format_no_size)

    // Exporting: notifications (Android 13+, only to show progress; a "no" is fine) and,
    // on Android 8–9, storage access to save into Movies/LYRIX.
    fun begin() {
        val missing = vm.missingSpace()
        if (missing != null) noSpace = missing else vm.startExport()
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!ReelGallery.hasLegacyPermission(context)) legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else begin()
    }
    val export = {
        when {
            Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            !ReelGallery.hasLegacyPermission(context) -> legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else -> begin()
        }
    }
    // Why Export can't be pressed yet, in one short line (shown when it's tapped anyway).
    val blocked = {
        haptics.tap()
        when (songState) {
            SongState.Empty, is SongState.Failed -> {
                notices.show(needSong)
                onNeedSong()
            }
            is SongState.Preparing -> notices.show(songNotReady)
            is SongState.Ready -> if (resolutions.isEmpty()) notices.show(noSize)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
    ) {
        val closeLabel = stringResource(R.string.reel_close)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .bouncyClickable(pressedScale = 0.85f, onClickLabel = closeLabel) {
                    haptics.tap()
                    onClose()
                }
                .semantics { contentDescription = closeLabel },
        ) { Icon(AuraIcons.Close, contentDescription = null) }
        Text(
            stringResource(R.string.reel_studio_title),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
        )
        Box {
            AuraButton(
                stringResource(R.string.reel_export),
                onClick = export,
                enabled = ready,
                compact = true,
            )
            if (!ready) {
                // The greyed pill still answers a tap: it says what's missing.
                val hint = if (songState is SongState.Preparing) songNotReady else needSong
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(PillShape)
                        .bouncyClickable(pressedScale = 1f, onClickLabel = hint, onClick = blocked),
                )
            }
        }
    }

    noSpace?.let { missing ->
        AuraDialog(
            title = stringResource(R.string.reel_no_space_title),
            message = stringResource(R.string.reel_no_space_text, Formatter.formatShortFileSize(context, missing)),
            onDismiss = { noSpace = null },
            confirmLabel = stringResource(R.string.reel_retry),
            onConfirm = {
                noSpace = null
                begin()
            },
        )
    }
}

// ───────────────────────────────────────────────────────────── preview

@Composable
private fun StudioPreview(vm: ReelViewModel, media: ReelMedia, compact: Boolean, modifier: Modifier) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val playing by vm.preview.playing.collectAsStateWithLifecycle()
    val songState by vm.song.collectAsStateWithLifecycle()
    // A still photo with no song yet has nothing to play, so no play button then.
    val canPlay = media.isVideo || songState is SongState.Ready
    val (aw, ah) = previewShape(draft.aspect, media.width, media.height)
    val sameShape = draft.aspect == ReelAspect.Original || ReelGeometry.sameShape(media.width, media.height, aw * 1000, ah * 1000)
    val fill = draft.fit == ReelFit.Fill
    ReelFrame(
        mediaWidth = media.width,
        mediaHeight = media.height,
        aspectW = aw,
        aspectH = ah,
        fill = fill,
        offset = draft.offset,
        onOffset = vm::setOffset,
        onTap = if (canPlay) vm.preview::toggle else null,
        modifier = modifier,
        overlay = {
            // A thumbnail-sized preview (small phone, panel open) keeps only the play button.
            if (fill && !sameShape && !compact) {
                OverlayPill(
                    stringResource(R.string.reel_studio_hold_hint),
                    icon = AuraIcons.Crop,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
                )
            }
            if (canPlay) {
                AnimatedVisibility(
                    visible = !playing,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
                    exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.85f),
                    modifier = Modifier.align(Alignment.Center),
                ) { PlayBubble(playing = playing, onClick = vm.preview::toggle, modifier = if (compact) Modifier.scale(0.65f) else Modifier) }
            }
            if (!compact) TimeBadge(vm, draft.lengthUs, Modifier.align(Alignment.BottomEnd).padding(10.dp))
        },
    ) { ReelLivePicture(vm, media) }
}

/** "0:12 / 0:30" in the preview's corner. Only this little badge redraws while playing. */
@Composable
private fun TimeBadge(vm: ReelViewModel, lengthUs: Long, modifier: Modifier) {
    val progress = vm.preview.progress.collectAsStateWithLifecycle()
    val total = formatReelTime(lengthUs)
    val text by remember(lengthUs) { derivedStateOf { "${formatReelTime((progress.value * lengthUs).toLong())} / $total" } }
    OverlayPill(text, modifier)
}

// ───────────────────────────────────────────────────────────── timeline

@Composable
private fun StudioTimeline(vm: ReelViewModel, media: ReelMedia, onAddSong: () -> Unit, modifier: Modifier = Modifier) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val songState by vm.song.collectAsStateWithLifecycle()
    val thumbs by vm.thumbs.collectAsStateWithLifecycle()
    val limit = vm.lengthLimitUs(draft)
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        // ── Picture track: its end handle is the reel's length ──
        TrackHeader(
            icon = if (media.isVideo) AuraIcons.VideoCamera else AuraIcons.Photo,
            title = stringResource(R.string.reel_studio_picture),
        ) {
            Text(
                stringResource(R.string.reel_studio_up_to, formatReelTime(limit)),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textTertiary,
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            LengthBadge(formatReelTime(draft.lengthUs))
        }
        Spacer(Modifier.height(6.dp))
        if (media.isVideo) {
            TrimBar(
                durationUs = media.durationUs,
                startUs = draft.trimStartUs,
                endUs = draft.trimEndUs,
                thumbs = thumbs,
                onChange = vm::setTrim,
                progress = vm.preview.progress,
                maxSpanUs = limit,
                modifier = Modifier.height(52.dp),
            )
        } else {
            PhotoBlock(
                lengthUs = draft.lengthUs,
                limitUs = limit,
                label = stringResource(R.string.reel_studio_photo_block, formatReelTime(draft.lengthUs)),
                onLength = vm::setLength,
                progress = vm.preview.progress,
            )
        }
        Spacer(Modifier.height(12.dp))

        // ── Music track ──
        val span = ReelTiming.sourceSpanUs(draft.lengthUs, draft.speed)
        val ready = songState as? SongState.Ready
        TrackHeader(icon = AuraIcons.MusicNote, title = stringResource(R.string.reel_studio_music)) {
            if (ready != null) {
                Text(
                    stringResource(R.string.reel_studio_uses, formatReelTime(draft.clipStartUs), formatReelTime(draft.clipStartUs + span)),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        when (val s = songState) {
            is SongState.Ready -> ClipWaveform(
                peaks = s.song.analysis.peaks,
                songUs = s.song.durationUs,
                clipStartUs = draft.clipStartUs,
                sourceSpanUs = span,
                onStart = vm::setClipStart,
                progress = vm.preview.progress,
                modifier = Modifier.height(52.dp),
            )
            is SongState.Preparing -> TrackBox {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text(
                        stringResource(if (s.prep is com.aura.music.data.reel.SongPrep.Fetching) R.string.reel_music_fetching else R.string.reel_music_reading),
                        style = MaterialTheme.typography.labelMedium,
                        color = AuraTheme.colors.textSecondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    val prep = s.prep
                    if (prep is com.aura.music.data.reel.SongPrep.Fetching && prep.fraction > 0f) {
                        LinearProgressIndicator(progress = { prep.fraction }, color = AuraTheme.colors.accentLine, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(color = AuraTheme.colors.accentLine, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            is SongState.Failed -> TrackBox {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                    Icon(AuraIcons.Warning, contentDescription = null, tint = AuraTones.Error, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (s.noInternet) R.string.reel_music_failed_offline_short else R.string.reel_music_failed_short),
                        style = MaterialTheme.typography.labelMedium,
                        color = AuraTones.Error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    AuraTextAction(stringResource(R.string.action_try_again), onClick = { vm.chooseSong(s.song) })
                }
            }
            SongState.Empty -> AddSongTrack(onAddSong)
        }
        if (ready != null && draft.speed != 1f) {
            Text(
                stringResource(R.string.reel_music_speed_note, formatReelTime(span), formatReelTime(draft.lengthUs)),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textTertiary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun TrackHeader(icon: ImageVector, title: String, trailing: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
        Icon(icon, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = AuraTheme.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** The reel's length as a small accent badge ("0:30"). */
@Composable
private fun LengthBadge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = AuraTheme.colors.onAccent,
        maxLines = 1,
        modifier = Modifier
            .clip(PillShape)
            .background(AuraTheme.colors.accent)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun TrackBox(content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AuraTheme.colors.surfaceRaised),
    ) { content() }
}

/** No song yet: an outlined track that opens the Music panel. */
@Composable
private fun AddSongTrack(onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val outline = AuraTheme.colors.outline
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .bouncyClickable(pressedScale = 0.98f, role = Role.Button) {
                haptics.tap()
                onClick()
            }
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp),
    ) {
        Icon(AuraIcons.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.reel_studio_add_song), style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

// ───────────────────────────────────────────────────────────── panel + tab bar

/** The open tab's controls, under the timeline. Glass: a floating frosted panel; Classic: a dark card. */
@Composable
private fun StudioPanel(tab: StudioTab, vm: ReelViewModel, big: Boolean, onBig: (Boolean) -> Unit, onCollapse: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val glass = LocalGlass.current.isGlass
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = 8.dp)
            .then(
                if (glass) Modifier.glassSurface(shape, GlassTier.Floating, shadow = 0.dp)
                else Modifier.clip(shape).background(AuraTheme.colors.surface1),
            ),
    ) {
        PanelHandle(big, onBig, onCollapse)
        GlassPanelText {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    StudioTab.Music -> MusicPanel(vm)
                    StudioTab.Sound -> SoundPanel(vm)
                    StudioTab.Shape -> ShapePanel(vm)
                    StudioTab.Quality -> QualityPanel(vm)
                }
            }
        }
    }
}

/**
 * The grab handle. Drag up: the panel takes the whole editor area; drag down: back to normal,
 * then folded away. Tap: a big panel goes back to normal, a normal one folds away.
 */
@Composable
private fun PanelHandle(big: Boolean, onBig: (Boolean) -> Unit, onCollapse: () -> Unit) {
    val haptics = rememberHaptics()
    val collapse = stringResource(R.string.reel_panel_collapse)
    val expand = stringResource(R.string.reel_panel_expand)
    val shrink = stringResource(R.string.reel_panel_shrink)
    val threshold = with(LocalDensity.current) { 40.dp.toPx() }
    val tapAction = {
        haptics.tap()
        if (big) onBig(false) else onCollapse()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(big) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = {
                        when {
                            pulled < -threshold && !big -> {
                                haptics.tap()
                                onBig(true)
                            }
                            pulled > threshold && big -> {
                                haptics.tap()
                                onBig(false)
                            }
                            pulled > threshold -> {
                                haptics.tap()
                                onCollapse()
                            }
                        }
                    },
                ) { change, dy ->
                    change.consume()
                    pulled += dy
                }
            }
            .bouncyClickable(pressedScale = 1f, onClickLabel = if (big) shrink else collapse, onClick = tapAction)
            .semantics {
                contentDescription = if (big) shrink else collapse
                onClick(if (big) shrink else collapse) {
                    tapAction()
                    true
                }
                if (!big) {
                    customActions = listOf(CustomAccessibilityAction(expand) { onBig(true); true })
                }
            },
    ) { SheetHandle(Modifier.padding(0.dp)) }
}

/**
 * Music · Sound · Shape · Quality. Classic: a solid bar like the app's bottom bar.
 * Glass: a floating frosted capsule (a floating layer, so it's glass).
 */
@Composable
private fun StudioTabBar(selected: StudioTab?, onSelect: (StudioTab) -> Unit) {
    val glass = LocalGlass.current.isGlass
    val colors = AuraTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (glass) {
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                        .glassSurface(PillShape, GlassTier.Floating)
                } else {
                    Modifier
                        .background(colors.background)
                        .drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                },
            )
            .heightIn(min = 60.dp)
            .selectableGroup(),
    ) {
        StudioTab.entries.forEach { t -> TabItem(t, t == selected, Modifier.weight(1f)) { onSelect(t) } }
    }
}

@Composable
private fun TabItem(tab: StudioTab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val tint by animateColorAsState(if (selected) Color.White else Color.White.copy(alpha = 0.65f), tween(if (reduce) 0 else 120), label = "tabTint")
    val capsule by animateColorAsState(if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent, tween(if (reduce) 0 else 160), label = "tabCapsule")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .heightIn(min = 60.dp)
            .selectable(selected = selected, role = Role.Tab) {
                haptics.tap()
                onClick()
            }
            .padding(vertical = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(width = 52.dp, height = 28.dp).clip(PillShape).background(capsule),
        ) {
            Icon(if (selected) tab.iconOn() else tab.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(AuraIconSize.Medium))
        }
        Spacer(Modifier.height(2.dp))
        Text(stringResource(tab.label), fontSize = 11.sp, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

/** The box shape used by previews: the reel's shape, or the picture's own for "Original". */
internal fun previewShape(aspect: ReelAspect, w: Int, h: Int): Pair<Int, Int> =
    if (aspect == ReelAspect.Original) w to h else aspect.w to aspect.h

