package com.aura.music.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter

/**
 * "The tab you're already on was tapped again." The tab's main screen hears it and
 * scrolls back to the top.
 */
class TabReselect {
    private val taps = MutableSharedFlow<AuraTab>(extraBufferCapacity = 4)
    val events: SharedFlow<AuraTab> = taps.asSharedFlow()

    fun reselect(tab: AuraTab) {
        taps.tryEmit(tab)
    }
}

val LocalTabReselect = staticCompositionLocalOf { TabReselect() }

/** Runs [action] (e.g. scroll to the top) whenever [tab] is tapped while it is already showing. */
@Composable
fun OnTabReselected(tab: AuraTab, action: suspend () -> Unit) {
    val reselect = LocalTabReselect.current
    val latest by rememberUpdatedState(action)
    LaunchedEffect(reselect, tab) {
        reselect.events.filter { it == tab }.collect { latest() }
    }
}
