package com.aura.music.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.appGraph
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Helpers for the before/after screenshots of mixed Sinhala + English text in the REAL app
 * (not part of the normal test run: each one is started by name with `am instrument -e class`).
 * adb can't type Sinhala, so these put real content on screen:
 *  - [prepare]: likes a real song under a mixed title, makes a playlist with a mixed name and
 *    plays the song (mini-player, notification, Liked Songs row, Library row).
 *  - [clipSinhala] / [clipMixed] / [clipEnglish]: put text on the clipboard to paste into Search.
 *  - [cleanUp]: removes the like and the playlist again.
 *  - [clearBrowseCovers]: forgets the Search tile covers.
 */
@RunWith(AndroidJUnit4::class)
class TextShowcaseTest {

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() = context.appGraph

    @Test
    fun prepare() = runBlocking {
        val song = showcaseSong()
        graph.library.setLiked(song, true)
        val id = graph.library.playlists().first().firstOrNull { it.name == PLAYLIST_NAME }?.id
            ?: graph.library.createPlaylist(PLAYLIST_NAME)
        graph.library.addToPlaylist(id, song)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { graph.player.playNow(song) }
        Thread.sleep(3_000)
    }

    @Test
    fun clipSinhala() = clip("ගම්මානේ")

    @Test
    fun clipMixed() = clip("Snapback බැන්ඩනා")

    @Test
    fun clipEnglish() = clip("starboy")

    @Test
    fun cleanUp() = runBlocking {
        graph.library.setLiked(showcaseSong(), false)
        graph.library.playlists().first().filter { it.name == PLAYLIST_NAME }.forEach { graph.library.deletePlaylist(it.id) }
    }

    /** Forgets the Browse all tile covers (to see first-load / offline tiles). */
    @Test
    fun clearBrowseCovers() {
        graph.database.openHelper.writableDatabase.execSQL("DELETE FROM browse_artwork")
    }

    private suspend fun showcaseSong(): Song {
        val found = graph.music.search("magema radha imesh sandeepa", SearchFilter.Songs) as SearchResults.Songs
        return found.items.first().copy(title = "මගේම රාධා (Magema Radha)", artist = "Imesh Sandeepa")
    }

    private fun clip(text: String) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("showcase", text))
        }
    }

    private companion object {
        const val PLAYLIST_NAME = "Snapback බැන්ඩනා mix"
    }
}
