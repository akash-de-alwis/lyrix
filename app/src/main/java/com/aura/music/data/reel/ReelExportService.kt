package com.aura.music.data.reel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.aura.music.AuraActivity
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.ui.theme.notificationAccent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps LYRIX alive while a reel is being made, like downloads do: leaving the app, locking
 * the phone or swiping LYRIX away from Recent apps doesn't stop the export. Shows "Exporting
 * your reel" with progress and a Cancel button, then a short "Reel saved" (or "couldn't be made")
 * note. Holds a partial wake lock so the work carries on with the screen off.
 *
 * Android 15+ calls this kind of work "media processing"; older phones "data sync".
 */
class ReelExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val exporter = appGraph.reelExporter
        if (intent?.action == ACTION_CANCEL) {
            exporter.cancel()
        }
        if (!started) {
            started = true
            ReelNotifications.ensureChannel(this)
            if (!goForeground(ReelNotifications.progress(this, 0f, indeterminate = true))) {
                stopSelf()
                return START_NOT_STICKY
            }
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LYRIX:reel-export")
                ?.apply { acquire(MAX_WAKE_MS) }
            scope.launch {
                exporter.state.collectLatest { state ->
                    when (state) {
                        is ReelExportState.Running -> {
                            val n = ReelNotifications.progress(this@ReelExportService, state.fraction, indeterminate = false)
                            if (ReelNotifications.allowed(this@ReelExportService)) {
                                runCatching { NotificationManagerCompat.from(this@ReelExportService).notify(ReelNotifications.PROGRESS_ID, n) }
                            }
                        }
                        is ReelExportState.Done -> finish { ReelNotifications.finished(this@ReelExportService, ok = true, video = state.result.uri) }
                        is ReelExportState.Failed -> finish { ReelNotifications.finished(this@ReelExportService, ok = false) }
                        ReelExportState.Cancelled, ReelExportState.Idle -> finish {}
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Android 15+ calls this work "media processing", older phones "data sync". Some Android
     * versions refuse one of them, so the other is tried; if both are refused the export still
     * runs while LYRIX is open (it just can't carry on in the background). Returns true when
     * the notification is up.
     */
    private fun goForeground(notification: Notification): Boolean {
        val kinds = buildList {
            if (Build.VERSION.SDK_INT >= 35) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else add(0)
        }
        for (kind in kinds) {
            try {
                ServiceCompat.startForeground(this, ReelNotifications.PROGRESS_ID, notification, kind)
                Log.i(TAG, "export service running as type $kind")
                return true
            } catch (e: Exception) {
                Log.w(TAG, "foreground type $kind refused: ${e.message}")
            }
        }
        return false
    }

    private fun finish(after: () -> Unit) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        after()
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15's limit for media processing (6 hours) can't be reached by a 3-minute reel,
        // but if it ever is, stop cleanly.
        appGraph.reelExporter.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AuraReel"
        const val ACTION_CANCEL = "com.aura.music.reel.CANCEL"
        private const val MAX_WAKE_MS = 60 * 60 * 1000L

        fun startIntent(context: Context): Intent = Intent(context, ReelExportService::class.java)
    }
}

object ReelNotifications {
    const val CHANNEL = "reels"
    const val PROGRESS_ID = 4401
    private const val DONE_ID = 4402

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.reel_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.reel_channel_hint) }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        44,
        Intent(context, AuraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progress(context: Context, fraction: Float, indeterminate: Boolean): Notification {
        val cancel = PendingIntent.getService(
            context,
            45,
            Intent(context, ReelExportService::class.java).setAction(ReelExportService.ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val percent = (fraction * 100).toInt().coerceIn(0, 100)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(R.string.reel_notification_title))
            .setContentText(if (indeterminate) context.getString(R.string.reel_notification_starting) else context.getString(R.string.reel_percent, percent))
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, context.getString(R.string.action_cancel), cancel)
            .build()
    }

    /**
     * Tapping "Reel saved" plays the reel in the phone's video player (works even after LYRIX
     * was swiped away mid-export); with no video player it opens LYRIX instead.
     */
    private fun openVideo(context: Context, video: Uri): PendingIntent? {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(video, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (view.resolveActivity(context.packageManager) == null) return null
        return PendingIntent.getActivity(context, 46, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun finished(context: Context, ok: Boolean, video: Uri? = null) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(if (ok) R.string.reel_notification_done else R.string.reel_notification_failed))
            .setContentText(context.getString(if (ok) R.string.reel_notification_done_text else R.string.reel_notification_failed_text))
            .setAutoCancel(true)
            .setContentIntent(video?.let { openVideo(context, it) } ?: openApp(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(DONE_ID, n) }
    }
}
