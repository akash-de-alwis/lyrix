package com.aura.music.player

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.aura.music.domain.model.Song

/**
 * Songs are put in the queue with a made-up address like "aura-yt://dQw4w9WgXcQ".
 * Only when the player actually starts loading is that swapped for a real,
 * fresh YouTube link (see [PlaybackService]). That way an expired link is never stored.
 */
const val YOUTUBE_SCHEME = "aura-yt"

fun youtubeUri(videoId: String): Uri = "$YOUTUBE_SCHEME://$videoId".toUri()

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(youtubeUri(id))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(artworkUrl?.toUri())
            .setDurationMs(durationMs.takeIf { it > 0 })
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build(),
    )
    .build()

fun MediaItem.toSong(): Song = Song(
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    durationMs = mediaMetadata.durationMs ?: 0,
    artworkUrl = mediaMetadata.artworkUri?.toString(),
)
