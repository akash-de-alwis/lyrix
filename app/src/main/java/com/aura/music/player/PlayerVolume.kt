package com.aura.music.player

import androidx.media3.common.Player

/**
 * One place that sets the players' volume, because two features move it at once:
 * the crossfade (one song fading out while the next fades in) and the sleep
 * timer's fade-out. Each sets its own factor; the player gets them multiplied.
 * This is only the app's own volume: the phone's volume buttons are separate.
 */
class PlayerVolume(private val main: Player) {
    /** Crossfade factor for the main player (the song that's "current"). */
    var mainFade = 1f
        set(value) { field = value; apply() }

    /** The crossfade helper player (the old song's last seconds), if one is playing. */
    var helper: Player? = null
        set(value) { field = value; apply() }

    var helperFade = 0f
        set(value) { field = value; apply() }

    /** Sleep timer factor for everything. */
    var sleep = 1f
        set(value) { field = value; apply() }

    private fun apply() {
        main.volume = (mainFade * sleep).coerceIn(0f, 1f)
        helper?.volume = (helperFade * sleep).coerceIn(0f, 1f)
    }
}
