package com.aura.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.GlassRecipe
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import kotlinx.coroutines.flow.StateFlow

/**
 * What's inside the floating "now playing" card above the bottom navigation:
 * a 40 dp cover, bold title and grey artist (one line each), a heart, play/pause, and a
 * thin white progress line along the bottom edge. Its rounded card, cover-coloured
 * background, tap-to-open and swipe-up-to-open come from the player sheet around it.
 *
 * @param showArtwork false while the big cover is flying in or out (it takes over).
 */
@Composable
fun MiniPlayerContent(
    song: Song,
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    liked: Boolean,
    onToggleLike: () -> Unit,
    /** Slowed + reverb is on: a small glowing badge sits on the cover's corner. */
    effectOn: Boolean,
    /** The cover's accent, for that badge. */
    effectAccent: () -> Color,
    /** The liked heart's colour: the cover's accent, lifted so it shows on the card. */
    likeAccent: () -> Color,
    showArtwork: () -> Boolean,
    progressRunning: Boolean,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().height(AuraSizes.miniPlayerHeight)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = MiniArtworkInset, end = 2.dp),
        ) {
            Box(Modifier.graphicsLayer { alpha = if (showArtwork()) 1f else 0f }) {
                AnimatedContent(
                    targetState = song,
                    contentKey = { it.id },
                    transitionSpec = { (fadeIn(tween(300)) + scaleIn(initialScale = 0.85f)) togetherWith fadeOut(tween(200)) },
                    label = "miniArt",
                ) { shown ->
                    SongArtwork(
                        url = shown.artworkUrl,
                        seed = shown.id,
                        shape = MiniArtShape,
                        modifier = Modifier.size(AuraSizes.miniPlayerArtwork),
                    )
                }
                // Slowed + reverb on: a small badge tucked onto the cover's corner (inside the card).
                EffectBadge(
                    visible = effectOn,
                    accent = effectAccent,
                    size = 14.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 3.dp, y = 3.dp),
                )
            }
            Spacer(Modifier.width(AuraTheme.spacing.md))
            AnimatedContent(
                targetState = song,
                contentKey = { it.id },
                transitionSpec = {
                    (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(320))) togetherWith
                        (slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(220)))
                },
                label = "miniText",
                modifier = Modifier.weight(1f),
            ) { shown ->
                Column {
                    Text(
                        shown.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        shown.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = if (playerGlassOn()) GlassRecipe.TEXT_SECONDARY_ALPHA else 0.7f), // glass grey on clear glass
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LikeButton(liked = liked, onToggle = onToggleLike, accent = likeAccent, iconSize = AuraIconSize.Medium)
            PlayPauseButton(
                isPlaying = state.isPlaying,
                isLoading = state.isLoading,
                onClick = onTogglePlay,
                size = 48.dp,
                filled = false,
            )
        }
        MiniProgressLine(
            progress = progress,
            durationMs = state.durationMs,
            running = progressRunning,
            // Inset by the card's corner radius, so the line sits inside the rounded corners.
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 8.dp),
        )
    }
}

/** Gap between the mini-player's left edge and its cover. */
internal val MiniArtworkInset = 8.dp

private val MiniArtShape = RoundedCornerShape(4.dp)

/** Thin line along the bottom edge that glides with the song. */
@Composable
private fun MiniProgressLine(progress: StateFlow<PlaybackProgress>, durationMs: Long, running: Boolean, modifier: Modifier) {
    val latest by progress.collectAsStateWithLifecycle()
    var width by remember { mutableIntStateOf(0) }
    val live = rememberLivePosition(latest, running, width)
    Box(
        modifier
            .fillMaxWidth()
            .height(2.dp)
            .onSizeChanged { width = it.width }
            .drawBehind {
                val fraction = if (durationMs > 0) (live.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                val radius = CornerRadius(size.height / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.22f), cornerRadius = radius)
                drawRoundRect(Color.White, size = Size(size.width * fraction, size.height), topLeft = Offset.Zero, cornerRadius = radius)
            },
    )
}
