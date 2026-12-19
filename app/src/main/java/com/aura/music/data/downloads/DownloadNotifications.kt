package com.aura.music.data.downloads

import android.Manifest
import android.app.Notification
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

/** The "Downloading 3 of 12" notification, and the short "finished" one after it. */
class DownloadNotifications(context: Context) {
    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, this.context.getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { description = this@DownloadNotifications.context.getString(R.string.downloads_channel_hint) }
            this.context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private val openApp: PendingIntent = PendingIntent.getActivity(
        this.context,
        1,
        Intent(this.context, AuraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Overall progress: song [number] of [count], [fraction] (0..1) of the whole batch.
     * Without a [songTitle] it shows "Getting ready…" with a moving bar.
     */
    fun progress(number: Int, count: Int, fraction: Float, songTitle: String?): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(R.string.downloads_notification_title, number.coerceAtMost(count), count))
            .setContentText(songTitle ?: context.getString(R.string.downloads_notification_starting))
            .setProgress(1000, (fraction * 1000).toInt().coerceIn(0, 1000), songTitle == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        return foreground(notification)
    }

    private fun foreground(notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }

    /** Shown when the queue is empty: "12 songs downloaded" (and how many failed). */
    fun finished(done: Int, failed: Int) {
        if (done == 0 && failed == 0) return
        if (!allowed()) return
        val title = if (done > 0) {
            context.resources.getQuantityString(R.plurals.downloads_finished, done, done)
        } else {
            context.resources.getQuantityString(R.plurals.downloads_failed_count, failed, failed)
        }
        val text = if (done > 0 && failed > 0) context.resources.getQuantityString(R.plurals.downloads_failed_count, failed, failed) else null
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(title)
            .apply { if (text != null) setContentText(text) }
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .build()
        runCatching { manager.notify(DONE_ID, notification) }
    }

    fun clearFinished() = manager.cancel(DONE_ID)

    private fun allowed(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val CHANNEL = "downloads"
        const val PROGRESS_ID = 7001
        const val DONE_ID = 7002
    }
}
