package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.components.sheetContentSpring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.player.SleepTimer
import com.aura.music.player.SleepTimerState
import com.aura.music.ui.components.PillChip
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.AuraSheetColor
import androidx.compose.ui.graphics.SolidColor
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.delay
import java.util.Locale

/** "14:32" (or "1:00:00"), counting down once a second. Null when the timer isn't timed. */
@Composable
private fun rememberCountdown(state: SleepTimerState): Pair<String, Float>? {
    val timed = state as? SleepTimerState.Timed ?: return null
    val value by produceState(format(timed.remainingMs()) to fraction(timed), timed) {
        while (true) {
            val left = timed.remainingMs()
            value = format(left) to fraction(timed)
            if (left <= 0) break
            delay((left % 1000).coerceAtLeast(50) + 5) // wake just after the next whole second
        }
    }
    return value
}

private fun fraction(t: SleepTimerState.Timed) = if (t.totalMs <= 0) 0f else t.remainingMs().toFloat() / t.totalMs

private fun format(ms: Long): String {
    val total = (ms + 999) / 1000 // round up, so it reaches 0:00 exactly at the end
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
}

/** The little moon + countdown shown in the full player's header while a sleep timer is set. */
@Composable
fun SleepTimerChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val timer = LocalContext.current.appGraph.sleepTimer
    val state by timer.state.collectAsStateWithLifecycle()
    // Keep showing the last state while the chip animates away.
    var shown by remember { mutableStateOf(state) }
    if (state != SleepTimerState.Off) shown = state
    AnimatedVisibility(
        visible = state != SleepTimerState.Off,
        enter = scaleIn(spring(dampingRatio = 0.55f, stiffness = 500f)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
        modifier = modifier,
    ) {
        val countdown = rememberCountdown(shown)
        val label = countdown?.first ?: stringResource(R.string.sleep_chip_end_of_song)
        val description = stringResource(R.string.sleep_chip_description, label)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .bouncyClickable(pressedScale = 0.9f, onClickLabel = description, onClick = onClick)
                .clip(PillShape)
                .background(AuraTheme.colors.accent.copy(alpha = 0.28f))
                .border(1.dp, AuraTheme.colors.accentOnDark.copy(alpha = 0.55f), PillShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Icon(AuraIcons.Moon, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

/**
 * The sleep timer sheet: a dial counting down (when set) and the choices
 * 5 / 15 / 30 / 45 min, 1 hour and "End of this song".
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(tint: Color?, hasSong: Boolean, onDismiss: () -> Unit) {
    val timer = LocalContext.current.appGraph.sleepTimer
    val state by timer.state.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    // From the player it takes a hint of the cover's colour; from Settings it stays neutral grey.
    AuraBottomSheet(
        onDismiss = onDismiss,
        containerColor = tint?.let { lerp(AuraSheetColor, it, 0.16f) } ?: AuraSheetColor,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f)),
                ) {
                    Icon(AuraIcons.Moon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.sleep_title), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.sleep_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textSecondary,
                    )
                }
            }

            // The dial appears (and grows in) once a timer is set.
            AnimatedContent(
                targetState = state != SleepTimerState.Off,
                transitionSpec = { (fadeIn(tween(300)) + scaleIn(initialScale = 0.85f)) togetherWith fadeOut(tween(150)) },
                label = "sleepDial",
            ) { active ->
                if (active) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
                        CountdownDial(state)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.sleep_turn_off),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier
                                .bouncyClickable(pressedScale = 0.94f) {
                                    haptics.toggle(on = false)
                                    timer.cancel()
                                }
                                .clip(PillShape)
                                .border(1.dp, Color.White.copy(alpha = 0.35f), PillShape)
                                .padding(horizontal = 22.dp, vertical = 10.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                }
            }

            SectionLabel(stringResource(if (state == SleepTimerState.Off) R.string.sleep_stop_in else R.string.sleep_change))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 20.dp),
            ) {
                SleepTimer.Choices.forEach { minutes ->
                    val selected = (state as? SleepTimerState.Timed)?.totalMs == minutes * 60_000L
                    val label = if (minutes == 60) stringResource(R.string.sleep_one_hour) else pluralStringResource(R.plurals.sleep_minutes, minutes, minutes)
                    PillChip(label = label, selected = selected) {
                        haptics.confirm()
                        timer.start(minutes)
                    }
                }
                if (hasSong || state == SleepTimerState.EndOfSong) {
                    PillChip(label = stringResource(R.string.sleep_end_of_song), selected = state == SleepTimerState.EndOfSong) {
                        haptics.confirm()
                        timer.startEndOfSong()
                    }
                }
            }
            NoteText(
                stringResource(R.string.sleep_hint),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

/** A ring that empties as the time runs out, with the time left in the middle. */
@Composable
private fun CountdownDial(state: SleepTimerState) {
    val colors = AuraTheme.colors
    val countdown = rememberCountdown(state)
    // Smooth the once-a-second steps into a continuous sweep.
    val sweep by animateFloatAsState(countdown?.second ?: 1f, tween(1000, easing = LinearEasing), label = "dialSweep")
    // "End of song" has no fixed length: a slow orbiting light instead.
    val orbit by rememberInfiniteTransition(label = "dialOrbit").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Restart),
        label = "dialOrbitAngle",
    )
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(184.dp)) {
        Canvas(Modifier.size(184.dp)) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2 + 6.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            // Soft glow behind the ring.
            drawArc(Color.White.copy(alpha = 0.1f), 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            val brush = SolidColor(colors.accentLine)
            if (countdown != null) {
                drawArc(brush, -90f, 360f * sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            } else {
                drawArc(brush, orbit - 90f, 90f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                countdown?.first ?: stringResource(R.string.sleep_dial_end_of_song),
                style = if (countdown != null) {
                    MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                },
                color = Color.White,
            )
            Text(
                stringResource(if (countdown != null) R.string.sleep_dial_left else R.string.sleep_dial_then_stop),
                style = MaterialTheme.typography.labelMedium,
                color = AuraTheme.colors.textSecondary,
            )
        }
    }
}
