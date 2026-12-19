package com.aura.music.ui.components

import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape

/** A sideways row of pill chips; [selected] is filled with the accent. */
@Composable
fun <T> ChipRow(
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = AuraTheme.spacing
    val haptics = rememberHaptics()
    LazyRow(
        contentPadding = PaddingValues(horizontal = spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = modifier,
    ) {
        items(options, key = { it.toString() }) { option ->
            PillChip(
                label = label(option),
                selected = option == selected,
                onClick = {
                    haptics.tap()
                    onSelect(option)
                },
            )
        }
    }
}

/** Pill chip. Selected = fills with the solid accent (fades in smoothly). [multiSelect] = screen readers treat it as a tick box. */
@Composable
fun PillChip(label: String, selected: Boolean, multiSelect: Boolean = false, onClick: () -> Unit) {
    // Dark text only when the palette has a light accent; white everywhere else.
    val fill by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "chipFill")
    val borderColor by animateColorAsState(
        if (selected) Color.Transparent else AuraTheme.colors.outline,
        tween(220),
        label = "chipBorder",
    )
    Box(
        modifier = Modifier
            // At least 48 dp to touch, even though the pill itself looks slimmer.
            .minimumInteractiveComponentSize()
            .bouncyClickable(pressedScale = 0.92f, role = if (multiSelect) Role.Checkbox else Role.Button, onClick = onClick)
            .semantics { if (multiSelect) toggleableState = ToggleableState(selected) else this.selected = selected }
            .clip(PillShape)
            .border(1.dp, borderColor, PillShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = fill }
                .background(AuraTheme.colors.accent),
        )
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = lerp(Color.White, AuraTheme.colors.onAccent, fill),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}
