package com.aura.music.ui.reel

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.data.reel.ReelEncoders
import com.aura.music.domain.model.EffectSettings
import com.aura.music.domain.reel.HdrKind
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelBitrate
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelRules
import com.aura.music.domain.reel.ReelSound
import com.aura.music.domain.reel.ReelStorage
import com.aura.music.domain.reel.asReelSound
import com.aura.music.ui.components.AuraSegmentedControl
import com.aura.music.ui.components.AuraSwitch
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.player.EffectSlider
import com.aura.music.ui.player.EffectsControls
import com.aura.music.ui.player.LocalOnPlayerAccent
import com.aura.music.ui.player.PresetCard
import com.aura.music.ui.player.presetCaption
import com.aura.music.ui.player.presetIcon
import com.aura.music.ui.player.presetLabel
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

// ───────────────────────────────────────────────────────────── shared bits

/** A small upper-case section title inside a panel (16 dp from the edge). */
@Composable
internal fun PanelLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.textSecondary,
        letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** One short grey line under a control. */
@Composable
internal fun PanelHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = AuraTheme.colors.textSecondary,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** Title + one-line hint + switch; the whole line toggles. */
@Composable
internal fun ReelSwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .bouncyClickable(pressedScale = 0.99f, role = Role.Switch, enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        AuraSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A card that can be chosen (radio): accent edge and a filled dot when chosen. */
@Composable
private fun ChoiceCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceRaised)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accentLine else Color.White.copy(alpha = 0.06f), shape)
            .selectable(selected = selected, role = Role.RadioButton) {
                haptics.tap()
                onClick()
            },
    ) { content() }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val colors = AuraTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(2.dp, if (selected) colors.accentLine else Color.White.copy(alpha = 0.4f), CircleShape),
    ) {
        if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accentLine))
    }
}

/** A small accent tag ("Recommended"). */
@Composable
private fun Tag(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.accentOnDark,
        maxLines = 1,
        modifier = Modifier
            .clip(PillShape)
            .background(AuraTheme.colors.accent.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

// ───────────────────────────────────────────────────────────── Sound

internal fun soundLabel(s: ReelSound): Int = when (s) {
    ReelSound.Normal -> R.string.reel_sound_normal
    ReelSound.SlowedReverb -> R.string.reel_sound_slowed
    ReelSound.Nightcore -> R.string.reel_sound_nightcore
    ReelSound.DeepBass -> R.string.reel_sound_deep_bass
    ReelSound.EightD -> R.string.reel_sound_8d
    ReelSound.Custom -> R.string.reel_sound_custom
}

private fun soundHint(s: ReelSound): Int = when (s) {
    ReelSound.Normal -> R.string.reel_sound_normal_hint
    ReelSound.SlowedReverb -> R.string.reel_sound_slowed_hint
    ReelSound.Nightcore -> R.string.reel_sound_nightcore_hint
    ReelSound.DeepBass -> R.string.reel_sound_deep_bass_hint
    ReelSound.EightD -> R.string.reel_sound_8d_hint
    ReelSound.Custom -> R.string.reel_sound_custom_hint
}

private fun soundIcon(s: ReelSound, selected: Boolean): ImageVector =
    s.preset?.let { presetIcon(it, selected) } ?: if (selected) AuraIcons.MusicNoteFilled else AuraIcons.MusicNote

@Composable
private fun soundCaption(s: ReelSound, settings: EffectSettings): String =
    s.preset?.let { presetCaption(it, settings) } ?: stringResource(R.string.reel_sound_caption_normal)

/**
 * The SAME preset cards as the player's Sound effects sheet (plus Normal), a sideways row with
 * the next card peeking in; Custom shows the same sound pad and thin sliders. Then Normalise
 * volume and, for a video, its own sound.
 */
@Composable
internal fun SoundPanel(vm: ReelViewModel) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val m = vm.readyMedia() ?: return
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val colors = AuraTheme.colors
    val accent = colors.accent
    val onAccent = colors.onAccent
    val sound = draft.effects.asReelSound()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        PanelLabel(stringResource(R.string.reel_panel_sound))
        // A light palette accent (amber, rose…) gets deepened under the card's white words, as in the player.
        CompositionLocalProvider(LocalOnPlayerAccent provides { onAccent }) {
            val cardScroll = rememberScrollState()
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(cardScroll)
                    .padding(horizontal = 16.dp)
                    .selectableGroup(),
            ) {
                ReelSound.entries.forEach { s ->
                    PresetCard(
                        icon = soundIcon(s, s == sound),
                        name = s.preset?.let { presetLabel(it) } ?: stringResource(R.string.reel_sound_normal),
                        caption = soundCaption(s, draft.effects),
                        selected = s == sound,
                        accent = { accent },
                        enabled = true,
                    ) {
                        haptics.tap()
                        vm.chooseSound(s)
                    }
                }
            }
            // Keep the chosen card in view.
            var first by remember { mutableStateOf(true) }
            val density = LocalDensity.current
            LaunchedEffect(sound) {
                val max = snapshotFlow { cardScroll.maxValue }.first { it >= 0 }
                // Centre the chosen card: 16 dp edge + 104 dp cards 10 dp apart.
                val target = with(density) {
                    val cardLeft = (16.dp + (104.dp + 10.dp) * sound.ordinal).toPx()
                    (cardLeft - (cardScroll.viewportSize - 104.dp.toPx()) / 2f).toInt()
                }.coerceIn(0, max)
                if (first || reduce) cardScroll.scrollTo(target) else cardScroll.animateScrollTo(target)
                first = false
            }
        }
        PanelHint(stringResource(soundHint(sound)))
        if (sound == ReelSound.Custom) {
            Spacer(Modifier.height(4.dp))
            // The very same pad and Fine-tune sliders as the player's sheet (the cards above choose; no "Apply to").
            EffectsControls(
                settings = draft.effects,
                enabled = true,
                live = false,
                accent = { accent },
                actions = vm.effectActions,
                stagger = rememberStagger(),
                onFineTuneOpened = {},
                showPresets = false,
                showScope = false,
            )
        }
        ReelSwitchRow(
            title = stringResource(R.string.reel_sound_normalize),
            hint = stringResource(R.string.reel_sound_normalize_hint),
            checked = draft.normalize,
            onChange = vm::setNormalize,
        )
        if (m.isVideo) {
            PanelLabel(stringResource(R.string.reel_sound_original))
            if (m.hasAudio) {
                AuraSegmentedControl(
                    options = listOf(false, true),
                    selected = draft.originalSound,
                    label = { stringResource(if (it) R.string.reel_on else R.string.reel_off) },
                    onSelect = vm::setOriginalSound,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                PanelHint(stringResource(R.string.reel_sound_original_hint))
                if (draft.originalSound) {
                    EffectSlider(
                        label = stringResource(R.string.reel_sound_original_volume),
                        valueText = "${(draft.originalVolume * 100).roundToInt()}%",
                        value = draft.originalVolume,
                        range = 0f..1f,
                        onChange = vm::setOriginalVolume,
                    )
                }
            } else {
                PanelHint(stringResource(R.string.reel_sound_original_none))
            }
        }
    }
}

// ───────────────────────────────────────────────────────────── Shape

internal fun aspectLabel(a: ReelAspect): Int = when (a) {
    ReelAspect.Story -> R.string.reel_aspect_story
    ReelAspect.Portrait -> R.string.reel_aspect_portrait
    ReelAspect.Square -> R.string.reel_aspect_square
    ReelAspect.Original -> R.string.reel_aspect_original
}

/** Four shape cards (each drawn in proportion), Fit | Fill, and the no-effects promise. */
@Composable
internal fun ShapePanel(vm: ReelViewModel) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val m = vm.readyMedia() ?: return
    val (aw, ah) = previewShape(draft.aspect, m.width, m.height)
    val sameShape = draft.aspect == ReelAspect.Original || ReelGeometry.sameShape(m.width, m.height, aw * 1000, ah * 1000)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        PanelLabel(stringResource(R.string.reel_format_shape))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        ) {
            ReelAspect.entries.forEach { a ->
                val (w, h) = previewShape(a, m.width, m.height)
                AspectCard(
                    label = stringResource(aspectLabel(a)),
                    ratioW = w,
                    ratioH = h,
                    selected = a == draft.aspect,
                    onClick = { vm.setAspect(a) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        PanelLabel(stringResource(R.string.reel_shape_fit_title))
        AuraSegmentedControl(
            options = listOf(ReelFit.Fit, ReelFit.Fill),
            selected = draft.fit,
            label = { stringResource(if (it == ReelFit.Fill) R.string.reel_format_fill else R.string.reel_format_fit) },
            onSelect = vm::setFit,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        PanelHint(
            stringResource(
                when {
                    sameShape -> R.string.reel_shape_same
                    draft.fit == ReelFit.Fill -> R.string.reel_format_fill_hint
                    else -> R.string.reel_format_fit_hint
                },
            ),
        )
        Spacer(Modifier.height(12.dp))
        // The no-effects promise, said once.
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(horizontal = 16.dp)) {
            Icon(AuraIcons.Info, contentDescription = null, tint = AuraTheme.colors.textTertiary, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.reel_shape_promise),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textTertiary,
            )
        }
    }
}

/** A shape card: the ratio drawn as a rounded rectangle in proportion, and its name. */
@Composable
private fun AspectCard(label: String, ratioW: Int, ratioH: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = AuraTheme.colors
    val haptics = rememberHaptics()
    val shape = RoundedCornerShape(12.dp)
    val line = if (selected) colors.accentLine else Color.White.copy(alpha = 0.7f)
    val wash = colors.accent.copy(alpha = 0.3f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .heightIn(min = 92.dp)
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceRaised)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accentLine else Color.White.copy(alpha = 0.06f), shape)
            .selectable(selected = selected, role = Role.RadioButton) {
                haptics.tap()
                onClick()
            }
            .padding(vertical = 12.dp, horizontal = 4.dp),
    ) {
        Canvas(Modifier.size(width = 40.dp, height = 44.dp)) {
            val r = ratioW.toFloat() / ratioH.coerceAtLeast(1)
            val bw: Float
            val bh: Float
            if (r > size.width / size.height) {
                bw = size.width
                bh = size.width / r
            } else {
                bh = size.height
                bw = size.height * r
            }
            val tl = Offset((size.width - bw) / 2f, (size.height - bh) / 2f)
            val corner = CornerRadius(4.dp.toPx())
            if (selected) drawRoundRect(wash, topLeft = tl, size = Size(bw, bh), cornerRadius = corner)
            drawRoundRect(line, topLeft = tl, size = Size(bw, bh), cornerRadius = corner, style = Stroke(2.dp.toPx()))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else AuraTheme.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ───────────────────────────────────────────────────────────── Quality

/** Resolution cards with a live size, Original quality when possible, frame rate and video format. */
@Composable
internal fun QualityPanel(vm: ReelViewModel) {
    val context = LocalContext.current
    val draft by vm.draft.collectAsStateWithLifecycle()
    val resolutions by vm.resolutions.collectAsStateWithLifecycle()
    val hevcAvailable by vm.hevcAvailable.collectAsStateWithLifecycle()
    val m = vm.readyMedia() ?: return
    val canKeep = vm.canKeepOriginal(draft)
    val keep = draft.keepOriginal && canKeep
    val fps = ReelRules.outputFrameRate(m)
    val recommended = ReelRules.defaultResolution(resolutions)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        PanelLabel(stringResource(R.string.reel_format_size))
        if (resolutions.isEmpty()) {
            PanelHint(stringResource(R.string.reel_format_no_size))
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp).selectableGroup(),
            ) {
                resolutions.forEach { r ->
                    val size = ReelGeometry.outputSize(draft.aspect, r, m.width, m.height)
                    val bitrate = ReelBitrate.clampToEncoder(ReelBitrate.video(size.width, size.height, fps, draft.codec), ReelEncoders.bitrateRange(draft.codec))
                    val bytes = ReelStorage.estimateOutputBytes(bitrate, draft.lengthUs)
                    val tag = when {
                        r == recommended -> stringResource(R.string.reel_quality_recommended)
                        r.shortSide == m.shortSide -> stringResource(R.string.reel_quality_original_size)
                        else -> null
                    }
                    ResolutionCard(
                        label = r.label,
                        dimensions = "${size.width} × ${size.height}",
                        tag = tag,
                        estimate = stringResource(R.string.reel_quality_about, Formatter.formatShortFileSize(context, bytes)),
                        selected = !keep && draft.resolution == r,
                        onClick = { vm.setResolution(r) },
                    )
                }
            }
            PanelHint(stringResource(R.string.reel_format_size_limit))
        }

        // Frame rate: fixed by the picture; explained in one line.
        val fpsText = if (fps % 1f == 0f) fps.roundToInt().toString() else "%.2f".format(fps)
        InfoRow(
            title = stringResource(R.string.reel_quality_fps),
            value = stringResource(R.string.reel_quality_fps_value, fpsText),
            text = when {
                !m.isVideo -> stringResource(R.string.reel_format_photo_fps)
                ReelRules.needsFrameDrop(m) -> stringResource(R.string.reel_format_fps_capped, m.frameRate.roundToInt())
                else -> stringResource(R.string.reel_quality_fps_same)
            },
        )
        if (!keep) {
            if (hevcAvailable) {
                PanelLabel(stringResource(R.string.reel_format_codec))
                AuraSegmentedControl(
                    options = ReelCodec.entries,
                    selected = draft.codec,
                    label = { stringResource(if (it == ReelCodec.H264) R.string.reel_format_h264 else R.string.reel_format_hevc) },
                    onSelect = vm::setCodec,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                PanelHint(stringResource(if (draft.codec == ReelCodec.H264) R.string.reel_format_h264_hint else R.string.reel_format_hevc_hint))
            } else {
                InfoRow(
                    title = stringResource(R.string.reel_format_codec),
                    value = stringResource(R.string.reel_format_h264),
                    text = stringResource(R.string.reel_format_h264_hint),
                )
            }
        }
        // Last: Original quality (no re-encoding), or one line on why it isn't possible.
        if (m.isVideo) {
            PanelLabel(stringResource(R.string.reel_format_keep))
            if (canKeep) {
                ChoiceCard(selected = keep, onClick = { vm.setKeepOriginal(!keep) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.reel_format_keep), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.reel_format_keep_hint), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
                            Text(
                                stringResource(R.string.reel_quality_about, Formatter.formatShortFileSize(context, keptBytes(m, draft.trimmedUs))),
                                style = MaterialTheme.typography.labelMedium,
                                color = AuraTheme.colors.textSecondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        AuraSwitch(checked = keep, onCheckedChange = null)
                    }
                }
            } else {
                PanelHint(
                    stringResource(if (draft.aspect != ReelAspect.Original) R.string.reel_format_keep_needs_original else R.string.reel_format_keep_unavailable),
                )
            }
        }

        if (m.hdr != HdrKind.None) {
            val kept = keep || ReelEncoders.canKeepHdr(draft.codec, m.hdr)
            PanelHint(stringResource(if (kept) R.string.reel_format_hdr_kept else R.string.reel_format_hdr_sdr))
        }
    }
}

/** About how big an "Original quality" reel is: the kept part of the source file. */
private fun keptBytes(m: ReelMedia, trimmedUs: Long): Long =
    if (m.durationUs <= 0) m.sizeBytes else (m.sizeBytes.toDouble() * trimmedUs / m.durationUs).toLong()

@Composable
private fun ResolutionCard(label: String, dimensions: String, tag: String?, estimate: String, selected: Boolean, onClick: () -> Unit) {
    ChoiceCard(selected = selected, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
            RadioDot(selected)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (tag != null) {
                        Spacer(Modifier.width(8.dp))
                        Tag(tag)
                    }
                }
                Text(dimensions, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Text(estimate, style = MaterialTheme.typography.labelLarge, color = AuraTheme.colors.textSecondary, maxLines = 1)
        }
    }
}

/** A small fixed row: "Frame rate ……… 30 fps" with one plain line under it. */
@Composable
private fun InfoRow(title: String, value: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = AuraTheme.colors.textSecondary)
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, modifier = Modifier.padding(top = 2.dp))
    }
}

