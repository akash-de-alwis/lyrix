package com.aura.music.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.domain.model.PlayedSong
import com.aura.music.domain.model.Song
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.home.greetingText
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.theme.AuraFontFamily
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraPalette
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalAuraPalette
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PALETTE_FADE_MS
import com.aura.music.ui.theme.PillShape
import com.aura.music.ui.theme.bestTextOn
import com.aura.music.ui.components.AuraDialog

/**
 * Settings → Look and feel: a small live preview of Home, the colour palettes, pure black,
 * palette colours in the player, Reduce animations and "Reset to default".
 * Everything applies the moment it is tapped.
 */
@Composable
internal fun LookAndFeel(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current // changes with the wallpaper (Material You)
    val palettes = remember(configuration) { AuraPalettes.available(context) }
    val selectedId = LocalAuraPalette.current.id
    var explainIcon by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        // Classic or Glass, each shown as a live miniature of Home in the current palette
        // (these replace the single palette preview that used to sit here).
        StyleSection(settings, onChange)
        Text(
            stringResource(R.string.look_palette_heading),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 28.dp, bottom = 12.dp).semantics { heading() },
        )
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            palettes.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { palette ->
                        PaletteCard(palette, selected = palette.id == selectedId, modifier = Modifier.weight(1f)) {
                            haptics.tick()
                            onChange { it.copy(paletteId = palette.id) }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        SettingsCard {
            SwitchRow(
                icon = AuraIcons.HalfCircle,
                title = stringResource(R.string.look_pure_black),
                subtitle = stringResource(R.string.look_pure_black_hint),
                checked = settings.pureBlack,
                onChange = { on -> onChange { it.copy(pureBlack = on) } },
            )
            CardDivider()
            SwitchRow(
                icon = AuraIcons.Palette,
                title = stringResource(R.string.look_player_palette),
                subtitle = stringResource(R.string.look_player_palette_hint),
                checked = settings.paletteInPlayer,
                onChange = { on -> onChange { it.copy(paletteInPlayer = on) } },
            )
            CardDivider()
            // The first time it is turned on, a short explanation comes first (the caption repeats it).
            SwitchRow(
                icon = AuraIcons.AppIcon,
                title = stringResource(R.string.look_match_icon),
                subtitle = stringResource(R.string.look_match_icon_hint),
                checked = settings.matchIconToPalette,
                onChange = { on ->
                    if (on && !settings.iconSwitchExplained) explainIcon = true
                    else onChange { it.copy(matchIconToPalette = on) }
                },
            )
            CardDivider()
            SwitchRow(
                icon = AuraIcons.Animation,
                title = stringResource(R.string.settings_reduce_animations),
                subtitle = stringResource(R.string.settings_reduce_animations_hint),
                checked = settings.reduceAnimations,
                onChange = { on -> onChange { it.copy(reduceAnimations = on) } },
            )
        }
        if (explainIcon) {
            AuraDialog(
                title = stringResource(R.string.look_match_icon_dialog_title),
                message = stringResource(R.string.look_match_icon_dialog_message),
                confirmLabel = stringResource(R.string.look_match_icon_turn_on),
                onConfirm = {
                    explainIcon = false
                    onChange { it.copy(matchIconToPalette = true, iconSwitchExplained = true) }
                },
                onDismiss = { explainIcon = false },
            )
        }
        Spacer(Modifier.height(20.dp))
        // Colours only: Reduce animations and the app icon switch stay as they are.
        AuraButton(
            text = stringResource(R.string.look_reset),
            onClick = { onChange { it.withDefaultLook() } },
            style = AuraButtonStyle.Secondary,
            enabled = settings != settings.withDefaultLook(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** LYRIX palette, Classic style at Medium strength, pure black off, album colours in the player. */
internal fun AppSettings.withDefaultLook(): AppSettings =
    copy(
        paletteId = AppSettings.DEFAULT_PALETTE,
        pureBlack = false,
        paletteInPlayer = false,
        appStyle = AppStyle.Classic,
        glassIntensity = GlassIntensity.Subtle,
    )

/**
 * One palette: three tall swatches (accent, background, glow colour) and its name.
 * The chosen one gets a thin edge in its own colour and a tick.
 */
@Composable
private fun PaletteCard(palette: AuraPalette, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val reduce = LocalReduceMotion.current
    val edge by animateColorAsState(
        if (selected) palette.accentOnDark else Color.White.copy(alpha = 0.06f),
        tween(if (reduce) 0 else PALETTE_FADE_MS),
        label = "paletteEdge",
    )
    val colors = AuraTheme.colors
    Column(
        modifier
            .bouncyClickable(pressedScale = 0.96f, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .clip(shape)
            .drawBehind { drawRect(colors.surfaceRaised) }
            .border(2.dp, edge, shape)
            .padding(12.dp),
    ) {
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().height(76.dp)) {
                Swatch(palette.accent)
                Swatch(palette.background)
                Swatch(palette.accentSecondary)
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = if (reduce) fadeIn(tween(0)) else scaleIn(initialScale = 0.5f) + fadeIn(),
                exit = if (reduce) fadeOut(tween(0)) else scaleOut(targetScale = 0.5f) + fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                // In the middle, over the dark swatch, where it shows up in every palette.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(palette.accentOnDark),
                ) {
                    Icon(AuraIcons.Check, contentDescription = null, tint = bestTextOn(palette.accentOnDark), modifier = Modifier.size(16.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp).height(24.dp)) {
            Text(
                palette.displayName(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (palette.id == AppSettings.DEFAULT_PALETTE) {
                Text(
                    stringResource(R.string.look_default),
                    style = MaterialTheme.typography.labelSmall,
                    color = AuraTheme.colors.textSecondary,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.10f), PillShape)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun RowScope.Swatch(color: Color) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .background(color, shape)
            // A faint edge, so the near-black one can be seen on the dark card.
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape),
    )
}

/**
 * The name shown for a palette. The default one takes the product name from the string resources
 * (it says LYRIX); its saved id stays "aura" so the owner's choice is kept.
 */
@Composable
private fun AuraPalette.displayName(): String =
    if (id == AuraPalettes.Aura.id) stringResource(R.string.palette_default_name) else name
