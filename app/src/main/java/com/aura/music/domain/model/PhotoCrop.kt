package com.aura.music.domain.model

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Which part of a picture is inside the crop circle. [zoom] 1 = the circle touches the picture's
 * short sides; [x], [y] = the circle's centre as a share of the picture's width and height.
 * It doesn't depend on the screen, so it stays right when the phone is turned.
 */
data class PhotoCrop(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {

    /** Kept so the circle never shows anything outside the picture. */
    fun within(width: Int, height: Int): PhotoCrop {
        val z = zoom.coerceIn(1f, MAX_ZOOM)
        val half = min(width, height) / z / 2f
        val hx = (half / width).coerceAtMost(0.5f)
        val hy = (half / height).coerceAtMost(0.5f)
        return PhotoCrop(z, x.coerceIn(hx, 1f - hx), y.coerceIn(hy, 1f - hy))
    }

    /**
     * A finger gesture: [panX]/[panY] drag and [zoomBy] pinch around a point [fromX]/[fromY] away
     * from the circle's centre (all in screen pixels). The spot under the fingers stays under them.
     */
    fun moved(
        width: Int,
        height: Int,
        circle: Float,
        panX: Float,
        panY: Float,
        zoomBy: Float = 1f,
        fromX: Float = 0f,
        fromY: Float = 0f,
    ): PhotoCrop {
        val before = scale(width, height, circle)
        val zoomed = copy(zoom = (zoom * zoomBy).coerceIn(1f, MAX_ZOOM))
        val after = zoomed.scale(width, height, circle)
        return zoomed.copy(
            x = x + (fromX / before - (fromX + panX) / after) / width,
            y = y + (fromY / before - (fromY + panY) / after) / height,
        ).within(width, height)
    }

    /** Screen pixels per picture pixel, for a circle [circle] pixels wide. */
    fun scale(width: Int, height: Int, circle: Float): Float = circle / min(width, height) * zoom

    // The square that gets saved, in picture pixels.
    fun side(width: Int, height: Int): Int = (min(width, height) / zoom).roundToInt().coerceIn(1, min(width, height))
    fun left(width: Int, height: Int): Int = (x * width - side(width, height) / 2f).roundToInt().coerceIn(0, width - side(width, height))
    fun top(width: Int, height: Int): Int = (y * height - side(width, height) / 2f).roundToInt().coerceIn(0, height - side(width, height))

    companion object {
        const val MAX_ZOOM = 5f
    }
}
