package com.aura.music.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import com.aura.music.appGraph
import java.io.File

/**
 * Hands a verified APK to Android. Android ALWAYS shows its own "Do you want to update this
 * app?" screen; nothing is installed without the owner tapping Update there.
 *
 * Main way: a PackageInstaller session (the result comes back to [UpdateInstallReceiver]).
 * Fallback, if the session can't be made: open the file with the phone's package installer
 * (ACTION_VIEW through a FileProvider link).
 */
class UpdateInstaller(private val context: Context) {

    /** Android 8+: the owner must allow LYRIX to "install unknown apps" once. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** The system screen where "Allow from this source" is switched on for LYRIX. */
    fun permissionSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Starts the install; returns false if neither way could be started. */
    fun install(apk: File): Boolean = runCatching { installWithSession(apk); true }
        .getOrElse { e ->
            Log.w(TAG, "PackageInstaller session failed, falling back to ACTION_VIEW", e)
            runCatching { installWithView(apk); true }.getOrElse { Log.w(TAG, "ACTION_VIEW failed", it); false }
        }

    private fun installWithSession(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 34) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("lyrix.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                val callback = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
                // MUTABLE: Android adds the result (status, message) to this intent.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(context, id, callback, flags)
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private fun installWithView(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(view)
        // No result comes back this way; if the app is still running later, the owner cancelled.
        context.appGraph.updates.installHandedOver()
    }

    companion object {
        const val TAG = "LyrixUpdate"
    }
}

/** Receives the install session's result from Android. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(UpdateInstaller.TAG, "install status=$status message=$message")
        val updates = context.appGraph.updates
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android's "Do you want to update this app?" screen.
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }.onFailure { updates.installFinished(InstallOutcome.Failed(it.message)) }
                } else {
                    updates.installFinished(InstallOutcome.Failed("no confirm screen"))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> updates.installFinished(InstallOutcome.Success)
            PackageInstaller.STATUS_FAILURE_ABORTED -> updates.installFinished(InstallOutcome.Cancelled)
            PackageInstaller.STATUS_FAILURE_STORAGE -> updates.installFinished(InstallOutcome.LowStorage)
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                updates.installFinished(InstallOutcome.Conflict)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> updates.installFinished(InstallOutcome.Blocked)
            else -> updates.installFinished(InstallOutcome.Failed(message))
        }
    }
}

/** How Android's install ended. */
sealed interface InstallOutcome {
    data object Success : InstallOutcome
    data object Cancelled : InstallOutcome
    data object LowStorage : InstallOutcome
    /** Android refused: a different signature or a version problem. */
    data object Conflict : InstallOutcome
    /** Blocked by the phone (e.g. Play Protect or a device policy). */
    data object Blocked : InstallOutcome
    data class Failed(val message: String?) : InstallOutcome
}
