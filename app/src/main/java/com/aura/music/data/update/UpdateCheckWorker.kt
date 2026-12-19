package com.aura.music.data.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aura.music.AuraActivity
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.ui.theme.notificationAccent
import java.util.concurrent.TimeUnit

/**
 * The quiet background check, once a day while "Automatic update checks" is on. If a newer
 * version is out (and wasn't skipped), it posts one silent "Update available" notification
 * per version. It never downloads anything by itself.
 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = applicationContext.appGraph
        if (!graph.settings.currentBlocking().autoUpdateChecks) return Result.success()
        val manifest = graph.updates.check(CheckKind.Background) ?: return Result.success()
        val store = graph.updates.store
        if (store.read().notifiedVersionCode != manifest.versionCode) {
            UpdateNotifications(applicationContext).available(manifest)
            store.notified(manifest.versionCode)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "update-check"

        /** Turns the daily check on or off (follows the setting). */
        fun schedule(context: Context, on: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!on) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(UpdateConfig.BACKGROUND_CHECK_HOURS, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                // Not right away: the app just checked when it opened.
                .setInitialDelay(UpdateConfig.BACKGROUND_CHECK_HOURS, TimeUnit.HOURS)
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** "Update available": low importance, silent, tap opens LYRIX with the update sheet. */
class UpdateNotifications(context: Context) {
    private val context = context.applicationContext

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, this.context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW)
            this.context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    fun available(m: UpdateManifest) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        val open = PendingIntent.getActivity(
            context,
            4,
            Intent(context, AuraActivity::class.java)
                .setAction(ACTION_OPEN_UPDATE)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent(context))
            .setContentTitle(context.getString(R.string.update_notification_title))
            .setContentText(context.getString(R.string.update_notification_text, m.versionName))
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }

    fun clear() = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    companion object {
        const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 7301
        /** The activity opens the update sheet when started with this action. */
        const val ACTION_OPEN_UPDATE = "com.aura.music.action.OPEN_UPDATE"
    }
}
