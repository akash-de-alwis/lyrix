package com.aura.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.ErrorKind
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion

/**
 * Friendly "nothing here" message: a glowing icon, a title, a short hint and an
 * optional button. Gently floats up into place when it appears.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    val appear = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    val spacing = AuraTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xxl, vertical = spacing.xxl)
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 24.dp.toPx()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // A plain, quiet icon (no glow): the words and the button do the talking.
        Icon(icon, contentDescription = null, tint = AuraTheme.colors.textTertiary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(spacing.lg))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(spacing.sm))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(spacing.xl))
            AuraButton(text = actionLabel, onClick = onAction)
        }
    }
}

/** Shown when loading failed. Always offers "Try again". */
@Composable
fun ErrorState(onRetry: () -> Unit, modifier: Modifier = Modifier, message: String? = null) {
    EmptyState(
        icon = AuraIcons.CloudOff,
        title = stringResource(R.string.error_title),
        message = message ?: stringResource(R.string.error_message),
        actionLabel = stringResource(R.string.action_try_again),
        onAction = onRetry,
        modifier = modifier,
    )
}

/** Error message that explains a specific [ErrorKind] in plain words, with "Try again". */
@Composable
fun ErrorState(kind: ErrorKind?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        icon = if (kind == ErrorKind.NoInternet) AuraIcons.CloudOff else AuraIcons.Warning,
        title = errorTitle(kind),
        message = errorMessage(kind),
        actionLabel = stringResource(R.string.action_try_again),
        onAction = onRetry,
        modifier = modifier,
    )
}

@Composable
fun errorTitle(kind: ErrorKind?): String = stringResource(
    when (kind) {
        ErrorKind.NoInternet -> R.string.error_no_internet_title
        ErrorKind.VideoUnavailable -> R.string.error_unavailable_title
        ErrorKind.AgeRestricted -> R.string.error_age_title
        ErrorKind.BlockedByYouTube -> R.string.error_blocked_title
        ErrorKind.ExtractorFailed -> R.string.error_extractor_title
        ErrorKind.WifiOnly -> R.string.error_wifi_only_title
        ErrorKind.Unknown, null -> R.string.error_title
    },
)

@Composable
fun errorMessage(kind: ErrorKind?): String = stringResource(
    when (kind) {
        ErrorKind.NoInternet -> R.string.error_no_internet_message
        ErrorKind.VideoUnavailable -> R.string.error_unavailable_message
        ErrorKind.AgeRestricted -> R.string.error_age_message
        ErrorKind.BlockedByYouTube -> R.string.error_blocked_message
        ErrorKind.ExtractorFailed -> R.string.error_extractor_message
        ErrorKind.WifiOnly -> R.string.error_wifi_only_message
        ErrorKind.Unknown, null -> R.string.error_message
    },
)
