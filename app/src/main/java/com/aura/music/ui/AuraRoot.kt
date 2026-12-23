package com.aura.music.ui

import com.aura.music.ui.components.pageBackground

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.appGraph
import com.aura.music.ui.components.AuraNotices
import com.aura.music.ui.components.AuraSnackbarHost
import com.aura.music.ui.components.LocalNotices
import com.aura.music.ui.profile.EditProfilePage
import com.aura.music.ui.reel.ReelCreator
import com.aura.music.domain.model.Song
import com.aura.music.ui.profile.ProfileEditorViewModel
import com.aura.music.ui.profile.SetupFlow
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion

/** What fills the whole window. */
private enum class RootScreen { App, FirstSetup, ReplaySetup, EditProfile, Reel }

/**
 * The outermost layer: the app itself, or one of the two things that cover it completely: the
 * first-run setup (once, before Home; or again via Replay setup) and Edit profile.
 *
 * The app's own place (open pages, scroll positions, the player) is kept while it's covered and
 * comes back as it was. Only "Start listening" starts it afresh, on Home. The music isn't
 * touched: it plays in its own service.
 */
@Composable
fun AuraRoot(setupDone: Boolean, reduceMotion: Boolean) {
    var screen by rememberSaveable { mutableStateOf(if (setupDone) RootScreen.App else RootScreen.FirstSetup) }
    // A new number each time the setup or the editor opens, so it never starts from an old draft.
    var editing by rememberSaveable { mutableIntStateOf(0) }
    var appRound by rememberSaveable { mutableIntStateOf(0) }
    val kept = rememberSaveableStateHolder()
    val open = { target: RootScreen ->
        editing++
        screen = target
    }
    // The song a reel starts with ("Make a reel with this song"); kept across a restart.
    var reelSong by rememberSaveable(stateSaver = SongSaver) { mutableStateOf<Song?>(null) }
    val openReel = { song: Song? ->
        reelSong = song
        open(RootScreen.Reel)
    }

    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        Box(Modifier.fillMaxSize().pageBackground()) {
            Crossfade(screen, animationSpec = tween(if (reduceMotion) 150 else 260), label = "root") { shown ->
                if (shown == RootScreen.App) {
                    kept.SaveableStateProvider("app-$appRound") {
                        AuraApp(
                            onEditProfile = { open(RootScreen.EditProfile) },
                            onReplaySetup = { open(RootScreen.ReplaySetup) },
                            onMakeReel = openReel,
                        )
                    }
                } else if (shown == RootScreen.Reel) {
                    val round = rememberSaveable { editing }
                    ReelCreator(round, reelSong, onClose = { screen = RootScreen.App })
                } else {
                    val round = rememberSaveable { editing }
                    Editor(round) { editor ->
                        val close = {
                            editor.closing()
                            screen = RootScreen.App
                        }
                        if (shown == RootScreen.EditProfile) {
                            EditProfilePage(editor, onClose = close, onSaved = close)
                        } else {
                            SetupFlow(
                                editor,
                                canClose = shown == RootScreen.ReplaySetup,
                                onClose = close,
                                onFinished = {
                                    kept.removeState("app-$appRound")
                                    appRound++
                                    close()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Saves a [Song] as plain values (it isn't Parcelable). */
private val SongSaver = androidx.compose.runtime.saveable.Saver<Song?, List<Any?>>(
    save = { song -> song?.let { listOf(it.id, it.title, it.artist, it.durationMs, it.artworkUrl) } ?: emptyList() },
    restore = { v -> if (v.size < 5) null else Song(v[0] as String, v[1] as String, v[2] as String, v[3] as Long, v[4] as String?) },
)

/** Gives [content] its editor (the draft profile) and a place for its short messages. */
@Composable
private fun Editor(round: Int, content: @Composable (ProfileEditorViewModel) -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val editor = viewModel(key = "profile-editor-$round") { ProfileEditorViewModel(graph, createSavedStateHandle()) }
    val notices = remember { AuraNotices() }
    LaunchedEffect(editor) { editor.messages.collect { notices.show(context.getString(it)) } }
    CompositionLocalProvider(LocalNotices provides notices) {
        Box(Modifier.fillMaxSize()) {
            content(editor)
            // Above the fixed buttons.
            AuraSnackbarHost(notices, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 128.dp))
        }
    }
}
