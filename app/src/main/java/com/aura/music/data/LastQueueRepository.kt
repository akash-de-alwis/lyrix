package com.aura.music.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aura.music.player.SavedQueue
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

private val Context.lastQueueStore by preferencesDataStore(
    name = "last_queue",
    // A damaged file just means nothing is restored, never a crash.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Keeps the queue + position from when the app was swiped away (see [SavedQueue]). */
class LastQueueRepository(context: Context) {

    private val store = context.applicationContext.lastQueueStore

    suspend fun save(queue: SavedQueue) {
        store.edit { it[Key] = json.encodeToString(SavedQueue.serializer(), queue) }
    }

    suspend fun load(): SavedQueue? = runCatching {
        store.data.first()[Key]?.let { json.decodeFromString(SavedQueue.serializer(), it) }
    }.getOrNull()

    private companion object {
        val Key = stringPreferencesKey("queue_json")
        val json = Json { ignoreUnknownKeys = true }
    }
}
