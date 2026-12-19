package com.aura.music.domain

import java.text.Normalizer
import java.util.Locale

/**
 * A simplified version of a name for comparing ("Bathiya & Santhush " and
 * "bathiya  &  santhush" are the same artist). Keeps Sinhala letters as they are.
 */
fun normalizeName(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFC)
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")
        .trim()

/**
 * The first artist of "A, B" / "A feat. B" / "A x B", for grouping songs by artist.
 * "&" is not split, because many acts are duos written that way ("Bathiya & Santhush"),
 * and neither is ", The …", which is part of a name ("Tyler, The Creator").
 */
fun primaryArtist(artist: String): String =
    artist.split(Regex("\\s*(,(?!\\s*the\\s)| feat\\.? | ft\\.? | x )\\s*", RegexOption.IGNORE_CASE))
        .firstOrNull { it.isNotBlank() }?.trim() ?: artist.trim()

/**
 * An even looser form of a name, for deciding if two artist names are the same act:
 * "Bathiya & Santhush", "Bathiya and Santhush", "Bathiya N Santhush" and
 * "Bathiya Santhush" all become "bathiyasanthush".
 */
fun looseName(name: String): String =
    normalizeName(name)
        .replace(Regex("(^|\\s)(and|n|&)(?=\\s|$)"), " ")
        .filter { it.isLetterOrDigit() }
