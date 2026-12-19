package com.aura.music.player.loudness

import java.nio.ByteBuffer

/**
 * Turns the player's raw sound bytes (16-bit or 32-bit float, mono or stereo,
 * left/right interleaved) into separate left/right -1…1 numbers and back.
 * Mono is read into both arrays and written back from the left one, so the
 * channel count, sample format and number of frames never change.
 */
internal class PcmBlocks(blockFrames: Int) {
    val left = FloatArray(blockFrames)
    val right = FloatArray(blockFrames)
    val outLeft = FloatArray(blockFrames)
    val outRight = FloatArray(blockFrames)

    fun read(buffer: ByteBuffer, frames: Int, channels: Int, isFloat: Boolean) {
        if (isFloat) {
            for (i in 0 until frames) {
                val l = buffer.getFloat()
                left[i] = l
                right[i] = if (channels == 2) buffer.getFloat() else l
            }
        } else {
            for (i in 0 until frames) {
                val l = buffer.getShort() * ShortToFloat
                left[i] = l
                right[i] = if (channels == 2) buffer.getShort() * ShortToFloat else l
            }
        }
    }

    /** Writes [frames] frames from [l]/[r] starting at [from]. */
    fun write(buffer: ByteBuffer, l: FloatArray, r: FloatArray, from: Int, frames: Int, channels: Int, isFloat: Boolean) {
        val end = from + frames
        if (isFloat) {
            for (i in from until end) {
                buffer.putFloat(l[i])
                if (channels == 2) buffer.putFloat(r[i])
            }
        } else {
            for (i in from until end) {
                buffer.putShort(toShort(l[i]))
                if (channels == 2) buffer.putShort(toShort(r[i]))
            }
        }
    }

    companion object {
        /** Frames handled per inner step (about 20 ms). */
        const val BlockFrames = 1024
        private const val ShortToFloat = 1f / 32768f

        /** Rounded (not cut off), so a 16-bit sample read in and written back unchanged is the exact same number. */
        fun toShort(x: Float): Short = Math.round(x * 32768f).coerceIn(-32768, 32767).toShort()

        fun isSupported(encoding: Int, channels: Int, sampleRate: Int): Boolean =
            (encoding == androidx.media3.common.C.ENCODING_PCM_16BIT || encoding == androidx.media3.common.C.ENCODING_PCM_FLOAT) &&
                channels in 1..2 && sampleRate > 0
    }
}
