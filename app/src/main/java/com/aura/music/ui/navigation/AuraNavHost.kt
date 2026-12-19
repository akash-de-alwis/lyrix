package com.aura.music.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.aura.music.ui.theme.LocalReduceMotion
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.aura.music.ui.AppNavigator
import com.aura.music.ui.detail.ArtistScreen
import com.aura.music.ui.detail.CollectionScreen
import com.aura.music.ui.detail.HistoryScreen
import com.aura.music.ui.downloads.DownloadsScreen
import com.aura.music.ui.detail.LikedSongsScreen
import com.aura.music.ui.detail.PlaylistScreen
import com.aura.music.ui.home.HomeScreen
import com.aura.music.ui.home.MixScreen
import com.aura.music.ui.profile.ProfileScreen
import com.aura.music.ui.search.GenreScreen
import com.aura.music.ui.importer.ImportReviewScreen
import com.aura.music.ui.importer.ImportScreen
import com.aura.music.ui.library.LibraryScreen
import com.aura.music.ui.search.SearchScreen
import com.aura.music.ui.settings.AboutScreen
import com.aura.music.ui.settings.SettingsScreen

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Pages that open on top of a tab (an artist, an album…). Each tab has its own copy, named "<tab>/<page>". */
private object Pages {
    const val ARTIST = "artist?name={name}&id={id}"
    const val COLLECTION = "collection/{id}?title={title}&art={art}"
    const val PLAYLIST = "playlist/{id}"
    const val LIKED = "liked"
    const val HISTORY = "history"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val SETTINGS_SECTION = "settings/{section}"
    const val ABOUT = "about"
    const val LICENSES = "licenses"
    const val PROFILE = "profile"
    const val MIX = "mix/{id}"
    const val GENRE = "genre/{id}"
    const val IMPORT = "import"
    const val IMPORT_REVIEW = "import/{id}"

    fun artist(name: String, id: String?) = "artist?name=${Uri.encode(name)}&id=${Uri.encode(id.orEmpty())}"
    fun collection(id: String, title: String, art: String?) =
        "collection/${Uri.encode(id)}?title=${Uri.encode(title)}&art=${Uri.encode(art.orEmpty())}"
    fun playlist(id: Long) = "playlist/$id"
    fun mix(id: String) = "mix/${Uri.encode(id)}"
    fun genre(id: String) = "genre/${Uri.encode(id)}"
    fun importReview(id: Long) = "import/$id"
}

/** Which tab a screen belongs to (its tab's group of pages). */
private fun NavBackStackEntry.tab(): AuraTab? =
    destination.hierarchy.firstNotNullOfOrNull { AuraTab.fromGraphRoute(it.route) }

/**
 * Animations:
 *  - switching tabs: a plain 150 ms cross-fade (no sliding)
 *  - opening a page: it slides in from the right, the screen under it drifts
 *    slightly left and fades; going back reverses it
 */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() =
    initialState.tab() != targetState.tab()

private const val TabFadeMillis = 150

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(): EnterTransition =
    if (isTabSwitch()) {
        fadeIn(tween(TabFadeMillis))
    } else {
        slideInHorizontally(tween(380, easing = Emphasized)) { it } + fadeIn(tween(200))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(): ExitTransition =
    if (isTabSwitch()) {
        fadeOut(tween(TabFadeMillis))
    } else {
        slideOutHorizontally(tween(380, easing = Emphasized)) { -it / 5 } + fadeOut(tween(300))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnter(): EnterTransition =
    if (isTabSwitch()) enter() else slideInHorizontally(tween(380, easing = Emphasized)) { -it / 5 } + fadeIn(tween(300))

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExit(): ExitTransition =
    if (isTabSwitch()) exit() else slideOutHorizontally(tween(340, easing = Emphasized)) { it } + fadeOut(tween(260, delayMillis = 80))

@Composable
fun AuraNavHost(
    navController: NavHostController,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    // "Reduce animations": pages simply cross-fade quickly instead of sliding.
    val reduce = LocalReduceMotion.current
    NavHost(
        navController = navController,
        startDestination = AuraTab.Home.graphRoute,
        modifier = modifier,
        enterTransition = { if (reduce) fadeIn(tween(150)) else enter() },
        exitTransition = { if (reduce) fadeOut(tween(150)) else exit() },
        popEnterTransition = { if (reduce) fadeIn(tween(150)) else popEnter() },
        popExitTransition = { if (reduce) fadeOut(tween(150)) else popExit() },
    ) {
        // Each tab is its own little group: its main screen plus every page that can open on top of it.
        for (tab in AuraTab.entries) {
            navigation(route = tab.graphRoute, startDestination = tab.route) {
                composable(tab.route) {
                    when (tab) {
                        AuraTab.Home -> HomeScreen(contentPadding)
                        AuraTab.Search -> SearchScreen(contentPadding)
                        AuraTab.Library -> LibraryScreen(contentPadding)
                    }
                }
                pages(prefix = tab.route, contentPadding = contentPadding)
            }
        }
    }
}

private fun NavGraphBuilder.pages(prefix: String, contentPadding: PaddingValues) {
    composable(
        "$prefix/${Pages.ARTIST}",
        arguments = listOf(
            navArgument("name") { type = NavType.StringType; defaultValue = "" },
            navArgument("id") { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val args = entry.arguments
        ArtistScreen(
            name = args?.getString("name").orEmpty(),
            artistId = args?.getString("id")?.takeIf { it.isNotBlank() },
            contentPadding = contentPadding,
        )
    }
    composable(
        "$prefix/${Pages.COLLECTION}",
        arguments = listOf(
            navArgument("id") { type = NavType.StringType },
            navArgument("title") { type = NavType.StringType; defaultValue = "" },
            navArgument("art") { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val args = entry.arguments
        CollectionScreen(
            id = args?.getString("id").orEmpty(),
            title = args?.getString("title").orEmpty(),
            artworkUrl = args?.getString("art")?.takeIf { it.isNotBlank() },
            contentPadding = contentPadding,
        )
    }
    composable("$prefix/${Pages.PLAYLIST}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
        PlaylistScreen(id = entry.arguments?.getLong("id") ?: 0L, contentPadding = contentPadding)
    }
    composable("$prefix/${Pages.LIKED}") { LikedSongsScreen(contentPadding) }
    composable("$prefix/${Pages.HISTORY}") { HistoryScreen(contentPadding) }
    composable("$prefix/${Pages.DOWNLOADS}") { DownloadsScreen(contentPadding) }
    composable("$prefix/${Pages.SETTINGS}") { SettingsScreen(contentPadding) }
    composable("$prefix/${Pages.SETTINGS_SECTION}", arguments = listOf(navArgument("section") { type = NavType.StringType })) { entry ->
        SettingsScreen(contentPadding, sectionKey = entry.arguments?.getString("section"))
    }
    composable("$prefix/${Pages.ABOUT}") { AboutScreen(contentPadding) }
    composable("$prefix/${Pages.LICENSES}") { com.aura.music.ui.settings.LicensesScreen(contentPadding) }
    composable("$prefix/${Pages.PROFILE}") { ProfileScreen(contentPadding) }
    composable("$prefix/${Pages.MIX}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
        MixScreen(id = entry.arguments?.getString("id").orEmpty(), contentPadding = contentPadding)
    }
    composable("$prefix/${Pages.GENRE}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
        GenreScreen(id = entry.arguments?.getString("id").orEmpty(), contentPadding = contentPadding)
    }
    composable("$prefix/${Pages.IMPORT}") { ImportScreen(contentPadding) }
    composable("$prefix/${Pages.IMPORT_REVIEW}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
        ImportReviewScreen(jobId = entry.arguments?.getLong("id") ?: 0L, contentPadding = contentPadding)
    }
}

/**
 * The page-opening actions for screens. Pages open inside the tab that is showing now, except
 * Edit profile and the setup, which cover the whole app (see AuraRoot).
 */
fun NavHostController.appNavigator(editProfile: () -> Unit, replaySetup: () -> Unit): AppNavigator {
    fun open(page: String) {
        val tab = currentBackStack.value.currentTab()
        navigate("${tab.route}/$page")
    }
    return AppNavigator(
        artist = { name, id -> open(Pages.artist(name, id)) },
        collection = { id, title, art -> open(Pages.collection(id, title, art)) },
        playlist = { id -> open(Pages.playlist(id)) },
        likedSongs = { open(Pages.LIKED) },
        history = { open(Pages.HISTORY) },
        downloads = { open(Pages.DOWNLOADS) },
        settings = { open(Pages.SETTINGS) },
        settingsSection = { key -> open("settings/${Uri.encode(key)}") },
        about = { open(Pages.ABOUT) },
        licenses = { open(Pages.LICENSES) },
        profile = { open(Pages.PROFILE) },
        editProfile = editProfile,
        replaySetup = replaySetup,
        mix = { id -> open(Pages.mix(id)) },
        genre = { id -> open(Pages.genre(id)) },
        importer = { open(Pages.IMPORT) },
        importReview = { id -> open(Pages.importReview(id)) },
        back = { popBackStack() },
    )
}

/** The tab whose screens are showing now. */
fun List<NavBackStackEntry>.currentTab(): AuraTab =
    asReversed().firstNotNullOfOrNull { it.tab() } ?: AuraTab.Home

/**
 * Switches tabs the standard way: each tab keeps its own saved state (scroll
 * position, search text, opened pages), and Back from any tab returns to Home.
 */
fun NavHostController.navigateToTab(tab: AuraTab) {
    navigate(tab.graphRoute) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Tapping the tab you're already on: if a page is open on top of it, go back to the tab's
 * main screen; if the main screen is already showing, returns false (the caller scrolls it to the top).
 */
fun NavHostController.returnToTabRoot(tab: AuraTab): Boolean {
    if (currentBackStackEntry?.destination?.route == tab.route) return false
    return popBackStack(tab.route, inclusive = false)
}
