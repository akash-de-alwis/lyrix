package com.aura.music.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// Corner roundness for everything. Bigger number = rounder corners.
val AuraShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),  // tiny badges
    small = RoundedCornerShape(8.dp),       // small artwork, list thumbnails
    medium = RoundedCornerShape(12.dp),     // cards, mini-player
    large = RoundedCornerShape(18.dp),      // genre tiles, big cards
    extraLarge = RoundedCornerShape(28.dp), // sheets, dialogs
)

/** Fully round ends, for chips, pills and the search bar. */
val PillShape = RoundedCornerShape(percent = 50)
