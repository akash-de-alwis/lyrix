package com.aura.music.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/** The slowed + reverb on/off button in the notification (and lock screen). */
object EffectCommands {
    const val ACTION_TOGGLE = "com.aura.music.TOGGLE_SOUND_EFFECT"
    val Toggle = SessionCommand(ACTION_TOGGLE, Bundle.EMPTY)
}
