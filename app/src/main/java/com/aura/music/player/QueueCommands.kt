package com.aura.music.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/**
 * Extra commands the app can send to [PlaybackService] beyond the standard
 * play/pause/skip ones. Only the app itself is allowed to use them.
 */
object QueueCommands {
    /**
     * Move a song in the queue, counted in play order (what the queue screen shows).
     * With shuffle off this is a normal move; with shuffle on it changes the shuffled order.
     */
    const val ACTION_MOVE = "com.aura.music.MOVE_IN_PLAY_ORDER"
    const val ARG_FROM = "from"
    const val ARG_TO = "to"

    val Move = SessionCommand(ACTION_MOVE, Bundle.EMPTY)

    fun moveArgs(from: Int, to: Int) = Bundle().apply {
        putInt(ARG_FROM, from)
        putInt(ARG_TO, to)
    }
}
