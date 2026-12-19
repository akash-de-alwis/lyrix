package com.aura.music.ui.components

import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.core.animateFloatAsState
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.PillShape
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.draw.drawBehind

// ─────────────────────────────────────────────────────────────────────────────
// LYRIX's own buttons, text field and switch. Every screen uses these instead of
// Material's defaults, so they all look and move the same.
// ─────────────────────────────────────────────────────────────────────────────

/** What a button is for: the main action, a quiet second choice, or something that deletes. */
enum class AuraButtonStyle { Primary, Secondary, Destructive }

/**
 * A pill button. Primary = solid accent, Secondary = outlined in white 30%,
 * Destructive = solid soft red. Text is white (or black on a light accent), with a 48 dp touch height.
 * Disabled buttons fade to grey and ignore taps.
 */
@Composable
fun AuraButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AuraButtonStyle = AuraButtonStyle.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    loading: Boolean = false,
    compact: Boolean = false,
) {
    val haptics = rememberHaptics()
    val colors = AuraTheme.colors
    val fill = when (style) {
        AuraButtonStyle.Primary -> colors.accent
        AuraButtonStyle.Destructive -> AuraTones.Destructive
        AuraButtonStyle.Secondary -> Color.Transparent
    }
    // Fades between ready and greyed out. (The fill itself is not animated here: it already
    // follows the palette's own fade.)
    val ready by animateFloatAsState(if (enabled || style == AuraButtonStyle.Secondary) 1f else 0f, tween(180), label = "buttonFill")
    val shownFill = if (ready >= 1f) fill else lerp(Color.White.copy(alpha = 0.12f), fill, ready)
    val border = if (style == AuraButtonStyle.Secondary) Color.White.copy(alpha = if (enabled) 0.30f else 0.12f) else Color.Transparent
    val content = when {
        !enabled -> Color.White.copy(alpha = 0.38f)
        style == AuraButtonStyle.Primary -> colors.onAccent
        else -> Color.White
    }
    // Buttons are content, not floating layers: the same in Classic and Glass (Phase 12B).
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = if (compact) 40.dp else 48.dp)
            .bouncyClickable(pressedScale = 0.95f, enabled = enabled && !loading) {
                haptics.tap()
                onClick()
            }
            .clip(PillShape)
            .background(shownFill)
            .border(1.dp, border, PillShape)
            .padding(horizontal = if (compact) 18.dp else 24.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(color = content, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(AuraIconSize.Small))
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (trailingIcon != null) {
                    Spacer(Modifier.width(8.dp))
                    Icon(trailingIcon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** A plain text link (e.g. "Try again", "Clear") in the accent or white, 48 dp to touch. */
@Composable
fun AuraTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = 48.dp)
            .bouncyClickable(pressedScale = 0.94f, enabled = enabled) {
                haptics.tap()
                onClick()
            }
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .padding(horizontal = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(AuraIconSize.Small))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/**
 * LYRIX's text field: filled dark grey, 8 dp corners, white cursor, grey placeholder,
 * a thin white outline only while typing, an ✕ to clear, and a soft red outline with
 * a short message when [error] is set.
 */
@Composable
fun AuraTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val outline by animateColorAsState(
        when {
            error != null -> AuraTones.Error
            focused -> Color.White.copy(alpha = 0.4f)
            else -> Color.Transparent
        },
        tween(150),
        label = "fieldOutline",
    )
    val shape = RoundedCornerShape(8.dp)
    Column(modifier) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = textStyle.copy(color = Color.White),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { if (error != null) error(error) },
            decorationBox = { inner ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .auraSurface(shape, AuraTheme.colors.surfaceHigh)
                        .border(1.dp, outline, shape)
                        .padding(start = 14.dp, end = 4.dp),
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        if (value.text.isEmpty() && placeholder != null) {
                            Text(placeholder, style = textStyle, color = AuraTheme.colors.textTertiary, maxLines = 1)
                        }
                        inner()
                    }
                    ClearButton(visible = value.text.isNotEmpty()) { onValueChange(TextFieldValue("", TextRange.Zero)) }
                }
            },
        )
        AnimatedVisibility(visible = error != null, enter = fadeIn(tween(150)), exit = fadeOut(tween(100))) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 6.dp)) {
                Icon(AuraIcons.Warning, contentDescription = null, tint = AuraTones.Error, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = AuraTones.Error)
            }
        }
    }
}

/** The same field for plain text (the caret and selection are kept inside). */
@Composable
fun AuraTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // Follow changes made from outside (e.g. the saved name arriving).
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    AuraTextField(
        value = field,
        onValueChange = {
            field = it
            if (it.text != value) onValueChange(it.text)
        },
        modifier = modifier,
        placeholder = placeholder,
        error = error,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        textStyle = textStyle,
    )
}

/** The small ✕ at the end of a text field (48 dp to touch). */
@Composable
private fun ClearButton(visible: Boolean, onClear: () -> Unit) {
    val description = stringResource(R.string.field_clear)
    AnimatedVisibility(visible = visible, enter = scaleIn(initialScale = 0.6f) + fadeIn(), exit = scaleOut(targetScale = 0.6f) + fadeOut()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .bouncyClickable(pressedScale = 0.85f, onClickLabel = description, onClick = onClear)
                .semantics { contentDescription = description },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(20.dp).clip(PillShape).background(Color.White.copy(alpha = 0.18f)),
            ) {
                Icon(AuraIcons.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** LYRIX's on/off switch: accent track when on (or [accent], in the player's sheets). */
@Composable
fun AuraSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = AuraTheme.colors.accent,
    /** The round knob while on: it must stand out from [accent]. */
    thumb: Color = AuraTheme.colors.onAccent,
    /** The edge while on: keeps a very dark accent visible. */
    edge: Color = AuraTheme.colors.accentLine,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedTrackColor = accent,
            checkedThumbColor = thumb,
            checkedBorderColor = edge,
            uncheckedTrackColor = Color.White.copy(alpha = 0.10f),
            uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
            uncheckedBorderColor = Color.White.copy(alpha = 0.28f),
            disabledCheckedTrackColor = accent.copy(alpha = 0.35f),
            disabledUncheckedTrackColor = Color.White.copy(alpha = 0.05f),
        ),
    )
}

/**
 * A row of choices in one pill (e.g. Subtle / Medium / Strong). The chosen one is filled:
 * the accent (the same in Classic and Glass). 48 dp to touch.
 */
@Composable
fun <T> AuraSegmentedControl(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AuraTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .auraSurface(PillShape, colors.surfaceHigh)
            .padding(4.dp),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            val fill by animateColorAsState(
                if (chosen) colors.accent else Color.Transparent,
                tween(if (LocalReduceMotion.current) 0 else 200),
                label = "segment",
            )
            val text = if (chosen) colors.onAccent else Color.White
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .bouncyClickable(pressedScale = 0.95f, role = androidx.compose.ui.semantics.Role.RadioButton) { onSelect(option) }
                    .semantics { this.selected = chosen }
                    .clip(PillShape)
                    .background(fill),
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge, color = text, maxLines = 1)
            }
        }
    }
}
