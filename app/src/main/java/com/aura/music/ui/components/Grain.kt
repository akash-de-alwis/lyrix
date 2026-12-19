package com.aura.music.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.random.Random

/**
 * Very fine film grain. Screens show colours in 256 steps, so a big, slow gradient (dark
 * red fading to near-black over the whole screen) turns into visible stripes ("banding").
 * Sprinkling a tiny bit of random light/dark noise on top hides those steps; at this
 * strength the eye doesn't see the grain itself.
 */
private val grainBrush: ShaderBrush by lazy {
    val size = 96
    val random = Random(7)
    val pixels = IntArray(size * size) {
        val a = random.nextInt(256)
        // Half the pixels a touch lighter, half a touch darker, so the average colour doesn't shift.
        if (random.nextBoolean()) (a shl 24) or 0xFFFFFF else (a shl 24)
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/** Draws the grain over the whole draw area. [alpha] ≈ 0.04 is enough to hide banding. */
fun DrawScope.drawGrain(alpha: Float = 0.04f) {
    drawRect(grainBrush, alpha = alpha)
}
