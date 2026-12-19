package com.aura.music.data.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import com.aura.music.domain.model.PhotoCrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Base64
import kotlin.math.max
import kotlin.math.min

/** The chosen picture can't be used (not a picture, damaged, far too small, no memory for it). */
class BadPhotoException(cause: Throwable? = null) : Exception("Unusable photo", cause)

/**
 * The profile photo: reads a chosen picture, crops it to a 512 × 512 JPEG and keeps it in the
 * app's private "profile" folder. Nothing here uses the internet.
 */
class ProfilePhotos(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val folder = File(context.filesDir, "profile")

    /** The picture being cropped, scaled down. A file, so Android closing the app in the background doesn't lose it. */
    private val picked = File(context.cacheDir, "profile-pick.jpg")

    fun file(name: String) = File(folder, name)

    /** Reads the picture the owner picked, however big, as a bitmap of at most [WORK_PX] a side. */
    suspend fun open(uri: Uri): Bitmap = usable {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) decodeNew(uri) else decodeOld(uri)
        if (min(bitmap.width, bitmap.height) < MIN_PX) throw BadPhotoException()
        val flat = bitmap.onPlainBackground()
        picked.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        flat
    }

    /** The picture that was being cropped before the app was closed, if it's still there. */
    suspend fun reopen(): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(picked.path) }.getOrNull()
    }

    /** Saves the part inside the circle (as a square). Returns the new photo's file name. */
    suspend fun saveCropped(source: Bitmap, crop: PhotoCrop): String = usable {
        val side = crop.side(source.width, source.height)
        var square = Bitmap.createBitmap(source, crop.left(source.width, source.height), crop.top(source.width, source.height), side, side)
        // Halve it step by step (one big jump down would look jagged), then the exact size.
        while (square.width >= SIZE * 2) square = Bitmap.createScaledBitmap(square, square.width / 2, square.height / 2, true)
        val name = write(Bitmap.createScaledBitmap(square, SIZE, SIZE, true))
        picked.delete()
        name
    }

    fun deleteAllExcept(name: String?) {
        folder.listFiles()?.forEach { if (it.name != name) it.delete() }
    }

    /** The photo as text, for the backup file. */
    suspend fun export(name: String?): String? = withContext(Dispatchers.IO) {
        name?.let { runCatching { Base64.getEncoder().encodeToString(file(it).readBytes()) }.getOrNull() }
    }

    /** A photo from a backup file. Null if it isn't a real picture. */
    suspend fun import(text: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            require(text.length <= MAX_BACKUP_CHARS)
            val bytes = Base64.getDecoder().decode(text)
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            require(size.outWidth in MIN_PX..WORK_PX && size.outHeight in MIN_PX..WORK_PX)
            write(Bitmap.createScaledBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size), SIZE, SIZE, true))
        }.getOrNull()
    }

    private fun write(bitmap: Bitmap): String {
        folder.mkdirs()
        // A new name every time, so no screen keeps showing the old picture from memory.
        val name = "photo-${System.currentTimeMillis()}.jpg"
        val ok = file(name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (!ok) throw BadPhotoException()
        return name
    }

    @RequiresApi(28)
    private fun decodeNew(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            // Scaled down while it is being read, so a 200-megapixel photo never sits in memory whole.
            val scale = min(1f, WORK_PX / max(info.size.width, info.size.height).toFloat())
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }

    /** Android 8: the older decoder, which also needs to be told which way up the photo was taken. */
    private fun decodeOld(uri: Uri): Bitmap {
        fun <T> read(block: (InputStream) -> T): T = (resolver.openInputStream(uri) ?: throw BadPhotoException()).use(block)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > WORK_PX) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val bitmap = read { BitmapFactory.decodeStream(it, null, options) } ?: throw BadPhotoException()
        val degrees = runCatching {
            when (read { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (degrees == 0f) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
    }

    /** JPEG has no see-through parts: put those (PNG logos, stickers) on dark grey. */
    private fun Bitmap.onPlainBackground(): Bitmap {
        if (!hasAlpha()) return this
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(0xFF2A2A2A.toInt())
            drawBitmap(this@onPlainBackground, 0f, 0f, null)
        }
        return out
    }

    private suspend fun <T> usable(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw BadPhotoException(e)
        } catch (e: Exception) {
            throw BadPhotoException(e)
        }
    }

    companion object {
        const val SIZE = 512
        private const val WORK_PX = 2048
        private const val MIN_PX = 48
        private const val MAX_BACKUP_CHARS = 4_000_000
    }
}
