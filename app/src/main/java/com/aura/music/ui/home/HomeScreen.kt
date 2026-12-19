package com.aura.music.ui.home

import com.aura.music.ui.components.auraSurface

import com.aura.music.ui.navigation.OnTabReselected
import com.aura.music.ui.navigation.AuraTab
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.player.PlaySource
import com.aura.music.player.SourceKind
import com.aura.music.ui.rememberSongActions
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.aura.music.ui.profile.ProfileButton
import com.aura.music.ui.profile.rememberProfile
import com.aura.music.ui.components.AuraTextAction
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.HomeSection
import com.aura.music.domain.SectionState
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Song
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.LocalSongActions
import com.aura.music.ui.components.rememberHaptics
import androidx.compose.material3.IconButton
import com.aura.music.ui.components.CardRowSection
import com.aura.music.ui.components.StaggerState
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.SectionHeader
import com.aura.music.ui.components.ShimmerBox
import com.aura.music.ui.components.ShimmerCardRow
import com.aura.music.ui.components.SongCard
import com.aura.music.ui.components.errorTitle
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.AuraColors
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.util.DayPart
import java.time.LocalTime
import com.aura.music.ui.components.AuraLogoLoader
import com.aura.music.ui.components.HoldStartupWhile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(contentPadding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val viewModel: HomeViewModel = viewModel { HomeViewModel(graph.library, graph.home, graph.smartMixes) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // At a cold start the logo stays (briefly) until Home has something to show.
    HoldStartupWhile(state.firstLoad)
    // Kept outside the animation so the scroll position survives tab switches.
    val listState = rememberLazyListState()
    // Tapping Home again while it shows: glide back to the top.
    OnTabReselected(AuraTab.Home) { listState.animateScrollToItem(0) }
    val pullState = rememberPullToRefreshState()

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::refresh,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = state.isRefreshing,
                containerColor = AuraTheme.colors.surfaceHigh,
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
            )
        },
    ) {
        val mode = when {
            state.firstLoad -> 0
            state.fullError != null -> 1
            state.isEmpty -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
            label = "homeState",
            modifier = Modifier.fillMaxSize(),
        ) { current ->
            when (current) {
                0 -> HomeLoading(contentPadding)
                // Scrollable so pull-to-refresh also works on these pages.
                1 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
                    Greeting()
                    ErrorState(kind = state.fullError, onRetry = viewModel::retry, modifier = Modifier.padding(top = 40.dp))
                }
                2 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
                    Greeting()
                    EmptyState(
                        icon = AuraIcons.MusicNote,
                        title = stringResource(R.string.home_empty_title),
                        message = stringResource(R.string.home_empty_message),
                    )
                }
                else -> HomeContent(state, listState, contentPadding, onRetry = viewModel::retry)
            }
        }
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onRetry: () -> Unit,
) {
    val actions = LocalSongActions.current
    val stagger = rememberStagger()
    val updates = LocalContext.current.appGraph.updates
    val mustUpdate by updates.mustUpdate.collectAsStateWithLifecycle()
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") { Greeting(Modifier.auraGlow(AuraTheme.colors)) }
        // This version is older than the newest one's minimum: a lasting (not blocking) request to update.
        if (mustUpdate) item(key = "must-update") {
            com.aura.music.ui.update.UpdateBanner(
                icon = com.aura.music.ui.theme.AuraIcons.Update,
                title = stringResource(R.string.update_must_banner),
                body = null,
                action = stringResource(R.string.update_must_banner_action),
                onAction = updates::requestSheet,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }

        if (state.recentlyPlayed.isNotEmpty()) {
            item(key = "recent") {
                val title = stringResource(R.string.home_recently_played)
                SongRowSection(
                    title = title,
                    songs = state.recentlyPlayed,
                    cardSize = AuraSizes.cardCompact,
                    compact = true,
                    onPlay = { index -> actions.withSource(PlaySource(SourceKind.RecentlyPlayed, title)).playAll(state.recentlyPlayed, index, false) },
                    appearOrder = 0,
                    stagger = stagger,
                )
            }
        }
        madeForYou(state.mixes, onRetry, stagger)
        // The "Because you listened to…" rows sit between the YouTube rows.
        val because = state.mixes.because
        HomeSection.entries.forEachIndexed { index, section ->
            because.getOrNull(index)?.let { mix ->
                item(key = mix.id) {
                    val title = mixTitle(mix)
                    SongRowSection(
                        title = title,
                        subtitle = mix.seedArtist.ifBlank { null },
                        songs = mix.songs,
                        onPlay = { i -> actions.withSource(PlaySource(SourceKind.Mix, title)).playAll(mix.songs, i, false) },
                        appearOrder = 2 + index * 2,
                        stagger = stagger,
                    )
                }
            }
            item(key = section.name) {
                FeedSection(
                    section = section,
                    state = state.sections[section] ?: SectionState(),
                    onPlay = { songs, i, title -> actions.withSource(PlaySource(SourceKind.Home, title)).playAll(songs, i, false) },
                    onRetry = onRetry,
                    appearOrder = 3 + index * 2,
                    stagger = stagger,
                )
            }
        }
    }
}

/**
 * "Made for you": the Daily Mixes. Until there's enough listening, a short note says
 * they're coming; while the first ones are being made, a loading row; if that failed, why.
 */
private fun LazyListScope.madeForYou(mixes: MixesUiState, onRetry: () -> Unit, stagger: StaggerState) {
    val daily = mixes.daily
    when {
        daily.isNotEmpty() -> item(key = "made-for-you") {
            val navigator = LocalNavigator.current
            CardRowSection(
                title = stringResource(R.string.home_made_for_you),
                subtitle = stringResource(R.string.home_made_for_you_tag),
                items = daily,
                key = { it.id },
                appearOrder = 1,
                stagger = stagger,
            ) { _, mix -> MixCard(mix, onClick = { navigator.mix(mix.id) }) }
        }
        !mixes.hasEnoughListening -> item(key = "mix-hint") { MixHintCard() }
        mixes.status.isBuilding -> item(key = "mix-loading") {
            // The first mixes take a while to build: the logo works over the shimmer after a second.
            Box(contentAlignment = Alignment.Center) {
                ShimmerCardRow()
                AuraLogoLoader(working = true, size = 40.dp)
            }
        }
        mixes.status.error != null -> item(key = "mix-error") {
            SectionError(stringResource(R.string.home_made_for_you), mixes.status.error, onRetry)
        }
    }
}

/** One YouTube row: the songs if we have any, otherwise its loading shimmer or what went wrong. */
@Composable
private fun FeedSection(
    section: HomeSection,
    state: SectionState,
    onPlay: (songs: List<Song>, index: Int, rowTitle: String) -> Unit,
    onRetry: () -> Unit,
    appearOrder: Int = 0,
    stagger: StaggerState? = null,
) {
    val title = stringResource(
        when (section) {
            HomeSection.Trending -> R.string.home_trending
            HomeSection.NewSinhala -> R.string.home_new_sinhala
            HomeSection.NewReleases -> R.string.home_new_releases
        },
    )
    val subtitle = when (section) {
        HomeSection.NewSinhala -> stringResource(R.string.home_new_sinhala_tag)
        HomeSection.Trending -> stringResource(R.string.home_trending_tag)
        HomeSection.NewReleases -> stringResource(R.string.home_new_releases_tag)
    }
    when {
        state.songs.isNotEmpty() -> SongRowSection(
            title = title,
            subtitle = subtitle,
            songs = state.songs,
            ranked = section == HomeSection.Trending,
            onPlay = { index -> onPlay(state.songs, index, title) },
            appearOrder = appearOrder,
            stagger = stagger,
        )
        state.isLoading -> ShimmerCardRow()
        state.error != null -> SectionError(title, state.error, onRetry)
        else -> Unit // nothing found and no error: leave the row out
    }
}

@Composable
private fun SongRowSection(
    title: String,
    songs: List<Song>,
    onPlay: (Int) -> Unit,
    subtitle: String? = null,
    cardSize: androidx.compose.ui.unit.Dp = AuraSizes.cardMedium,
    ranked: Boolean = false,
    /** Small title-only tiles, like the top row of the reference layout. */
    compact: Boolean = false,
    appearOrder: Int = 0,
    stagger: StaggerState? = null,
) {
    CardRowSection(title = title, subtitle = subtitle, items = songs, key = { it.id }, appearOrder = appearOrder, stagger = stagger) { index, song ->
        SongCard(
            song = song,
            size = cardSize,
            badge = if (ranked) "#${index + 1}" else null,
            showArtist = !compact,
            onClick = { onPlay(index) },
        )
    }
}

/** A row that couldn't load: its title, the reason in plain words, and Try again. */
@Composable
private fun SectionError(title: String, kind: ErrorKind, onRetry: () -> Unit) {
    val spacing = AuraTheme.spacing
    Column(Modifier.padding(vertical = spacing.md)) {
        SectionHeader(title)
        Spacer(Modifier.height(spacing.sm))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(horizontal = spacing.screen)
                .fillMaxWidth()
                .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceRaised)
                .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(
                if (kind == ErrorKind.NoInternet) AuraIcons.CloudOff else AuraIcons.Warning,
                contentDescription = null,
                tint = AuraTheme.colors.textSecondary,
                modifier = Modifier.size(AuraIconSize.Small),
            )
            Spacer(Modifier.width(12.dp))
            Text(errorTitle(kind), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            AuraTextAction(text = stringResource(R.string.action_try_again), onClick = onRetry)
        }
    }
}

/** "Good morning", "Good evening"… for the time of day right now. */
@Composable
internal fun greetingText(): String {
    val dayPart = remember { DayPart.fromHour(LocalTime.now().hour) }
    return stringResource(
        when (dayPart) {
            DayPart.Morning -> R.string.greeting_morning
            DayPart.Afternoon -> R.string.greeting_afternoon
            DayPart.Evening -> R.string.greeting_evening
            DayPart.Night -> R.string.greeting_night
        },
    )
}

@Composable
private fun Greeting(modifier: Modifier = Modifier) {
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = AuraTheme.spacing.screen - 8.dp, end = 4.dp) // the avatar's touch area is 8 dp bigger all round
            .padding(top = AuraTheme.spacing.lg, bottom = AuraTheme.spacing.sm),
    ) {
        ProfileButton()
        Spacer(Modifier.width(4.dp))
        // One line: shrinks a little to fit the name, then ends in "…".
        val nickname = rememberProfile().nickname
        BasicText(
            text = if (nickname.isEmpty()) greetingText() else stringResource(R.string.greeting_with_name, greetingText(), nickname),
            style = MaterialTheme.typography.headlineMedium.copy(color = Color.White),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 26.sp, stepSize = 1.sp),
            modifier = Modifier.weight(1f),
        )
        // Shortcut to the full Recently played page, next to Settings (as in the reference layout).
        IconButton(onClick = {
            haptics.tap()
            navigator.history()
        }) {
            Icon(AuraIcons.History, contentDescription = stringResource(R.string.home_recently_played), modifier = Modifier.size(AuraIconSize.Medium))
        }
        IconButton(onClick = {
            haptics.tap()
            navigator.settings()
        }) {
            Icon(AuraIcons.Settings, contentDescription = stringResource(R.string.settings_title), modifier = Modifier.size(AuraIconSize.Medium))
        }
    }
}

/** A soft, faint glow at the top of Home, in the palette's glow colour (plain white for LYRIX). Spills down behind the first row. */
private fun Modifier.auraGlow(colors: AuraColors): Modifier = drawBehind {
    val height = size.width * 1.1f
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(colors.homeGlow, Color.Transparent),
            center = Offset(size.width * 0.15f, 0f),
            radius = size.width,
        ),
        size = Size(size.width, height),
    )
}

@Composable
private fun HomeLoading(contentPadding: PaddingValues) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(bottom = contentPadding.calculateBottomPadding()),
    ) {
        Spacer(Modifier.statusBarsPadding().height(AuraTheme.spacing.lg))
        ShimmerBox(
            Modifier
                .padding(horizontal = AuraTheme.spacing.screen)
                .width(200.dp)
                .height(30.dp),
        )
        Spacer(Modifier.height(AuraTheme.spacing.md))
        ShimmerCardRow(AuraSizes.cardCompact)
        ShimmerCardRow()
        ShimmerCardRow()
    }
}
