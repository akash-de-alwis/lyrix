package com.aura.music.data.downloads

import com.aura.music.data.youtube.AudioStreamPicker
import com.aura.music.data.youtube.NoPlayableAudioException
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.model.AudioQuality
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FilterInputStream
import java.io.InputStream

/** Fresh audio links for one song from YouTube, picked by the download quality. */
class YouTubeLinkSource(
    private val youtube: YouTubeClient,
    private val videoId: String,
    private val quality: AudioQuality,
) : LinkSource {
    override suspend fun fresh(keepItag: Int?): StreamLink {
        val candidates = youtube.resolveStreams(videoId).candidates
        val pick = keepItag?.let { itag -> candidates.firstOrNull { it.itag != 0 && it.itag == itag && it.isDirectLink } }
            ?: AudioStreamPicker.pick(candidates, quality)
            ?: throw NoPlayableAudioException(videoId)
        return StreamLink(
            url = pick.url,
            itag = pick.itag,
            // YouTube writes the file size into the link ("clen=").
            totalBytes = pick.url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull() ?: 0L,
            extension = if (pick.isOpus) "webm" else "m4a",
            bitrate = pick.bitrate,
        )
    }
}

/**
 * Fetches byte ranges with the player's YouTube-speaking network client (see
 * YouTubeStreamInterceptor: it moves the range into the link the way YouTube's apps do).
 */
class OkHttpRangeFetcher(private val http: OkHttpClient) : RangeFetcher {
    override fun open(url: String, from: Long, toInclusive: Long): InputStream {
        val range = if (toInclusive >= 0) "bytes=$from-$toInclusive" else "bytes=$from-"
        val request = Request.Builder().url(url).header("Range", range).build()
        val call = http.newCall(request)
        val response = call.execute()
        if (response.code != 200 && response.code != 206) {
            response.close()
            throw HttpStatusException(response.code)
        }
        // A "200" to a range request from somewhere other than byte 0 would be the whole
        // file again: refuse it rather than corrupt the download.
        if (response.code == 200 && from > 0) {
            response.close()
            throw java.io.IOException("Server ignored the byte range")
        }
        val stream = response.body.byteStream()
        return object : FilterInputStream(stream) {
            override fun close() {
                response.close()
            }
        }
    }
}
