package com.aura.music.ui.navigation

import com.aura.music.ui.components.auraSurface

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme

/**
 * What the "+ Create" tab opens: a small sheet with two choices. The sheet slides away
 * first, then the choice runs (so a page doesn't appear under a closing sheet).
 */
@Composable
fun CreateSheet(
    onNewPlaylist: () -> Unit,
    onImport: () -> Unit,
    onCreateReel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberHaptics()
    AuraBottomSheet(onDismiss = onDismiss) { sheet ->
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CreateRow(
                icon = AuraIcons.PlaylistAdd,
                title = stringResource(R.string.playlist_new),
                hint = stringResource(R.string.create_playlist_hint),
                onClick = {
                    haptics.tap()
                    sheet.close(onNewPlaylist)
                },
            )
            CreateRow(
                icon = AuraIcons.Import,
                title = stringResource(R.string.import_title),
                hint = stringResource(R.string.create_import_hint),
                onClick = {
                    haptics.tap()
                    sheet.close(onImport)
                },
            )
            CreateRow(
                icon = AuraIcons.Reel,
                title = stringResource(R.string.reel_create),
                hint = stringResource(R.string.reel_create_hint),
                onClick = {
                    haptics.tap()
                    sheet.close(onCreateReel)
                },
            )
        }
    }
}

@Composable
private fun CreateRow(icon: ImageVector, title: String, hint: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .auraSurface(CircleShape, AuraTheme.colors.surfaceHigh),
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Medium))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
        }
    }
}
