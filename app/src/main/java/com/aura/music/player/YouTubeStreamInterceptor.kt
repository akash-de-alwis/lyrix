package com.aura.music.player

import com.aura.music.data.youtube.OkHttpDownloader
import okhttp3.Interceptor
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.concurrent.atomic.AtomicInteger

/**
 * Makes audio requests to YouTube's media servers look like YouTube's own apps,
 * the same way the NewPipe app does. Without this, YouTube refuses (HTTP 403) or
 * slows the download to a crawl.
 *
 * What it changes on "googlevideo.com/videoplayback" requests:
 *  1. Sends them as POST with a tiny body, like the official apps.
 *  2. Moves the byte range ("give me bytes 1000-2000") from the header into the link.
 *  3. Adds a request counter ("rn") and the right user-agent for the client that made the link.
 *
 * Moving the range into the link makes YouTube answer "200 OK" instead of
 * "206 Partial Content". The media player would then wrongly skip ahead, so the
 * answer is relabelled as the partial response it really is.
 */
class YouTubeStreamInterceptor : Interceptor {

    private val requestNumber = AtomicInteger(0)

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val url = original.url
        if (!url.host.endsWith("googlevideo.com") || !url.encodedPath.startsWith("/videoplayback")) {
            return chain.proceed(original)
        }

        val range = parseRange(original.header("Range"))
        val newUrl = url.newBuilder().apply {
            if (url.queryParameter("rn") == null) addQueryParameter("rn", requestNumber.getAndIncrement().toString())
            if (range != null && !(range.first == 0L && range.second == null)) {
                addQueryParameter("range", "${range.first}-${range.second ?: ""}")
            }
        }.build()

        val urlString = newUrl.toString()
        val builder = original.newBuilder()
            .url(newUrl)
            .removeHeader("Range")
            .post(POST_BODY.toRequestBody())
        when {
            YoutubeParsingHelper.isVisionOsStreamingUrl(urlString) ->
                builder.header("User-Agent", YoutubeParsingHelper.getVisionOsUserAgent(null))
            YoutubeParsingHelper.isWebStreamingUrl(urlString) -> builder
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", YOUTUBE_ORIGIN)
                .header("Referer", YOUTUBE_ORIGIN)
            else -> builder.header("User-Agent", OkHttpDownloader.USER_AGENT)
        }

        val response = chain.proceed(builder.build())
        if (range == null || range.first == 0L && range.second == null || response.code != 200) return response

        val length = response.body.contentLength()
        if (length < 0) return response
        val end = range.first + length - 1
        return response.newBuilder()
            .code(206)
            .message("Partial Content")
            .header("Content-Range", "bytes ${range.first}-$end/*")
            .build()
    }

    /** "bytes=100-" → (100, null);  "bytes=100-199" → (100, 199). */
    private fun parseRange(header: String?): Pair<Long, Long?>? {
        val match = header?.let { RANGE.matchEntire(it.trim()) } ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        return start to match.groupValues[2].toLongOrNull()
    }

    private companion object {
        val RANGE = Regex("bytes=(\\d+)-(\\d*)")
        const val YOUTUBE_ORIGIN = "https://www.youtube.com"

        /** The two bytes ("x" and a zero) YouTube's apps send as the request body. */
        val POST_BODY = byteArrayOf(0x78, 0)
    }
}
