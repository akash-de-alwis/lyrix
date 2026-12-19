package com.aura.music.ui.components

import com.aura.music.ui.theme.AuraTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import com.aura.music.ui.theme.CollectionCoverColors
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import com.aura.music.ui.theme.AuraIcons

/**
 * A playlist's cover, made from its songs: with four or more covers, the
 * first four in a 2×2 grid; with one to three, the first one; with none, a deep
 * two-tone gradient picked from the playlist's [name] (so each empty playlist has its
 * own colour) with a large, faint music note.
 */
@Composable
fun PlaylistCover(
    covers: List<String>,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    name: String? = null,
) {
    Box(modifier.clip(shape)) {
        when {
            covers.size >= 4 -> Column(Modifier.fillMaxSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (col in 0..1) {
                            SongArtwork(
                                url = covers[row * 2 + col],
                                seed = seed + row + col,
                                shape = RectangleShape,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                            )
                        }
                    }
                }
            }
            covers.isNotEmpty() -> SongArtwork(url = covers.first(), seed = seed, shape = RectangleShape, modifier = Modifier.fillMaxSize())
            else -> EmptyPlaylistCover(name ?: seed, Modifier.fillMaxSize())
        }
    }
}

/** An empty playlist's cover: a deep diagonal gradient from its name, a big music note in white 30%. */
@Composable
private fun EmptyPlaylistCover(name: String, modifier: Modifier) {
    val (start, end) = artColorsFor(name)
    Box(
        modifier.drawWithCache {
            val base = Brush.linearGradient(listOf(start, end), start = Offset.Zero, end = Offset(size.width, size.height))
            onDrawBehind {
                drawRect(base)
                drawGrain(0.035f) // hides colour steps in the gradient
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(AuraIcons.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.fillMaxSize(0.42f))
    }
}

/** The Liked Songs cover: a heart on two shades of the accent. */
@Composable
fun LikedSongsCover(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small) {
    val colors = AuraTheme.colors
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(colors.accentWash, colors.accentDeep))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AuraIcons.Heart, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.45f))
    }
}

/** The Recently played cover: a clock on a dark gradient. */
@Composable
fun HistoryCover(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small) {
    Box(
        modifier.clip(shape).background(Brush.linearGradient(CollectionCoverColors.History.toList())),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AuraIcons.History, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.45f))
    }
}
