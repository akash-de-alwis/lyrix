package com.aura.music.util

import android.content.Context
import android.os.Build
import com.aura.music.data.update.ApkVerifier

/** Plain facts about this install, for About's "Copy app info" (help with troubleshooting). */
object AppInfo {
    fun versionName(context: Context): String = ApkVerifier.installedVersionName(context)
    fun versionCode(context: Context): Int = ApkVerifier.installedVersionCode(context)

    /** Who installed LYRIX: an app's package name, or "by hand" (APK file / computer). */
    fun installSource(context: Context): String = runCatching {
        val pm = context.packageManager
        val installer = if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(context.packageName).let { it.installingPackageName ?: it.initiatingPackageName }
        } else {
            @Suppress("DEPRECATION") pm.getInstallerPackageName(context.packageName)
        }
        when (installer) {
            null -> "by hand (APK file or computer)"
            context.packageName -> "LYRIX in-app update"
            else -> installer
        }
    }.getOrDefault("unknown")

    /** The lines copied by "Copy app info". No personal data: no account, songs or settings. */
    fun summary(context: Context): String {
        val cert = ApkVerifier.installedCertificate(context)?.take(16)
        return listOf(
            "${AppIdentity.NAME} ${versionName(context)} (${versionCode(context)})",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}",
            "Installed: ${installSource(context)}",
            "Package: ${context.packageName}",
            "Signing key: ${cert ?: "unknown"}",
        ).joinToString("\n")
    }
}
