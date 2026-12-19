package com.aura.music.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Standard gaps. Use these instead of random numbers so spacing stays consistent. */
@Immutable
data class AuraSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    /** Left/right margin of every screen. */
    val screen: Dp = 16.dp,
)

/** Fixed sizes of common pieces. */
object AuraSizes {
    /** The compact "Recently played" tiles at the top of Home. */
    val cardCompact = 108.dp
    val cardSmall = 128.dp
    val cardMedium = 144.dp
    val cardLarge = 164.dp
    val listArtwork = 56.dp
    /** Library rows use slightly bigger pictures, like the reference layout. */
    val libraryArtwork = 64.dp
    /** The floating mini-player card. */
    val miniPlayerHeight = 56.dp
    val miniPlayerArtwork = 40.dp
    /** Gap between the mini-player card and the bottom bar. */
    val miniPlayerGap = 8.dp
    /** The bottom bar, not counting the phone's gesture/button bar under it. */
    val bottomBarHeight = 56.dp
    val genreTileHeight = 100.dp
}
