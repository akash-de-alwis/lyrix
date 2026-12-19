package com.aura.music.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.aura.music.ui.theme.notificationAccent
import com.google.common.collect.ImmutableList

/**
 * Media3's own media notification, tinted with the palette's accent (setColor). The hook it offers
 * for the notification's builder is where the buttons are added, so the colour is set there.
 * Note: Android 11+ draws media notifications mostly from the cover's colours, so the tint may only
 * show on older phones and in some headers.
 */
@OptIn(UnstableApi::class)
class AccentNotificationProvider(private val context: Context) :
    DefaultMediaNotificationProvider(context) {

    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory,
    ): IntArray {
        builder.setColor(notificationAccent(context))
        return super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
    }
}
