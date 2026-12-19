package com.aura.music.ui.player

import androidx.compose.runtime.Composable
import com.aura.music.ui.components.AuraSheetState

// Maps the test's few calls onto the lyrics panel's state (kept in one place so the
// same test ran against the old code, to prove the freeze, and runs against the new code).
typealias AuraSheetStateUnderTest = AuraSheetState

@Composable
fun rememberPanelUnderTest(): AuraSheetState = rememberLyricsPanelState()

fun AuraSheetState.openPanel() = open()

fun AuraSheetState.closePanel() = close()

/** How often the 400 ms safety net had to step in: must stay 0 for every normal gesture. */
val AuraSheetState.rescueCount: Int get() = rescues
