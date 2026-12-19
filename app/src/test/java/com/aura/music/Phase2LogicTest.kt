package com.aura.music

import com.aura.music.data.youtube.AudioCandidate
import com.aura.music.data.youtube.AudioStreamPicker
import com.aura.music.data.youtube.ResolvedAudio
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.MusicException
import com.aura.music.domain.model.musicErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.UnknownHostException

class Phase2LogicTest {

    private fun candidate(bitrate: Int, opus: Boolean, drc: Boolean = false, original: Boolean = true, direct: Boolean = true) =
        AudioCandidate("https://x/$bitrate$opus$drc", isOpus = opus, isM4a = !opus, bitrate = bitrate, isDrc = drc, isOriginalTrack = original, isDirectLink = direct)

    @Test
    fun picksBestOpusWithinLimit() {
        val best = AudioStreamPicker.pick(
            listOf(
                candidate(50_000, opus = true),
                candidate(160_000, opus = true),
                candidate(130_000, opus = false),
                candidate(160_000, opus = true, drc = true),
                candidate(256_000, opus = false), // over the limit
            ),
        )
        assertEquals(160_000, best!!.bitrate)
        assertEquals(true, best.isOpus)
        assertEquals(false, best.isDrc)
    }

    @Test
    fun prefersM4aOnlyWhenClearlyBetter() {
        assertEquals(true, AudioStreamPicker.pick(listOf(candidate(130_000, true), candidate(140_000, false)))!!.isOpus)
        assertEquals(false, AudioStreamPicker.pick(listOf(candidate(70_000, true), candidate(128_000, false)))!!.isOpus)
    }

    @Test
    fun skipsDubbedTracksAndManifestOnlyStreams() {
        val best = AudioStreamPicker.pick(
            listOf(candidate(160_000, true, original = false), candidate(130_000, true), candidate(200_000, true, direct = false)),
        )
        assertEquals(130_000, best!!.bitrate)
        assertNull(AudioStreamPicker.pick(listOf(candidate(160_000, true, direct = false))))
    }

    @Test
    fun errorsBecomePlainKinds() {
        assertEquals(ErrorKind.AgeRestricted, classifyError(AgeRestrictedContentException("x")))
        assertEquals(ErrorKind.VideoUnavailable, classifyError(ContentNotAvailableException("x")))
        assertEquals(ErrorKind.BlockedByYouTube, classifyError(ReCaptchaException("x", "u")))
        assertEquals(ErrorKind.NoInternet, classifyError(IOException("wrap", UnknownHostException("youtube.com"))))
        assertEquals(ErrorKind.NoInternet, classifyError(ParsingException("x"), isOnline = false))
        assertEquals(ErrorKind.ExtractorFailed, classifyError(ParsingException("Could not get player response")))
        assertEquals(ErrorKind.Unknown, classifyError(IllegalStateException()))
        // An already-classified error keeps its kind even when wrapped by the player.
        val wrapped = RuntimeException("Source error", MusicException(ErrorKind.AgeRestricted))
        assertEquals(ErrorKind.AgeRestricted, classifyError(wrapped))
        assertEquals(ErrorKind.AgeRestricted, wrapped.musicErrorKind())
    }

    @Test
    fun linkExpiryIsReadFromTheLink() {
        val audio = ResolvedAudio("id", "https://r1.googlevideo.com/videoplayback?expire=1800000000&itag=251", 160_000, true)
        assertEquals(1_800_000_000_000L, audio.expiresAtMs)
        val noExpiry = ResolvedAudio("id", "https://example.com/a", 1, true, fetchedAtMs = 1_000)
        assertEquals(1_000 + 3 * 60 * 60 * 1000L, noExpiry.expiresAtMs)
    }

    @Test
    fun artworkIsUpscaled() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w544-h544-l90-rj",
            YouTubeClient.upscaleArtwork("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj"),
        )
        assertEquals("https://i.ytimg.com/vi/x/hq.jpg", YouTubeClient.upscaleArtwork("https://i.ytimg.com/vi/x/hq.jpg"))
    }
}
