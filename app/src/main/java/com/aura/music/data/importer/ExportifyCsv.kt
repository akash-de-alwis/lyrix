package com.aura.music.data.importer

import com.aura.music.domain.model.SpotifyTrack
import java.util.Locale

/** The file couldn't be read as a playlist export. [reason] says why, for the screen. */
class NotAPlaylistFileException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NotCsv, NoSongs, TooBig }
}

/**
 * Reads the CSV files made by Exportify (exportify.app), checked against its source code:
 *  - every value is in double quotes; a quote inside a value is written twice ("")
 *  - columns include "Track Name", "Artist Name(s)", "Album Name", "Track Duration (ms)"
 *    (older versions: "Duration (ms)"; in other languages the names are translated,
 *    so the standard column order is used as a fallback)
 *  - several artists are joined with ", " and a comma inside a name is written "\,"
 *  - the file name is the playlist name in lower case, spaces and symbols turned into "_"
 */
object ExportifyCsv {
    const val MAX_SONGS = 10_000

    /** The playlist's name from the file name: "my_chill_mix.csv" → "My chill mix". */
    fun playlistName(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        if (base.isEmpty()) return "Imported playlist"
        return base.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    fun parse(text: String): List<SpotifyTrack> {
        val rows = readCsv(text.removePrefix("﻿")).filter { row -> row.any { it.isNotBlank() } }
        if (rows.size < 2) throw NotAPlaylistFileException(if (rows.isEmpty()) NotAPlaylistFileException.Reason.NotCsv else NotAPlaylistFileException.Reason.NoSongs)
        val header = rows.first().map { it.trim().lowercase(Locale.ROOT) }
        val columns = findColumns(header, rows.drop(1)) ?: throw NotAPlaylistFileException(NotAPlaylistFileException.Reason.NotCsv)
        val tracks = rows.drop(1).mapNotNull { row ->
            val title = row.getOrNull(columns.title)?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            SpotifyTrack(
                title = title,
                artists = splitArtists(columns.artists?.let { row.getOrNull(it) }.orEmpty()),
                album = columns.album?.let { row.getOrNull(it) }?.trim().orEmpty(),
                durationMs = columns.duration?.let { row.getOrNull(it) }?.trim()?.toDoubleOrNull()?.toLong() ?: 0L,
            )
        }
        if (tracks.isEmpty()) throw NotAPlaylistFileException(NotAPlaylistFileException.Reason.NoSongs)
        if (tracks.size > MAX_SONGS) throw NotAPlaylistFileException(NotAPlaylistFileException.Reason.TooBig)
        return tracks
    }

    private data class Columns(val title: Int, val artists: Int?, val album: Int?, val duration: Int?)

    private fun findColumns(header: List<String>, body: List<List<String>>): Columns? {
        fun find(vararg names: String) = header.indexOfFirst { it in names }.takeIf { it >= 0 }
        val title = find("track name", "name", "title", "song")
        if (title != null) {
            return Columns(
                title = title,
                artists = find("artist name(s)", "artist names", "artist name", "artists", "artist"),
                album = find("album name", "album"),
                duration = find("track duration (ms)", "duration (ms)", "duration_ms", "duration")
                    ?: header.indexOfFirst { it.contains("(ms)") }.takeIf { it >= 0 },
            )
        }
        // Translated headers: recognise Exportify's standard layout by its first column,
        // which holds Spotify track links ("spotify:track:…").
        val first = body.firstOrNull()?.firstOrNull().orEmpty()
        if (first.startsWith("spotify:track:") || first.startsWith("spotify:local:")) {
            return Columns(title = 1, artists = 3, album = 5, duration = 12)
        }
        return null
    }

    /** "A, B\, C" → ["A", "B, C"]. */
    fun splitArtists(cell: String): List<String> =
        cell.split(Regex("(?<!\\\\),"))
            .map { it.replace("\\,", ",").trim() }
            .filter { it.isNotEmpty() }

    /** A small but complete CSV reader: quoted values may hold commas, quotes ("") and line breaks. */
    fun readCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val value = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        value.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    value.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row += value.toString()
                        value.clear()
                    }
                    '\r' -> Unit
                    '\n' -> {
                        row += value.toString()
                        value.clear()
                        rows += row
                        row = ArrayList()
                    }
                    else -> value.append(c)
                }
            }
            i++
        }
        if (value.isNotEmpty() || row.isNotEmpty()) {
            row += value.toString()
            rows += row
        }
        return rows
    }
}
