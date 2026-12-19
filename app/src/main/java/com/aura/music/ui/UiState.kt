package com.aura.music.ui

import com.aura.music.domain.model.ErrorKind

/**
 * The three situations every screen can be in. Screens show a shimmer for
 * [Loading], a friendly message with "Try again" for [Error], and the real
 * content (or an empty-state message if there is nothing) for [Success].
 */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    /** [kind] says what went wrong (no internet, video unavailable…) so it can be explained in plain words. */
    data class Error(val message: String? = null, val kind: ErrorKind? = null) : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
}
