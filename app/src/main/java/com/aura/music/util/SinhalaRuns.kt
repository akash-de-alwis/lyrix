package com.aura.music.util

/**
 * Finds the Sinhala parts of a piece of text, e.g. in "Snapback බැන්ඩනා mix" the run
 * "බැන්ඩනා". Sinhala letters are U+0D80…U+0DFF. Sinhala also uses the invisible "joiner"
 * characters (U+200D, U+200C) inside words, e.g. "ප්‍ර" in "ප්‍රේමය": those stay part of the
 * run when Sinhala letters follow them, so a word is never split in two.
 */
object SinhalaRuns {

    fun isSinhala(c: Char): Boolean = c in '඀'..'෿'

    private fun isJoiner(c: Char): Boolean = c == '‍' || c == '‌'

    fun containsSinhala(text: CharSequence): Boolean = text.any(::isSinhala)

    /** Start (inclusive) and end (exclusive) of each Sinhala run, in order. */
    fun find(text: CharSequence): List<IntRange> {
        val runs = ArrayList<IntRange>()
        var i = 0
        while (i < text.length) {
            if (!isSinhala(text[i])) {
                i++
                continue
            }
            val start = i
            while (i < text.length) {
                val c = text[i]
                when {
                    isSinhala(c) -> i++
                    isJoiner(c) && i + 1 < text.length && isSinhala(text[i + 1]) -> i++
                    else -> break
                }
            }
            runs += start until i
        }
        return runs
    }
}
