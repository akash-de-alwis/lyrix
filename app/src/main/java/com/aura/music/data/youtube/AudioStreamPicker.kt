package com.aura.music.data.youtube

import com.aura.music.domain.model.AudioQuality
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod

/** The few facts about an audio stream that matter when choosing one. Plain data so it is easy to test. */
data class AudioCandidate(
    val url: String,
    val isOpus: Boolean,
    val isM4a: Boolean,
    val bitrate: Int,
    val isDrc: Boolean,
    val isOriginalTrack: Boolean,
    val isDirectLink: Boolean,
    /** YouTube's format number (251 = best opus, 140 = AAC…). Lets a song keep its stream when the link is refreshed. */
    val itag: Int = 0,
)

object AudioStreamPicker {
    /** High: above this we gain nothing audible and just use more data. YouTube's best audio is ~160 kbps anyway. */
    const val MAX_BITRATE = 192_000

    /** Normal: the best stream at or under this (YouTube's ~70 kbps opus). */
    const val NORMAL_MAX_BITRATE = 100_000

    /**
     * Opus sounds better than AAC (m4a) at the same bitrate, so an opus stream wins
     * unless the m4a one has at least 20% more bits.
     */
    private const val OPUS_BONUS = 1.2

    fun pick(candidates: List<AudioCandidate>, quality: AudioQuality = AudioQuality.High): AudioCandidate? {
        val usable = candidates.filter { it.isDirectLink && (it.isOpus || it.isM4a) && it.url.isNotBlank() }
        if (usable.isEmpty()) return null
        // Prefer the song's original language track, and the normal (non "stable volume") version.
        val preferred = usable.filter { it.isOriginalTrack }.ifEmpty { usable }
            .let { list -> list.filter { !it.isDrc }.ifEmpty { list } }
        // Low: simply the smallest stream (opus wins a near-tie: it sounds better when small).
        if (quality == AudioQuality.Low) return preferred.minBy { it.bitrate / if (it.isOpus) OPUS_BONUS else 1.0 }
        val limit = if (quality == AudioQuality.Normal) NORMAL_MAX_BITRATE else MAX_BITRATE
        val withinLimit = preferred.filter { it.bitrate <= limit }
        return if (withinLimit.isNotEmpty()) {
            withinLimit.maxBy { it.bitrate * if (it.isOpus) OPUS_BONUS else 1.0 }
        } else {
            preferred.minBy { it.bitrate } // everything is "too good": take the smallest
        }
    }

    fun fromNewPipe(streams: List<AudioStream>): List<AudioCandidate> = streams.map { s ->
        // `bitrate` is YouTube's real figure in bits/s; `averageBitrate` is a rough table value in kbit/s.
        val bitrate = s.bitrate.takeIf { it > 0 }
            ?: s.averageBitrate.takeIf { it > 0 }?.times(1000)
            ?: 0
        AudioCandidate(
            url = s.content,
            isOpus = s.format == MediaFormat.WEBMA_OPUS,
            isM4a = s.format == MediaFormat.M4A,
            bitrate = bitrate,
            isDrc = s.itagItem?.isDrc == true,
            isOriginalTrack = s.audioTrackType == null || s.audioTrackType == AudioTrackType.ORIGINAL,
            isDirectLink = s.isUrl && s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
            itag = s.itag,
        )
    }
}
