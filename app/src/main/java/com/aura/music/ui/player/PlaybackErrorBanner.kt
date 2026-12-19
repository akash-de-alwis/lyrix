package com.aura.music.ui.player

import com.aura.music.ui.components.auraSurface
import com.aura.music.ui.components.GlassTier

import com.aura.music.ui.theme.AuraTones
import com.aura.music.ui.theme.AuraIconSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.aura.music.ui.components.AuraTextAction
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.ErrorKind
import com.aura.music.player.PlaybackFailure
import com.aura.music.ui.components.errorMessage
import com.aura.music.ui.components.errorTitle
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme

/** A card above the mini-player saying why a song didn't play, with "Try again". */
@Composable
fun PlaybackErrorBanner(
    failure: PlaybackFailure,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val heading = failure.songTitle?.let { stringResource(R.string.player_couldnt_play, it) }
        ?: stringResource(R.string.player_couldnt_play_generic)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(horizontal = AuraTheme.spacing.sm, vertical = AuraTheme.spacing.xs)
            .fillMaxWidth()
            .auraSurface(MaterialTheme.shapes.medium, AuraTheme.colors.surfaceHigh, tier = GlassTier.Floating)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
    ) {
        Icon(
            if (failure.kind == ErrorKind.NoInternet) AuraIcons.CloudOff else AuraIcons.Warning,
            contentDescription = null,
            tint = AuraTones.Error,
            modifier = Modifier.size(AuraIconSize.Medium),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(heading, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${errorTitle(failure.kind)}. ${errorMessage(failure.kind)}",
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AuraTextAction(text = stringResource(R.string.action_try_again), onClick = onRetry)
        IconButton(onClick = onDismiss) {
            Icon(AuraIcons.Close, contentDescription = stringResource(R.string.action_dismiss), modifier = Modifier.size(AuraIconSize.Small))
        }
    }
}
