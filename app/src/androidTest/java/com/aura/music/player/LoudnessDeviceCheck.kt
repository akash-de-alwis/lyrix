package com.aura.music.player

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.appGraph
import com.aura.music.domain.model.Song
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 11A on-device check of volume normalising, through the REAL player (not part of
 * the normal test run; start each by name with `am instrument -e class …#name`).
 *
 *  - [findSongs]: searches the queries in `-e queries "a|b|c"` and logs the first song of each.
 *  - [playSet]: plays the songs in `-e ids "id1,id2,…"` as one queue. Each plays until
 *    `-e listen <seconds>` of the song have passed (counted in song time; default 75), then
 *    the next one is chosen, like tapping it in the queue. With `-e gapless true` the last
 *    20 s of each song are played instead, so every change is a gapless roll-over.
 *    The player itself logs what came out (tag AuraLoudness).
 */
@RunWith(AndroidJUnit4::class)
class LoudnessDeviceCheck {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val graph get() = instrumentation.targetContext.appGraph
    private val args get() = InstrumentationRegistry.getArguments()

    @Test
    fun findSongs() = runBlocking {
        val queries = args.getString("queries").orEmpty().split('|').filter { it.isNotBlank() }
        for (q in queries) {
            val song = runCatching { graph.youtube.searchSongs(q).firstOrNull() }.getOrNull()
            Log.i(TAG, "query '$q' → ${song?.id} | ${song?.title} | ${song?.artist} | ${song?.durationMs?.div(1000)} s")
        }
    }

    @Test
    fun playSet() = runBlocking {
        val ids = args.getString("ids").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val listenMs = (args.getString("listen")?.toLongOrNull() ?: 75L) * 1000
        val full = args.getString("full") == "true"
        val gapless = args.getString("gapless") == "true"

        // Optional switches for this run; the owner's own settings are put back at the end.
        val savedSettings = graph.settings.settings.filterNotNull().first()
        val savedEffects = graph.soundEffects.settings.filterNotNull().first()
        if (args.getString("forget") == "true") {
            // Forget earlier LISTENS (not scanned files), so every song is a first listen.
            graph.database.openHelper.writableDatabase.execSQL("DELETE FROM track_loudness WHERE source = 'playback'")
        }
        args.getString("effect")?.let { e ->
            graph.soundEffects.update {
                val on = e != "off"
                val base = if (on) it.withPreset(com.aura.music.domain.model.EffectPreset.valueOf(e)) else it
                base.copy(enabled = on, scope = com.aura.music.domain.model.EffectScope.AllSongs)
            }
        }
        graph.settings.update { s ->
            var n = s
            args.getString("crossfade")?.toIntOrNull()?.let { n = n.copy(crossfadeSeconds = it) }
            args.getString("normalize")?.let { n = n.copy(normalizeVolume = it == "on") }
            args.getString("level")?.let { n = n.copy(loudnessLevel = com.aura.music.domain.model.LoudnessLevel.valueOf(it)) }
            args.getString("eq")?.let {
                // "on" = a clear bass and treble lift (+6 dB at both ends) on the phone's equaliser.
                n = n.copy(equalizer = n.equalizer.copy(enabled = it == "on", preset = null, bandLevels = listOf(600, 300, 0, 300, 600)))
            }
            n
        }
        Thread.sleep(1_000)

        val songs = ids.map { id -> lookUp(id) }
        instrumentation.runOnMainSync { graph.player.playAll(songs, 0, false) }
        try {
            for ((index, song) in songs.withIndex()) {
                waitUntil(30_000) { graph.player.state.value.current?.id == song.id && graph.player.progress.value.durationMs > 0 }
                val duration = graph.player.progress.value.durationMs
                if (gapless && index < songs.lastIndex) {
                    instrumentation.runOnMainSync { graph.player.seekTo((duration - 20_000).coerceAtLeast(0)) }
                    Log.i(TAG, "song ${song.id}: rolling over from ${duration - 20_000} ms")
                    waitUntil(90_000) { graph.player.state.value.current?.id != song.id }
                    continue
                }
                if (full && index < songs.lastIndex) {
                    // Let it end by itself: the next song follows with no gap (or a crossfade).
                    waitUntil(duration * 2 + 60_000) { graph.player.state.value.current?.id != song.id }
                    Log.i(TAG, "song ${song.id} '${song.title}': played to the end ($duration ms)")
                    continue
                }
                val until = if (full) duration - 1_500 else minOf(listenMs, duration - 3_000)
                waitUntil(if (full) duration * 2 + 60_000 else listenMs * 3) { graph.player.progress.value.positionMs >= until }
                Log.i(TAG, "song ${song.id} '${song.title}': listened to ${graph.player.progress.value.positionMs} ms")
                if (index < songs.lastIndex) instrumentation.runOnMainSync { graph.player.playQueueItem(index + 1) }
            }
            instrumentation.runOnMainSync { graph.player.togglePlayPause() }
            Thread.sleep(2_000)
        } finally {
            if (args.getString("keepSettings") != "true") {
                graph.settings.update { savedSettings }
                graph.soundEffects.update { savedEffects }
                Thread.sleep(1_500) // let them be saved
            }
        }
    }

    private suspend fun lookUp(id: String): Song {
        graph.downloads.all.filterNotNull().first().firstOrNull { it.song.id == id }?.let { return it.song }
        val found = runCatching { graph.youtube.searchSongs(id) }.getOrNull().orEmpty().firstOrNull { it.id == id }
        return found ?: Song(id, id, "", 0)
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < end) Thread.sleep(250)
    }

    private companion object {
        const val TAG = "AuraLoudnessCheck"
    }
}
