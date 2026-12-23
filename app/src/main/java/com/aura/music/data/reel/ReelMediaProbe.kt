package com.aura.music.data.reel

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EncoderUtil
import com.aura.music.domain.reel.HdrKind
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelMedia
import com.aura.music.domain.reel.ReelMediaKind
import kotlin.math.roundToInt

/** Why a picked file can't be used. */
class UnsupportedMediaException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { Unreadable, NoPicture, TooBig }
}

/** Reads what the reel needs to know about a picked photo or video. */
object ReelMediaProbe {

    fun probe(context: Context, uri: Uri): ReelMedia {
        val type = context.contentResolver.getType(uri).orEmpty()
        val size = sizeOf(context, uri)
        // Some sources give no type: then a file that decodes as a picture is a photo.
        val isImage = type.startsWith("image/") || (!type.startsWith("video/") && looksLikeImage(context, uri))
        return if (isImage) probeImage(context, uri, size) else probeVideo(context, uri, size)
    }

    private fun looksLikeImage(context: Context, uri: Uri): Boolean = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        options.outWidth > 0 && options.outHeight > 0
    }.getOrDefault(false)

    private fun sizeOf(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    private fun probeImage(context: Context, uri: Uri, size: Long): ReelMedia {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        var w = options.outWidth
        var h = options.outHeight
        if (w <= 0 || h <= 0) throw UnsupportedMediaException(UnsupportedMediaException.Reason.Unreadable)
        // A photo taken upright is often stored sideways with a "turn" note (EXIF): use it as seen.
        val turned = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
                    ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
        if (turned == 90 || turned == 270) w = h.also { h = w }
        return ReelMedia(uri = uri.toString(), kind = ReelMediaKind.Photo, width = w, height = h, sizeBytes = size)
    }

    @OptIn(UnstableApi::class)
    private fun probeVideo(context: Context, uri: Uri, size: Long): ReelMedia {
        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()
        try {
            retriever.setDataSource(context, uri)
            extractor.setDataSource(context, uri, null)
            val videoTrack = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: throw UnsupportedMediaException(UnsupportedMediaException.Reason.NoPicture)
            val format = extractor.getTrackFormat(videoTrack)
            val hasAudio = MediaPcmSource.audioTrack(extractor) != null
            var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: format.getInteger(MediaFormat.KEY_WIDTH)
            var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                ?: (if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0)
            val codedShort = minOf(w, h)
            val codedLong = maxOf(w, h)
            if (rotation == 90 || rotation == 270) w = h.also { h = w }
            val durationUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000L
            val fps = frameRateOf(format, retriever, extractor, videoTrack)
            val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
            val hdr = when (transfer) {
                MediaFormat.COLOR_TRANSFER_HLG -> HdrKind.Hlg
                MediaFormat.COLOR_TRANSFER_ST2084 -> HdrKind.Pq
                else -> HdrKind.None
            }
            val mime = format.getString(MediaFormat.KEY_MIME)
            // The phone must be able to decode it at all (a 8K video on a 4K phone can't be).
            if (mime != null && !canDecode(mime, codedLong, codedShort, fps)) {
                throw UnsupportedMediaException(UnsupportedMediaException.Reason.TooBig)
            }
            return ReelMedia(
                uri = uri.toString(), kind = ReelMediaKind.Video, width = w, height = h, rotation = rotation,
                frameRate = fps, durationUs = durationUs, hasAudio = hasAudio, hdr = hdr, videoMime = mime, sizeBytes = size,
            )
        } catch (e: UnsupportedMediaException) {
            throw e
        } catch (e: Exception) {
            throw UnsupportedMediaException(UnsupportedMediaException.Reason.Unreadable)
        } finally {
            runCatching { retriever.release() }
            extractor.release()
        }
    }

    /** The file's own number, else counted from the first second of frame timestamps. */
    private fun frameRateOf(format: MediaFormat, retriever: MediaMetadataRetriever, extractor: MediaExtractor, track: Int): Float {
        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            val v = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
            if (v > 0f) return v
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull()
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull()
            if (frames != null && ms != null && ms > 0f) return (frames * 1000f / ms * 100f).roundToInt() / 100f
        }
        extractor.selectTrack(track)
        var count = 0
        var first = -1L
        var last = 0L
        while (count < 120) {
            val t = extractor.sampleTime
            if (t < 0) break
            if (first < 0) first = t
            last = t
            count++
            if (!extractor.advance()) break
        }
        return if (count > 1 && last > first) ((count - 1) * 1_000_000f / (last - first)) else 30f
    }

    private fun canDecode(mime: String, width: Int, height: Int, fps: Float): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }.any { info ->
            info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && run {
                val v = info.getCapabilitiesForType(mime).videoCapabilities ?: return@run false
                sizeAndRate(v, width, height, fps) || sizeAndRate(v, height, width, fps)
            }
        }
    }.getOrDefault(true)

    internal fun sizeAndRate(v: MediaCodecInfo.VideoCapabilities, w: Int, h: Int, fps: Float): Boolean =
        runCatching { v.areSizeAndRateSupported(w, h, fps.toDouble().coerceAtLeast(1.0)) }.getOrDefault(false)
}

/** What the phone's video encoders can make. */
@OptIn(UnstableApi::class)
object ReelEncoders {

    fun hasCodec(codec: ReelCodec): Boolean = runCatching { EncoderUtil.getSupportedEncoders(codec.mime).isNotEmpty() }.getOrDefault(false)

    /** Can some encoder for [codec] make [width]×[height] at [fps]? (Either way round, see Transformer's portrait handling.) */
    fun supports(codec: ReelCodec, width: Int, height: Int, fps: Float): Boolean = runCatching {
        EncoderUtil.getSupportedEncoders(codec.mime).any { info ->
            val v = info.getCapabilitiesForType(codec.mime).videoCapabilities ?: return@any false
            ReelMediaProbe.sizeAndRate(v, width, height, fps) || ReelMediaProbe.sizeAndRate(v, height, width, fps)
        }
    }.getOrDefault(false)

    /** Can some encoder make exactly [width]×[height] (not only turned sideways)? */
    fun supportsAsIs(codec: ReelCodec, width: Int, height: Int, fps: Float): Boolean = runCatching {
        EncoderUtil.getSupportedEncoders(codec.mime).any { info ->
            val v = info.getCapabilitiesForType(codec.mime).videoCapabilities ?: return@any false
            ReelMediaProbe.sizeAndRate(v, width, height, fps)
        }
    }.getOrDefault(false)

    /** The bitrate range of the first (preferred) encoder, if known. */
    fun bitrateRange(codec: ReelCodec): IntRange? = runCatching {
        val info = EncoderUtil.getSupportedEncoders(codec.mime).firstOrNull() ?: return null
        val r = EncoderUtil.getSupportedBitrateRange(info, codec.mime)
        r.lower..r.upper
    }.getOrNull()

    /** True when the first encoder Transformer would choose is a hardware one. */
    fun isHardware(codec: ReelCodec): Boolean = runCatching {
        val info = EncoderUtil.getSupportedEncoders(codec.mime).firstOrNull() ?: return false
        EncoderUtil.isHardwareAccelerated(info, codec.mime)
    }.getOrDefault(false)

    /** Can this phone keep an HDR video HDR when re-encoding with [codec]? */
    fun canKeepHdr(codec: ReelCodec, hdr: HdrKind): Boolean {
        if (hdr == HdrKind.None) return true
        val transfer = if (hdr == HdrKind.Hlg) C.COLOR_TRANSFER_HLG else C.COLOR_TRANSFER_ST2084
        val info = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(transfer)
            .build()
        return runCatching { EncoderUtil.getSupportedEncodersForHdrEditing(codec.mime, info).isNotEmpty() }.getOrDefault(false)
    }
}
