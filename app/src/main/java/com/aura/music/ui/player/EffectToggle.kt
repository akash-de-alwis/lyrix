package com.aura.music.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.dropShadow
import com.aura.music.ui.theme.PillShape
import com.aura.music.ui.theme.AuraIconSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.EffectPreset
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.mix

/** The short name shown inside the compact pill ("Slowed", "Nightcore"…). */
@Composable
fun presetShortLabel(preset: EffectPreset): String = stringResource(
    when (preset) {
        EffectPreset.SlowedReverb -> R.string.effects_short_slowed
        EffectPreset.Nightcore -> R.string.effects_short_nightcore
        EffectPreset.DeepBass -> R.string.effects_short_deep_bass
        EffectPreset.EightD -> R.string.effects_short_8d
        EffectPreset.Custom -> R.string.effects_short_custom
    },
)

/**
 * The compact slowed + reverb switch in the full player's icon row: a 36 dp pill.
 *  - Off: the vinyl-and-echo icon in a faint outline.
 *  - On: filled with the cover's [accent] colour, a soft blurred glow around it, the
 *    solid vinyl icon (with its tiny equaliser bars) and the preset's short name.
 * Tap = on/off. Long-press or swipe up = the sliders and presets sheet.
 *
 */
@Composable
fun EffectToggle(
    effects: EffectsUiState,
    accent: () -> Color,
    onToggle: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** Glass: the cover colour of the chip's frosted capsule (null = Classic outline). */
    frost: (() -> Color)? = null,
) {
    val haptics = rememberHaptics()
    val cardAlpha = GlassRecipe.cardAlpha(LocalGlass.current.intensity)
    val reduce = LocalReduceMotion.current
    val isOn = effects.isOn
    val on by animateFloatAsState(if (isOn) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 380f), label = "effectOn")
    val preset = effects.settings?.preset ?: EffectPreset.SlowedReverb
    val fullName = presetLabel(preset)
    val description = stringResource(if (isOn) R.string.effects_toggle_compact_on else R.string.effects_toggle_compact_off, fullName)
    val openSettings by rememberUpdatedState(onOpenSettings)
    val enabled = effects.settings != null

    // 48 dp tall touch area around the 36 dp pill.
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .height(48.dp)
            .bouncyClickable(
                pressedScale = 0.92f,
                enabled = enabled,
                onLongClick = {
                    haptics.longPress()
                    openSettings()
                },
                onLongClickLabel = stringResource(R.string.effects_open_settings),
            ) {
                haptics.toggle(on = !isOn)
                onToggle()
            }
            // Swipe up on the pill = open the settings. Downward drags are left alone,
            // so the page can still scroll from here.
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val up = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over < 0f) change.consume()
                    }
                    if (up != null) {
                        haptics.longPress()
                        openSettings()
                        // Swallow the rest of this finger's movement.
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
            }
            .semantics { contentDescription = description },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(36.dp)
                // A real blurred glow (no stepped rings, so no visible bands), read while drawing.
                .dropShadow(PillShape) {
                    radius = 14.dp.toPx()
                    spread = 1.dp.toPx()
                    color = accent()
                    alpha = 0.55f * on
                }
                // Its own layer: the fill re-paints only this pill.
                .graphicsLayer()
                .drawBehind {
                    val o = on
                    val radius = size.height / 2f
                    val glassTint = frost
                    if (glassTint != null && o < 0.99f) {
                        // Glass: a small frosted capsule (cover colour + 15% white) with a faint top line, no outline.
                        drawRoundRect(mix(glassTint(), Color.White, GlassRecipe.CARD_WHITE), cornerRadius = CornerRadius(radius), alpha = cardAlpha * (1f - o))
                        drawRoundRect(
                            Color.White,
                            topLeft = Offset(radius, 0f),
                            size = Size((size.width - radius * 2).coerceAtLeast(0f), 0.5.dp.toPx().coerceAtLeast(1f)),
                            alpha = GlassRecipe.HIGHLIGHT_ALPHA * (1f - o),
                        )
                    }
                    if (o > 0.01f) drawRoundRect(accent(), cornerRadius = CornerRadius(radius), alpha = o)
                    if (glassTint != null) return@drawBehind
                    // Outline (fades away as the fill comes in).
                    val stroke = 1.dp.toPx()
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(radius - stroke / 2),
                        style = Stroke(stroke),
                        alpha = 0.38f * (1f - o) + 0.12f * o,
                    )
                }
                .padding(horizontal = 12.dp),
        ) {
            // Off = outline vinyl with echo arcs; on = solid vinyl with tiny equaliser bars.
            Crossfade(isOn, animationSpec = tween(if (reduce) 90 else 220), label = "effectIcon") { lit ->
                Icon(
                    if (lit) AuraIcons.SlowedReverbOn else AuraIcons.SlowedReverb,
                    contentDescription = null,
                    tint = lerp(Color.White.copy(alpha = 0.85f), LocalOnPlayerAccent.current(), on),
                    modifier = Modifier.size(AuraIconSize.Small),
                )
            }
            AnimatedVisibility(
                visible = isOn,
                enter = if (reduce) fadeIn() else expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                exit = if (reduce) fadeOut() else shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(6.dp))
                    Text(presetShortLabel(preset), style = MaterialTheme.typography.labelLarge, color = LocalOnPlayerAccent.current(), maxLines = 1)
                    Spacer(Modifier.width(2.dp))
                }
            }
        }
    }
}
