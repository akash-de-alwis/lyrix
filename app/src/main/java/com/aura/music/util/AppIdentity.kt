package com.aura.music.util

import com.aura.music.BuildConfig

/**
 * How the app introduces itself to outside services (LRCLIB lyrics, Wikipedia).
 * The product is called LYRIX; the code package still says "aura" on purpose (see CLAUDE.md).
 */
object AppIdentity {
    /** The product name, exactly as the owner writes it. */
    const val NAME = "LYRIX"

    /** e.g. "LYRIX/0.1.0 (Android; personal music player)". */
    val USER_AGENT: String = "$NAME/${BuildConfig.VERSION_NAME} (Android; personal music player)"
}
