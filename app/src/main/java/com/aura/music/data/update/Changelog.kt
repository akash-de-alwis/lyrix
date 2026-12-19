package com.aura.music.data.update

import android.content.Context

/** One version's notes from CHANGELOG.md. */
data class ChangelogEntry(val versionName: String, val date: String?, val notes: List<String>)

/**
 * CHANGELOG.md is copied into the app when it is built (assets/CHANGELOG.md), so the
 * About screen and the "What's new" sheet show exactly what was published.
 *
 * Format (the release workflow reads the same):
 * ```
 * ## 1.0.1 - 2026-12-20
 * - One short line per change.
 * ```
 */
object Changelog {
    private val heading = Regex("""^##\s+\[?v?(\d+\.\d+\.\d+)]?\s*(?:[-–—]\s*(.+))?$""")

    fun parse(text: String): List<ChangelogEntry> {
        val out = mutableListOf<ChangelogEntry>()
        var version: String? = null
        var date: String? = null
        val notes = mutableListOf<String>()
        fun flush() {
            version?.let { out += ChangelogEntry(it, date, notes.toList()) }
            notes.clear()
        }
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd()
            val h = heading.find(line.trim())
            when {
                h != null -> {
                    flush()
                    version = h.groupValues[1]
                    date = h.groupValues[2].trim().ifEmpty { null }
                }
                line.startsWith("## ") || line.startsWith("# ") -> { flush(); version = null }
                version != null && (line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ")) ->
                    notes += line.trimStart().drop(2).trim()
                // A wrapped bullet continues on the next line.
                version != null && line.startsWith("  ") && line.isNotBlank() && notes.isNotEmpty() ->
                    notes[notes.lastIndex] = notes.last() + " " + line.trim()
            }
        }
        flush()
        return out
    }

    /** The notes for [versionName], or null if that version isn't in the file. */
    fun notesFor(entries: List<ChangelogEntry>, versionName: String): ChangelogEntry? =
        entries.firstOrNull { it.versionName == versionName.removePrefix("v") }

    /** The bundled CHANGELOG.md (empty if missing). */
    fun load(context: Context): List<ChangelogEntry> =
        runCatching { context.assets.open("CHANGELOG.md").bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())
}
