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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.domain.model.MixKind
import com.aura.music.domain.model.SmartMix
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.ui.components.AuraSegmentedControl
import com.aura.music.ui.components.LocalGlassSource
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.glassSource
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.home.MixCard
import com.aura.music.ui.home.greetingText
import com.aura.music.ui.navigation.AuraBottomBar
import com.aura.music.ui.navigation.AuraTab
import com.aura.music.ui.player.GlassMiniCard
import com.aura.music.ui.player.GlassMiniCorner
import com.aura.music.ui.player.MiniPlayerContent
import com.aura.music.ui.player.PlayerColors
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.GlassLimit
import com.aura.music.ui.theme.GlassLook
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.bestTextOn
import com.aura.music.ui.components.rememberGlassBackdrop
import kotlinx.coroutines.flow.MutableStateFlow

// ─────────────────────────────────────────────────────────────────────────────
// Choosing Classic or Glass: two live miniatures of Home (setup "Choose your look"
// and Settings → Look and feel), the Glass strength and the palette swatches.
// ─────────────────────────────────────────────────────────────────────────────

/** The miniature is laid out at this phone size, then shrunk to fit its card. */
private val PreviewWidth = 360.dp
private val PreviewHeight = 620.dp

private val SampleSong = Song(id = "lyrix-preview", title = "", artist = "", durationMs = 200_000)

/**
 * The two style cards side by side. Each holds a live miniature of Home in that style,
 * drawn by the real parts (bottom bar, mini-player, glass panels) with built-in sample
 * content (no internet needed). The chosen one has an accent ring and a tick.
 */
@Composable
fun StyleCards(selected: AppStyle, onSelect: (AppStyle) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val haptics = rememberHaptics()
    val current = LocalGlass.current
    val classic = GlassLook.Classic
    // The Glass card shows Glass as this phone can draw it right now (softer without blur).
    val glass = if (current.isGlass) current else current.copy(style = AppStyle.Glass, mode = glassModeFor(current))
    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp), modifier = modifier.selectableGroup()) {
        StyleCard(
            title = stringResource(R.string.look_style_classic),
            caption = stringResource(R.string.look_style_classic_caption),
            look = classic,
            selected = selected == AppStyle.Classic,
            compact = compact,
            modifier = Modifier.weight(1f),
        ) {
            haptics.tick()
            onSelect(AppStyle.Classic)
        }
        StyleCard(
            title = stringResource(R.string.look_style_glass),
            caption = stringResource(R.string.look_style_glass_caption),
            look = glass,
            selected = selected == AppStyle.Glass,
            compact = compact,
            note = glassNote(glass.limit),
            modifier = Modifier.weight(1f),
        ) {
            haptics.tick()
            onSelect(AppStyle.Glass)
        }
    }
}

/** What the phone allows for Glass right now, while Classic is still on (for the Glass card). */
private fun glassModeFor(classic: GlassLook): com.aura.music.ui.theme.GlassMode =
    GlassLook.resolve(
        style = AppStyle.Glass,
        intensity = classic.intensity,
        reduceTransparency = classic.limit == GlassLimit.ReduceTransparency,
        pureBlack = classic.pureBlack,
        sdk = android.os.Build.VERSION.SDK_INT,
        batterySaver = classic.limit == GlassLimit.BatterySaver,
        animationsOff = classic.limit == GlassLimit.AnimationsOff,
    ).mode

/** A short note when this phone draws Glass without blur (null when it blurs). */
@Composable
fun glassNote(limit: GlassLimit): String? = when (limit) {
    GlassLimit.None -> null
    GlassLimit.OldAndroid -> stringResource(R.string.look_glass_softer)
    GlassLimit.BatterySaver -> stringResource(R.string.look_glass_battery)
    GlassLimit.AnimationsOff -> stringResource(R.string.look_glass_animations)
    GlassLimit.ReduceTransparency -> stringResource(R.string.look_glass_reduced)
}

@Composable
private fun StyleCard(
    title: String,
    caption: String,
    look: GlassLook,
    selected: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    note: String? = null,
    onClick: () -> Unit,
) {
    val colors = AuraTheme.colors
    val reduce = LocalReduceMotion.current
    val shape = RoundedCornerShape(if (compact) 18.dp else 22.dp)
    val ring by animateColorAsState(
        if (selected) colors.accentOnDark else Color.White.copy(alpha = 0.10f),
        tween(if (reduce) 0 else 220),
        label = "styleRing",
    )
    val description = stringResource(R.string.look_style_preview_description, title)
    Column(
        modifier
            .bouncyClickable(pressedScale = 0.97f, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = "$description. $caption"
            },
    ) {
        Box {
            LookPreview(
                look = look,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(2.dp, ring, shape)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(if (compact) 14.dp else 18.dp)),
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = if (reduce) fadeIn(tween(0)) else scaleIn(initialScale = 0.5f) + fadeIn(),
                exit = if (reduce) fadeOut(tween(0)) else scaleOut(targetScale = 0.5f) + fadeOut(),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(colors.accentOnDark),
                ) {
                    Icon(AuraIcons.Check, contentDescription = null, tint = bestTextOn(colors.accentOnDark), modifier = Modifier.size(16.dp))
                }
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * A live miniature of Home in [look]: the greeting, two covers, a Daily Mix card, the
 * mini-player and the bottom bar, laid out at phone size by the real components and shrunk
 * to fit. In Glass the bar and mini-player really blur what is behind them. Only a picture:
 * its parts can't be tapped (the card around it can).
 */
@Composable
fun LookPreview(look: GlassLook, modifier: Modifier = Modifier) {
    val colors = AuraTheme.colors
    val previewBackdrop = rememberGlassBackdrop()
    BoxWithConstraints(modifier.aspectRatio(PreviewWidth / PreviewHeight)) {
        val scale = maxWidth / PreviewWidth
        Box(
            Modifier
                .clearAndSetSemantics { }
                .layout { measurable, _ ->
                    val w = PreviewWidth.roundToPx()
                    val h = PreviewHeight.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout((w * scale).toInt(), (h * scale).toInt()) {
                        placeable.placeWithLayer(0, 0) {
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                    }
                },
        ) {
            CompositionLocalProvider(LocalGlass provides look, LocalGlassSource provides previewBackdrop, LocalReduceMotion provides true) {
                Box(
                    Modifier
                        .fillMaxSize()
                        // The miniature is not a real screen: no system bars inside it.
                        .consumeWindowInsets(WindowInsets.safeDrawing)
                        // The same page in both styles (Phase 12B): only the floating bar and mini-player differ.
                        .drawBehind { drawRect(colors.background) },
                ) {
                    // Taller than the miniature: the last row of covers runs under the mini-player
                    // and the bar, so the Glass card shows the colours through clear glass.
                    PreviewHome(
                        Modifier
                            .fillMaxSize()
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .glassSource(previewBackdrop)
                            // Inside the recording, so the bar and mini-player blur the same page you see.
                            .drawBehind {
                                drawRect(Brush.radialGradient(listOf(colors.homeGlow, Color.Transparent), center = Offset(size.width * 0.15f, 0f), radius = size.width))
                            },
                    )
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            // Classic: the app's solid bar backing and the soft fade above it (as in AuraApp).
                            // Glass: nothing, the bar and the mini-player float over the page.
                            .drawBehind {
                                if (look.isGlass) return@drawBehind
                                val barTop = size.height - AuraSizes.bottomBarHeight.toPx()
                                drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to colors.background, startY = 0f, endY = barTop), size = androidx.compose.ui.geometry.Size(size.width, barTop))
                                drawRect(colors.background, topLeft = Offset(0f, barTop))
                            },
                    ) {
                        PreviewMini(look)
                        Spacer(Modifier.height(AuraSizes.miniPlayerGap))
                        AuraBottomBar(current = AuraTab.Home, onSelect = {}, onCreate = {})
                    }
                }
            }
            // Covers everything: taps go to the card, not to the miniature's buttons.
            Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
        }
    }
}

/** The page part of the miniature: greeting, two bright sample covers and a Daily Mix card. */
@Composable
private fun PreviewHome(modifier: Modifier) {
    Column(modifier.padding(top = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(greetingText(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(AuraIcons.Settings, contentDescription = null, modifier = Modifier.size(24.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            SampleCover(stringResource(R.string.preview_tile_one), Color(0xFFFF7A45), Color(0xFFB0127A), Modifier.weight(1f))
            SampleCover(stringResource(R.string.preview_tile_two), Color(0xFF19C3D6), Color(0xFF2B3FD8), Modifier.weight(1f))
        }
        Text(
            stringResource(R.string.preview_mix_heading),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 12.dp).semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
            for (n in 1..2) {
                MixCard(
                    mix = SmartMix(id = "preview-$n", kind = MixKind.Daily, number = n, seedTitle = "", seedArtist = "", artists = emptyList(), coverUrls = emptyList(), songs = emptyList()),
                    onClick = {},
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
            SampleCover(stringResource(R.string.preview_tile_three), Color(0xFFFFC23D), Color(0xFFE5482F), Modifier.weight(1f))
            SampleCover(stringResource(R.string.preview_tile_four), Color(0xFF9BE15D), Color(0xFF00A3A3), Modifier.weight(1f))
        }
    }
}

/** Generated artwork: a bright two-colour gradient with a soft light, plus its title. */
@Composable
private fun SampleCover(title: String, a: Color, b: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .drawBehind {
                    drawRect(Brush.linearGradient(listOf(a, b)))
                    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent), center = Offset(size.width * 0.3f, size.height * 0.25f), radius = size.width * 0.7f))
                },
        )
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

/** The real mini-player content on the style's card (solid cover colour, or frosted glass). */
@Composable
private fun PreviewMini(look: GlassLook) {
    val song = SampleSong.copy(title = stringResource(R.string.preview_song), artist = stringResource(R.string.preview_artist))
    val colors = remember { PlayerColors.fallbackFor(song.id) }
    val progress = remember { MutableStateFlow(PlaybackProgress(positionMs = 74_000, durationMs = 200_000)) }
    val state = remember(song) { PlaybackState(current = song, isPlaying = true, durationMs = 200_000) }
    val accent = colors.accent
    Box(Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(AuraSizes.miniPlayerHeight)) {
        if (look.isGlass) {
            GlassMiniCard(GlassMiniCorner, Modifier.matchParentSize())
        } else {
            Box(Modifier.matchParentSize().clip(RoundedCornerShape(8.dp)).background(colors.mini))
        }
        MiniPlayerContent(
            song = song,
            state = state,
            progress = progress,
            liked = true,
            onToggleLike = {},
            effectOn = false,
            effectAccent = { accent },
            likeAccent = { accent },
            showArtwork = { true },
            progressRunning = false,
            onTogglePlay = {},
        )
    }
}

/** Subtle / Medium / Strong. */
@Composable
fun GlassIntensityControl(selected: GlassIntensity, onSelect: (GlassIntensity) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    Column(modifier) {
        Text(stringResource(R.string.look_glass_intensity), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
        AuraSegmentedControl(
            options = GlassIntensity.entries,
            selected = selected,
            label = {
                stringResource(
                    when (it) {
                        GlassIntensity.Subtle -> R.string.look_glass_subtle
                        GlassIntensity.Medium -> R.string.look_glass_medium
                        GlassIntensity.Strong -> R.string.look_glass_strong
                    },
                )
            },
            onSelect = {
                haptics.tick()
                onSelect(it)
            },
        )
    }
}

/** One small circle per palette (accent with the background as its edge); the chosen one is ringed. */
@Composable
fun PaletteSwatches(selectedId: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues()) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val palettes = remember(configuration) { AuraPalettes.available(context) }
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = contentPadding,
        modifier = modifier.selectableGroup(),
    ) {
        items(palettes, key = { it.id }) { palette ->
            val chosen = palette.id == selectedId
            val ring by animateColorAsState(if (chosen) Color.White else Color.Transparent, tween(if (reduce) 0 else 200), label = "swatchRing")
            val name = if (palette.id == AuraPalettes.Aura.id) stringResource(R.string.palette_default_name) else palette.name
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.88f, role = Role.RadioButton) {
                        haptics.tick()
                        onSelect(palette.id)
                    }
                    .semantics {
                        this.selected = chosen
                        contentDescription = name
                    },
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .border(2.dp, ring, CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .drawBehind {
                            drawRect(palette.background)
                            drawCircle(palette.accent, radius = size.minDimension * 0.42f)
                        },
                )
            }
        }
    }
}

/** The style, strength and Reduce transparency controls for Settings → Look and feel. */
@Composable
internal fun StyleSection(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val look = LocalGlass.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.look_style_heading),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 12.dp).semantics { heading() },
        )
        StyleCards(
            selected = settings.appStyle,
            onSelect = { style -> onChange { it.copy(appStyle = style) } },
            compact = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (settings.appStyle == AppStyle.Glass) {
            GlassIntensityControl(
                selected = settings.glassIntensity,
                onSelect = { i -> onChange { it.copy(glassIntensity = i) } },
                modifier = Modifier.padding(top = 20.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        SettingsCard {
            SwitchRow(
                icon = AuraIcons.HalfCircle,
                title = stringResource(R.string.look_reduce_transparency),
                subtitle = stringResource(R.string.look_reduce_transparency_hint),
                checked = settings.reduceTransparency,
                onChange = { on -> onChange { it.copy(reduceTransparency = on) } },
            )
        }
        if (look.isGlass && look.limit != GlassLimit.None && look.limit != GlassLimit.ReduceTransparency) {
            glassNote(look.limit)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            }
        }
    }
}
