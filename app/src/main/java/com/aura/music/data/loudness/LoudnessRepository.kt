package com.aura.music.data.loudness

import android.util.Log
import com.aura.music.data.local.LoudnessDao
import com.aura.music.data.local.TrackLoudnessEntity
import com.aura.music.player.loudness.KnownLoudness
import com.aura.music.player.loudness.LiveLoudness
import com.aura.music.player.loudness.LoudnessBook
import com.aura.music.player.loudness.NormalizerConfig
import com.aura.music.player.loudness.NormalizerDsp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Remembers how loud each song is (Room table `track_loudness`), and holds what the
 * players' normalisers share at run time:
 *  - [config]: on/off and the target, read by the audio threads;
 *  - [book]: every known song's loudness in memory (loaded once at start), so a song
 *    played again gets its gain from the very first sample;
 *  - [applying]: the gain on the song playing now, for the line under the setting.
 *
 * Which measurement wins: a scanned file (the whole song) is never replaced by a
 * listen; a listen replaces an earlier listen only when it measured clearly more.
 */
class LoudnessRepository(private val dao: LoudnessDao) {
    val config = NormalizerConfig()
    val book = LoudnessBook()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loaded = CompletableDeferred<Unit>()

    private val _applying = MutableStateFlow<Float?>(null)

    /** dB applied to the song playing now, or null (off, or nothing playing). */
    val applying: StateFlow<Float?> = _applying.asStateFlow()

    fun setApplying(gainDb: Float?) {
        _applying.value = gainDb
    }

    init {
        scope.launch {
            runCatching { dao.all() }
                .onSuccess { rows -> book.putAll(rows.associate { it.songId to it.toKnown() }) }
                .onFailure { Log.w(TAG, "Could not read saved loudness: $it") }
            loaded.complete(Unit)
        }
    }

    suspend fun awaitLoaded() = loaded.await()

    /**
     * Saves what a listen measured. Needs at least [NormalizerDsp.MinSavedSeconds] of the
     * song; [durationSeconds] (0 = unknown) gives the confidence.
     */
    suspend fun savePlayback(live: LiveLoudness, durationSeconds: Float) {
        val songId = live.songId ?: return
        if (live.seconds < NormalizerDsp.MinSavedSeconds || live.measuredLufs.isNaN()) return
        awaitLoaded()
        val old = dao.get(songId)
        if (old != null && (old.source == SOURCE_FILE || live.seconds < old.measuredSeconds + BETTER_BY_SECONDS)) return
        val confidence = if (durationSeconds > 0f) (live.seconds / durationSeconds).coerceIn(0f, 0.99f) else 0.5f
        put(songId, live.measuredLufs, live.seconds, confidence, SOURCE_PLAYBACK)
        Log.i(TAG, "saved $songId: %.2f LUFS over %.0f s (%s)".format(live.measuredLufs, live.seconds, SOURCE_PLAYBACK))
    }

    /** Saves the loudness of a whole downloaded file (always wins). */
    suspend fun saveFile(songId: String, lufs: Float, seconds: Float) {
        awaitLoaded()
        put(songId, lufs, seconds, 1f, SOURCE_FILE)
        Log.i(TAG, "saved $songId: %.2f LUFS over %.0f s (%s)".format(lufs, seconds, SOURCE_FILE))
    }

    private suspend fun put(songId: String, lufs: Float, seconds: Float, confidence: Float, source: String) {
        val row = TrackLoudnessEntity(
            songId = songId,
            loudnessLufs = lufs,
            gainDb = NormalizerDsp.clampGain(config.targetLufs - lufs),
            measuredSeconds = seconds,
            confidence = confidence,
            source = source,
            measuredAt = System.currentTimeMillis(),
        )
        dao.put(row)
        book.put(songId, row.toKnown())
    }

    /** Everything, for the backup file. */
    suspend fun all(): List<TrackLoudnessEntity> = dao.all()

    /** Adds measurements from a backup, keeping whichever of the two is better. Returns how many were taken. */
    suspend fun restore(rows: List<TrackLoudnessEntity>): Int {
        awaitLoaded()
        var taken = 0
        for (row in rows) {
            if (row.songId.isBlank() || !row.loudnessLufs.isFinite() || row.loudnessLufs !in -70f..5f) continue
            val old = dao.get(row.songId)
            if (old != null && !isBetter(row, old)) continue
            dao.put(row)
            book.put(row.songId, row.toKnown())
            taken++
        }
        return taken
    }

    companion object {
        const val SOURCE_PLAYBACK = "playback"
        const val SOURCE_FILE = "file"
        private const val TAG = "AuraLoudness"

        /** A new listen must have measured this many seconds more to replace an earlier one. */
        private const val BETTER_BY_SECONDS = 10f

        fun TrackLoudnessEntity.toKnown() = KnownLoudness(loudnessLufs, measuredSeconds, confidence)

        /** Whole files beat listens; otherwise more seconds measured wins. */
        fun isBetter(new: TrackLoudnessEntity, old: TrackLoudnessEntity): Boolean = when {
            old.source == SOURCE_FILE && new.source != SOURCE_FILE -> false
            new.source == SOURCE_FILE && old.source != SOURCE_FILE -> true
            else -> new.measuredSeconds > old.measuredSeconds
        }
    }
}
