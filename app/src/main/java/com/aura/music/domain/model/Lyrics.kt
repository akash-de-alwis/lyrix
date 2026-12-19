package com.aura.music.domain.model

/** One line of time-synced lyrics. [timeMs] is the moment in the song (at normal speed) the line starts. */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * A song's lyrics. [lines] is filled when the lyrics are time-synced; otherwise
 * only [plain] is. [instrumental] songs have neither.
 */
data class Lyrics(
    val lines: List<LyricLine> = emptyList(),
    val plain: String? = null,
    val instrumental: Boolean = false,
) {
    val isSynced: Boolean get() = lines.isNotEmpty()
    val isEmpty: Boolean get() = lines.isEmpty() && plain.isNullOrBlank() && !instrumental

    /**
     * Which line is being sung at [positionMs] (song time, so it is right at any
     * playback speed), or -1 before the first line.
     */
    fun lineIndexAt(positionMs: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }
}

/**
 * Reads the ".lrc" format LRCLIB uses: "[01:23.45] words". A line may carry
 * several times ("[00:12.00][01:40.00] chorus"), and an "[offset:+250]" tag shifts
 * every line (positive = earlier, as in the format's definition).
 */
object LrcParser {
    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val offsetTag = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)

    fun parse(text: String?): List<LyricLine> {
        if (text.isNullOrBlank()) return emptyList()
        var offsetMs = 0L
        val lines = ArrayList<LyricLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            offsetTag.find(line)?.let { offsetMs = it.groupValues[1].toLongOrNull() ?: 0L }
            var rest = line
            val times = ArrayList<Long>(1)
            while (true) {
                val match = timeTag.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val (min, sec, frac) = match.destructured
                val fracMs = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                times += min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs
                rest = rest.substring(match.range.last + 1)
            }
            if (times.isEmpty()) continue // a tag like [ar:Artist], or plain text
            val words = rest.trim()
            for (t in times) lines += LyricLine((t - offsetMs).coerceAtLeast(0), words)
        }
        lines.sortBy { it.timeMs }
        // Several blank "breaks" in a row say the same thing; keep one.
        return lines.filterIndexed { i, l -> l.text.isNotEmpty() || i == 0 || lines[i - 1].text.isNotEmpty() }
            .dropWhile { it.text.isEmpty() }
            .let { it.dropLastWhile { l -> l.text.isEmpty() } + it.takeLastWhile { l -> l.text.isEmpty() }.take(1) }
    }
}
