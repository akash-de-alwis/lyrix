package com.aura.music.data.reel

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * Puts a finished reel into the phone's gallery, in Movies/LYRIX.
 *  - Android 10+: through MediaStore (no permission needed for the app's own new files).
 *  - Android 8–9: the old way, a file in the shared Movies folder, which needs the
 *    "storage" permission (asked before the export starts); then the gallery is told about it.
 */
object ReelGallery {
    const val FOLDER = "LYRIX"

    /** Android 8–9 need the storage permission to save into the gallery. */
    val needsLegacyPermission: Boolean get() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

    fun hasLegacyPermission(context: Context): Boolean = !needsLegacyPermission ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Returns the gallery's link to the copy, or null if it couldn't be saved. */
    fun save(context: Context, file: File, displayName: String): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveWithMediaStore(context, file, displayName) else saveLegacy(context, file, displayName)
    }.getOrNull()

    private fun saveWithMediaStore(context: Context, file: File, displayName: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
                ?: throw java.io.IOException("No output stream")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, file: File, displayName: String): Uri? {
        if (!hasLegacyPermission(context)) return null
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER)
        if (!dir.exists() && !dir.mkdirs()) return null
        val target = File(dir, displayName)
        file.copyTo(target, overwrite = true)
        // The gallery's own link (content://...) is what other apps can open; wait for it briefly.
        val latch = java.util.concurrent.CountDownLatch(1)
        var scanned: Uri? = null
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf("video/mp4")) { _, uri ->
            scanned = uri
            latch.countDown()
        }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return scanned ?: Uri.fromFile(target)
    }
}

/** Shares the app's own copy of a reel (only used when the gallery copy couldn't be made). */
class ReelFileProvider : FileProvider() {
    companion object {
        fun uriFor(context: Context, file: File): Uri = getUriForFile(context, context.packageName + ".reels", file)
    }
}
