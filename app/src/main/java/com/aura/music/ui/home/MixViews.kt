package com.aura.music.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.music.R
import com.aura.music.domain.model.MixKind
import com.aura.music.domain.model.SmartMix
import com.aura.music.ui.components.PlaylistCover
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme

/** Each Daily Mix has its own colour in every palette, like the Browse tiles (violet, teal, coral…), washed over its covers. */
private val MixColors = listOf(
    Color(0xFF7C4DFF) to Color(0xFF3D1C9E),
    Color(0xFF14B8A6) to Color(0xFF0B4F6C),
    Color(0xFFFF6B6B) to Color(0xFF8E1F4F),
    Color(0xFFF59E0B) to Color(0xFF7C2D12),
)

fun mixColors(number: Int): Pair<Color, Color> = MixColors[(number - 1).mod(MixColors.size)]

/** "Daily Mix 2" */
@Composable
fun mixTitle(mix: SmartMix): String =
    when (mix.kind) {
        MixKind.Daily -> stringResource(R.string.mix_daily_title, mix.number)
        MixKind.Because -> stringResource(R.string.mix_because_title, mix.seedTitle)
        MixKind.BecauseLike -> stringResource(R.string.mix_because_like_title, mix.seedTitle)
    }

/** "Artist A, Artist B, Artist C and more" */
@Composable
fun mixSubtitle(mix: SmartMix): String =
    if (mix.artists.isEmpty()) mix.seedArtist else stringResource(R.string.mix_artists_more, mix.artists.joinToString(", "))

/**
 * A Daily Mix's picture: its songs' covers in a grid, under a wash of the mix's colour,
 * with "Daily Mix n" written large in the corner.
 */
@Composable
fun MixCover(mix: SmartMix, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.medium, large: Boolean = false) {
    val (light, dark) = mixColors(mix.number)
    Box(modifier.clip(shape)) {
        PlaylistCover(mix.coverUrls, mix.id, Modifier.fillMaxSize(), shape = androidx.compose.ui.graphics.RectangleShape)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        0f to light.copy(alpha = 0.35f),
                        0.55f to dark.copy(alpha = 0.55f),
                        1f to dark.copy(alpha = 0.92f),
                    ),
                ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(if (large) 18.dp else 10.dp)) {
            Text(
                stringResource(R.string.home_made_for_you).uppercase(),
                color = Color.White.copy(alpha = 0.8f),
                fontSize = if (large) 12.sp else 9.sp,
                letterSpacing = 1.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                mixTitle(mix),
                color = Color.White,
                fontSize = if (large) 30.sp else 19.sp,
                lineHeight = if (large) 36.sp else 24.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
            )
        }
        // A strip of the mix's colour along the bottom edge.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (large) 6.dp else 4.dp)
                .background(Brush.horizontalGradient(listOf(light, dark))),
        )
    }
}

/** A Daily Mix card in the "Made for you" row. */
@Composable
fun MixCard(mix: SmartMix, onClick: () -> Unit, size: Dp = AuraSizes.cardMedium) {
    val haptics = rememberHaptics()
    Column(
        Modifier
            .width(size)
            .bouncyClickable {
                haptics.tap()
                onClick()
            },
    ) {
        MixCover(mix, Modifier.size(size))
        Spacer(Modifier.height(AuraTheme.spacing.sm))
        Text(
            mixSubtitle(mix),
            style = MaterialTheme.typography.bodySmall,
            color = AuraTheme.colors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shown on Home until there's enough listening to make mixes from. */
@Composable
fun MixHintCard(modifier: Modifier = Modifier) {
    val spacing = AuraTheme.spacing
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(horizontal = spacing.screen, vertical = spacing.md)
            .clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(AuraTheme.colors.accentDeep.copy(alpha = 0.55f), AuraTheme.colors.surfaceRaised)))
            .padding(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.mix_hint_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.mix_hint_message), style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
    }
}
