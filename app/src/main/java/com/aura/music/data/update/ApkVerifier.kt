package com.aura.music.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Checks a downloaded APK before Android is asked to install it:
 * 1. its SHA-256 equals the one in update.json (the file arrived complete and unchanged);
 * 2. it is LYRIX (same package) and a newer version than the one running;
 * 3. it is signed with the SAME certificate as the installed app (nobody else can make one).
 * Android itself would also refuse a different signature, but checking first gives a clear message.
 */
class ApkVerifier(private val context: Context) {

    sealed interface Result {
        data object Ok : Result
        data object HashMismatch : Result
        data object SignatureMismatch : Result
        /** Not LYRIX, not newer, or unreadable. */
        data object NotThisApp : Result
    }

    fun verify(file: File, manifest: UpdateManifest): Result {
        if (!UpdateRules.hashMatches(manifest.sha256, sha256(file))) return Result.HashMismatch
        val pm = context.packageManager
        val archive = archiveInfo(pm, file) ?: return Result.NotThisApp
        if (archive.packageName != context.packageName) return Result.NotThisApp
        if (archive.longVersionCodeCompat() <= installedVersionCode(context).toLong()) return Result.NotThisApp
        val installed = installedSigners(pm, context.packageName)
        val downloaded = signersOf(archive)
        return if (UpdateRules.signersMatch(installed, downloaded)) Result.Ok else Result.SignatureMismatch
    }

    private fun archiveInfo(pm: PackageManager, file: File): PackageInfo? = runCatching {
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        pm.getPackageArchiveInfo(file.absolutePath, flags)
    }.getOrNull()

    private fun installedSigners(pm: PackageManager, pkg: String): Set<String> = runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptySet()
            // The current key plus any older key it was rotated from.
            val certs = if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
            certs.orEmpty().map(::fingerprint).toSet()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures.orEmpty().map(::fingerprint).toSet()
        }
    }.getOrDefault(emptySet())

    private fun signersOf(info: PackageInfo): Set<String> {
        val certs: Array<Signature>? = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { si -> if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return certs.orEmpty().map(::fingerprint).toSet()
    }

    companion object {
        fun fingerprint(sig: Signature): String = hex(MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()))

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered(64 * 1024).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return hex(md.digest())
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        fun installedVersionCode(context: Context): Int = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCodeCompat().toInt()
        }.getOrDefault(0)

        fun installedVersionName(context: Context): String = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()

        /** SHA-256 of the running app's signing certificate (shown in Copy app info, first 16 characters). */
        fun installedCertificate(context: Context): String? = runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= 28) {
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                    ?.apkContentsSigners?.firstOrNull()?.let(::fingerprint)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.let(::fingerprint)
            }
        }.getOrNull()
    }
}

private fun PackageInfo.longVersionCodeCompat(): Long =
    if (Build.VERSION.SDK_INT >= 28) longVersionCode else @Suppress("DEPRECATION") versionCode.toLong()
