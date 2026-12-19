package com.aura.music.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aura.music.domain.model.AppStyle
import com.aura.music.domain.model.GlassIntensity
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.GlassLook
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Live glass really blurs on Android 12+: black/white stripes behind every panel must come
 * out as an even grey, wherever the panel sits (several panels at once, like the bottom bar,
 * the mini-player and a top bar), and nothing must leak through sharp.
 */
@RunWith(AndroidJUnit4::class)
class GlassBlurProbeTest {
    @get:Rule
    val rule = createComposeRule()

    private fun Modifier.stripes() = drawBehind {
        val w = 8.dp.toPx()
        var x = 0f
        var i = 0
        while (x < size.width) {
            drawRect(if (i % 2 == 0) Color.Black else Color.White, Offset(x, 0f), Size(w, size.height))
            x += w
            i++
        }
    }

    @Test
    fun everyLivePanelBlurs() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        val look = GlassLook.resolve(AppStyle.Glass, GlassIntensity.Medium, false, false, Build.VERSION.SDK_INT, false, false)
        val places = listOf(10 to 20, 130 to 20, 250 to 20, 10 to 200, 130 to 200, 250 to 200, 10 to 380, 250 to 380)
        rule.setContent {
            AuraTheme(glass = look) {
                val backdrop = rememberGlassBackdrop()
                Box(Modifier.fillMaxSize().background(Color.Gray)) {
                    Box(Modifier.fillMaxSize().glassSource(backdrop).stripes())
                    places.forEachIndexed { i, (x, y) ->
                        Box(
                            Modifier.offset(x.dp, y.dp).size(100.dp, 100.dp)
                                .glassSurface(RoundedCornerShape(24.dp), GlassTier.Live, source = backdrop)
                                .testTag("p$i"),
                        )
                    }
                    // Full width at the bottom, like the bar.
                    Box(
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).fillMaxWidth().height(64.dp)
                            .padding(horizontal = 8.dp)
                            .glassSurface(RoundedCornerShape(32.dp), GlassTier.Live, source = backdrop)
                            .testTag("bar"),
                    )
                }
            }
        }
        rule.waitForIdle()
        val tags = places.indices.map { "p$it" } + "bar"
        for (tag in tags) {
            val px = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
            var lo = 1f
            var hi = 0f
            val y = px.height / 2
            for (x in px.width / 12 until px.width * 11 / 12) {
                val l = px[x, y].red
                lo = minOf(lo, l)
                hi = maxOf(hi, l)
            }
            // Sharp stripes would read 0..1 (under the tint about 0..0.6); blurred: within a few %.
            assertTrue("$tag not blurred: $lo..$hi", hi - lo < 0.08f)
        }
    }

    /**
     * Same as the app: the page is a scrolling list of separately layered rows (and a
     * hardware picture) inside an animated container; the bar must still blur all of it.
     */
    @Test
    fun blursChildLayers() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        val look = GlassLook.resolve(AppStyle.Glass, GlassIntensity.Medium, false, false, Build.VERSION.SDK_INT, false, false)
        rule.setContent {
            AuraTheme(glass = look) {
                Crossfade(targetState = 1, label = "page") { _ ->
                    val backdrop = rememberGlassBackdrop()
                    Box(Modifier.fillMaxSize().background(Color.Gray)) {
                        LazyColumn(Modifier.fillMaxSize().glassSource(backdrop)) {
                            item {
                                val picture = remember {
                                    val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                                    b.eraseColor(android.graphics.Color.RED)
                                    b.copy(Bitmap.Config.HARDWARE, false).asImageBitmap()
                                }
                                Image(picture, contentDescription = null, modifier = Modifier.size(100.dp))
                            }
                            items(40) { Box(Modifier.fillMaxWidth().height(60.dp).graphicsLayer { alpha = 1f }.stripes()) }
                        }
                        Box(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).fillMaxWidth().height(64.dp)
                                .padding(horizontal = 8.dp)
                                .glassSurface(RoundedCornerShape(32.dp), GlassTier.Live, source = backdrop)
                                .testTag("bar"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        Thread.sleep(300) // the re-blur after the first frame
        val px = rule.onNodeWithTag("bar").captureToImage().toPixelMap()
        var lo = 1f
        var hi = 0f
        for (x in px.width / 12 until px.width * 11 / 12) {
            val l = px[x, px.height / 2].red
            lo = minOf(lo, l)
            hi = maxOf(hi, l)
        }
        assertTrue("child layers not blurred: $lo..$hi", hi - lo < 0.08f)
    }
}
