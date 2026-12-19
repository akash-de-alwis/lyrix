package com.aura.music.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraTheme
import androidx.compose.foundation.layout.Arrangement

/** Square artwork with a title and subtitle underneath. Used in Home rows. */
@Composable
fun MediaCard(
    seed: String,
    title: String,
    /** Null = title only (the compact "Recently played" tiles). */
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = AuraSizes.cardMedium,
    artLabel: String? = null,
    badge: String? = null,
    artworkUrl: String? = null,
    circle: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = if (circle) CircleShape else MaterialTheme.shapes.medium
    Column(
        modifier = modifier
            .width(size)
            .bouncyClickable(onLongClick = onLongClick, onClick = onClick),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box {
            if (artworkUrl != null) {
                SongArtwork(url = artworkUrl, seed = seed, shape = shape, modifier = Modifier.size(size))
            } else {
                PlaceholderArtwork(
                    seed = seed,
                    label = artLabel,
                    shape = shape,
                    initials = if (circle) initialOf(title) else null,
                    modifier = Modifier.size(size),
                )
            }
            if (badge != null) {
                ArtworkBadge(badge, Modifier.padding(AuraTheme.spacing.sm))
            }
        }
        Spacer(Modifier.height(AuraTheme.spacing.sm))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A titled, sideways-scrolling row of cards. Remembers its own scroll position. */
@Composable
fun <T> CardRowSection(
    title: String,
    items: List<T>,
    key: (T) -> String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    /** Where this row sits on its page (0 = top), so rows further down start their entrance a beat later. */
    appearOrder: Int = 0,
    /**
     * The page's shared entrance. Pass the page's own one on long pages (Home): rows that are
     * only built later, as you scroll to them, then simply appear (setting up an entrance for a
     * whole row of cards mid-scroll would cost a frame).
     */
    stagger: StaggerState? = null,
    card: @Composable (index: Int, item: T) -> Unit,
) {
    val spacing = AuraTheme.spacing
    @Suppress("NAME_SHADOWING") val stagger = stagger ?: rememberStagger()
    Column(modifier.padding(vertical = spacing.md)) {
        SectionHeader(title = title, subtitle = subtitle, modifier = Modifier.staggeredAppear(appearOrder, stagger))
        Spacer(Modifier.height(spacing.md))
        LazyRow(
            state = rememberLazyListState(),
            contentPadding = PaddingValues(horizontal = spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            items(items.size, key = { key(items[it]) }) { index ->
                Box(Modifier.staggeredAppear(appearOrder + 1 + index, stagger)) { card(index, items[index]) }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.padding(horizontal = AuraTheme.spacing.screen)) {
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = AuraTheme.colors.textSecondary)
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

/** One row in a vertical list: artwork on the left, two lines of text on the right. */
@Composable
fun MediaListRow(
    seed: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    circleArt: Boolean = false,
    icon: ImageVector = AuraIcons.MusicNote,
    initials: String? = null,
    artworkUrl: String? = null,
    highlighted: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    /** Shown just before the subtitle (the little "downloaded" mark). */
    subtitleLeading: (@Composable () -> Unit)? = null,
    /** Greyed out: can't be used right now (offline and not downloaded). Still tappable, to explain why. */
    dimmed: Boolean = false,
    artSize: Dp = AuraSizes.listArtwork,
    /** False = no picture at all (album pages, where every song has the same cover). */
    showArt: Boolean = true,
) {
    val spacing = AuraTheme.spacing
    val shape: Shape = if (circleArt) CircleShape else MaterialTheme.shapes.small
    val dim by animateFloatAsState(if (dimmed) 0.38f else 1f, tween(300), label = "rowDim")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = spacing.screen, vertical = spacing.sm)
            .graphicsLayer { alpha = dim },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!showArt) {
            // Text starts at the screen edge.
        } else if (leading != null) {
            leading()
        } else if (artworkUrl != null) {
            SongArtwork(
                url = artworkUrl,
                seed = seed,
                shape = shape,
                icon = icon,
                initials = initials,
                modifier = Modifier.size(artSize),
            )
        } else {
            PlaceholderArtwork(
                seed = seed,
                shape = shape,
                icon = icon,
                initials = initials,
                modifier = Modifier.size(artSize),
            )
        }
        if (showArt || leading != null) Spacer(Modifier.width(spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                // The song that is playing right now shows its title in the accent colour.
                color = if (highlighted) AuraTheme.colors.accentOnDark else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                subtitleLeading?.invoke()
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** Adds [count] shimmer list rows to a lazy list. */
fun LazyListScope.shimmerRows(count: Int, circleEvery: Int = 0) {
    items(count, key = { "shimmer-$it" }) { i ->
        ShimmerListRow(circle = circleEvery > 0 && i % circleEvery == circleEvery - 1)
    }
}

/** First letter of a name, for artist placeholder art. Works for Sinhala too. */
fun initialOf(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    // Take the first "character" as the user sees it (a Sinhala letter can be
    // several code points: consonant + vowel sign), using Android's text breaker.
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(trimmed)
    val end = it.next().takeIf { e -> e > 0 } ?: 1
    return trimmed.substring(0, end).uppercase()
}
