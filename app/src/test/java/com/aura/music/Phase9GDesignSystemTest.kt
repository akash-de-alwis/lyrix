package com.aura.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.aura.music.ui.library.defaultPlaylistName
import com.aura.music.ui.theme.ArtworkGradients
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9G: the design-system tokens and the "My playlist #N" suggestion. */
class Phase9GDesignSystemTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private val pattern: (Int) -> String = { "My playlist #$it" }

    @Test
    fun suggestsTheNextNumber() {
        assertEquals("My playlist #1", defaultPlaylistName(emptyList(), pattern))
        assertEquals("My playlist #3", defaultPlaylistName(listOf("Gym", "Chill"), pattern))
    }

    @Test
    fun skipsNamesAlreadyTaken() {
        // Two playlists, one already called "#3" (any capitalisation): the suggestion moves on to #4.
        assertEquals("My playlist #4", defaultPlaylistName(listOf("Gym", "my PLAYLIST #3"), pattern))
        assertEquals("My playlist #5", defaultPlaylistName(listOf("My playlist #3", "My playlist #4"), pattern))
    }

    @Test
    fun textStrengthsAreReadable() {
        val bg = AuraPalettes.Aura.background
        for (surface in listOf(bg, AuraPalettes.Aura.surface1, AuraPalettes.Aura.surface2)) {
            assertTrue(contrast(AuraTones.TextSecondary.compositeOver(surface), surface) >= 4.5f)
            // Placeholders / hints (white 50%) still clear 4.5:1 on the page and on dialogs.
            assertTrue(contrast(AuraTones.TextTertiary.compositeOver(surface), surface) >= 4.5f)
        }
    }

    @Test
    fun buttonsKeepWhiteTextReadable() {
        assertTrue("Delete pill", contrast(Color.White, AuraTones.Destructive) >= 4.5f)
        // The accent pill uses bold 14 sp labels (large-text rule: 3:1).
        assertTrue("Accent pill", contrast(Color.White, AuraPalettes.Aura.accent) >= 3f)
        // Soft red error text on the dialog card.
        assertTrue("Error text", contrast(AuraTones.Error, AuraPalettes.Aura.surface2) >= 4.5f)
    }

    @Test
    fun surfacesAreNeutralGrey() {
        for (c in listOf(AuraPalettes.Aura.background, AuraPalettes.Aura.surface1, AuraPalettes.Aura.surface2, AuraPalettes.Aura.surface3)) {
            assertEquals("no tint in $c", c.red, c.green, 0.002f)
            assertEquals("no tint in $c", c.green, c.blue, 0.002f)
        }
    }

    @Test
    fun placeholderCoversAreDeepEnoughForTheFaintNote() {
        // The empty-playlist cover's music note is white at 30%: the gradient must stay dark.
        for ((start, end) in ArtworkGradients) {
            assertTrue("start $start too light", start.luminance() < 0.12f)
            assertTrue("end $end too light", end.luminance() < 0.03f)
        }
    }
}
