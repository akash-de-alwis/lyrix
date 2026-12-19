package com.aura.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Light vibrations for key actions, named by what they mean rather than by
 * Android's long constant names. They follow the phone's "touch feedback" setting.
 */
@Stable
class Haptics(private val feedback: HapticFeedback) {
    /** A light tick for a button press (play, skip, open). */
    fun tap() = feedback.performHapticFeedback(HapticFeedbackType.ContextClick)

    /** Something switched on or off (like, shuffle, repeat). */
    fun toggle(on: Boolean) =
        feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    /** A drag passed the point where letting go will do something (skip, remove, grab). */
    fun threshold() = feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)

    /** A small step while dragging (an item moved one place). */
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)

    /** A drag finished. */
    fun release() = feedback.performHapticFeedback(HapticFeedbackType.GestureEnd)

    /** A long-press opened something (a song's menu): a light, short tick rather than a heavy buzz. */
    fun longPress() = feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)

    /** A bigger action completed (queue cleared). */
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)
}

@Composable
fun rememberHaptics(): Haptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { Haptics(feedback) }
}
