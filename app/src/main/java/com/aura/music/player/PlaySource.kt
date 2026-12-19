package com.aura.music.player

/** What kind of list the queue was started from (the full player shows "Playing from …"). */
enum class SourceKind { Playlist, Album, Artist, LikedSongs, RecentlyPlayed, Downloads, Mix, Search, Radio, Home, Category }

/** Where the queue came from, e.g. Playlist "Road trip" or Album "Future Nostalgia". */
data class PlaySource(val kind: SourceKind, val name: String)
