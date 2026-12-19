package com.aura.music.domain.model

/** The kinds of ready-made mixes on Home. */
enum class MixKind { Daily, Because, BecauseLike }

/**
 * A mix built on the phone from the owner's own listening (no account, nothing sent anywhere
 * except the YouTube lookups needed to find similar songs).
 *  - [MixKind.Daily]: "Daily Mix [number]", [artists] are its main artists.
 *  - [MixKind.Because]: "Because you listened to [seedTitle]" (by [seedArtist]).
 *  - [MixKind.BecauseLike]: "Because you like [seedTitle]" (an artist, genre or language chosen in the setup).
 */
data class SmartMix(
    val id: String,
    val kind: MixKind,
    val number: Int,
    val seedTitle: String,
    val seedArtist: String,
    val artists: List<String>,
    val coverUrls: List<String>,
    val songs: List<Song>,
)
