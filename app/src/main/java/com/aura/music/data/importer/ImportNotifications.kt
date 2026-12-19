package com.aura.music.data.importer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.aura.music.AuraActivity
import com.aura.music.R
import com.aura.music.ui.theme.notificationAccent

/** "Matching songs · Chill mix · 34 of 120", and "Playlists ready to check" when done. */
class ImportNotifications(context: Context) {
    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, this.context.getString(R.string.import_channel), NotificationManager.IMPORTANCE_LOW)
            this.context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private val openApp: PendingIntent = PendingIntent.getActivity(
        this.context,
        2,
        Intent(this.context, AuraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progress(playlist: String, done: Int, total: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(R.string.import_notification_title, playlist))
            .setContentText(context.getString(R.string.import_progress, done, total))
            .setProgress(total.coerceAtLeast(1), done.coerceIn(0, total), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    fun finished() {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(R.string.import_notification_done))
            .setContentText(context.getString(R.string.import_notification_done_hint))
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .build()
        runCatching { manager.notify(DONE_ID, notification) }
    }

    private companion object {
        const val CHANNEL = "imports"
        const val PROGRESS_ID = 7101
        const val DONE_ID = 7102
    }
}
