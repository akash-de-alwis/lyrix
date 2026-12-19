package com.aura.music.ui.components

import com.aura.music.ui.theme.AuraTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.LocalGlass
import kotlinx.coroutines.delay

/** One short message ("Added to queue"). [id] makes the same text shown twice count as new. */
data class Notice(val text: String, val icon: ImageVector? = null, val long: Boolean = false, val id: Long = System.nanoTime())

/**
 * Short messages at the bottom of the screen. Any screen calls [show]; a host draws them.
 * A newer message replaces the one showing.
 */
@Stable
class AuraNotices {
    var current by mutableStateOf<Notice?>(null)
        private set

    fun show(text: String, icon: ImageVector? = null, long: Boolean = false) {
        current = Notice(text, icon, long)
    }

    internal fun clear(notice: Notice) {
        if (current?.id == notice.id) current = null
    }
}

/** The app's message board (provided by the app frame). */
val LocalNotices = staticCompositionLocalOf { AuraNotices() }

/**
 * Draws [notices] as a LYRIX snackbar: a dark grey card with 8 dp corners and white text,
 * rising in from below. Stays 2.5 s (4 s for long ones). Screen readers announce it.
 */
@Composable
fun AuraSnackbarHost(notices: AuraNotices, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    val notice = notices.current
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(if (notice.long) 4_000 else 2_500)
            notices.clear(notice)
        }
    }
    AnimatedContent(
        targetState = notice,
        contentKey = { it?.id },
        transitionSpec = {
            val enter = if (reduce) fadeIn(tween(120)) else fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 } + scaleIn(initialScale = 0.96f)
            val exit = if (reduce) fadeOut(tween(100)) else fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 3 }
            enter togetherWith exit
        },
        contentAlignment = Alignment.BottomCenter,
        label = "snackbar",
        modifier = modifier,
    ) { shown ->
        if (shown != null) AuraSnackbar(shown.text, shown.icon) else Box(Modifier.fillMaxWidth())
    }
}

/** The look of one message. */
@Composable
fun AuraSnackbar(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val glass = LocalGlass.current.isGlass
    val shape = RoundedCornerShape(if (glass) 18.dp else 8.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .then(
                if (glass) {
                    // Glass: floats over sharp content with no blur under it, so a stronger frosted tint.
                    Modifier.glassSurface(shape, GlassTier.Floating, shadow = 16.dp)
                } else {
                    Modifier
                        .dropShadow(shape) {
                            radius = 16.dp.toPx()
                            color = Color.Black
                            alpha = 0.5f
                        }
                        .clip(shape)
                        .background(AuraTheme.colors.snackbar)
                },
            )
            .heightIn(min = 48.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AuraIconSize.Small))
            Spacer(Modifier.width(12.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White)
    }
}
