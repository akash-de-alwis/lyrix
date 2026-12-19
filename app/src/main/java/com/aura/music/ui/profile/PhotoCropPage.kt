package com.aura.music.ui.profile

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.domain.model.PhotoCrop
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.theme.AuraTheme
import kotlin.math.min
import kotlin.math.roundToInt

private val CropSaver = listSaver<PhotoCrop, Float>(save = { listOf(it.zoom, it.x, it.y) }, restore = { PhotoCrop(it[0], it[1], it[2]) })

/** How wide the crop circle is on a canvas of [size]. */
private fun Density.circleFor(size: Size): Float = (min(size.width, size.height) - 32.dp.toPx()).coerceAtLeast(1f)

/**
 * Move and zoom the picture under a fixed circle (one finger drags, two fingers pinch); everything
 * outside the circle is dimmed. Drawing only reads the crop, so moving never rebuilds the page.
 */
@Composable
fun PhotoCropPage(picture: Bitmap, busy: Boolean, onCancel: () -> Unit, onUse: (PhotoCrop) -> Unit) {
    val image = remember(picture) { picture.asImageBitmap() }
    var crop by rememberSaveable(stateSaver = CropSaver) { mutableStateOf(PhotoCrop()) }
    val w = picture.width
    val h = picture.height
    val title = stringResource(R.string.crop_title)

    Column(
        Modifier
            .fillMaxSize()
            .background(AuraTheme.colors.background)
            .safeDrawingPadding()
            .semantics { paneTitle = title },
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 24.dp, end = 24.dp).semantics { heading() },
        )
        Text(
            stringResource(R.string.crop_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = AuraTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp, start = 24.dp, end = 24.dp),
        )

        // Screen readers can't drag or pinch: they get the same moves as actions.
        fun step(label: String, zoomBy: Float = 1f, dx: Float = 0f, dy: Float = 0f) = CustomAccessibilityAction(label) {
            crop = crop.moved(w, h, 100f, panX = dx, panY = dy, zoomBy = zoomBy)
            true
        }
        val description = stringResource(R.string.crop_picture)
        val actions = listOf(
            step(stringResource(R.string.crop_zoom_in), zoomBy = 1.25f),
            step(stringResource(R.string.crop_zoom_out), zoomBy = 0.8f),
            step(stringResource(R.string.crop_left), dx = -15f),
            step(stringResource(R.string.crop_right), dx = 15f),
            step(stringResource(R.string.crop_up), dy = -15f),
            step(stringResource(R.string.crop_down), dy = 15f),
        )
        Canvas(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(picture) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val area = Size(size.width.toFloat(), size.height.toFloat())
                        crop = crop.moved(
                            w, h, circleFor(area), pan.x, pan.y, zoom,
                            // (centroid = where the fingers were before this step)
                            fromX = centroid.x - area.width / 2,
                            fromY = centroid.y - area.height / 2,
                        )
                    }
                }
                .semantics {
                    contentDescription = description
                    customActions = actions
                },
        ) {
            val circle = circleFor(size)
            val scale = crop.scale(w, h, circle)
            drawImage(
                image,
                dstOffset = IntOffset((center.x - crop.x * w * scale).roundToInt(), (center.y - crop.y * h * scale).roundToInt()),
                dstSize = IntSize((w * scale).roundToInt(), (h * scale).roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
            val hole = Path().apply { addOval(Rect(center, circle / 2)) }
            clipPath(hole, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.65f)) }
            drawCircle(Color.White, radius = circle / 2, style = Stroke(2.dp.toPx()))
        }

        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                AuraButton(stringResource(R.string.action_cancel), onCancel, Modifier.weight(1f), style = AuraButtonStyle.Secondary)
                AuraButton(stringResource(R.string.crop_use), { onUse(crop) }, Modifier.weight(1f), loading = busy)
            }
        }
    }
}
