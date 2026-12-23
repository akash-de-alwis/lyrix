package com.aura.music.ui.player

import com.aura.music.ui.components.AuraSwitch
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraSheetHost
import com.aura.music.ui.components.SheetStop
import com.aura.music.ui.components.rememberAuraSheetState

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.music.R
import com.aura.music.domain.model.EffectPreset
import com.aura.music.domain.model.EffectPresets
import com.aura.music.domain.model.EffectScope
import com.aura.music.domain.model.EffectSettings
import com.aura.music.ui.components.StaggerState
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.drawGrain
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.sheetContentSpring
import com.aura.music.ui.components.staggeredAppear
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraMotion
import com.aura.music.ui.theme.AuraColors
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import com.aura.music.ui.components.GlassTier
import com.aura.music.ui.components.glassSurface
import com.aura.music.ui.theme.LocalGlass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
fun presetLabel(preset: EffectPreset): String = stringResource(
    when (preset) {
        EffectPreset.SlowedReverb -> R.string.effects_preset_slowed
        EffectPreset.Nightcore -> R.string.effects_preset_nightcore
        EffectPreset.DeepBass -> R.string.effects_preset_deep_bass
        EffectPreset.EightD -> R.string.effects_preset_8d
        EffectPreset.Custom -> R.string.effects_preset_custom
    },
)

/** The one-word feel under a preset card's name ("lush", "bright"…). */
@Composable
private fun presetFeel(preset: EffectPreset): String = stringResource(
    when (preset) {
        EffectPreset.SlowedReverb -> R.string.effects_caption_slowed
        EffectPreset.Nightcore -> R.string.effects_caption_nightcore
        EffectPreset.DeepBass -> R.string.effects_caption_deep_bass
        EffectPreset.EightD -> R.string.effects_caption_8d
        EffectPreset.Custom -> R.string.effects_caption_custom
    },
)

/** Each preset's own icon: outline normally, filled when it's the chosen one. */
private fun presetIcon(preset: EffectPreset, selected: Boolean): ImageVector = when (preset) {
    EffectPreset.SlowedReverb -> if (selected) AuraIcons.SlowedReverbOn else AuraIcons.SlowedReverb
    EffectPreset.Nightcore -> if (selected) AuraIcons.BoltFilled else AuraIcons.Bolt
    EffectPreset.DeepBass -> if (selected) AuraIcons.SpeakerFilled else AuraIcons.Speaker
    EffectPreset.EightD -> if (selected) AuraIcons.HeadphonesFilled else AuraIcons.Headphones
    EffectPreset.Custom -> if (selected) AuraIcons.TuneFilled else AuraIcons.Tune
}

private fun speedText(v: Float): String = "%.2f×".format(v)

private fun percent(v: Float): String = "${(v * 100f).roundToInt()}%"

/**
 * The small badge on the mini-player's cover while the effect is on: an 18 dp circle in the
 * cover's accent with the solid vinyl icon, ringed in the background colour so it sits cleanly.
 */
@Composable
fun EffectBadge(visible: Boolean, accent: () -> Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val description = stringResource(R.string.effects_badge)
    val colors = AuraTheme.colors
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 500f)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .drawBehind {
                    drawCircle(colors.background) // the ring around it
                    drawCircle(accent(), radius = this.size.minDimension / 2f - 1.5.dp.toPx())
                }
                .semantics { contentDescription = description },
        ) {
            // Badge-sized (smaller than the standard icon sizes on purpose).
            Icon(AuraIcons.SlowedReverbOn, contentDescription = null, tint = LocalOnPlayerAccent.current(), modifier = Modifier.size(size * 0.61f))
        }
    }
}

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val PadShape = RoundedCornerShape(24.dp)
private val CardShape = RoundedCornerShape(20.dp)

/** How far in from the pad's edge the orb's centre can go. */
private val PadInset = 22.dp

/** About 200 dp tall, trimmed a little so the header, pad and preset cards all fit at half height. */
private val PadHeight = 184.dp

/**
 * The Sound effects panel. Opens at half height (header, the sound pad and the preset
 * cards); dragging it up (or opening Fine-tune) shows the precise sliders and "Apply to".
 * Everything is heard live while it moves.
 *
 * @param accent the player's accent from the cover art (it fades when the song changes).
 * @param playing music is playing: the pad's ripples and bass glow only move then.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundEffectsSheet(
    effects: EffectsUiState,
    accent: () -> Color,
    actions: SoundEffectsActions,
    onDismiss: () -> Unit,
    playing: Boolean = true,
) {
    // Three stops: hidden, half height (header, pad and preset cards) and fully open.
    val sheetState = rememberAuraSheetState(hasHalf = true, tag = "SoundEffectsSheet")
    val accentColor = accent()
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val stagger = rememberStagger()
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.94f
    AuraSheetHost(
        state = sheetState,
        onDismiss = onDismiss,
        // The half stop shows the top half of the screen's height worth of the panel.
        halfHeight = { screen -> screen * 0.5f },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .then(
                    if (LocalGlass.current.isGlass) {
                        // Glass style: see-through glass over the blurred player, tinted with the cover colour
                        // (no light pool: Glass backdrops carry no blobs, Phase 12B).
                        val colors = AuraTheme.colors
                        Modifier.glassSurface(SheetShape, GlassTier.Window, tint = { lerp(colors.panelBase, accent(), 0.22f) })
                    } else {
                        Modifier.glassPanel(accent, AuraTheme.colors)
                    },
                )
                .navigationBarsPadding(),
        ) {
            SheetHandle()
            Column(
                Modifier
                    .sheetContentSpring()
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 20.dp),
            ) {
                val settings = effects.settings
                Header(
                    on = effects.isOn,
                    enabled = settings != null,
                    canReset = settings != null && effects.isOn && !settings.isDefault,
                    accent = accentColor,
                    onSwitch = { on ->
                        haptics.toggle(on)
                        actions.setEnabled(on)
                    },
                    onReset = {
                        haptics.tap()
                        actions.reset()
                    },
                    modifier = Modifier.staggeredAppear(0, stagger),
                )
                if (settings == null) {
                    // Loading (only for a moment after the app starts).
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = accentColor)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.effects_loading), style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    if (!effects.hasSong) {
                        NoteText(stringResource(R.string.effects_nothing_playing), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                    }
                    // Switched off: everything below fades back to 40% and can't be changed.
                    val on = effects.isOn
                    val dim by animateFloatAsState(if (on) 1f else 0.4f, tween(if (reduce) 120 else 260), label = "effectsDim")
                    Column(Modifier.graphicsLayer { alpha = dim }) {
                        EffectsControls(
                            settings = settings,
                            enabled = on,
                            live = on && playing && effects.hasSong,
                            accent = accent,
                            actions = actions,
                            stagger = stagger,
                            onFineTuneOpened = {
                                if (sheetState.target != SheetStop.Expanded) sheetState.expand()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The panel's glass surface: a deep shade of the cover's colour fading gently downwards,
 * a hair-thin light edge (brighter at the top, like light catching glass) and fine grain
 * so the long gradient never shows stripes. Read while drawing, so it fades with the song.
 */
private fun Modifier.glassPanel(accent: () -> Color, colors: AuraColors): Modifier = this
    .clip(SheetShape)
    .drawBehind {
        val a = accent()
        drawRect(
            Brush.verticalGradient(
                0f to lerp(colors.panelBase, a, 0.32f),
                0.35f to lerp(colors.panelBase, a, 0.2f),
                1f to lerp(colors.panelBase, a, 0.08f),
            ),
        )
        drawAccentPool(a)
        drawGrain(0.035f)
    }
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.06f))),
        shape = SheetShape,
    )

/** A soft pool of the cover's light near the panel's top edge. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAccentPool(a: Color) {
    drawRect(
        Brush.radialGradient(
            listOf(a.copy(alpha = 0.22f), Color.Transparent),
            center = Offset(size.width * 0.5f, 0f),
            radius = size.width * 0.75f,
        ),
    )
}

/** The small handle at the top of the panel. */
@Composable
private fun SheetHandle() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .padding(top = 10.dp, bottom = 2.dp)
                .size(width = 36.dp, height = 4.dp)
                .background(Color.White.copy(alpha = 0.32f), PillShape),
        )
    }
}

/** "Sound effects" on the left; a small Reset and the master switch (in the accent) on the right. */
@Composable
private fun Header(
    on: Boolean,
    enabled: Boolean,
    canReset: Boolean,
    accent: Color,
    onSwitch: (Boolean) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.effects_title)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        AuraTextAction(text = stringResource(R.string.effects_reset), onClick = onReset, enabled = canReset)
        Spacer(Modifier.width(4.dp))
        AuraSwitch(
            checked = on,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = title },
            onCheckedChange = onSwitch,
            accent = accent,
            thumb = LocalOnPlayerAccent.current(),
            edge = accent,
        )
    }
}

/**
 * The sound pad, preset cards, Fine-tune sliders and "Apply to". Also used by the reel creator's
 * Sound step, which has its own preset row ([showPresets] = false) and no "Apply to" ([showScope] = false).
 */
@Composable
internal fun EffectsControls(
    settings: EffectSettings,
    enabled: Boolean,
    live: Boolean,
    accent: () -> Color,
    actions: SoundEffectsActions,
    stagger: StaggerState,
    onFineTuneOpened: () -> Unit,
    showPresets: Boolean = true,
    showScope: Boolean = true,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val base = if (settings.preset == EffectPreset.Custom) settings.basePreset else settings.preset
    val baseSound = EffectPresets.sound(base)

    // ── Live values + the sound pad ──
    Column(Modifier.staggeredAppear(1, stagger).padding(horizontal = 16.dp)) {
        PadReadout(speed = settings.speed, reverb = settings.reverb)
        Spacer(Modifier.height(6.dp))
        SoundPad(
            settings = settings,
            enabled = enabled,
            live = live,
            accent = accent,
            onMove = actions.setSpeedAndReverb,
            onSnapRelease = { preset -> actions.selectPreset(preset) },
        )
    }

    // ── Preset cards ──
    if (showPresets) Column(Modifier.staggeredAppear(2, stagger).padding(top = 10.dp)) {
        val cardScroll = rememberScrollState()
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(cardScroll)
                .padding(horizontal = 16.dp)
                .selectableGroup(),
        ) {
            EffectPreset.entries.forEach { preset ->
                PresetCard(
                    preset = preset,
                    caption = presetCaption(preset, settings),
                    selected = preset == settings.preset,
                    accent = accent,
                    enabled = enabled,
                ) {
                    haptics.tap()
                    actions.selectPreset(preset)
                }
            }
        }
        // Keep the chosen card in view (moving the pad freely picks Custom, the last one).
        var firstScroll by remember { mutableStateOf(true) }
        LaunchedEffect(settings.preset) {
            val max = snapshotFlow { cardScroll.maxValue }.first { it >= 0 }
            val step = max / (EffectPreset.entries.size - 1).coerceAtLeast(1)
            val target = (settings.preset.ordinal * step - step).coerceIn(0, max)
            if (firstScroll || reduce) cardScroll.scrollTo(target) else cardScroll.animateScrollTo(target)
            firstScroll = false
        }
        AnimatedVisibility(visible = base == EffectPreset.EightD) {
            NoteText(stringResource(R.string.effects_8d_hint), Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp))
        }
    }

    // ── Fine-tune (folded away) ──
    Column(Modifier.staggeredAppear(3, stagger).padding(top = 10.dp)) {
        // Screen-reader users get it open from the start: the sliders are the pad's accessible twin.
        val context = LocalContext.current
        var open by rememberSaveable {
            val a11y = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            mutableStateOf(a11y?.isTouchExplorationEnabled == true)
        }
        val turn by animateFloatAsState(if (open) 180f else 0f, AuraMotion.gentleSpring(reduce), label = "fineTuneChevron")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(
                    onClickLabel = stringResource(if (open) R.string.effects_fine_tune_hide else R.string.effects_fine_tune_show),
                ) {
                    open = !open
                    if (open) onFineTuneOpened()
                }
                .padding(horizontal = 20.dp),
        ) {
            Text(stringResource(R.string.effects_fine_tune), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                AuraIcons.ChevronDown,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(AuraIconSize.Small)
                    .graphicsLayer { rotationZ = turn },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(if (reduce) tween(150) else spring(dampingRatio = 0.9f, stiffness = 380f)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(if (reduce) 120 else 200)) + fadeOut(tween(150)),
        ) {
            Column {
                // One slider back to the preset's own value: if everything now matches, it IS that preset again.
                fun resetOne(changed: EffectSettings, apply: () -> Unit) {
                    if (changed.sound().matchesSliders(baseSound)) actions.selectPreset(base) else apply()
                }
                val percentEdit = { v: Float -> "${(v * 100).roundToInt()}" }
                val percentParse = { t: String -> t.trimEnd('%').trim().toFloatOrNull()?.div(100f) }
                FineSlider(
                    label = stringResource(R.string.effects_speed),
                    value = settings.speed,
                    default = baseSound.speed,
                    range = EffectPresets.MIN_SPEED..EffectPresets.MAX_SPEED,
                    format = ::speedText,
                    editText = { v -> "%.2f".format(v) },
                    parse = { t -> t.replace(',', '.').trimEnd('×', 'x', 'X').trim().toFloatOrNull() },
                    marks = SoundPadMath.SpeedDetents,
                    snap = SoundPadMath::snapSpeed,
                    accent = accent,
                    enabled = enabled,
                    onChange = actions.setSpeed,
                    onReset = { resetOne(settings.withSliders(speed = baseSound.speed)) { actions.setSpeed(baseSound.speed) } },
                )
                FineSlider(
                    label = stringResource(R.string.effects_reverb),
                    value = settings.reverb,
                    default = baseSound.reverb,
                    range = 0f..1f,
                    format = ::percent,
                    editText = percentEdit,
                    parse = percentParse,
                    marks = listOf(baseSound.reverb),
                    accent = accent,
                    enabled = enabled,
                    onChange = actions.setReverb,
                    onReset = { resetOne(settings.withSliders(reverb = baseSound.reverb)) { actions.setReverb(baseSound.reverb) } },
                )
                FineSlider(
                    label = stringResource(R.string.effects_room),
                    value = settings.roomSize,
                    default = baseSound.roomSize,
                    range = 0f..1f,
                    format = ::percent,
                    editText = percentEdit,
                    parse = percentParse,
                    marks = listOf(baseSound.roomSize),
                    accent = accent,
                    enabled = enabled,
                    onChange = actions.setRoomSize,
                    onReset = { resetOne(settings.withSliders(roomSize = baseSound.roomSize)) { actions.setRoomSize(baseSound.roomSize) } },
                )
                FineSlider(
                    label = stringResource(R.string.effects_damping),
                    value = settings.damping,
                    default = baseSound.damping,
                    range = 0f..1f,
                    format = ::percent,
                    editText = percentEdit,
                    parse = percentParse,
                    marks = listOf(baseSound.damping),
                    accent = accent,
                    enabled = enabled,
                    onChange = actions.setDamping,
                    onReset = { resetOne(settings.withSliders(damping = baseSound.damping)) { actions.setDamping(baseSound.damping) } },
                )
                FineSlider(
                    label = stringResource(R.string.effects_width),
                    value = settings.width,
                    default = baseSound.width,
                    range = 0f..1f,
                    format = ::percent,
                    editText = percentEdit,
                    parse = percentParse,
                    marks = listOf(baseSound.width),
                    accent = accent,
                    enabled = enabled,
                    onChange = actions.setWidth,
                    onReset = { resetOne(settings.withSliders(width = baseSound.width)) { actions.setWidth(baseSound.width) } },
                )
            }
        }
    }

    // ── Apply to ──
    if (showScope) Column(Modifier.staggeredAppear(4, stagger).padding(horizontal = 16.dp)) {
        SmallLabel(stringResource(R.string.effects_apply_to), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
        ScopeSwitch(scope = settings.scope, accent = accent(), enabled = enabled) { scope ->
            if (scope != settings.scope) {
                haptics.tap()
                actions.setScope(scope)
            }
        }
        NoteText(
            stringResource(if (settings.scope == EffectScope.AllSongs) R.string.effects_scope_all_hint else R.string.effects_scope_song_hint),
            Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }
}

/** True when the five slider values equal [other]'s. */
private fun com.aura.music.domain.model.EffectSound.matchesSliders(other: com.aura.music.domain.model.EffectSound): Boolean =
    speed == other.speed && reverb == other.reverb && roomSize == other.roomSize && damping == other.damping && width == other.width

/** "0.85× lush" under a card's name; Custom shows its own speed. */
@Composable
private fun presetCaption(preset: EffectPreset, settings: EffectSettings): String {
    val speed = if (preset == EffectPreset.Custom) settings.speed else EffectPresets.sound(preset).speed
    return "${"%.2f".format(speed)}× ${presetFeel(preset)}"
}

/** The live numbers above the pad: big, bold speed and reverb. */
@Composable
private fun PadReadout(speed: Float, reverb: Float) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
        ReadoutValue(stringResource(R.string.effects_pad_speed_caption), speedText(speed), Modifier.weight(1f))
        ReadoutValue(stringResource(R.string.effects_pad_reverb_caption), percent(reverb), Modifier.weight(1f), end = true)
    }
}

@Composable
private fun ReadoutValue(caption: String, value: String, modifier: Modifier, end: Boolean = false) {
    Row(
        modifier,
        horizontalArrangement = if (end) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (end) {
            SmallLabel(caption, Modifier.padding(bottom = 5.dp, end = 8.dp))
        }
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
            color = Color.White,
            maxLines = 1,
        )
        if (!end) {
            SmallLabel(caption, Modifier.padding(bottom = 5.dp, start = 8.dp))
        }
    }
}

/**
 * The XY sound pad. Across = Speed, up = Reverb. Drag the glowing orb anywhere: the sound
 * follows straight away. Near a preset's dot the orb clicks onto it (a light tick), and
 * letting go there picks that preset. Rings ripple out of the orb, longer-lasting and
 * wider-spaced the more reverb there is, and the pad glows with the music's real bass.
 *
 * Screen readers: the pad reads out its values and offers Faster / Slower / More reverb /
 * Less reverb actions; the Fine-tune sliders below do the same job one value at a time.
 */
@Composable
private fun SoundPad(
    settings: EffectSettings,
    enabled: Boolean,
    live: Boolean,
    accent: () -> Color,
    onMove: (Float, Float) -> Unit,
    onSnapRelease: (EffectPreset) -> Unit,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    val measurer = rememberTextMeasurer()
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnSnap by rememberUpdatedState(onSnapRelease)
    val latestSettings by rememberUpdatedState(settings)

    // Where the orb is, as fractions (0..1, y down). While a finger is on the pad it sits
    // exactly under the finger (or on the dot it snapped to); otherwise it glides to the values.
    var dragging by remember { mutableStateOf(false) }
    var fingerX by remember { mutableFloatStateOf(0f) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    var snapped by remember { mutableStateOf<EffectPreset?>(null) }
    // Set when a drag ends: the glide starts from the finger's last spot.
    var handOff by remember { mutableStateOf(false) }
    val targetX = SoundPadMath.xOf(settings.speed)
    val targetY = SoundPadMath.yOf(settings.reverb)
    val orbX = remember { Animatable(targetX) }
    val orbY = remember { Animatable(targetY) }
    LaunchedEffect(targetX, targetY, dragging) {
        if (dragging) return@LaunchedEffect
        if (handOff) {
            orbX.snapTo(fingerX)
            orbY.snapTo(fingerY)
            handOff = false
        }
        val spec = AuraMotion.gentleSpring<Float>(reduce, stiffness = 260f, damping = 0.82f)
        launch { orbX.animateTo(targetX, spec) }
        orbY.animateTo(targetY, spec)
    }

    // The music's bass (0..1), and a clock for the ripples: both only run while the effect is heard.
    val bass = rememberLiveBass(running = live && !reduce)
    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(live, reduce) {
        if (!live || reduce) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) clock += ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
            }
        }
    }

    val description = stringResource(R.string.effects_pad_description, speedText(settings.speed), percent(settings.reverb))
    val hint = stringResource(R.string.effects_pad_hint)
    val faster = stringResource(R.string.effects_pad_faster)
    val slower = stringResource(R.string.effects_pad_slower)
    val more = stringResource(R.string.effects_pad_more_reverb)
    val less = stringResource(R.string.effects_pad_less_reverb)
    val axisSpeed = stringResource(R.string.effects_pad_axis_speed)
    val axisReverb = stringResource(R.string.effects_pad_axis_reverb)
    val presetNames = SoundPadMath.PadPresets.associateWith { presetLabel(it) }
    val labelStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)

    Box(
        Modifier
            .fillMaxWidth()
            .height(PadHeight)
            .semantics {
                contentDescription = description
                stateDescription = hint
                if (enabled) {
                    val s = settings
                    customActions = listOf(
                        CustomAccessibilityAction(faster) { latestOnMove(SoundPadMath.roundToHundredth((s.speed + 0.05f).coerceAtMost(EffectPresets.MAX_SPEED)), s.reverb); true },
                        CustomAccessibilityAction(slower) { latestOnMove(SoundPadMath.roundToHundredth((s.speed - 0.05f).coerceAtLeast(EffectPresets.MIN_SPEED)), s.reverb); true },
                        CustomAccessibilityAction(more) { latestOnMove(s.speed, SoundPadMath.roundToHundredth((s.reverb + 0.1f).coerceAtMost(1f))); true },
                        CustomAccessibilityAction(less) { latestOnMove(s.speed, SoundPadMath.roundToHundredth((s.reverb - 0.1f).coerceAtLeast(0f))); true },
                    )
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                // The orb's centre can reach each edge minus this inset, so it never gets cut off.
                val inset = PadInset.toPx()
                val reach = 22.dp.toPx()
                fun moveTo(pos: Offset) {
                    val w = size.width - 2 * inset
                    val h = size.height - 2 * inset
                    val x = ((pos.x - inset) / w).coerceIn(0f, 1f)
                    val y = ((pos.y - inset) / h).coerceIn(0f, 1f)
                    val snap = SoundPadMath.snapTarget(x, y, w, h, reach)
                    if (snap != snapped) {
                        if (snap != null) haptics.tick()
                        snapped = snap
                    }
                    val speed: Float
                    val reverb: Float
                    if (snap != null) {
                        val s = EffectPresets.sound(snap)
                        speed = s.speed
                        reverb = s.reverb
                        fingerX = SoundPadMath.xOf(speed)
                        fingerY = SoundPadMath.yOf(reverb)
                    } else {
                        speed = SoundPadMath.speedAt(x)
                        reverb = SoundPadMath.reverbAt(y)
                        fingerX = x
                        fingerY = y
                    }
                    val now = latestSettings
                    if (speed != now.speed || reverb != now.reverb) latestOnMove(speed, reverb)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Take every move (up/down too), so dragging the orb never drags the panel.
                    down.consume()
                    snapped = null
                    dragging = true
                    moveTo(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        moveTo(change.position)
                    }
                    snapped?.let { latestOnSnap(it) }
                    snapped = null
                    handOff = true
                    dragging = false
                }
            },
    ) {
        // ── Still layer: surface, dotted grid, axis words, preset dots ──
        Box(
            Modifier
                .matchParentSize()
                .clip(PadShape)
                .drawBehind {
                    val a = accent()
                    drawRect(Color.Black.copy(alpha = 0.22f))
                    drawRect(Brush.verticalGradient(listOf(a.copy(alpha = 0.10f), Color.Transparent)))
                    val inset = PadInset.toPx()
                    val w = size.width - 2 * inset
                    val h = size.height - 2 * inset
                    // Faint dotted grid: 7 columns × 5 rows of dots.
                    val dot = 1.2.dp.toPx()
                    for (i in 0..6) for (j in 0..4) {
                        drawCircle(Color.White.copy(alpha = 0.13f), dot, Offset(inset + w * i / 6f, inset + h * j / 4f))
                    }
                    // Normal speed (1.00×): a faint dashed line, so "slower" and "faster" are obvious.
                    val oneX = inset + w * SoundPadMath.xOf(1f)
                    drawLine(
                        Color.White.copy(alpha = 0.10f), Offset(oneX, inset * 0.5f), Offset(oneX, size.height - inset * 0.5f),
                        strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())),
                    )
                    // Axis words in the corners.
                    val faint = labelStyle.copy(color = Color.White.copy(alpha = 0.4f))
                    val speedWord = measurer.measure(axisSpeed, faint)
                    drawText(speedWord, topLeft = Offset(12.dp.toPx(), size.height - speedWord.size.height - 6.dp.toPx()))
                    drawText(measurer.measure(axisReverb, faint), topLeft = Offset(12.dp.toPx(), 6.dp.toPx()))
                    // The preset dots, each name on the side that has room (kept inside the pad).
                    SoundPadMath.PadPresets.forEach { p ->
                        val s = EffectPresets.sound(p)
                        val c = Offset(inset + w * SoundPadMath.xOf(s.speed), inset + h * SoundPadMath.yOf(s.reverb))
                        val chosen = p == settings.preset
                        drawCircle(if (chosen) lerp(a, Color.White, 0.3f) else Color.White.copy(alpha = 0.45f), 3.5.dp.toPx(), c)
                        drawCircle(Color.White.copy(alpha = if (chosen) 0.5f else 0.18f), 7.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                        val name = measurer.measure(
                            presetNames.getValue(p),
                            labelStyle.copy(color = Color.White.copy(alpha = if (chosen) 0.9f else 0.55f)),
                        )
                        val gap = 11.dp.toPx()
                        val nw = name.size.width.toFloat()
                        val nh = name.size.height.toFloat()
                        val spot = when (p) {
                            EffectPreset.SlowedReverb -> Offset(c.x - nw / 2f, c.y - gap - nh) // above
                            EffectPreset.DeepBass -> Offset(c.x - nw / 2f, c.y + gap) // below
                            EffectPreset.EightD -> Offset(c.x + gap, c.y - nh / 2f) // right
                            else -> Offset(c.x - gap - nw, c.y - nh / 2f) // left (Nightcore sits at the right edge)
                        }
                        drawText(
                            name,
                            topLeft = Offset(spot.x.coerceIn(6.dp.toPx(), size.width - nw - 6.dp.toPx()), spot.y.coerceIn(2.dp.toPx(), size.height - nh - 2.dp.toPx())),
                        )
                    }
                },
        )

        // ── Moving layer (its own graphics layer, so only it re-paints every frame) ──
        Box(
            Modifier
                .matchParentSize()
                .clip(PadShape)
                .graphicsLayer()
                .drawBehind {
                    val a = accent()
                    val lit = lerp(a, Color.White, 0.25f)
                    val inset = PadInset.toPx()
                    val w = size.width - 2 * inset
                    val h = size.height - 2 * inset
                    val x = if (dragging) fingerX else orbX.value
                    val y = if (dragging) fingerY else orbY.value
                    val c = Offset(inset + w * x, inset + h * y)
                    val b = bass.level
                    val reverb = latestSettings.reverb
                    // The bass glow: a soft pool around the orb that swells with each kick.
                    val glow = 56.dp.toPx() + 46.dp.toPx() * b
                    drawCircle(
                        Brush.radialGradient(
                            0f to a.copy(alpha = 0.34f + 0.3f * b),
                            0.45f to a.copy(alpha = 0.16f + 0.14f * b),
                            1f to Color.Transparent,
                            center = c,
                            radius = glow,
                        ),
                        radius = glow,
                        center = c,
                    )
                    // Ripples: born every ~0.5 s (sooner when faster); they live longer and travel
                    // further with more reverb, fading like an echo's tail.
                    val reach = 26.dp.toPx() + 84.dp.toPx() * reverb
                    if (reduce || !live) {
                        // Calm: one still ring that shows how big the echo is.
                        drawCircle(lit, reach * 0.7f, c, alpha = 0.22f, style = Stroke(1.2.dp.toPx()))
                    } else {
                        val every = 0.55f / latestSettings.speed.coerceAtLeast(0.5f)
                        val life = 0.7f + 2.3f * reverb
                        val newest = floor(clock / every)
                        var k = 0
                        while (k <= 12) {
                            val age = clock - (newest - k) * every
                            if (age >= life) break
                            val t = age / life
                            val fade = exp(-3.2f * t) * (1f - t)
                            drawCircle(
                                lit,
                                14.dp.toPx() + (reach - 14.dp.toPx()) * t,
                                c,
                                alpha = 0.5f * fade,
                                style = Stroke((1.6f - t).dp.toPx()),
                            )
                            k++
                        }
                    }
                    // The pad's edge lights up with the bass too.
                    drawRoundRect(a, cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(1.5.dp.toPx()), alpha = 0.12f + 0.5f * b)
                    // The orb: a glowing accent ball with a bright white core.
                    val r = (if (dragging) 15.dp else 13.dp).toPx()
                    drawCircle(
                        Brush.radialGradient(listOf(lit.copy(alpha = 0.55f), Color.Transparent), center = c, radius = r * 2.1f),
                        radius = r * 2.1f,
                        center = c,
                    )
                    drawCircle(lit, r, c)
                    drawCircle(Color.White, r * 0.55f, c)
                },
        )
        Box(
            Modifier
                .matchParentSize()
                .border(1.dp, Color.White.copy(alpha = 0.08f), PadShape),
        )
    }
}

/**
 * A preset card (104 × 120 dp): its own icon, the name on one line and a small caption
 * ("0.85× lush"). The chosen card is filled with the accent, has a thin accent edge and a
 * soft glow that slowly breathes.
 */
@Composable
private fun PresetCard(
    preset: EffectPreset,
    caption: String,
    selected: Boolean,
    accent: () -> Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val chosen by animateFloatAsState(if (selected) 1f else 0f, tween(240), label = "cardChosen")
    val breath = if (selected && !reduce && enabled) {
        val transition = rememberInfiniteTransition(label = "cardBreath")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2_200), RepeatMode.Reverse), label = "cardBreathValue")
    } else {
        null
    }
    val name = presetLabel(preset)
    // A light palette accent (amber, rose…) is deepened under this card's white words. Cover colours are left alone.
    val onAccent = LocalOnPlayerAccent.current
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .size(width = 104.dp, height = 120.dp)
            .dropShadow(CardShape) {
                radius = 18.dp.toPx()
                color = accent()
                alpha = chosen * (0.28f + 0.22f * (breath?.value ?: 0.5f))
            }
            .bouncyClickable(pressedScale = 0.94f, role = Role.RadioButton, enabled = enabled, onClick = onClick)
            .semantics { this.selected = selected }
            .clip(CardShape)
            .drawBehind {
                val a = lerp(accent(), Color.Black, 0.25f * (1f - onAccent().red))
                drawRect(Color.White.copy(alpha = 0.06f * (1f - chosen)))
                if (chosen > 0f) {
                    drawRect(
                        Brush.verticalGradient(listOf(lerp(a, Color.White, 0.08f).copy(alpha = 0.55f), a.copy(alpha = 0.32f))),
                        alpha = chosen,
                    )
                }
            }
            .border(1.dp, lerp(Color.White.copy(alpha = 0.08f), lerp(accent(), Color.White, 0.35f), chosen), CardShape)
            .padding(12.dp),
    ) {
        Icon(
            presetIcon(preset, selected),
            contentDescription = null,
            tint = if (selected) Color.White else Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(AuraIconSize.Large),
        )
        Column {
            BasicText(
                name,
                style = MaterialTheme.typography.labelLarge.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
            )
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = if (selected) 0.85f else 0.55f),
                maxLines = 1,
            )
        }
    }
}

/**
 * A thin, precise slider: 3 dp line (white 18% / accent), a 12 dp white thumb that grows
 * while dragged, small marks at its detents, and a light tick when passing them. On the
 * right: the value (tap it to type an exact number) and a small dot that resets just this
 * slider to the preset's own value (only shown when it differs).
 */
@Composable
private fun FineSlider(
    label: String,
    value: Float,
    default: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    editText: (Float) -> String,
    parse: (String) -> Float?,
    marks: List<Float>,
    accent: () -> Color,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onReset: () -> Unit,
    snap: (Float) -> Float = SoundPadMath::roundToHundredth,
) {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    var dragValue by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val shown = remember { Animatable(value) }
    LaunchedEffect(value) {
        if (dragValue != null) shown.snapTo(value)
        else shown.animateTo(value, AuraMotion.gentleSpring(reduce, stiffness = 240f, damping = 0.9f))
    }
    val current = (dragValue ?: shown.value).coerceIn(range)
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onChange)
    val thumbRadius = animateDpAsState(
        if (dragging) 9.dp else 6.dp,
        if (reduce) tween(80) else spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "thumbRadius",
    )
    val span = range.endInclusive - range.start
    val differs = abs(value - default) > 0.0049f

    fun moveTo(raw: Float) {
        val v = snap(raw).coerceIn(range)
        val old = dragValue ?: latestValue
        if (v == old) return
        if (marks.any { m -> (old < m && v >= m) || (old > m && v <= m) }) haptics.tick()
        dragValue = v
        latestOnChange(v)
    }

    Column(Modifier.padding(start = 20.dp, end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = Modifier.weight(1f))
            ValueField(
                label = label,
                text = format(current),
                editText = editText(value),
                enabled = enabled,
                accent = accent,
                onCommit = { typed ->
                    parse(typed)?.let { v ->
                        val next = snap(v.coerceIn(range)).coerceIn(range)
                        // Unchanged: do nothing (so the preset doesn't turn into Custom for no reason).
                        if (next != latestValue) {
                            haptics.tap()
                            latestOnChange(next)
                        }
                    }
                },
            )
            // The reset dot: 36 × 48 dp to tap, 8 dp to see; only when this slider is away from its preset value.
            val resetLabel = stringResource(R.string.effects_reset_one, label)
            val dotAlpha by animateFloatAsState(if (differs && enabled) 1f else 0f, tween(180), label = "resetDot")
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 36.dp, height = 48.dp)
                    .then(
                        if (differs && enabled) {
                            Modifier
                                .clickable(onClickLabel = resetLabel, role = Role.Button) {
                                    haptics.tap()
                                    onReset()
                                }
                                .semantics { contentDescription = resetLabel }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .graphicsLayer { alpha = dotAlpha }
                        .drawBehind { drawCircle(lerp(accent(), Color.White, 0.3f)) },
                )
            }
        }
        val shownState = rememberUpdatedState(current)
        Box(
            Modifier
                .padding(end = 12.dp)
                .fillMaxWidth()
                .height(36.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = format(current)
                    progressBarRangeInfo = ProgressBarRangeInfo(current, range)
                    if (enabled) {
                        setProgress { target ->
                            moveTo(target)
                            dragValue = null
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .pointerInput(enabled, range) {
                    if (!enabled) return@pointerInput
                    val inset = 10.dp.toPx()
                    fun valueAt(x: Float): Float {
                        val f = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                        return range.start + f * span
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Sideways = drag the thumb; up/down is left to the panel (scroll / close).
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (start != null) {
                            dragging = true
                            moveTo(valueAt(start.position.x))
                            horizontalDrag(start.id) { change ->
                                change.consume()
                                moveTo(valueAt(change.position.x))
                            }
                            dragging = false
                        } else {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && !up.pressed && !up.isConsumed) moveTo(valueAt(up.position.x))
                        }
                        dragValue = null
                    }
                }
                .drawBehind {
                    val inset = 10.dp.toPx()
                    val stroke = 3.dp.toPx()
                    val y = size.height / 2f
                    val left = inset
                    val right = size.width - inset
                    fun xOf(v: Float) = left + (right - left) * (if (span > 0f) ((v - range.start) / span).coerceIn(0f, 1f) else 0f)
                    val x = xOf(shownState.value)
                    val a = accent()
                    drawLine(Color.White.copy(alpha = 0.18f), Offset(left, y), Offset(right, y), stroke, StrokeCap.Round)
                    drawLine(lerp(a, Color.White, 0.2f), Offset(left, y), Offset(x, y), stroke, StrokeCap.Round)
                    // Small marks above the line at the detents / the preset's value.
                    marks.forEach { m ->
                        val mx = xOf(m)
                        drawLine(
                            Color.White.copy(alpha = 0.35f),
                            Offset(mx, y - 7.dp.toPx()),
                            Offset(mx, y - 4.dp.toPx()),
                            1.dp.toPx(),
                            StrokeCap.Round,
                        )
                    }
                    val r = thumbRadius.value.toPx()
                    drawCircle(Color.Black.copy(alpha = 0.25f), radius = r + 1.dp.toPx(), center = Offset(x, y + 0.5.dp.toPx()))
                    drawCircle(Color.White, radius = r, center = Offset(x, y))
                },
        )
    }
}

/** The value next to a slider. Tap it to type an exact number (Done or tapping away applies it). */
@Composable
private fun ValueField(
    label: String,
    text: String,
    editText: String,
    enabled: Boolean,
    accent: () -> Color,
    onCommit: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    // A new text field says "not focused" the moment it appears; only leaving it after it had focus counts.
    var hadFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val editLabel = stringResource(R.string.effects_edit_value, label)
    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = Modifier
            .widthIn(min = 64.dp)
            .height(32.dp)
            .clip(PillShape)
            .background(Color.White.copy(alpha = if (editing) 0.14f else 0.06f))
            .then(
                if (enabled && !editing) {
                    Modifier.clickable(onClickLabel = editLabel) {
                        typed = editText
                        hadFocus = false
                        editing = true
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp),
    ) {
        if (editing) {
            fun finish() {
                if (editing) {
                    editing = false
                    onCommit(typed)
                }
            }
            BasicTextField(
                value = typed,
                onValueChange = { typed = it.take(6) },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelLarge.copy(color = Color.White, textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(lerp(accent(), Color.White, 0.3f)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier
                    .width(48.dp)
                    .focusRequester(focus)
                    .onFocusChanged {
                        if (it.isFocused) hadFocus = true else if (hadFocus) finish()
                    }
                    .semantics { contentDescription = editLabel },
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else {
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = lerp(AuraTheme.colors.textSecondary, Color.White, 0.4f),
            )
        }
    }
}

/** "All songs | Only this song" with an accent pill that slides to the chosen side. */
@Composable
private fun ScopeSwitch(scope: EffectScope, accent: Color, enabled: Boolean, onSelect: (EffectScope) -> Unit) {
    val reduce = LocalReduceMotion.current
    val position by animateFloatAsState(
        if (scope == EffectScope.AllSongs) 0f else 1f,
        AuraMotion.gentleSpring(reduce, stiffness = 520f, damping = 0.82f),
        label = "scopeSlide",
    )
    val pill by animateColorAsState(accent, tween(600), label = "scopeAccent")
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(PillShape)
            .background(Color.White.copy(alpha = 0.07f))
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.5f)
                .graphicsLayer { translationX = position * size.width }
                .background(pill.copy(alpha = 0.42f), PillShape)
                .border(1.dp, lerp(pill, Color.White, 0.3f).copy(alpha = 0.8f), PillShape),
        )
        Row(
            Modifier
                .matchParentSize()
                .selectableGroup(),
        ) {
            listOf(
                EffectScope.AllSongs to R.string.effects_scope_all,
                EffectScope.ThisSong to R.string.effects_scope_song,
            ).forEach { (option, labelRes) ->
                val selected = option == scope
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(PillShape)
                        .selectable(selected = selected, enabled = enabled, role = Role.Tab) { onSelect(option) },
                ) {
                    Text(
                        stringResource(labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.textSecondary,
        letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
        modifier = modifier,
    )
}

@Composable
internal fun EffectSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = AuraTheme.colors.textSecondary)
        }
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = AuraTheme.colors.accentLine,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
            ),
        )
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AuraTheme.colors.textSecondary,
        letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
internal fun NoteText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, modifier = modifier)
}
