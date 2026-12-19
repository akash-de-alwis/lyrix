package com.aura.music.ui.player

import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.MenuExtra
import com.aura.music.ui.shareSong
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaybackFailure
import com.aura.music.player.PlaybackProgress
import com.aura.music.player.PlaybackState
import com.aura.music.player.RepeatMode
import com.aura.music.ui.components.MarqueeText
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.flow.StateFlow

/** Everything the player screens can ask the player to do. */
data class PlayerActions(
    val togglePlayPause: () -> Unit,
    val next: () -> Unit,
    val previous: () -> Unit,
    val swipeNext: () -> Unit,
    val swipePrevious: () -> Unit,
    val seekTo: (Long) -> Unit,
    val toggleShuffle: () -> Unit,
    val cycleRepeat: () -> Unit,
    val toggleLike: () -> Unit,
    val playQueueItem: (Int) -> Unit,
    val moveInQueue: (Int, Int) -> Unit,
    val removeFromQueue: (Int) -> Unit,
    val clearQueue: () -> Unit,
    val retry: () -> Unit,
    val dismissError: () -> Unit,
    /** Opens the "add to playlist" picker for this song. */
    val addToPlaylist: (Song) -> Unit = {},
    /** Closes the player and opens the artist's page. */
    val goToArtist: (Song) -> Unit = {},
    /** Plays this song with a queue of similar songs after it. */
    val startRadio: (Song) -> Unit = {},
    /** Opens the full-screen song menu for the playing song, with the player's extra lines. */
    val openMenu: (Song, List<MenuExtra>) -> Unit = { _, _ -> },
    /** Slowed + reverb controls. */
    val effects: SoundEffectsActions = SoundEffectsActions(),
    /** Looks the lyrics up again after an error. */
    val retryLyrics: () -> Unit = {},
)

// Fixed heights, so the sheet can work out exactly where the big artwork sits.
internal val HeaderHeight = 56.dp
internal val ArtworkTopGap = 18.dp
internal val ScreenSidePadding = 24.dp

/** How much of the first card peeks above the bottom edge, hinting that the page scrolls. */
internal val CardPeek = 36.dp

/**
 * The full-screen player, minus the artwork (the sheet draws that, because it
 * flies between here and the mini-player). An empty space of [artworkSize]
 * is left where it lands.
 *
 * The first screenful ([mainHeight]) holds everything needed to play: header, cover,
 * title, seek bar, buttons and the small icon row. Scrolling down shows the
 * Lyrics, Up next and About the artist cards.
 *
 * @param active true when fully open: text scrolling and the lyric preview run only then.
 */
@Composable
fun FullPlayerContent(
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    liked: Boolean,
    effects: EffectsUiState,
    lyrics: LyricsUiState,
    lyricsPanel: LyricsPanelState,
    source: PlaySource?,
    artistAbout: ArtistAboutUiState,
    colors: () -> PlayerShades,
    active: Boolean,
    visible: Boolean,
    scroll: ScrollState,
    mainHeight: Dp,
    artworkTopGap: Dp,
    artworkSize: Dp,
    actions: PlayerActions,
    onCollapse: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenEffects: () -> Unit,
    onToggleEffect: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = state.current ?: return
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val share = {
        haptics.tap()
        shareSong(context, song)
    }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scroll),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(mainHeight)
                .statusBarsPadding()
                .padding(horizontal = ScreenSidePadding),
        ) {
            PlayerHeader(
                state = state,
                song = song,
                source = source,
                actions = actions,
                onCollapse = onCollapse,
                onOpenQueue = onOpenQueue,
                onOpenLyrics = lyricsPanel::open,
                onOpenSleepTimer = onOpenSleepTimer,
                onOpenEqualizer = onOpenEqualizer,
            )
            Spacer(Modifier.height(artworkTopGap))
            Spacer(Modifier.height(artworkSize)) // the artwork is drawn here by the sheet
            Spacer(Modifier.weight(1f))

            // Title, seek bar and buttons: exactly the same in Classic and Glass (Phase 12B). In Glass
            // only the small floating buttons in the icon row get their own little glass shapes.
            val cover = { colors().cover }
            // Title + artist, with the heart on the right.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = song,
                    contentKey = { it.id },
                    transitionSpec = {
                        (fadeIn(tween(280, delayMillis = 60)) + slideInVertically(tween(280)) { it / 4 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 4 })
                    },
                    label = "fullTitle",
                    modifier = Modifier.weight(1f),
                ) { shown ->
                    Column {
                        MarqueeText(
                            text = shown.title,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            animate = active,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        MarqueeText(
                            text = shown.artist,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.7f),
                            animate = active,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                LikeButton(liked = liked, onToggle = actions.toggleLike, accent = { colors().accent })
            }

            Spacer(Modifier.height(12.dp))
            LiveSeekBar(progress = progress, durationMs = state.durationMs, running = visible, onSeek = actions.seekTo)
            Spacer(Modifier.height(4.dp))
            PlayerControls(state = state, actions = actions, accent = { colors().accent })
            Spacer(Modifier.height(6.dp))
            // Small icon row: slowed + reverb on the left; lyrics, queue and share on the right.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                EffectToggle(
                    effects = effects,
                    accent = { colors().accent },
                    onToggle = onToggleEffect,
                    onOpenSettings = onOpenEffects,
                    frost = if (playerGlassOn()) cover else null,
                )
                Spacer(Modifier.weight(1f))
                val noLyrics = lyrics is LyricsUiState.NotFound
                GlassCircle(cover) {
                    RoundIconButton(
                        AuraIcons.Lyrics,
                        stringResource(R.string.lyrics_open),
                        size = 48.dp,
                        iconSize = AuraIconSize.Medium,
                        tint = Color.White.copy(alpha = if (noLyrics) 0.45f else 0.9f),
                    ) {
                        haptics.tap()
                        lyricsPanel.open()
                    }
                }
                GlassCircle(cover) {
                    RoundIconButton(AuraIcons.Queue, stringResource(R.string.player_queue), size = 48.dp, iconSize = AuraIconSize.Medium, tint = Color.White.copy(alpha = 0.9f)) {
                        haptics.tap()
                        onOpenQueue()
                    }
                }
                GlassCircle(cover) {
                    RoundIconButton(AuraIcons.Share, stringResource(R.string.player_share), size = 48.dp, iconSize = AuraIconSize.Small, tint = Color.White.copy(alpha = 0.9f), onClick = share)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Below the first screenful: cards tinted with the cover's colours.
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            LyricsCard(
                lyrics = lyrics,
                progress = progress,
                running = active && !lyricsPanel.isOpen,
                color = { colors().lyricsCard },
                cover = { colors().cover },
                onOpen = lyricsPanel::open,
                onRetry = actions.retryLyrics,
            )
            UpNextCard(
                state = state,
                color = { colors().card },
                cover = { colors().cover },
                onPlay = actions.playQueueItem,
                onOpenQueue = onOpenQueue,
            )
            ArtistCard(
                about = artistAbout,
                color = { colors().card },
                cover = { colors().cover },
                onViewArtist = { actions.goToArtist(song) },
            )
        }
    }
}

/** Only this small part redraws when the player reports a new position. */
@Composable
internal fun LiveSeekBar(progress: StateFlow<PlaybackProgress>, durationMs: Long, running: Boolean, onSeek: (Long) -> Unit) {
    val latest by progress.collectAsStateWithLifecycle()
    SeekBar(progress = latest, durationMs = durationMs, running = running, onSeek = onSeek)
}

/** The two header lines: "PLAYING FROM PLAYLIST" over the playlist's name. */
@Composable
private fun sourceLines(source: PlaySource?): Pair<String, String>? {
    source ?: return null
    val kind = stringResource(
        when (source.kind) {
            SourceKind.Playlist -> R.string.player_playing_from_playlist
            SourceKind.Album -> R.string.player_playing_from_album
            SourceKind.Artist -> R.string.player_playing_from_artist
            SourceKind.LikedSongs, SourceKind.RecentlyPlayed, SourceKind.Downloads -> R.string.player_playing_from_library
            SourceKind.Mix -> R.string.player_playing_from_mix
            SourceKind.Search -> R.string.player_playing_from_search
            SourceKind.Radio -> R.string.player_playing_from_radio
            SourceKind.Home -> R.string.player_playing_from_home
            SourceKind.Category -> R.string.player_playing_from_category
        },
    )
    val name = when (source.kind) {
        SourceKind.Search -> stringResource(R.string.player_search_source, source.name)
        SourceKind.Radio -> stringResource(R.string.player_radio_source, source.name)
        else -> source.name
    }
    return kind to name
}

@Composable
private fun PlayerHeader(
    state: PlaybackState,
    song: Song,
    source: PlaySource?,
    actions: PlayerActions,
    onCollapse: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
) {
    val haptics = rememberHaptics()
    val position = state.playOrder.indexOf(state.currentIndex) + 1
    val lines = sourceLines(source)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(HeaderHeight),
    ) {
        RoundIconButton(AuraIcons.ChevronDown, stringResource(R.string.player_collapse), size = 48.dp, iconSize = AuraIconSize.Large) {
            haptics.tap()
            onCollapse()
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        ) {
            Text(
                (lines?.first ?: stringResource(R.string.player_now_playing)).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
                letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val second = lines?.second
                    ?: if (position > 0 && state.queue.size > 1) stringResource(R.string.player_position, position, state.queue.size) else null
                if (second != null) {
                    Text(
                        second,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 4.dp),
                    )
                }
                // Moon + countdown while a sleep timer is set.
                SleepTimerChip(onClick = onOpenSleepTimer, modifier = Modifier.padding(horizontal = 2.dp))
            }
        }
        // ⋮ opens the full-screen song menu (shared with every list), plus the player's own lines.
        val extras = listOf(
            MenuExtra(R.string.player_queue, AuraIcons.Queue, onOpenQueue),
            MenuExtra(R.string.lyrics_title, AuraIcons.Lyrics, onOpenLyrics),
            MenuExtra(R.string.sleep_title, AuraIcons.Moon, onOpenSleepTimer),
            MenuExtra(R.string.eq_title, AuraIcons.Tune, onOpenEqualizer),
        )
        RoundIconButton(AuraIcons.MoreVert, stringResource(R.string.player_more), size = 48.dp, iconSize = AuraIconSize.Medium) {
            haptics.tap()
            actions.openMenu(song, extras)
        }
    }
}

/** Shuffle, previous, play/pause, next, repeat. [compact]: the smaller row at the bottom of the queue. */
@Composable
internal fun PlayerControls(
    state: PlaybackState,
    actions: PlayerActions,
    compact: Boolean = false,
    /** The cover's accent colour (shuffle / repeat light up in it). */
    accent: () -> Color = AuraTheme.colors.let { { it.accentOnDark } },
) {
    val haptics = rememberHaptics()
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        ToggleButton(
            icon = AuraIcons.Shuffle,
            description = stringResource(if (state.shuffleEnabled) R.string.player_shuffle_off else R.string.player_shuffle_on),
            active = state.shuffleEnabled,
            accent = accent,
        ) {
            haptics.toggle(on = !state.shuffleEnabled)
            actions.toggleShuffle()
        }
        RoundIconButton(AuraIcons.SkipPrevious, stringResource(R.string.player_previous), size = if (compact) 48.dp else 60.dp, iconSize = if (compact) AuraIconSize.Large else AuraIconSize.XLarge) {
            haptics.tap()
            actions.previous()
        }
        PlayPauseButton(
            isPlaying = state.isPlaying,
            isLoading = state.isLoading,
            onClick = actions.togglePlayPause,
            size = if (compact) 60.dp else 72.dp,
            filled = true,
        )
        RoundIconButton(
            AuraIcons.SkipNext,
            stringResource(R.string.player_next),
            size = if (compact) 48.dp else 60.dp,
            iconSize = if (compact) AuraIconSize.Large else AuraIconSize.XLarge,
            enabled = state.nextSong != null,
        ) {
            haptics.tap()
            actions.next()
        }
        val repeatDescription = stringResource(
            when (state.repeatMode) {
                RepeatMode.Off -> R.string.player_repeat_off
                RepeatMode.All -> R.string.player_repeat_all
                RepeatMode.One -> R.string.player_repeat_one
            },
        )
        ToggleButton(
            icon = if (state.repeatMode == RepeatMode.One) AuraIcons.RepeatOne else AuraIcons.Repeat,
            description = repeatDescription,
            active = state.repeatMode != RepeatMode.Off,
            accent = accent,
            badge = state.repeatMode == RepeatMode.One,
        ) {
            haptics.toggle(on = state.repeatMode != RepeatMode.One)
            actions.cycleRepeat()
        }
    }
}

/** An icon button with the springy press. */
@Composable
internal fun RoundIconButton(
    icon: ImageVector,
    description: String,
    size: Dp,
    iconSize: Dp,
    enabled: Boolean = true,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.38f, label = "buttonEnabled")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .graphicsLayer { this.alpha = alpha }
            .bouncyClickable(pressedScale = 0.82f, enabled = enabled, onClick = onClick),
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/**
 * Shuffle / repeat: lights up in a light shade of the cover's [accent] with a small dot
 * underneath when on. [badge] adds the tiny "1" for repeat-one.
 */
@Composable
private fun ToggleButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    accent: () -> Color,
    badge: Boolean = false,
    onClick: () -> Unit,
) {
    val on by animateFloatAsState(if (active) 1f else 0f, label = "toggleOn")
    val badgeShown by animateFloatAsState(
        if (badge) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "repeatOneBadge",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .bouncyClickable(pressedScale = 0.8f, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        // The tint is read while drawing, so the cover colour can fade without rebuilding the row.
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .size(AuraIconSize.Medium)
                // Own layer first, so the colour below only paints over the icon's shape.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val lit = lerp(accent(), Color.White, 0.3f)
                    drawRect(lerp(Color.White.copy(alpha = 0.85f), lit, on), blendMode = BlendMode.SrcIn)
                },
        )
        // Repeat-one: a small round "1" badge on the arrows' top-right corner.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 10.dp, y = (-9).dp)
                .size(13.dp)
                .graphicsLayer {
                    scaleX = badgeShown
                    scaleY = badgeShown
                    alpha = badgeShown.coerceIn(0f, 1f)
                }
                .drawBehind { drawCircle(lerp(accent(), Color.White, 0.3f)) },
        ) {
            Text("1", color = AuraTones.Ink, fontSize = 8.sp, fontWeight = FontWeight.Bold, lineHeight = 8.sp)
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
                .size(4.dp)
                .graphicsLayer {
                    scaleX = on
                    scaleY = on
                    alpha = on
                }
                .drawBehind { drawCircle(lerp(accent(), Color.White, 0.3f)) },
        )
    }
}

/**
 * Glass: a small frosted circle (40 dp) behind a 48 dp player button, so it reads as a floating
 * glass control. Classic: the button alone, in exactly the same place.
 */
@Composable
private fun GlassCircle(cover: () -> Color, button: @Composable () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        if (playerGlassOn()) Box(Modifier.size(40.dp).playerFrost(CircleShape, cover))
        button()
    }
}
