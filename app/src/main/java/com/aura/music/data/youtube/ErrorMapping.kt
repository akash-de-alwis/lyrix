package com.aura.music.data.youtube

import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.MusicException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Works out what went wrong, so the screen can say it in plain words.
 * [isOnline] lets us blame the connection whenever the phone has no internet at all.
 */
fun classifyError(error: Throwable, isOnline: Boolean = true): ErrorKind {
    val chain = generateSequence(error) { it.cause }.take(12).toList()
    chain.firstNotNullOfOrNull { (it as? MusicException)?.kind }?.let { return it }

    // Order matters: the most specific YouTube reasons first.
    return when {
        chain.any { it is AgeRestrictedContentException } -> ErrorKind.AgeRestricted
        chain.any { it is ReCaptchaException || it is SignInConfirmNotBotException } -> ErrorKind.BlockedByYouTube
        chain.any { it is ContentNotAvailableException } -> ErrorKind.VideoUnavailable
        !isOnline -> ErrorKind.NoInternet
        chain.any { it.isNetworkProblem() } -> ErrorKind.NoInternet
        chain.any { it is ExtractionException } -> ErrorKind.ExtractorFailed
        else -> ErrorKind.Unknown
    }
}

private fun Throwable.isNetworkProblem(): Boolean = when (this) {
    is UnknownHostException, is ConnectException, is NoRouteToHostException,
    is InterruptedIOException, is SSLException, is SocketException -> true
    else -> false
}

/** Wraps any failure as a [MusicException] that carries its [ErrorKind]. */
fun Throwable.asMusicException(isOnline: Boolean): MusicException =
    this as? MusicException ?: MusicException(classifyError(this, isOnline), this)

/** Thrown when a video has no audio stream we can play. */
class NoPlayableAudioException(videoId: String) : IOException("No playable audio stream for $videoId")
