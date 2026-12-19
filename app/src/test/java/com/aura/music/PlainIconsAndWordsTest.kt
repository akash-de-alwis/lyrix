package com.aura.music

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Guards the owner's rule (CLAUDE.md): no sparkle, star or magic-wand icons or emoji, and no "magic / smart / AI" wording. */
class PlainIconsAndWordsTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
    private val sources = main.walk().filter { it.extension == "kt" || it.extension == "xml" }.toList()

    private fun linesMatching(files: List<File>, pattern: Regex): List<String> = files.flatMap { file ->
        file.readLines().filter { pattern.containsMatchIn(it) }.map { "${file.name}: ${it.trim().take(120)}" }
    }

    @Test
    fun noSparkleStarOrWandIcons() {
        val icons = Regex("""(?i:sparkle|autoawesome|magic.?wand|shooting.?star)|\bStar(Four|Half|Regular|Fill|Bold)|Icons\.\w+\.Star""")
        assertEquals(emptyList<String>(), linesMatching(sources, icons))
    }

    @Test
    fun noSparkleStarOrWandEmoji() {
        // Sparkles, four-point and eight-point stars, white/black/medium stars, glowing star, dizzy, shooting star, wand.
        val emoji = Regex("""[\x{2728}\x{2726}\x{2727}\x{2733}\x{2734}\x{2605}\x{2606}\x{2B50}\x{1F31F}\x{1F4AB}\x{1F320}\x{1FA84}]""")
        assertEquals(emptyList<String>(), linesMatching(sources, emoji))
    }

    @Test
    fun appTextUsesPlainWords() {
        val text = File(main, "res/values/strings.xml").readText()
        val shown = Regex("""<(?:string|item)\b[^>]*>(.*?)</(?:string|item)>""", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }.toList()
        val banned = Regex("""\b(magic\w*|smart\w*|sparkl\w*|AI)\b""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), shown.filter { banned.containsMatchIn(it) })
        assert(shown.size > 300) // the text really was read
    }
}
