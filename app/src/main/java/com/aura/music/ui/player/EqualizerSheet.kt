package com.aura.music.ui.player

import com.aura.music.ui.components.sheetContentSpring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.EqualizerSettings
import com.aura.music.player.effects.EqualizerInfo
import com.aura.music.ui.components.PillChip
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.AuraSheetColor
import com.aura.music.ui.components.AuraSwitch
import com.aura.music.ui.theme.AuraTheme
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the equalizer sheet is showing. */
private sealed interface EqLoad {
    data object Loading : EqLoad
    data object Unsupported : EqLoad
    data class Ready(val info: EqualizerInfo) : EqLoad
}

/**
 * The equalizer: on/off, the phone's presets, a curve you can shape by dragging
 * each band up or down, plus bass boost and loudness boost. Changes are heard
 * straight away. Touching any control switches the equalizer on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(tint: Color?, onDismiss: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val load by produceState<EqLoad>(EqLoad.Loading) {
        value = runCatching { graph.equalizerCatalog.info() }.fold({ EqLoad.Ready(it) }, { EqLoad.Unsupported })
    }
    val haptics = rememberHaptics()
    val eq = settings?.equalizer
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f

    // From the player it takes a hint of the cover's colour; from Settings it stays neutral grey.
    AuraBottomSheet(
        onDismiss = onDismiss,
        containerColor = tint?.let { lerp(AuraSheetColor, it, 0.16f) } ?: AuraSheetColor,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.eq_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.eq_subtitle), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
                }
                AuraSwitch(
                    checked = eq?.enabled == true,
                    enabled = eq != null && load is EqLoad.Ready,
                    onCheckedChange = { on ->
                        haptics.toggle(on)
                        graph.settings.updateEqualizer { it.copy(enabled = on) }
                    },
                )
            }
            AnimatedContent(
                targetState = if (eq == null) EqLoad.Loading else load,
                contentKey = { it::class },
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
                label = "eqLoad",
            ) { shown ->
                when (shown) {
                    EqLoad.Loading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 32.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = AuraTheme.colors.accentOnDark)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.eq_loading), style = MaterialTheme.typography.bodyMedium)
                    }
                    EqLoad.Unsupported -> NoteText(
                        stringResource(R.string.eq_unsupported),
                        Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                    is EqLoad.Ready -> if (eq != null) Column { EqualizerControls(shown.info, eq) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EqualizerControls(info: EqualizerInfo, eq: EqualizerSettings) {
    val graph = LocalContext.current.appGraph
    val haptics = rememberHaptics()
    val update: ((EqualizerSettings) -> EqualizerSettings) -> Unit = { change -> graph.settings.updateEqualizer { change(it).copy(enabled = true) } }
    val levels = info.levelsFor(eq)

    SectionLabel(stringResource(R.string.eq_presets))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 20.dp),
    ) {
        info.presets.forEach { preset ->
            PillChip(label = preset.name, selected = eq.enabled && eq.preset == preset.name) {
                haptics.tap()
                update { it.copy(preset = preset.name, bandLevels = preset.levels) }
            }
        }
        PillChip(label = stringResource(R.string.eq_custom), selected = eq.enabled && eq.preset == null) {
            haptics.tap()
            update { it.copy(preset = null, bandLevels = levels) }
        }
    }

    Spacer(Modifier.height(18.dp))
    EqualizerCurve(
        info = info,
        levels = levels,
        enabled = eq.enabled,
        onChange = { band, level ->
            val next = levels.toMutableList().also { it[band] = level }
            update { it.copy(preset = null, bandLevels = next) }
        },
    )
    NoteText(stringResource(R.string.eq_drag_hint), Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

    if (info.bassSupported) {
        EffectSlider(
            label = stringResource(R.string.eq_bass),
            valueText = stringResource(R.string.effects_percent, (eq.bassBoost * 100).roundToInt()),
            value = eq.bassBoost,
            range = 0f..1f,
            onChange = { v -> update { it.copy(bassBoost = v) } },
        )
    }
    if (info.loudnessSupported) {
        EffectSlider(
            label = stringResource(R.string.eq_loudness),
            valueText = stringResource(R.string.eq_db, "+%.1f".format(Locale.ROOT, eq.loudness * EqualizerSettings.MAX_LOUDNESS_MB / 100f)),
            value = eq.loudness,
            range = 0f..1f,
            onChange = { v -> update { it.copy(loudness = v) } },
        )
        NoteText(stringResource(R.string.eq_loudness_hint), Modifier.padding(horizontal = 20.dp))
    }
}

/**
 * The equalizer curve: one dot per band, joined by a smooth line with a soft glow
 * under it. Drag anywhere in a band's column to move it. Presets glide into place.
 */
@Composable
private fun EqualizerCurve(info: EqualizerInfo, levels: List<Int>, enabled: Boolean, onChange: (band: Int, level: Int) -> Unit) {
    val haptics = rememberHaptics()
    val count = info.bandCount
    val shown = remember(count) { List(count) { Animatable(levels.getOrElse(it) { 0 }.toFloat()) } }
    var dragging by remember { mutableIntStateOf(-1) }
    LaunchedEffect(levels) {
        levels.forEachIndexed { i, level ->
            if (i >= count) return@forEachIndexed
            if (i == dragging) shown[i].snapTo(level.toFloat()) else launch { shown[i].animateTo(level.toFloat(), spring(dampingRatio = 0.7f, stiffness = 260f)) }
        }
    }
    val strength by animateFloatAsState(if (enabled) 1f else 0.35f, tween(300), label = "eqStrength")
    val latestLevels by rememberUpdatedState(levels)
    val latestChange by rememberUpdatedState(onChange)
    val range = (info.maxLevel - info.minLevel).coerceAtLeast(1)
    val description = stringResource(R.string.eq_curve_description)
    val colors = AuraTheme.colors

    Box(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
            .padding(horizontal = 20.dp)
            .semantics { contentDescription = description }
            .pointerInput(count, info) {
                val pad = 16.dp.toPx()
                fun levelAt(y: Float): Int {
                    val f = ((y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f)
                    val raw = info.maxLevel - f * range
                    // 0.5 dB steps, with a gentle pull to 0 dB.
                    val stepped = (raw / 50f).roundToInt() * 50
                    return if (abs(stepped) <= 75) 0 else stepped.coerceIn(info.minLevel, info.maxLevel)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val band = (down.position.x / (size.width / count)).toInt().coerceIn(0, count - 1)
                    dragging = band
                    haptics.tap()
                    var last = latestLevels.getOrElse(band) { 0 }
                    fun move(y: Float) {
                        val level = levelAt(y)
                        if (level != last) {
                            if (level == 0) haptics.tick()
                            last = level
                            latestChange(band, level)
                        }
                    }
                    move(down.position.y)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        move(change.position.y)
                        change.consume()
                    }
                    dragging = -1
                }
            }
            .drawBehind {
                val pad = 16.dp.toPx()
                val h = size.height - 2 * pad
                val colWidth = size.width / count
                fun y(level: Float) = pad + (info.maxLevel - level) / range * h
                val zero = y(0f)
                // Grid: the 0 dB line, and the top / bottom limits.
                drawLine(Color.White.copy(alpha = 0.28f), Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, pad), Offset(size.width, pad), 1.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, pad + h), Offset(size.width, pad + h), 1.dp.toPx())
                val points = shown.mapIndexed { i, a -> Offset(colWidth * (i + 0.5f), y(a.value)) }
                points.forEachIndexed { i, p ->
                    // Each band's track.
                    drawLine(Color.White.copy(alpha = if (i == dragging) 0.22f else 0.08f), Offset(p.x, pad), Offset(p.x, pad + h), 2.dp.toPx(), StrokeCap.Round)
                }
                // A smooth line through the dots, flat out to both edges.
                val line = Path().apply {
                    moveTo(0f, points.first().y)
                    lineTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        val a = points[i - 1]
                        val b = points[i]
                        val midX = (a.x + b.x) / 2f
                        cubicTo(midX, a.y, midX, b.y, b.x, b.y)
                    }
                    lineTo(size.width, points.last().y)
                }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(
                    fill,
                    Brush.verticalGradient(listOf(colors.accentLine.copy(alpha = 0.38f * strength), Color.Transparent), startY = pad, endY = size.height),
                )
                drawPath(line, colors.accentLine, alpha = 0.4f + 0.6f * strength, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                points.forEachIndexed { i, p ->
                    val active = i == dragging
                    val r = (if (active) 11.dp else 8.dp).toPx()
                    drawCircle(colors.accentLine.copy(alpha = 0.35f * strength), radius = r * 1.9f, center = p)
                    drawCircle(Color.White, radius = r, center = p, alpha = 0.55f + 0.45f * strength)
                    drawCircle(colors.accentLine, radius = r * 0.45f, center = p, alpha = strength)
                }
            },
    )
    // Frequencies and current levels under the curve.
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        for (i in 0 until count) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    formatHz(info.bandCentersHz[i]),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                val db = levels.getOrElse(i) { 0 } / 100f
                Text(
                    if (db == 0f) "0 dB" else "%+.1f".format(Locale.ROOT, db),
                    style = MaterialTheme.typography.labelSmall,
                    color = AuraTheme.colors.textSecondary,
                    modifier = Modifier.graphicsLayer { alpha = if (i == dragging) 1f else 0.8f },
                )
            }
        }
    }
}

/** 60 → "60 Hz", 3600 → "3.6 kHz", 14000 → "14 kHz". */
private fun formatHz(hz: Int): String = when {
    hz >= 10_000 -> "${hz / 1000} kHz"
    hz >= 1000 -> "%.1f kHz".format(Locale.ROOT, hz / 1000f).replace(".0 ", " ")
    else -> "$hz Hz"
}
