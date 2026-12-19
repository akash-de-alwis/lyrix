package com.aura.music.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import java.io.File

/**
 * Loads the covers for the notification and lock screen. If the song is downloaded,
 * its saved cover is used instead of the web link, so it shows with no internet.
 */
@OptIn(UnstableApi::class)
class LocalArtworkBitmapLoader(
    context: Context,
    private val localFor: (url: String) -> File?,
) : BitmapLoader {
    private val inner = DataSourceBitmapLoader.Builder(context).build()

    override fun supportsMimeType(mimeType: String): Boolean = inner.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = inner.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val local = uri.toString().takeIf { uri.scheme == "http" || uri.scheme == "https" }?.let(localFor)
        return inner.loadBitmap(if (local != null) Uri.fromFile(local) else uri)
    }
}
