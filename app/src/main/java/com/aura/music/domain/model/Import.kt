package com.aura.music.domain.model

import kotlinx.serialization.Serializable

/** Where one imported playlist is up to. */
enum class ImportStatus {
    /** Songs are being looked up on YouTube, one by one. */
    Matching,

    /** Every song was looked up; waiting for the owner to check and save. */
    Ready,

    /** Saved as one of the owner's playlists. */
    Saved,
}

/** What was found on YouTube for one song from the CSV file. */
enum class MatchStatus {
    /** Not looked up yet. */
    Pending,

    /** A clear match (same title, artist and length). Used without asking. */
    Matched,

    /** Probably right, but the owner should check (top 3 shown). */
    Uncertain,

    /** Nothing close was found (any results are still shown to pick from). */
    NotFound,
}

/** One song as listed in the Spotify export. */
data class SpotifyTrack(
    val title: String,
    val artists: List<String>,
    val album: String,
    /** 0 if the file didn't say. */
    val durationMs: Long,
)

/** A YouTube song offered for a Spotify song, with how well it matches (0–1). */
@Serializable
data class MatchCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
    val score: Float,
    /** The official audio upload (YouTube Music "song"), not a music video or a fan upload. */
    val official: Boolean = false,
) {
    fun toSong() = Song(id, title, artist, durationMs, artworkUrl)
}

/** One Spotify playlist being imported, for the Import screen. */
data class ImportJob(
    val id: Long,
    val name: String,
    val total: Int,
    val done: Int,
    /** Songs that still need the owner's check. */
    val toCheck: Int,
    val status: ImportStatus,
    val playlistId: Long?,
)

/** One row of the review screen. */
data class ImportItem(
    val position: Int,
    val track: SpotifyTrack,
    val status: MatchStatus,
    val candidates: List<MatchCandidate>,
    /** The song that will be saved (null = left out). */
    val chosenId: String?,
    val reviewed: Boolean,
    /** The lookup itself failed (YouTube error), as opposed to "nothing found". */
    val lookupFailed: Boolean = false,
) {
    /** Still needs the owner to pick (or skip). */
    val needsCheck: Boolean get() = (status == MatchStatus.Uncertain || status == MatchStatus.NotFound) && !reviewed

    /** What will go into the playlist: the owner's pick, or for a clear match the top result. */
    val chosen: MatchCandidate? get() = candidates.firstOrNull { it.id == chosenId }
}
