package com.aura.music.data.update

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.updateStore by preferencesDataStore(
    name = "updates",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** What the updater remembers between app starts (not part of backups: it is about this install). */
data class UpdateMemory(
    val lastCheckAt: Long = 0L,
    /** The last manifest that was read (for the Home banner and mirrors when offline). */
    val lastManifestJson: String? = null,
    val skippedVersionCode: Int = 0,
    /** The version the background check already sent a notification for (only once each). */
    val notifiedVersionCode: Int = 0,
    /** Hidden Developer option: another address for update.json. */
    val manifestOverride: String? = null,
    val developerOptions: Boolean = false,
    /** The version that ran last time; a bigger installed one means "just updated". */
    val lastRunVersionCode: Int = 0,
)

class UpdateStore(context: Context) {
    private val store = context.applicationContext.updateStore

    val memory: Flow<UpdateMemory> = store.data.map { it.toMemory() }

    suspend fun read(): UpdateMemory = runCatching { store.data.first().toMemory() }.getOrDefault(UpdateMemory())

    suspend fun checked(at: Long, manifestJson: String?) = edit {
        it[LastCheck] = at
        if (manifestJson != null) it[Manifest] = manifestJson
    }

    suspend fun skip(versionCode: Int) = edit { it[Skipped] = versionCode }
    suspend fun notified(versionCode: Int) = edit { it[Notified] = versionCode }
    suspend fun setOverride(url: String?) = edit { if (url.isNullOrBlank()) it.remove(Override) else it[Override] = url.trim() }
    suspend fun setDeveloperOptions(on: Boolean) = edit { it[DevOptions] = on }
    suspend fun ran(versionCode: Int) = edit { it[LastRun] = versionCode }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        runCatching { store.edit(block) }
    }

    private fun Preferences.toMemory() = UpdateMemory(
        lastCheckAt = this[LastCheck] ?: 0L,
        lastManifestJson = this[Manifest],
        skippedVersionCode = this[Skipped] ?: 0,
        notifiedVersionCode = this[Notified] ?: 0,
        manifestOverride = this[Override],
        developerOptions = this[DevOptions] ?: false,
        lastRunVersionCode = this[LastRun] ?: 0,
    )

    private companion object {
        val LastCheck = longPreferencesKey("last_check_at")
        val Manifest = stringPreferencesKey("last_manifest")
        val Skipped = intPreferencesKey("skipped_version_code")
        val Notified = intPreferencesKey("notified_version_code")
        val Override = stringPreferencesKey("manifest_override")
        val DevOptions = booleanPreferencesKey("developer_options")
        val LastRun = intPreferencesKey("last_run_version_code")
    }
}
