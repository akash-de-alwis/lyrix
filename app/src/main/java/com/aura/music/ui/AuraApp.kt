package com.aura.music.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.aura.music.appGraph
import com.aura.music.ui.downloads.DownloadsUi
import com.aura.music.ui.downloads.LocalDownloads
import com.aura.music.ui.navigation.AuraTab
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.aura.music.ui.navigation.AuraBottomBar
import com.aura.music.ui.navigation.AuraNavHost
import com.aura.music.domain.primaryArtist
import com.aura.music.ui.menu.SongMenuHost
import com.aura.music.ui.menu.SongMenuState
import com.aura.music.ui.navigation.appNavigator
import com.aura.music.ui.navigation.currentTab
import com.aura.music.ui.navigation.navigateToTab
import com.aura.music.ui.navigation.returnToTabRoot
import com.aura.music.ui.player.NowPlayingViewModel
import com.aura.music.ui.player.PlaybackErrorBanner
import com.aura.music.ui.player.PlayerSheet
import com.aura.music.ui.player.rememberPlayerSheetState
import com.aura.music.ui.theme.AuraSizes
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.aura.music.R
import com.aura.music.domain.model.Song
import com.aura.music.ui.library.NewPlaylistPage
import com.aura.music.ui.components.AuraNotices
import com.aura.music.ui.components.SheetStop
import com.aura.music.ui.components.AuraSnackbarHost
import com.aura.music.ui.components.LocalNotices
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import com.aura.music.ui.theme.AuraTheme
import androidx.compose.ui.graphics.Color
import com.aura.music.ui.navigation.CreateSheet
import com.aura.music.ui.navigation.LocalTabReselect
import com.aura.music.ui.navigation.TabReselect
import kotlinx.coroutines.launch
import com.aura.music.ui.components.LocalGlassSource
import com.aura.music.ui.components.drawFrameBackground
import com.aura.music.ui.components.glassSource
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.components.rememberGlassBackdrop

/** The fade above the bottom bar starts this far above everything sitting on the bar. */
private val BottomFadeHeight: Dp = 24.dp

/**
 * Transparent at the top, the bar's colour at [height] (where the bar starts). Soft where it
 * begins (no visible edge) and already solid for the lower third, so pages don't show
 * through the gap between the mini-player card and the bar.
 */
private fun bottomFade(height: Float, bar: Color): Brush {
    val steps = 12
    val stops = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val u = (t / 0.65f).coerceAtMost(1f) // full strength from 65% of the way down
        val eased = u * u * (3f - 2f * u) // smooth start and finish
        t to bar.copy(alpha = eased)
    }
    return Brush.verticalGradient(*stops, startY = 0f, endY = height)
}

/**
 * The app's frame: the current tab fills the screen, and the bottom bar floats
 * over its lower edge. The player sheet sits on top of everything: a
 * mini-player just above the bottom bar that can grow into the full player.
 */
@Composable
fun AuraApp(onEditProfile: () -> Unit, onReplaySetup: () -> Unit, onMakeReel: (Song?) -> Unit = {}) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStack.collectAsStateWithLifecycle()
    val currentTab = backStack.currentTab()
    val editProfile by rememberUpdatedState(onEditProfile)
    val replaySetup by rememberUpdatedState(onReplaySetup)
    val navigator = remember(navController) { navController.appNavigator({ editProfile() }, { replaySetup() }) }
    val menuState = remember { SongMenuState() }

    val nowPlayingViewModel: NowPlayingViewModel = viewModel()
    val nowPlaying by nowPlayingViewModel.state.collectAsStateWithLifecycle()
    val playbackError by nowPlayingViewModel.error.collectAsStateWithLifecycle()
    val liked by nowPlayingViewModel.isCurrentLiked.collectAsStateWithLifecycle()
    val effects by nowPlayingViewModel.effects.collectAsStateWithLifecycle()
    val lyrics by nowPlayingViewModel.lyrics.collectAsStateWithLifecycle()
    val playSource by nowPlayingViewModel.source.collectAsStateWithLifecycle()
    val artistAbout by nowPlayingViewModel.artistAbout.collectAsStateWithLifecycle()
    val songActions = remember(nowPlayingViewModel) {
        SongActions(
            playFrom = nowPlayingViewModel::play,
            playAllFrom = nowPlayingViewModel::playAll,
            playNext = nowPlayingViewModel::playNext,
            addToQueue = nowPlayingViewModel::addToQueue,
            openMenu = menuState::open,
        )
    }
    // Downloads and the connection, shared with every screen (see DownloadsUi).
    val context = LocalContext.current
    val graph = context.appGraph
    val downloadMap = graph.downloads.byId.collectAsStateWithLifecycle()
    val online = graph.network.online.collectAsStateWithLifecycle()
    val onMobileData = graph.network.onMobileData.collectAsStateWithLifecycle()
    val appSettings = graph.settings.settings.collectAsStateWithLifecycle()
    val waitingForWifi = remember { derivedStateOf { appSettings.value?.downloadWifiOnly == true && onMobileData.value } }
    // Android 13+ asks before an app may show notifications (the download progress one).
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val downloadsUi = remember(graph) {
        val repo = graph.downloads
        DownloadsUi(
            map = downloadMap,
            onlineState = online,
            waitingForWifiState = waitingForWifi,
            download = { songs ->
                if (Build.VERSION.SDK_INT >= 33 && !askedNotifications &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    askedNotifications = true
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                repo.download(songs)
            },
            remove = { ids -> repo.remove(ids) },
            pause = { id -> repo.pause(id) },
            resume = { id -> repo.resume(id) },
            pauseAll = { repo.pauseAll() },
            resumeAll = { repo.resumeAll() },
        )
    }

    // Offline mode: with no internet, open straight into the Library (downloads and playlists).
    var checkedOfflineStart by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!checkedOfflineStart) {
            checkedOfflineStart = true
            if (!graph.network.isOnline()) navController.navigateToTab(AuraTab.Library)
        }
    }
    // Short messages at the bottom ("Added to queue", "Not downloaded…"), shown by AuraSnackbarHost.
    val notices = remember { AuraNotices() }
    // Short explanations, e.g. "Not downloaded…" when a song can't play offline.
    LaunchedEffect(nowPlayingViewModel) {
        nowPlayingViewModel.notices.collect { msg -> notices.show(context.getString(msg)) }
    }

    val sheet = rememberPlayerSheetState()
    val playerActions = remember(nowPlayingViewModel) {
        nowPlayingViewModel.playerActions().copy(
            addToPlaylist = { song -> menuState.addToPlaylist = song },
            openMenu = { song, extras -> menuState.openNowPlaying(song, extras) },
            goToArtist = { song ->
                sheet.close()
                navigator.artist(primaryArtist(song.artist), null)
            },
        )
    }

    val hasSong = nowPlaying.current != null
    // Keep showing the last song while the mini-player animates away.
    var shownSong by remember { mutableStateOf(nowPlaying.current) }
    nowPlaying.current?.let { shownSong = it }
    val appear by animateFloatAsState(
        targetValue = if (hasSong) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
        label = "miniAppear",
    )
    val sheetShown by remember { derivedStateOf { appear > 0f } }
    LaunchedEffect(hasSong) { if (!hasSong) sheet.snapTo(SheetStop.Hidden) }

    // Height of the mini-player + bottom bar, so screens can leave room for them.
    val density = LocalDensity.current
    var chromeHeight by remember { mutableStateOf(140.dp) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    // The page colour of the palette; the bottom bar uses it too (near-black in every palette). Read
    // while drawing, so a palette change only re-paints.
    val colors = AuraTheme.colors
    // "+ Create": its sheet, and the New playlist name box it can open.
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var newPlaylistOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tabReselect = remember { TabReselect() }

    val reduceMotion = appSettings.value?.reduceAnimations == true
    // Glass: the pages are what the bottom bar and the mini-player blur.
    val look = LocalGlass.current
    val pagesBackdrop = rememberGlassBackdrop()
    CompositionLocalProvider(
        LocalDownloads provides downloadsUi,
        LocalReduceMotion provides reduceMotion,
        LocalNotices provides notices,
        LocalGlassSource provides pagesBackdrop,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .drawBehind { drawFrameBackground(colors, look) },
        ) {
            val screenHeightPx = constraints.maxHeight.toFloat()
            val miniHeightPx = with(density) { (AuraSizes.miniPlayerHeight + AuraSizes.miniPlayerGap).toPx() }

            CompositionLocalProvider(
                LocalSongActions provides songActions,
                LocalNavigator provides navigator,
                LocalCurrentSongId provides nowPlaying.current?.id,
                LocalTabReselect provides tabReselect,
            ) {
                AuraNavHost(
                    navController = navController,
                    contentPadding = PaddingValues(bottom = chromeHeight),
                    // Hidden (but kept alive) while the full player covers it, so it isn't drawn for nothing.
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (sheet.fraction >= 1f) 0f else 1f }
                        .glassSource(pagesBackdrop),
                )
            }

            // Dim strip behind the phone's status bar so scrolled content stays readable.
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .drawBehind { drawRect(colors.background, alpha = 0.88f) },
            )

            // Bottom chrome: error card, room for the floating mini-player, and the tab bar.
            // It slides down out of the way as the player opens. Behind it: the bar's
            // near-black, and above the bar a soft fade so pages slide under it smoothly.
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { chromeHeight = with(density) { it.height.toDp() } }
                    .graphicsLayer { translationY = sheet.fraction * size.height }
                    .drawBehind {
                        // Glass: the bar and the mini-player float; the page shows all the way down.
                        if (look.isGlass) return@drawBehind
                        val barTop = size.height - bottomBarHeightPx
                        if (barTop > 0f) drawRect(bottomFade(barTop, colors.background), size = Size(size.width, barTop))
                        drawRect(colors.background, topLeft = Offset(0f, barTop), size = Size(size.width, size.height - barTop))
                    },
            ) {
                Spacer(Modifier.height(BottomFadeHeight))
                // Songs keep failing because YouTube changed something: a newer LYRIX usually fixes it.
                val extractorTrouble by com.aura.music.player.PlaybackErrors.extractorTrouble.collectAsStateWithLifecycle()
                AnimatedVisibility(
                    visible = extractorTrouble && !sheet.isOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    com.aura.music.ui.update.UpdateBanner(
                        icon = com.aura.music.ui.theme.AuraIcons.Update,
                        title = androidx.compose.ui.res.stringResource(R.string.update_trouble_banner),
                        body = androidx.compose.ui.res.stringResource(R.string.update_trouble_hint),
                        action = androidx.compose.ui.res.stringResource(R.string.update_trouble_action),
                        onAction = {
                            com.aura.music.player.PlaybackErrors.dismissTrouble()
                            graph.updates.checkNow()
                            graph.updates.requestSheet()
                        },
                        onDismiss = com.aura.music.player.PlaybackErrors::dismissTrouble,
                        modifier = Modifier.padding(horizontal = AuraTheme.spacing.sm, vertical = AuraTheme.spacing.xs),
                    )
                }
                AnimatedVisibility(
                    visible = playbackError != null && !sheet.isOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    // Keep showing the last error while the card animates away.
                    var shown by remember { mutableStateOf(playbackError) }
                    playbackError?.let { shown = it }
                    shown?.let {
                        PlaybackErrorBanner(
                            failure = it,
                            onRetry = nowPlayingViewModel::retry,
                            onDismiss = nowPlayingViewModel::dismissError,
                        )
                    }
                }
                // An empty slot for the mini-player card and the gap under it; the player sheet draws on top.
                AnimatedVisibility(visible = hasSong, enter = expandVertically(), exit = shrinkVertically()) {
                    Spacer(Modifier.fillMaxWidth().height(AuraSizes.miniPlayerHeight + AuraSizes.miniPlayerGap))
                }
                AuraBottomBar(
                    current = currentTab,
                    onSelect = { tab ->
                        when {
                            tab != currentTab -> navController.navigateToTab(tab)
                            // Already on it: close any page on top, or scroll its main screen to the top.
                            !navController.returnToTabRoot(tab) -> tabReselect.reselect(tab)
                        }
                    },
                    onCreate = { createOpen = true },
                    modifier = Modifier.onSizeChanged { bottomBarHeightPx = it.height },
                    offline = !online.value,
                )
            }

            val song = shownSong
            if (sheetShown && song != null) {
                PlayerSheet(
                    sheet = sheet,
                    song = song,
                    state = nowPlaying,
                    progress = nowPlayingViewModel.progress,
                    error = playbackError,
                    liked = liked,
                    effects = effects,
                    lyrics = lyrics,
                    source = playSource,
                    artistAbout = artistAbout,
                    onRetryLyrics = nowPlayingViewModel::retryLyrics,
                    actions = playerActions,
                    collapsedTop = { screenHeightPx - bottomBarHeightPx - miniHeightPx },
                    appear = { appear },
                    usePaletteColors = appSettings.value?.paletteInPlayer == true,
                )
            }

            // The message bar: just above the mini-player and tab bar; as the full player opens
            // (and they slide away) it glides down to just above the phone's navigation bar.
            AuraSnackbarHost(
                notices,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .offset {
                        val chrome = with(density) { (chromeHeight - BottomFadeHeight).roundToPx() }
                        val navBar = bottomBarHeightPx - with(density) { AuraSizes.bottomBarHeight.roundToPx() }
                        val above = (chrome - navBar.coerceAtLeast(0)).coerceAtLeast(0)
                        IntOffset(0, -(above * (1f - sheet.fraction)).toInt() - with(density) { 8.dp.roundToPx() })
                    },
            )

            // Song menus (⋮ / long-press), "Add to playlist" and "New playlist", above everything.
            SongMenuHost(
                state = menuState,
                onPlayNext = nowPlayingViewModel::playNext,
                onAddToQueue = nowPlayingViewModel::addToQueue,
                onStartRadio = nowPlayingViewModel::startRadio,
                onMakeReel = { song -> onMakeReel(song) },
                onGoToArtist = { name ->
                    sheet.close()
                    navigator.artist(name, null)
                },
            )

            if (createOpen) {
                CreateSheet(
                    onNewPlaylist = { newPlaylistOpen = true },
                    onImport = navigator.importer,
                    onCreateReel = { onMakeReel(null) },
                    onDismiss = { createOpen = false },
                )
            }
            if (newPlaylistOpen) {
                // The same full-screen page as Your Library's "+": create it, then open it.
                NewPlaylistPage(
                    onCreate = { name ->
                        newPlaylistOpen = false
                        scope.launch { navigator.playlist(graph.library.createPlaylist(name)) }
                    },
                    onDismiss = { newPlaylistOpen = false },
                )
            }

            // In-app updates: the update sheet (when asked for) and "What's new" after an update.
            com.aura.music.ui.update.UpdateHost()
        }
    }
}
