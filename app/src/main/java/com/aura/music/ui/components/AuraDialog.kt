package com.aura.music.ui.components

import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.aura.music.R
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import com.aura.music.ui.theme.GlassLook
import com.aura.music.ui.theme.GlassRecipe
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.GlassPanelText
import kotlin.math.roundToInt

/** Lets dialog content close the dialog with its exit animation, then run something. */
@Stable
class AuraDialogScope internal constructor(private val closeWith: (() -> Unit) -> Unit) {
    /** Plays the closing animation, then runs [then] (usually: hide the dialog and act). */
    fun close(then: () -> Unit) = closeWith(then)
}

/**
 * The bare dialog window every LYRIX dialog and full-screen form uses: our own
 * 60% black scrim over the whole screen (status and navigation bars included) and
 * an entrance where the content scales from 0.92 to 1 while fading in. Reduce
 * animations → a plain short fade. Back and a tap on the scrim call [onDismiss].
 *
 * Why not Material's dialog: its window dims by a theme-dependent amount, can't
 * animate, and doesn't move above the keyboard on its own.
 */
@Composable
fun AuraDialogWindow(
    onDismiss: () -> Unit,
    dismissOnScrimTap: Boolean = true,
    showScrim: Boolean = true,
    content: @Composable BoxScope.(AuraDialogScope, progress: () -> Float) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val latestDismiss by rememberUpdatedState(onDismiss)
    val appear = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val dialogScope = remember {
        AuraDialogScope { then ->
            if (!closing) {
                closing = true
                scope.launch {
                    appear.animateTo(0f, tween(if (reduce) 90 else 140, easing = FastOutSlowInEasing))
                    then()
                }
            }
        }
    }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(if (reduce) 120 else 220, easing = FastOutSlowInEasing)) }

    AuraFullScreenWindow(
        onDismissRequest = { dialogScope.close { latestDismiss() } },
        blurBehind = if (showScrim) ({ appear.value }) else null,
    ) {
        val scrim = glassScrim()
        Box(Modifier.fillMaxSize()) {
            if (showScrim) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = appear.value }
                        .background(scrim)
                        .then(
                            if (dismissOnScrimTap) {
                                Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    dialogScope.close { latestDismiss() }
                                }
                            } else {
                                Modifier
                            },
                        ),
                )
            }
            content(dialogScope) { appear.value }
        }
    }
}

/**
 * A dialog window that covers the whole screen (status and navigation bars included) with
 * no dim and no system animation of its own: the content draws its own scrim and motion.
 * Shared by [AuraDialogWindow] and the bottom sheets ([AuraSheetHost]).
 *
 * @param dismissOnBackPress false when the content handles Back itself (the sheets do).
 */
@Composable
internal fun AuraFullScreenWindow(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    /**
     * Glass only: how strongly to blur the app behind this window (0–1, read every frame, e.g. the
     * scrim's fade). Android 12+ blurs the window behind when the phone allows it; otherwise the
     * content gets a darker tint instead ([LocalWindowBlur] says which).
     */
    blurBehind: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val look = LocalGlass.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = false,
        ),
    ) {
        // Make the dialog's window cover the whole screen with no dim of its own: we draw the scrim.
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                window.setDimAmount(0f)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setWindowAnimations(0) // no system fade on top of ours
                // A dialog window normally stops at the status and navigation bars; let it cover
                // them (the content keeps clear of them with inset padding).
                val attrs = window.attributes
                if (Build.VERSION.SDK_INT >= 30) attrs.fitInsetsTypes = 0
                if (Build.VERSION.SDK_INT >= 28) {
                    attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = attrs
                // Without this flag Android paints its own black strips behind the bars.
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
            }
        }
        val windowBlur = if (blurBehind != null && look.blurs) rememberWindowBlur(view, blurBehind, look) else false
        CompositionLocalProvider(LocalWindowBlur provides windowBlur, content = content)
    }
}

/**
 * True while Android blurs what is behind this dialog window. Only on Android 12+, and only
 * while the phone allows cross-window blur (it can switch that off, e.g. in battery saver or
 * on some phones entirely); the radius follows [strength] every frame, so the blur eases in
 * and out with the scrim.
 */
@Composable
private fun rememberWindowBlur(view: android.view.View, strength: () -> Float, look: GlassLook): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val window = (view.parent as? DialogWindowProvider)?.window ?: return false
    var enabled by remember { mutableStateOf(window.windowManager.isCrossWindowBlurEnabled) }
    DisposableEffect(window) {
        val listener = java.util.function.Consumer<Boolean> { enabled = it }
        window.windowManager.addCrossWindowBlurEnabledListener(listener)
        onDispose { window.windowManager.removeCrossWindowBlurEnabledListener(listener) }
    }
    val maxRadius = with(LocalDensity.current) { GlassRecipe.windowBlurRadius(look.intensity).roundToPx() }
    LaunchedEffect(enabled, maxRadius) {
        if (!enabled) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            return@LaunchedEffect
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        // Whole pixels only: the window manager is told only when the radius really changes.
        snapshotFlow { (strength().coerceIn(0f, 1f) * maxRadius).roundToInt() }.collect { radius ->
            val attrs = window.attributes
            attrs.blurBehindRadius = radius
            window.attributes = attrs
        }
    }
    return enabled
}

/** Inside a dialog or sheet window: whether the app behind it is blurred (Glass, Android 12+). */
val LocalWindowBlur = staticCompositionLocalOf { false }

/** The scrim colour behind dialogs and sheets: lighter over a blurred app (Glass), 60% black otherwise. */
@Composable
@ReadOnlyComposable
fun glassScrim(): Color =
    if (LocalGlass.current.isGlass) Color.Black.copy(alpha = GlassRecipe.scrimAlpha(LocalWindowBlur.current)) else AuraTones.Scrim

/**
 * A centred dark card: bold title, a short grey message, optional extra content
 * (a text field, a list of choices) and two equal pill buttons — Cancel (outlined)
 * and the main action (solid accent, or solid red when [destructive]).
 * Pass [confirmLabel] = null for a dialog whose choices act by themselves (only Cancel shows).
 */
@Composable
fun AuraDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String?,
    onConfirm: () -> Unit,
    message: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    dismissLabel: String = stringResource(R.string.action_cancel),
    content: (@Composable ColumnScope.(AuraDialogScope) -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    AuraDialogWindow(onDismiss = onDismiss) { dialog, progress ->
        GlassPanelText {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Column(
                Modifier
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = progress()
                        alpha = p
                        if (!reduce) {
                            val s = 0.92f + 0.08f * p
                            scaleX = s
                            scaleY = s
                        }
                    }
                    .then(
                        if (LocalGlass.current.isGlass) {
                            Modifier.glassSurface(RoundedCornerShape(28.dp), GlassTier.Window, shadow = 24.dp)
                        } else {
                            Modifier.clip(RoundedCornerShape(20.dp)).background(AuraTheme.colors.surfaceRaised)
                        },
                    )
                    // Taps on the card itself must not reach the scrim behind it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .semantics { paneTitle = title }
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 20.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = AuraTones.TextPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                if (message != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(message, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = AuraTheme.colors.textSecondary)
                }
                if (content != null) {
                    Spacer(Modifier.height(16.dp))
                    content(dialog)
                }
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    AuraButton(
                        text = dismissLabel,
                        onClick = { dialog.close(onDismiss) },
                        style = AuraButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (confirmLabel != null) {
                        AuraButton(
                            text = confirmLabel,
                            onClick = { dialog.close(onConfirm) },
                            style = if (destructive) AuraButtonStyle.Destructive else AuraButtonStyle.Primary,
                            enabled = confirmEnabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
    }
}
