package com.aura.music.util

import java.util.Locale

/** Turns milliseconds into "3:07" (or "1:02:45" for very long tracks). */
fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0) / 1000)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    } else {
        "%d:%02d".format(Locale.ROOT, minutes, seconds)
    }
}

/** The length of a whole album or playlist: "48 min" or "1 hr 5 min". */
fun formatTotalLength(ms: Long): String {
    val totalMinutes = (ms.coerceAtLeast(0) / 60_000)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "$hours hr $minutes min" else "${minutes.coerceAtLeast(1)} min"
}
