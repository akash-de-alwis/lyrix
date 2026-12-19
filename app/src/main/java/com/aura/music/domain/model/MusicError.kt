package com.aura.music.domain.model

import java.io.IOException

/** The kinds of problem the app explains to the owner in plain words. */
enum class ErrorKind {
    /** The phone is offline or YouTube could not be reached. */
    NoInternet,

    /** The video was removed, made private, or is blocked in this country. */
    VideoUnavailable,

    /** YouTube only shows this video to signed-in adults. */
    AgeRestricted,

    /** YouTube is asking to prove we are not a robot (too many requests). Usually clears up later. */
    BlockedByYouTube,

    /** YouTube changed something and the extractor can no longer read it. Needs a library update. */
    ExtractorFailed,

    /** "Stream on Wi-Fi only" is on, and the phone is on mobile data. */
    WifiOnly,

    Unknown,
}

/**
 * An error that already knows which [ErrorKind] it is. It is an [IOException] so
 * the media player treats it as a normal "couldn't load" problem.
 */
class MusicException(val kind: ErrorKind, cause: Throwable? = null) :
    IOException("${kind.name}: ${cause?.message ?: ""}", cause)

/** Finds the [ErrorKind] buried anywhere in an exception chain, or null. */
fun Throwable.musicErrorKind(): ErrorKind? =
    generateSequence(this) { it.cause }.take(12).filterIsInstance<MusicException>().firstOrNull()?.kind
