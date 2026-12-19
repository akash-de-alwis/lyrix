package com.aura.music.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.aura.music.R
import com.aura.music.domain.model.Song
import com.aura.music.player.PlaySource

/** An extra line in a song's menu that only makes sense on one screen ("Remove from this playlist"). */
data class MenuExtra(val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector, val onClick: () -> Unit)

/**
 * What can be done with songs from any screen. Provided once by the app frame.
 * A screen that knows what list it shows (an album, a playlist…) uses
 * [rememberSongActions] so playing from it also tells the player "Playing from …".
 */
@Stable
class SongActions(
    private val playFrom: (Song, PlaySource?) -> Unit,
    private val playAllFrom: (songs: List<Song>, startIndex: Int, shuffle: Boolean, from: PlaySource?) -> Unit,
    val playNext: (Song) -> Unit,
    val addToQueue: (Song) -> Unit,
    /** Opens the song's menu (⋮ / long-press). */
    val openMenu: (song: Song, extras: List<MenuExtra>) -> Unit,
    /** The list these actions play from (null = unknown). */
    val source: PlaySource? = null,
) {
    val play: (Song) -> Unit = { playFrom(it, source) }

    /** Plays a whole list from [startIndex] (or shuffled), replacing the queue. */
    val playAll: (songs: List<Song>, startIndex: Int, shuffle: Boolean) -> Unit = { songs, i, shuffle -> playAllFrom(songs, i, shuffle, source) }

    fun withSource(source: PlaySource?) = SongActions(playFrom, playAllFrom, playNext, addToQueue, openMenu, source)
}

/** The song actions, set to say "Playing from [from]" when they start a queue. */
@Composable
fun rememberSongActions(from: PlaySource?): SongActions {
    val base = LocalSongActions.current
    return remember(base, from) { base.withSource(from) }
}

/** Everything inside plays "from" [source] (used where song rows play on tap by themselves, e.g. Search). */
@Composable
fun ProvidePlaySource(source: PlaySource?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSongActions provides rememberSongActions(source), content = content)
}

/** Opens pages. Each tab keeps its own history of opened pages. */
@Stable
class AppNavigator(
    val artist: (name: String, id: String?) -> Unit,
    /** An album or an online playlist. [artworkUrl] is shown while the page loads. */
    val collection: (id: String, title: String, artworkUrl: String?) -> Unit,
    val playlist: (id: Long) -> Unit,
    val likedSongs: () -> Unit,
    val history: () -> Unit,
    val downloads: () -> Unit,
    val settings: () -> Unit,
    /** One group of settings ("playback", "sound", … see SettingsSection). */
    val settingsSection: (key: String) -> Unit,
    val about: () -> Unit,
    /** About > Open source licences. */
    val licenses: () -> Unit,
    /** The owner's profile page, Edit profile, and the first-run setup again. */
    val profile: () -> Unit,
    val editProfile: () -> Unit,
    val replaySetup: () -> Unit,
    /** A Home mix (Daily Mix / Because you listened to…). */
    val mix: (id: String) -> Unit,
    /** A Search "Browse all" category page (see BrowseCategories). */
    val genre: (id: String) -> Unit,
    /** Import from Spotify, and checking one imported playlist. */
    val importer: () -> Unit,
    val importReview: (jobId: Long) -> Unit,
    val back: () -> Unit,
)

val LocalSongActions = staticCompositionLocalOf<SongActions> { error("SongActions not provided") }
val LocalNavigator = staticCompositionLocalOf<AppNavigator> { error("AppNavigator not provided") }

/** Id of the song playing now (its title is shown in the accent colour in lists). */
val LocalCurrentSongId = compositionLocalOf<String?> { null }

/** Opens Android's share menu with the song's name and a YouTube Music link. */
fun shareSong(context: Context, song: Song) {
    val text = "${song.title} – ${song.artist}\n${songLink(song.id)}"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.player_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens Android's share menu with a name and a link (albums, artists). */
fun shareLink(context: Context, name: String, link: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$name\n$link")
    context.startActivity(Intent.createChooser(send, context.getString(R.string.player_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** YouTube Music's page for an album / online playlist. */
fun collectionLink(playlistId: String): String = "https://music.youtube.com/playlist?list=" + Uri.encode(playlistId)

/** YouTube Music's page for an artist (their channel, or a search when the channel isn't known). */
fun artistLink(name: String, channelId: String?): String =
    if (channelId != null) "https://music.youtube.com/channel/" + Uri.encode(channelId) else "https://music.youtube.com/search?q=" + Uri.encode(name)

fun songLink(videoId: String): String = "https://music.youtube.com/watch?v=" + Uri.encode(videoId)
