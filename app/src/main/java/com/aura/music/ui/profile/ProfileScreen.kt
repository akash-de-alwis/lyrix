package com.aura.music.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.BrowseCategories
import com.aura.music.domain.model.MusicLanguage
import com.aura.music.domain.model.PickedArtist
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.SongArtwork
import com.aura.music.ui.detail.DetailScaffold
import com.aura.music.ui.settings.CardDivider
import com.aura.music.ui.settings.NavRow
import com.aura.music.ui.settings.SettingsCard
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.PillShape

/** The owner's profile, laid out like a playlist page: big picture, name, counts, then their interests. */
@Composable
fun ProfileScreen(contentPadding: PaddingValues) {
    val library = LocalContext.current.appGraph.library
    val navigator = LocalNavigator.current
    val profile = rememberProfile()
    // null for the moment before the counts are read (the line simply appears then).
    val playlists by remember(library) { library.playlists() }.collectAsStateWithLifecycle(null)
    val liked by remember(library) { library.likedSongs() }.collectAsStateWithLifecycle(null)
    val name = profile.nickname.ifEmpty { stringResource(R.string.profile_no_name) }
    val screen = AuraTheme.spacing.screen

    DetailScaffold(
        title = name,
        listState = rememberLazyListState(),
        contentPadding = contentPadding,
        colorUrl = null,
        colorSeed = "profile",
        fallbackTint = AuraTheme.colors.accentWash,
    ) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp, start = screen, end = screen)) {
                ProfileAvatar(
                    profile.nickname,
                    profile.photo,
                    176.dp,
                    Modifier.align(Alignment.CenterHorizontally).dropShadow(CircleShape) {
                        radius = 32.dp.toPx()
                        color = Color.Black
                        alpha = 0.55f
                    },
                )
                Text(
                    name,
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 40.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 24.dp).semantics { heading() },
                )
                val p = playlists?.size
                val l = liked?.size
                Text(
                    if (p == null || l == null) "" else stringResource(
                        R.string.profile_counts,
                        pluralStringResource(R.plurals.profile_playlists, p, p),
                        pluralStringResource(R.plurals.profile_likes, l, l),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraTheme.colors.textSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                AuraButton(stringResource(R.string.profile_edit), navigator.editProfile, style = AuraButtonStyle.Secondary)
            }
        }
        item(key = "interests") {
            Column(Modifier.fillMaxWidth().padding(start = screen, end = screen, top = 28.dp)) {
                Text(stringResource(R.string.profile_interests), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                if (!profile.hasInterests) {
                    Text(
                        stringResource(R.string.profile_interests_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AuraTheme.colors.textSecondary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
                    )
                    AuraButton(stringResource(R.string.profile_interests_choose), navigator.editProfile)
                }
                Interests(stringResource(R.string.interests_languages), profile.languages.mapNotNull(MusicLanguage::byId)) { Tag { TagText(it.label) } }
                Interests(stringResource(R.string.interests_genres), profile.genres.mapNotNull(BrowseCategories::byId)) { Tag { TagText(it.name) } }
                Interests(stringResource(R.string.interests_artists), profile.artists) { ArtistTag(it) }
            }
        }
        item(key = "links") {
            Column(Modifier.padding(start = screen, end = screen, top = 28.dp)) {
                SettingsCard {
                    NavRow(AuraIcons.Settings, stringResource(R.string.settings_title), null, onClick = navigator.settings)
                    CardDivider()
                    NavRow(AuraIcons.Refresh, stringResource(R.string.setup_replay), stringResource(R.string.setup_replay_hint), onClick = navigator.replaySetup)
                }
            }
        }
    }
}

@Composable
private fun <T> Interests(title: String, items: List<T>, tag: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleSmall, color = AuraTheme.colors.textSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { tag(it) } }
}

/** A filled chip that only shows something (nothing happens on a tap, so it has no outline like the real buttons). */
@Composable
private fun Tag(content: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 36.dp).clip(PillShape).background(Color.White.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 4.dp),
    ) { content() }
}

@Composable
private fun TagText(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A chosen artist: small round photo and name. */
@Composable
internal fun ArtistTag(artist: PickedArtist) {
    Tag {
        SongArtwork(artist.artworkUrl, artist.name, Modifier.size(24.dp), CircleShape, AuraIcons.Person)
        Spacer(Modifier.width(8.dp))
        TagText(artist.name)
    }
}
