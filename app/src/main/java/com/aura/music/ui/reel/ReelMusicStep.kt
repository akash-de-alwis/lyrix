package com.aura.music.ui.reel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Playlist
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.Song
import com.aura.music.domain.reel.ReelTiming
import com.aura.music.domain.reel.formatReelTime
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.ChipRow
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.player.EffectSlider
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlin.math.roundToLong

/** Where the song list comes from when nothing is typed. */
private enum class SongSource(val label: Int) {
    NowPlaying(R.string.reel_music_now_playing),
    Liked(R.string.reel_music_liked),
    Recent(R.string.reel_music_recent),
    Playlists(R.string.reel_music_playlists),
    Downloaded(R.string.reel_music_downloaded),
}

// ───────────────────────────────────────────────────────────── 2. Pick music

@Composable
internal fun MusicStep(vm: ReelViewModel) {
    val songState by vm.song.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (songState is SongState.Empty || choosing) {
        SongChooser(
            onChosen = {
                choosing = false
                vm.chooseSong(it)
            },
            onCancel = if (songState !is SongState.Empty) ({ choosing = false }) else null,
        )
    } else {
        ClipChooser(vm, songState, onChange = { choosing = true })
    }
}

/** Search + the owner's own lists. Tapping a song chooses it. */
@Composable
private fun SongChooser(onChosen: (Song) -> Unit, onCancel: (() -> Unit)?) {
    val graph = LocalContext.current.appGraph
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf(SongSource.NowPlaying) }
    var openPlaylist by remember { mutableStateOf<Playlist?>(null) }
    val nowPlaying by graph.player.state.collectAsStateWithLifecycle()
    val playingSong = nowPlaying.current
    // Start on "Now playing" only when something is playing; otherwise Liked songs.
    LaunchedEffect(Unit) { if (playingSong == null && source == SongSource.NowPlaying) source = SongSource.Liked }

    ReelStepPage(
        title = stringResource(R.string.reel_music_title),
        text = stringResource(R.string.reel_music_text),
        button = null,
        onButton = {},
        scroll = false,
    ) {
        AuraTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.reel_music_search),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth(),
        )
        if (onCancel != null) {
            AuraTextAction(stringResource(R.string.reel_music_keep), onClick = onCancel, modifier = Modifier.padding(horizontal = 12.dp))
        }
        Spacer(Modifier.height(8.dp))
        if (query.isNotBlank()) {
            SearchList(query.trim(), onChosen)
        } else {
            val options = SongSource.entries.filter { it != SongSource.NowPlaying || playingSong != null }
            ChipRow(
                options = options,
                selected = source,
                label = { stringResource(it.label) },
                onSelect = {
                    source = it
                    openPlaylist = null
                },
            )
            Spacer(Modifier.height(8.dp))
            val songs: List<Song>? = when (source) {
                SongSource.NowPlaying -> listOfNotNull(playingSong)
                SongSource.Liked -> remember { graph.library.likedSongs() }.collectAsState(null).value
                SongSource.Recent -> remember { graph.library.history(50) }.collectAsState(null).value?.map { it.song }
                SongSource.Downloaded -> graph.downloads.all.collectAsStateWithLifecycle().value?.filter { it.isDone }?.map { it.song }
                SongSource.Playlists -> {
                    val pl = openPlaylist
                    if (pl == null) null else remember(pl.id) { graph.library.playlistSongs(pl.id) }.collectAsState(null).value
                }
            }
            if (source == SongSource.Playlists && openPlaylist == null) {
                val playlists by remember { graph.library.playlists() }.collectAsState(null)
                PlaylistList(playlists, onOpen = { openPlaylist = it })
            } else {
                if (source == SongSource.Playlists) {
                    AuraTextAction(
                        openPlaylist?.name.orEmpty(),
                        onClick = { openPlaylist = null },
                        icon = AuraIcons.ArrowBack,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                SongList(songs, emptyText = stringResource(R.string.reel_music_empty), onChosen = onChosen)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SearchList(query: String, onChosen: (Song) -> Unit) {
    val graph = LocalContext.current.appGraph
    var result by remember { mutableStateOf<Result<List<Song>>?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(query, attempt) {
        result = null
        delay(350) // wait until typing pauses
        result = runCatching { (graph.music.search(query, SearchFilter.Songs) as? SearchResults.Songs)?.items.orEmpty() }
    }
    val r = result
    when {
        r == null -> Loading()
        r.isFailure -> Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text(stringResource(R.string.reel_music_search_failed), style = MaterialTheme.typography.bodyMedium, color = AuraTheme.colors.textSecondary)
            AuraTextAction(stringResource(R.string.action_try_again), onClick = { attempt++ })
        }
        else -> SongList(r.getOrNull(), emptyText = stringResource(R.string.reel_music_no_results), onChosen = onChosen)
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = AuraTheme.colors.accentLine, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SongList(songs: List<Song>?, emptyText: String, onChosen: (Song) -> Unit) {
    when {
        songs == null -> Loading()
        songs.isEmpty() -> Text(
            emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(songs, key = { it.id }) { song -> ReelSongRow(song, onClick = { onChosen(song) }) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PlaylistList(playlists: List<Playlist>?, onOpen: (Playlist) -> Unit) {
    when {
        playlists == null -> Loading()
        playlists.isEmpty() -> Text(
            stringResource(R.string.reel_music_no_playlists),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(playlists, key = { it.id }) { pl ->
                ReelRow(
                    artworkUrl = pl.coverUrls.firstOrNull(),
                    seed = pl.name,
                    title = pl.name,
                    subtitle = androidx.compose.ui.res.pluralStringResource(R.plurals.reel_music_song_count, pl.songCount, pl.songCount),
                    onClick = { onOpen(pl) },
                )
            }
        }
    }
}

/** A plain song line: cover, title, artist. (The app's SongRow needs the app's menus, which aren't here.) */
@Composable
internal fun ReelSongRow(song: Song, onClick: () -> Unit) =
    ReelRow(song.artworkUrl, song.id, song.title, song.artist, onClick)

@Composable
private fun ReelRow(artworkUrl: String?, seed: String, title: String, subtitle: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 24.dp, vertical = 6.dp),
    ) {
        SongArtwork(url = artworkUrl, seed = seed, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The chosen song: getting it ready, or its waveform with the clip on it and the reel length. */
@Composable
private fun ClipChooser(vm: ReelViewModel, state: SongState, onChange: () -> Unit) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val playing by vm.preview.playing.collectAsStateWithLifecycle()
    val song = when (state) {
        is SongState.Preparing -> state.song
        is SongState.Ready -> state.song.song
        is SongState.Failed -> state.song
        SongState.Empty -> return
    }
    ReelStepPage(
        title = stringResource(R.string.reel_music_clip_title),
        text = stringResource(R.string.reel_music_clip_text),
        button = stringResource(R.string.setup_next),
        onButton = vm::next,
        enabled = state is SongState.Ready,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp, end = 12.dp)) {
            SongArtwork(url = song.artworkUrl, seed = song.id, modifier = Modifier.size(56.dp), shape = RoundedCornerShape(6.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AuraTextAction(stringResource(R.string.reel_change), onClick = onChange)
        }
        Spacer(Modifier.height(16.dp))
        when (state) {
            is SongState.Preparing -> Column(Modifier.padding(horizontal = 24.dp)) {
                val prep = state.prep
                Text(
                    stringResource(if (prep is com.aura.music.data.reel.SongPrep.Fetching) R.string.reel_music_fetching else R.string.reel_music_reading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTheme.colors.textSecondary,
                )
                Spacer(Modifier.height(10.dp))
                if (prep is com.aura.music.data.reel.SongPrep.Fetching && prep.fraction > 0f) {
                    LinearProgressIndicator(
                        progress = { prep.fraction },
                        color = AuraTheme.colors.accentLine,
                        trackColor = Color.White.copy(alpha = 0.15f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(color = AuraTheme.colors.accentLine, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
                }
            }
            is SongState.Failed -> Column(Modifier.padding(horizontal = 24.dp)) {
                Text(
                    stringResource(if (state.noInternet) R.string.reel_music_failed_offline else R.string.reel_music_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTones.Error,
                )
                AuraTextAction(stringResource(R.string.action_try_again), onClick = { vm.chooseSong(state.song) })
            }
            is SongState.Ready -> {
                val ready = state.song
                val span = ReelTiming.sourceSpanUs(draft.lengthUs, draft.speed)
                ClipWaveform(
                    peaks = ready.analysis.peaks,
                    songUs = ready.durationUs,
                    clipStartUs = draft.clipStartUs,
                    sourceSpanUs = span,
                    onStart = vm::setClipStart,
                    progress = vm.preview.progress,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) {
                    Text(
                        stringResource(R.string.reel_music_clip_range, formatReelTime(draft.clipStartUs), formatReelTime(draft.clipStartUs + span)),
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    AuraButton(
                        stringResource(if (playing) R.string.player_pause else R.string.reel_play_preview),
                        onClick = vm.preview::toggle,
                        style = AuraButtonStyle.Secondary,
                        icon = if (playing) AuraIcons.Pause else AuraIcons.Play,
                        compact = true,
                    )
                }
                Text(
                    stringResource(R.string.reel_music_drag_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textTertiary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(12.dp))
                val maxLen = vm.maxLengthUs(draft.copy(clipStartUs = 0L))
                if (maxLen > ReelTiming.MIN_LENGTH_US) {
                    EffectSlider(
                        label = stringResource(R.string.reel_music_length),
                        valueText = formatReelTime(draft.lengthUs),
                        value = draft.lengthUs / 1_000_000f,
                        range = ReelTiming.MIN_LENGTH_US / 1_000_000f..maxLen / 1_000_000f,
                        onChange = { vm.setLength((it * 1_000_000.0).roundToLong()) },
                    )
                }
                Text(
                    stringResource(if (vm.isPhoto) R.string.reel_music_length_photo else R.string.reel_music_length_video, formatReelTime(maxLen)),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textTertiary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
                if (draft.speed != 1f) {
                    Text(
                        stringResource(R.string.reel_music_speed_note, formatReelTime(span), formatReelTime(draft.lengthUs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textTertiary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }
            }
            SongState.Empty -> Unit
        }
    }
}
