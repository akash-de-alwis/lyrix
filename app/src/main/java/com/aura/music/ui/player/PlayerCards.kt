package com.aura.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.aura.music.ui.theme.LocalGlass
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.ArtistAbout
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.player.RepeatMode
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.components.shimmer
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private val CardShape = RoundedCornerShape(16.dp)

/** A rounded card painted with a cover colour (read while drawing, so colour fades never rebuild it). */
@Composable
private fun PlayerCard(
    color: () -> Color,
    /** Glass: the cover colour the frosted card is tinted with. */
    cover: () -> Color = color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.bouncyClickable(pressedScale = 0.98f, onClickLabel = onClickLabel) {
                        haptics.tap()
                        onClick()
                    }
                } else {
                    Modifier
                },
            )
            .then(
                if (LocalGlass.current.isGlass) {
                    // Glass: a light frosted card tinted with the cover colour; same place and size as Classic.
                    Modifier.playerFrost(CardShape, cover, classic = color)
                } else {
                    Modifier.clip(CardShape).drawBehind { drawRect(color()) }
                },
            ),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = Color.White,
        modifier = modifier.semantics { heading() },
    )
}

/** A small dark pill button inside a card ("More", "Open queue", "View artist"). */
@Composable
private fun CardPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 48.dp) // touch size; the pill itself is slimmer
            .bouncyClickable(pressedScale = 0.92f) {
                haptics.tap()
                onClick()
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(PillShape)
                .background(Color.Black.copy(alpha = 0.32f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White)
            if (icon != null) {
                Spacer(Modifier.width(6.dp))
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Lyrics

/**
 * The Lyrics card: the line being sung and the next two, moving up as the song goes.
 * Tap it (or "More") to open the full synced lyrics.
 */
@Composable
fun LyricsCard(
    lyrics: LyricsUiState,
    progress: StateFlow<PlaybackProgress>,
    running: Boolean,
    color: () -> Color,
    cover: () -> Color = color,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val openLabel = stringResource(R.string.lyrics_card_open)
    PlayerCard(color = color, cover = cover, onClick = onOpen, onClickLabel = openLabel) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp),
        ) {
            CardTitle(stringResource(R.string.lyrics_title), Modifier.weight(1f))
            CardPill(stringResource(R.string.lyrics_card_more), AuraIcons.ChevronUp, onOpen)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
        ) {
            when (lyrics) {
                LyricsUiState.None, LyricsUiState.Loading -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf(0.85f, 0.65f, 0.75f).forEach { w ->
                        Box(
                            Modifier
                                .fillMaxWidth(w)
                                .height(20.dp)
                                .shimmer(RoundedCornerShape(6.dp)),
                        )
                    }
                }
                LyricsUiState.NotFound -> CardMessage(stringResource(R.string.lyrics_none_title), stringResource(R.string.lyrics_none_message))
                is LyricsUiState.Error -> Column {
                    CardMessage(stringResource(R.string.lyrics_preview_error), null)
                    CardPill(stringResource(R.string.action_try_again), onClick = onRetry)
                }
                is LyricsUiState.Found -> when {
                    lyrics.lyrics.isSynced -> SyncedPreview(lyrics, progress, running)
                    lyrics.lyrics.instrumental -> CardMessage(
                        stringResource(R.string.lyrics_instrumental_title),
                        stringResource(R.string.lyrics_instrumental_message),
                    )
                    else -> {
                        val lines = lyrics.lyrics.plain.orEmpty().lineSequence().filter { it.isNotBlank() }.take(3).toList()
                        Column {
                            lines.forEach { line -> LyricLine(line, emphasis = 0.85f) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedPreview(found: LyricsUiState.Found, progress: StateFlow<PlaybackProgress>, running: Boolean) {
    val current by rememberCurrentLyricLine(found.lyrics, progress, running)
    val lines = found.lyrics.lines
    AnimatedContent(
        targetState = current.coerceAtLeast(0),
        transitionSpec = {
            (fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 3 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically(tween(260)) { -it / 3 })
        },
        label = "lyricCard",
    ) { start ->
        Column {
            for (k in 0 until 3) {
                val line = lines.getOrNull(start + k) ?: break
                // Before the first line starts, nothing is "being sung" yet.
                val sung = k == 0 && current >= 0
                LyricLine(line.text.ifEmpty { "♪" }, emphasis = if (sung) 1f else 0.5f)
            }
        }
    }
}

@Composable
private fun LyricLine(text: String, emphasis: Float) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = Color.White.copy(alpha = emphasis),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun CardMessage(title: String, message: String?) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White)
        if (message != null) {
            Spacer(Modifier.height(4.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

// ---------------------------------------------------------------- Up next

/** The next two songs (in play order, so shuffle is respected). */
internal fun upcoming(state: PlaybackState, count: Int = 2): List<Pair<Int, Song>> {
    val order = state.playOrder
    val here = order.indexOf(state.currentIndex)
    if (here < 0) return emptyList()
    var next = order.drop(here + 1)
    if (next.size < count && state.repeatMode == RepeatMode.All) next = next + order.take(here)
    return next.take(count).mapNotNull { i -> state.queue.getOrNull(i)?.let { i to it } }
}

/** "Up next": the next two songs (tap one to play it) and a button to open the whole queue. */
@Composable
fun UpNextCard(state: PlaybackState, color: () -> Color, cover: () -> Color = color, onPlay: (Int) -> Unit, onOpenQueue: () -> Unit) {
    val haptics = rememberHaptics()
    val next = upcoming(state)
    PlayerCard(color = color, cover = cover, modifier = Modifier.animateContentSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp),
        ) {
            CardTitle(stringResource(R.string.player_up_next), Modifier.weight(1f))
            CardPill(stringResource(R.string.player_open_queue), AuraIcons.Queue, onOpenQueue)
        }
        if (next.isEmpty()) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
                CardMessage(stringResource(R.string.player_up_next_none), stringResource(R.string.player_up_next_empty_hint))
            }
        } else {
            next.forEach { (index, song) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyClickable(pressedScale = 0.97f) {
                            haptics.tap()
                            onPlay(index)
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    SongArtwork(
                        url = song.artworkUrl,
                        seed = song.id,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            song.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// ---------------------------------------------------------------- About the artist

/** "About the artist": photo, name, subscribers and a short Wikipedia summary. Hidden when nothing was found. */
@Composable
fun ArtistCard(about: ArtistAboutUiState, color: () -> Color, cover: () -> Color = color, onViewArtist: () -> Unit) {
    when (about) {
        ArtistAboutUiState.None -> Unit
        ArtistAboutUiState.Loading -> Box(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .shimmer(CardShape),
        )
        is ArtistAboutUiState.Found -> ArtistCardContent(about.about, color, cover, onViewArtist)
    }
}

@Composable
private fun ArtistCardContent(about: ArtistAbout, color: () -> Color, cover: () -> Color, onViewArtist: () -> Unit) {
    var expanded by rememberSaveable(about.name) { mutableStateOf(false) }
    val frosted = playerGlassOn()
    PlayerCard(color = color, cover = cover, modifier = Modifier.animateContentSize()) {
        if (about.photoUrl != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.6f)
                    .then(
                        if (frosted) {
                            Modifier
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        Brush.verticalGradient(0.6f to Color.Black, 1f to Color.Transparent),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                SongArtwork(
                    url = about.photoUrl,
                    seed = about.name,
                    shape = RectangleShape,
                    modifier = Modifier.fillMaxSize(),
                )
                // Blend the photo into the card's own cover tint (like the Lyrics and Up next cards):
                // a light wash all over, the tint under the title so it stays readable, and a soft
                // fade into the card at the bottom. (A black wash here made the card look solid black
                // and left the photo's dark noise right under the title.)
                // Glass: the card is see-through, so the photo fades OUT at the bottom instead of
                // into a solid colour (the wash under the title stays, for reading).
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val c = color()
                            drawRect(c, alpha = 0.28f)
                            drawRect(
                                Brush.verticalGradient(
                                    0f to c.copy(alpha = 0.92f),
                                    0.22f to c.copy(alpha = 0.7f),
                                    0.5f to c.copy(alpha = 0f),
                                    0.72f to c.copy(alpha = 0f),
                                    1f to if (frosted) c.copy(alpha = 0f) else c,
                                ),
                            )
                        },
                )
                CardTitle(stringResource(R.string.artist_card_title), Modifier.padding(16.dp))
            }
        } else {
            CardTitle(stringResource(R.string.artist_card_title), Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
            Text(about.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
            about.subscribers?.let { count ->
                Text(
                    stringResource(R.string.artist_card_subscribers, compactCount(count)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
            about.bio?.let { bio ->
                Spacer(Modifier.height(10.dp))
                Text(
                    bio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.artist_card_wikipedia),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArtistButton(stringResource(R.string.artist_card_view), onViewArtist)
                if (about.bio != null && about.bio.length > 180) {
                    ArtistButton(stringResource(if (expanded) R.string.artist_card_show_less else R.string.artist_card_show_more)) {
                        expanded = !expanded
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistButton(text: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .bouncyClickable(pressedScale = 0.92f) {
                haptics.tap()
                onClick()
            },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            modifier = Modifier
                .border(1.dp, Color.White.copy(alpha = 0.5f), PillShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** 1 234 567 → "1.2M", 45 600 → "45.6K". */
internal fun compactCount(n: Long): String {
    fun one(v: Double, unit: String): String {
        val text = if (v >= 100) "%.0f".format(Locale.US, v) else "%.1f".format(Locale.US, v).removeSuffix(".0")
        return text + unit
    }
    return when {
        n >= 1_000_000_000 -> one(n / 1e9, "B")
        n >= 1_000_000 -> one(n / 1e6, "M")
        n >= 1_000 -> one(n / 1e3, "K")
        else -> n.toString()
    }
}
