package com.aura.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.ArtworkGradients
import com.aura.music.ui.theme.AuraIcons

/** Picks a colour pair for an item. The same id always gives the same colours. */
fun artColorsFor(seed: String): Pair<Color, Color> =
    ArtworkGradients[Math.floorMod(seed.hashCode(), ArtworkGradients.size)]

/**
 * Placeholder cover art: a colourful gradient with a soft light spot and a
 * faint icon. Real album art replaces this once songs come from the internet.
 *
 * @param label optional text printed on the art (used for "Made for you" mixes).
 * @param initials draw the first letter instead of the icon (used for artists).
 */
@Composable
fun PlaceholderArtwork(
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    icon: ImageVector? = AuraIcons.MusicNote,
    label: String? = null,
    initials: String? = null,
) {
    val (start, end) = artColorsFor(seed)
    val background = Modifier
        .clip(shape)
        .drawWithCache {
            val base = Brush.linearGradient(listOf(start, end), start = Offset.Zero, end = Offset(size.width, size.height))
            val glow = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(size.width * 0.2f, size.height * 0.15f),
                radius = size.maxDimension * 0.75f,
            )
            val shade = Brush.verticalGradient(
                0.5f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.35f),
            )
            onDrawBehind {
                drawRect(base)
                drawRect(glow)
                drawRect(shade)
            }
        }
    // The common case (just an icon) skips measuring its own size, which is
    // costly when dozens of covers appear at once while scrolling.
    if (initials == null && label == null) {
        Box(modifier.then(background), contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxSize(0.36f),
                )
            }
        }
        return
    }
    BoxWithConstraints(
        modifier = modifier.then(background),
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth, maxHeight)
        when {
            initials != null -> Text(
                text = initials,
                color = Color.White.copy(alpha = 0.92f),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = MaterialTheme.typography.headlineLarge.fontSize * (side.value / 120f).coerceIn(0.5f, 2f)),
            )
            label == null && icon != null -> Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(side * 0.36f),
            )
        }
        if (label != null) {
            Box(Modifier.matchParentSize().padding(side * 0.08f), contentAlignment = Alignment.BottomStart) {
                Text(
                    text = label,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Real cover art loaded from the internet. The colourful placeholder shows
 * underneath while it loads, and stays if the picture can't be fetched.
 */
@Composable
fun SongArtwork(
    url: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    icon: ImageVector? = AuraIcons.MusicNote,
    initials: String? = null,
) {
    // Wide "hq720" video covers don't exist for some older videos; fall back to the smaller one.
    var model by remember(url) { mutableStateOf(url) }
    Box(modifier.clip(shape)) {
        PlaceholderArtwork(seed = seed, shape = shape, icon = icon, initials = initials, modifier = Modifier.matchParentSize())
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop, // video thumbnails are wide; crop to a square
                onError = { model?.let { if ("/hq720.jpg" in it) model = it.replace("/hq720.jpg", "/mqdefault.jpg") } },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** Little dark pill shown on top of artwork, e.g. the "#1" rank on Trending. */
@Composable
fun ArtworkBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .drawWithCache { onDrawBehind { drawRect(Color.Black.copy(alpha = 0.55f)) } }
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}
