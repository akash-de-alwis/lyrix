package com.aura.music.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf

/**
 * The "Reduce animations" setting, readable from any screen. When true, decorative
 * motion (list entrances, the bass glow and breathing cover, pulsing glows, the slow-motion ripple,
 * parallax, the drifting header gradient) is switched off and transitions become
 * short, plain fades/slides instead of bouncy springs.
 */
val LocalReduceMotion = compositionLocalOf { false }

object AuraMotion {
    /** True when the owner asked for less motion. */
    val reduced: Boolean
        @Composable @ReadOnlyComposable get() = LocalReduceMotion.current

    /** A soft, slightly bouncy spring, or a quick plain slide when motion is reduced. */
    fun <T> gentleSpring(reduced: Boolean, stiffness: Float = 420f, damping: Float = 0.78f): AnimationSpec<T> =
        if (reduced) tween(160, easing = FastOutSlowInEasing) else spring(dampingRatio = damping, stiffness = stiffness)
}
