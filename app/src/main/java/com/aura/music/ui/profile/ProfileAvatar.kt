package com.aura.music.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Nickname
import com.aura.music.domain.model.Profile
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme

/** The saved profile, live. */
@Composable
fun rememberProfile(): Profile {
    val state by LocalContext.current.appGraph.profile.state.collectAsStateWithLifecycle()
    return state?.profile ?: Profile()
}

/**
 * The round profile picture: the photo, or the nickname's first letter on the palette's accent,
 * or a person icon when there is no nickname. (Decoration for screen readers: the words next to
 * it already say whose it is.)
 */
@Composable
fun ProfileAvatar(nickname: String, photo: String?, size: Dp, modifier: Modifier = Modifier) {
    val photos = LocalContext.current.appGraph.profile.photos
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(AuraTheme.colors.accent)
            .clearAndSetSemantics {},
    ) {
        val initial = remember(nickname) { Nickname.initial(nickname) }
        if (initial != null) {
            // Sized in dp, so a bigger system font can't push the letter out of the circle.
            val textSize = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(
                initial,
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = textSize, lineHeight = textSize * 1.4f, letterSpacing = textSize * 0f),
                fontWeight = FontWeight.Bold,
                color = AuraTheme.colors.onAccent,
                maxLines = 1,
                softWrap = false,
            )
        } else {
            Icon(AuraIcons.Person, contentDescription = null, tint = AuraTheme.colors.onAccent, modifier = Modifier.size(size * 0.5f))
        }
        if (photo != null) {
            AsyncImage(
                model = remember(photo) { photos.file(photo) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The small avatar in front of Home's greeting and Your Library's title; opens the Profile page. 48 dp to touch. */
@Composable
fun ProfileButton(modifier: Modifier = Modifier) {
    val profile = rememberProfile()
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val label = stringResource(R.string.profile_title)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .bouncyClickable(pressedScale = 0.9f) {
                haptics.tap()
                navigator.profile()
            }
            .semantics { contentDescription = label },
    ) {
        ProfileAvatar(profile.nickname, profile.photo, 32.dp)
    }
}
