package com.aura.music.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.aura.music.appGraph

/**
 * The colour Android tints LYRIX's notifications with (the small icon and app name in the
 * notification's header): the chosen palette's accent. The icon itself stays a white silhouette.
 */
fun notificationAccent(context: Context): Int =
    AuraPalettes.byId(context.appGraph.settings.current.paletteId, context).accent.toArgb()
