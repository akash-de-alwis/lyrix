package com.aura.music.ui.components

import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.LifecycleOwner
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The places a sheet may rest. [Half] exists only for sheets made with `hasHalf = true`. */
enum class SheetStop { Hidden, Half, Expanded }

/** How long a sheet may sit in between, untouched and not moving, before the safety net puts it at a stop. */
internal const val SheetSafetyNetMillis = 400L

/** A flick faster than this (share of the sheet's travel per second) moves to the next stop whatever the distance. */
private const val FlingFractionPerSecond = 1.4f

/** A springy glide with a touch of life. */
private val SheetSpring: SpringSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 420f)

/** "Reduce animations": quick and plain, no overshoot. */
private val CalmSheetSpring: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 700f)

/**
 * The ONE source of truth for a sheet's position (the lyrics panel, the queue, the Sound
 * effects panel, every menu; the player uses it too). [fraction] is 0 = hidden, 1 = fully
 * open; [SheetStop.Half] sits at [halfFraction].
 *
 * Every change goes through this class, synchronously:
 * - a drag step moves it at once ([dragBy]; it first stops any running animation),
 * - letting go ([settle]), a tap, Back, the arrow or the scrim call [animateTo], which stops
 *   whatever is running and starts ONE new animation to exactly a stop,
 * - if that animation is cancelled by anything other than a newer move (the screen going
 *   away, the list it was started from disappearing), its `finally` still puts the sheet
 *   exactly on the stop, so it can never be left in between,
 * - and a safety net (see [rememberAuraSheetState]) catches anything else.
 *
 * Why: the old lyrics panel queued each drag step for "a moment later". When the last drag
 * step and the finger lifting arrived together (normal on a phone), the late step ran after
 * the "settle" animation had started and stopped it, so the panel froze where the finger was.
 */
@Stable
class AuraSheetState internal constructor(
    private val saved: MutableState<SheetStop>,
    val hasHalf: Boolean,
    private val scope: CoroutineScope,
    private val tag: String,
    private val spring: SpringSpec<Float>,
) {
    private var progress by mutableFloatStateOf(if (saved.value == SheetStop.Hidden) 0f else 1f)

    /** 0 = hidden … 1 = fully open. Changes every frame while moving: read it only in layout/draw code. */
    val fraction: Float get() = progress

    /** Where the sheet is heading or resting. */
    val target: SheetStop get() = saved.value

    /** Heading to (or resting at) an open stop. */
    val isOpen: Boolean get() = saved.value != SheetStop.Hidden

    /** True while an animation moves the sheet. */
    var isAnimating by mutableStateOf(false)
        private set

    /** True while a finger touches the sheet (kept up to date by [sheetFingerWatcher]). */
    var fingerDown by mutableStateOf(false)
        internal set

    /** Pixels between hidden and fully open (set by the sheet's layout). */
    var travelPx: Float = 1f
        internal set(value) {
            field = value.coerceAtLeast(1f)
        }

    /** Where [SheetStop.Half] sits, as a fraction (set by the sheet's layout). */
    var halfFraction by mutableFloatStateOf(0.5f)
        private set

    /** "Reduce animations" is on. */
    var reduced: Boolean = false

    /** Set once the sheet has been asked to show; a modal sheet is only "dismissed" after that. */
    var hasShown by mutableStateOf(saved.value != SheetStop.Hidden)
        private set

    private var motion: Job? = null
    private var motionTarget: SheetStop? = null

    /** Bumped by every new move; a finishing animation only tidies up if it is still the latest. */
    private var generation = 0

    fun valueOf(stop: SheetStop): Float = when (stop) {
        SheetStop.Hidden -> 0f
        SheetStop.Half -> if (hasHalf) halfFraction else 1f
        SheetStop.Expanded -> 1f
    }

    /** The stops in order, as fractions. */
    private fun stops(): List<SheetStop> =
        if (hasHalf && halfFraction < 0.999f) listOf(SheetStop.Hidden, SheetStop.Half, SheetStop.Expanded) else listOf(SheetStop.Hidden, SheetStop.Expanded)

    /** Exactly on a stop and nothing moving it. */
    val isAtRest: Boolean get() = !isAnimating && !fingerDown && stops().any { abs(valueOf(it) - progress) < 0.0005f }

    /** In between stops with nothing moving it and no finger on it: should never last. */
    internal val isRestingInBetween: Boolean
        get() = !isAnimating && !fingerDown && stops().none { abs(valueOf(it) - progress) < 0.0005f }

    /** Shows the sheet at its first open stop (half height for sheets that have one). */
    fun open() = animateTo(if (hasHalf && halfFraction < 0.999f) SheetStop.Half else SheetStop.Expanded)

    fun expand() = animateTo(SheetStop.Expanded)

    fun close() = animateTo(SheetStop.Hidden)

    /** Jumps straight to [stop] with no animation (for example: the player was closed under it). */
    fun snapTo(stop: SheetStop) {
        stopMotion()
        setTarget(stop)
        moveTo(valueOf(stop))
    }

    /** Where a moving sheet was heading when a finger caught it (null: not caught, or dragged since). */
    private var heldTarget: SheetStop? = null

    /**
     * A finger landed on the sheet. If it is moving, hold it still under the finger (like
     * catching it): otherwise the sheet slides under a resting finger, a tap on the ⌄ arrow
     * or play/pause turns into a "drag" and the button never fires.
     */
    internal fun onFingerDown() {
        releaseVelocity = null
        if (isAnimating) {
            heldTarget = saved.value
            stopMotion()
        }
    }

    /**
     * Every finger lifted. Runs before any button or list hears about it. Caught but not
     * dragged → carry on to where it was going; moved and left in between → settle from here.
     * (A drag or a list fling that settles with its own speed right after simply takes over.)
     */
    internal fun onAllFingersUp(screenVelocityPx: Float) {
        releaseVelocity = screenVelocityPx
        val held = heldTarget
        heldTarget = null
        if (isAnimating || stops().any { abs(valueOf(it) - progress) < 0.0005f }) return
        if (held != null) animateTo(held) else settle(screenVelocityPx)
    }

    /**
     * How fast the finger was moving on the SCREEN when it lifted (down is positive), or null
     * before the first lift. Drag handlers measure speed in the sheet's own coordinates, but the
     * sheet moves with the finger, so there the finger barely moves and a flick reads as ~0.
     */
    var releaseVelocity: Float? = null
        private set

    /** Settles after a drag or a list let go: uses the on-screen speed when it is known. */
    fun settleAfterRelease(localVelocityPx: Float) = settle(releaseVelocity ?: localVelocityPx)

    /** The finger moved by [deltaPx] (down is positive). The sheet follows it right now. Returns the pixels used. */
    fun dragBy(deltaPx: Float): Float {
        heldTarget = null
        stopMotion()
        val before = progress
        moveTo(progress - deltaPx / travelPx)
        return -(progress - before) * travelPx
    }

    /**
     * The finger let go ([velocityPx] down is positive): go to the stop below or above,
     * picked by the flick if it was fast, otherwise by which one is nearer (past halfway).
     */
    fun settle(velocityPx: Float) {
        val velocity = -velocityPx / travelPx // opening is positive
        val order = stops()
        val below = order.lastOrNull { valueOf(it) <= progress + 0.0005f } ?: SheetStop.Hidden
        val above = order.firstOrNull { valueOf(it) >= progress - 0.0005f } ?: SheetStop.Expanded
        val stop = when {
            below == above -> when {
                // Resting exactly on a stop: a fast flick still moves to the next one.
                velocity > FlingFractionPerSecond -> order.getOrNull(order.indexOf(below) + 1) ?: below
                velocity < -FlingFractionPerSecond -> order.getOrNull(order.indexOf(below) - 1) ?: below
                else -> below
            }
            velocity > FlingFractionPerSecond -> above
            velocity < -FlingFractionPerSecond -> below
            else -> {
                val lo = valueOf(below)
                val hi = valueOf(above)
                if (progress - lo >= (hi - lo) * 0.5f) above else below
            }
        }
        animateTo(stop, velocity)
    }

    /**
     * The one way the sheet moves on its own: stop whatever is running, then glide to
     * exactly [stop]. Asking for the stop it is already heading to changes nothing (so a
     * second quick tap doesn't restart or reverse it).
     */
    fun animateTo(stop: SheetStop, velocity: Float = 0f) {
        val resolved = if (stop == SheetStop.Half && !(hasHalf && halfFraction < 0.999f)) SheetStop.Expanded else stop
        setTarget(resolved)
        if (motion?.isActive == true && motionTarget == resolved) return
        stopMotion()
        val end = valueOf(resolved)
        if (progress == end) return
        val token = generation
        motionTarget = resolved
        isAnimating = true
        val spec = if (reduced) CalmSheetSpring else spring
        val opening = end > progress
        // Starts right away (not "later"), so nothing can slip in between.
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                AnimationState(progress, velocity).animateTo(end, spec, sequentialAnimation = false) {
                    moveTo(value)
                    // A springy overshoot past the very ends: stop exactly at the end instead.
                    if ((opening && end >= 1f && value >= 1f) || (!opening && end <= 0f && value <= 0f)) cancelAnimation()
                }
            } finally {
                // Finished, or cancelled by something other than a newer move: always land on the stop.
                if (token == generation) {
                    moveTo(valueOf(resolved))
                    isAnimating = false
                    motion = null
                    motionTarget = null
                }
            }
        }
    }

    /** Called by the sheet's layout with its real size. */
    internal fun updateGeometry(travel: Float, half: Float) {
        travelPx = travel
        val h = half.coerceIn(0.05f, 1f)
        if (abs(h - halfFraction) < 0.0005f) return
        halfFraction = h
        // Resting at half height and the content changed size: stay exactly on the stop.
        if (saved.value == SheetStop.Half && !isAnimating && !fingerDown) moveTo(valueOf(SheetStop.Half))
    }

    /** How many times the safety net had to step in (tests check this stays 0 for normal gestures). */
    var rescues = 0
        private set

    /** The safety net: in between, untouched and not moving → put it on the nearest stop. */
    internal fun rescueIfStuck() {
        if (!isRestingInBetween) return
        rescues++
        val nearest = stops().minBy { abs(valueOf(it) - progress) }
        Log.w(tag, "Sheet sat at ${"%.3f".format(progress)} with nothing moving it; snapping to $nearest")
        snapTo(nearest)
    }

    private fun stopMotion() {
        generation++
        motion?.cancel()
        motion = null
        motionTarget = null
        isAnimating = false
    }

    private fun moveTo(value: Float) {
        progress = value.coerceIn(0f, 1f)
        updateBack()
    }

    private fun setTarget(stop: SheetStop) {
        if (stop != SheetStop.Hidden) hasShown = true
        saved.value = stop
        updateBack()
    }

    // ---- Back ----
    // A plain callback switched on and off right inside the functions above (not on the next
    // screen update, like BackHandler), so Back pressed in the same instant as a tap, or while
    // the sheet is still moving, always reaches the sheet.

    /** Something on the sheet that wants Back first (the player lets the lyrics close first). Returns true if it used it. */
    var backInterceptor: (() -> Boolean)? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (backInterceptor?.invoke() != true) close()
        }
    }
    private var backDispatcher: OnBackPressedDispatcher? = null
    private var backLifecycle: LifecycleOwner? = null

    fun attachBack(dispatcher: OnBackPressedDispatcher, lifecycleOwner: LifecycleOwner?) {
        back.remove()
        backDispatcher = dispatcher
        backLifecycle = lifecycleOwner
        addBack()
        updateBack()
    }

    fun detachBack() {
        back.remove()
        back.isEnabled = false
        backDispatcher = null
        backLifecycle = null
    }

    private fun addBack() {
        val dispatcher = backDispatcher ?: return
        val owner = backLifecycle
        if (owner != null) dispatcher.addCallback(owner, back) else dispatcher.addCallback(back)
    }

    private fun updateBack() {
        val want = isOpen || progress > 0f
        if (want == back.isEnabled) return
        if (want) {
            // Re-register so this sheet's Back sits above any page's own Back (e.g. Search typing).
            back.remove()
            addBack()
        }
        back.isEnabled = want
    }
}

/**
 * Remembers a sheet's state (its stop survives screen rotation) and runs its safety net:
 * in between for [SheetSafetyNetMillis] with no finger and no animation → nearest stop.
 */
@Composable
fun rememberAuraSheetState(
    initial: SheetStop = SheetStop.Hidden,
    hasHalf: Boolean = false,
    tag: String = "AuraSheet",
    spring: SpringSpec<Float> = SheetSpring,
): AuraSheetState {
    val saved = rememberSaveable { mutableStateOf(initial) }
    val scope = rememberCoroutineScope()
    val state = remember { AuraSheetState(saved, hasHalf, scope, tag, spring) }
    state.reduced = LocalReduceMotion.current
    LaunchedEffect(state) {
        snapshotFlow { state.isRestingInBetween }.collectLatest { stuck ->
            if (stuck) {
                delay(SheetSafetyNetMillis)
                state.rescueIfStuck()
            }
        }
    }
    return state
}

/**
 * Watches every finger on the sheet before any button or list sees it: holds a moving sheet
 * still under a finger, measures the finger's real on-screen speed, settles the sheet when the
 * last finger lifts in between, and feeds the safety net and the lyrics' "pause following while
 * touched".
 */
@Composable
fun Modifier.sheetFingerWatcher(state: AuraSheetState): Modifier {
    // Where this part of the sheet is right now, to turn finger positions into screen positions.
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return this
        .onPlaced { placed[0] = it }
        .pointerInput(state) {
            val tracker = VelocityTracker()
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        if (change != null) {
                            val coords = placed[0]?.takeIf { it.isAttached }
                            fun screenY(local: Offset) = coords?.localToWindow(local)?.y ?: local.y
                            if (change.changedToDown()) tracker.resetTracking()
                            // A phone (or a busy frame) packs several finger samples into one event: use them all.
                            change.historical.forEach { tracker.addPosition(it.uptimeMillis, Offset(0f, screenY(it.position))) }
                            tracker.addPosition(change.uptimeMillis, Offset(0f, screenY(change.position)))
                        }
                        val down = event.changes.any { it.pressed }
                        val wasDown = state.fingerDown
                        state.fingerDown = down
                        if (down && !wasDown) state.onFingerDown()
                        if (!down && wasDown) state.onAllFingersUp(tracker.calculateVelocity().y)
                    }
                }
            } finally {
                state.fingerDown = false
            }
        }
}

/**
 * Dragging this part (a handle, a header, a whole sheet) moves the sheet directly; letting
 * go settles it. The drag only starts once the finger has really moved (touch slop), even
 * while the sheet is moving: so a tap on a button inside it (the ⌄ arrow, play/pause)
 * always works mid-animation instead of being taken as "grab the sheet".
 */
@Composable
fun Modifier.sheetDrag(state: AuraSheetState, enabled: Boolean = true): Modifier {
    val dragState = rememberDraggableState { delta -> state.dragBy(delta) }
    return draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        enabled = enabled,
        onDragStopped = { velocity -> state.settleAfterRelease(velocity) },
    )
}

/**
 * Lists inside a sheet scroll first. The sheet only moves down once the list is at its very
 * top and the finger keeps going down; pushing up re-opens (or grows a half-height sheet)
 * before the list scrolls; and a fling that runs out of list at the top carries on into the
 * sheet. Letting go in between always settles through [AuraSheetState.settle].
 */
fun AuraSheetState.nestedScrollConnection(flingIntoSheet: Boolean = true): NestedScrollConnection = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y < 0f && fraction < 1f) {
            return Offset(0f, dragBy(available.y))
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f) {
            return Offset(0f, dragBy(available.y))
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        // Let go while the sheet itself was being moved: the sheet settles, the list doesn't fling.
        if (!isAtRestOnStop()) {
            settleAfterRelease(available.y)
            return available
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // The list hit its top while flinging down: the rest of the flick goes to the sheet.
        if (flingIntoSheet && available.y > 0f) {
            settle(available.y)
            return available
        }
        return Velocity.Zero
    }
}

private fun AuraSheetState.isAtRestOnStop(): Boolean =
    !isAnimating && listOf(SheetStop.Hidden, SheetStop.Half, SheetStop.Expanded).any { abs(valueOf(it) - fraction) < 0.0005f }
