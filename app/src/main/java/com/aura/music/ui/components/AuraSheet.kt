package com.aura.music.ui.components

import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.AuraTones
import androidx.compose.foundation.background
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.PillShape
import com.aura.music.ui.theme.LocalGlass
import com.aura.music.ui.theme.GlassPanelText

/** Lets sheet content close the sheet (it slides away first), then run something. */
@Stable
class AuraSheetScope internal constructor(private val closeWith: (() -> Unit) -> Unit) {
    /** Slides the sheet away, then runs [then] (a page, a dialog, a message…). */
    fun close(then: () -> Unit = {}) = closeWith(then)
}

/** The top corners of every partial-height sheet. */
val AuraSheetShape: Shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/** Glass sheets: 28 dp top corners. */
val GlassSheetShape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/** The default sheet colour: the palette's raised surface. */
val AuraSheetColor: Color
    @Composable @ReadOnlyComposable get() = AuraTheme.colors.surfaceRaised

/**
 * LYRIX's bottom sheet, used for every menu and panel: the same 60% scrim everywhere,
 * a slim handle, content that springs up as it lands (plain fade with Reduce
 * animations), and a safe way to act after closing: [AuraSheetScope.close] runs the
 * action only once the sheet has fully slid away, however it was closed.
 *
 * Its position lives in one [AuraSheetState] (pass your own to expand it from code),
 * so it can only ever rest fully open or fully gone.
 *
 * [fullScreen] sheets have square corners, no handle and draw under the system bars
 * (they handle the insets themselves).
 */
@Composable
fun AuraBottomSheet(
    onDismiss: () -> Unit,
    state: AuraSheetState = rememberAuraSheetState(tag = "AuraBottomSheet"),
    containerColor: Color = AuraSheetColor,
    fullScreen: Boolean = false,
    shape: Shape = if (fullScreen) RectangleShape else AuraSheetShape,
    showHandle: Boolean = !fullScreen,
    springContent: Boolean = true,
    content: @Composable ColumnScope.(AuraSheetScope) -> Unit,
) {
    val glass = LocalGlass.current.isGlass
    AuraSheetHost(
        state = state,
        onDismiss = onDismiss,
        fullScreen = fullScreen,
        surface = if (glass) {
            // Glass: rounder top corners, frosted glass over the blurred app (the palette's own tint).
            Modifier.glassSurface(if (fullScreen) RectangleShape else GlassSheetShape, GlassTier.Window, shadow = 0.dp)
        } else {
            Modifier
                .clip(shape)
                .background(containerColor)
        },
    ) { sheetScope ->
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (springContent) Modifier.sheetContentSpring() else Modifier)
                .then(if (fullScreen) Modifier else Modifier.navigationBarsPadding()),
        ) {
            if (showHandle) {
                SheetHandle(Modifier.align(Alignment.CenterHorizontally))
            }
            GlassPanelText { content(sheetScope) }
        }
    }
}

/**
 * The window, scrim and movement shared by every modal sheet (the menus, the queue, the
 * Sound effects panel). Everything that moves is worked out from [AuraSheetState.fraction]
 * while drawing: the sheet slides, the scrim fades, nothing is rebuilt.
 *
 * - Drag anywhere on the sheet, or fling it; lists inside scroll first ([nestedScrollConnection]).
 * - Back, a tap on the scrim and [AuraSheetScope.close] all close it, even mid-animation.
 * - [onDismiss] runs once, after it has fully slid away (however it was closed).
 *
 * @param halfHeight for sheets with a half stop: how much of the sheet shows there, in pixels.
 * @param maxHeight the tallest the sheet may be (default: up to the status bar; full screen when [fullScreen]).
 * @param surface the sheet's own background (clip + colour, or a glass panel).
 */
@Composable
fun AuraSheetHost(
    state: AuraSheetState,
    onDismiss: () -> Unit,
    fullScreen: Boolean = false,
    halfHeight: ((screenHeightPx: Float) -> Float)? = null,
    surface: Modifier = Modifier,
    content: @Composable BoxScope.(AuraSheetScope) -> Unit,
) {
    val latestDismiss by rememberUpdatedState(onDismiss)
    // What to do once the sheet is gone, and whether onDismiss already ran (it must run once).
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var finished by remember { mutableStateOf(false) }
    var measured by remember { mutableStateOf(false) }
    val sheetScope = remember(state) {
        AuraSheetScope { then ->
            if (pending == null && !finished) {
                pending = then
                state.close()
            }
        }
    }
    // Slide in once the sheet knows its size.
    LaunchedEffect(state) {
        snapshotFlow { measured }.first { it }
        if (!state.hasShown) state.open()
    }
    // Gone: it was shown, it is now exactly hidden and nothing moves it.
    LaunchedEffect(state) {
        snapshotFlow { state.hasShown && state.target == SheetStop.Hidden && state.fraction <= 0f && !state.isAnimating }
            .first { it }
        if (!finished) {
            finished = true
            val action = pending
            pending = null
            latestDismiss()
            action?.invoke()
        }
    }
    val nested = remember(state) { state.nestedScrollConnection() }

    // Glass: the app behind blurs in step with the scrim (Android 12+, where the phone allows it).
    val blurStrength = remember(state) {
        {
            val firstOpen = state.valueOf(SheetStop.Half).coerceAtLeast(0.05f)
            (state.fraction / firstOpen).coerceIn(0f, 1f)
        }
    }
    AuraFullScreenWindow(onDismissRequest = { state.close() }, dismissOnBackPress = false, blurBehind = blurStrength) {
        val scrim = glassScrim()
        // Back: the sheet's own callback, on the dialog window's dispatcher (switched on synchronously).
        val view = LocalView.current
        DisposableEffect(state, view) {
            view.findViewTreeOnBackPressedDispatcherOwner()?.let { state.attachBack(it.onBackPressedDispatcher, null) }
            onDispose { state.detachBack() }
        }
        val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current)
        Box(Modifier.fillMaxSize()) {
            // The scrim: fades in with the sheet (fully dark once the first open stop is reached).
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = blurStrength() }
                    .background(scrim)
                    .pointerInput(state) { detectTapGestures { state.close() } },
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    .layout { measurable, constraints ->
                        val screen = constraints.maxHeight
                        val maxH = if (fullScreen) screen else (screen - statusTop).coerceAtLeast(0)
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = if (fullScreen) maxH else 0, maxHeight = maxH),
                        )
                        val h = placeable.height.toFloat().coerceAtLeast(1f)
                        val half = halfHeight?.invoke(screen.toFloat())?.let { it / h } ?: 1f
                        state.updateGeometry(h, half)
                        measured = true
                        layout(placeable.width, placeable.height) {
                            // The slide itself happens in the layer: moving never re-measures or rebuilds.
                            placeable.placeWithLayer(0, 0) {
                                translationY = (1f - state.fraction) * h
                            }
                        }
                    }
                    .sheetFingerWatcher(state)
                    .nestedScroll(nested)
                    .sheetDrag(state)
                    .then(surface)
                    // Taps on empty parts of the sheet must not reach the scrim.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                content(sheetScope)
            }
        }
    }
}

/** The slim grab handle at the top of a sheet. */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(top = 10.dp, bottom = 6.dp)
            .size(width = 36.dp, height = 4.dp)
            .clip(PillShape)
            .background(Color.White.copy(alpha = 0.25f)),
    )
}

/**
 * A menu in a sheet (playlist, album, artist and song ⋯ menus): a header with the
 * cover, name and a small subtitle, a thin line, then 56 dp rows. Scrolls on short screens.
 */
@Composable
fun AuraMenuSheet(
    onDismiss: () -> Unit,
    title: String,
    subtitle: String?,
    artwork: @Composable (Modifier) -> Unit,
    rows: @Composable ColumnScope.(AuraSheetScope) -> Unit,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    AuraBottomSheet(onDismiss = onDismiss) { sheet ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
        ) {
            artwork(Modifier.size(48.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = AuraTheme.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 12.dp),
        ) {
            rows(sheet)
        }
    }
}

/**
 * One 56 dp line of a menu: icon + label. [destructive] lines (Delete) are soft red;
 * disabled lines (offline, empty playlist) are greyed and ignore taps.
 */
@Composable
fun AuraMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
    iconTint: Color? = null,
    height: Dp = 56.dp,
) {
    val haptics = rememberHaptics()
    val color = if (destructive) AuraTones.Error else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .bouncyClickable(pressedScale = 0.98f, enabled = enabled) {
                haptics.tap()
                onClick()
            }
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .padding(horizontal = 20.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint ?: color, modifier = Modifier.size(AuraIconSize.Medium))
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
