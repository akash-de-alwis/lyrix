package com.aura.music.data.profile

import android.content.Context
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aura.music.domain.model.Profile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val Context.profileStore by preferencesDataStore(
    name = "profile",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** [setupDone] = the first-run setup has been finished once, so it doesn't show by itself again. */
data class ProfileState(val profile: Profile, val setupDone: Boolean)

/**
 * The owner's nickname, photo and interests, and whether the first-run setup was done.
 * Kept in a small settings file of its own ("profile"), which Android's cloud backup skips:
 * nothing here is ever uploaded.
 */
class ProfileRepository(context: Context, val photos: ProfilePhotos) {
    private val store = context.applicationContext.profileStore
    private val _state = MutableStateFlow<ProfileState?>(null)

    /** null for the few milliseconds until the saved profile has been read. */
    val state: StateFlow<ProfileState?> = _state.asStateFlow()

    val current: Profile get() = _state.value?.profile ?: Profile()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val saved = runCatching {
                val prefs = store.data.first()
                val profile = prefs[ProfileKey]?.let { text -> runCatching { json.decodeFromString<Profile>(text) }.getOrNull() } ?: Profile()
                ProfileState(profile.copy(photo = profile.photo?.takeIf { photos.file(it).exists() }), prefs[SetupDone] ?: false)
            }.getOrElse { ProfileState(Profile(), setupDone = false) }
            _state.compareAndSet(null, saved)
        }
    }

    suspend fun await(): Profile = state.filterNotNull().first().profile

    /**
     * Saves the profile. [finishSetup] = don't show the first-run setup again.
     * [cleanUp] = delete photos it no longer uses (the setup waits with that until it closes,
     * because Back and Skip can still return to the old photo).
     */
    suspend fun save(profile: Profile, finishSetup: Boolean = false, cleanUp: Boolean = true) {
        await()
        val next = ProfileState(profile, setupDone = finishSetup || _state.value?.setupDone == true)
        _state.value = next
        try {
            store.edit {
                it[ProfileKey] = json.encodeToString(profile)
                it[SetupDone] = next.setupDone
            }
            if (cleanUp) withContext(Dispatchers.IO) { photos.deleteAllExcept(profile.photo) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // (A full disk: the new profile still works until the app is closed.)
            Log.w("Profile", "Couldn't save the profile", e)
        }
    }

    private companion object {
        val ProfileKey = stringPreferencesKey("profile")
        val SetupDone = booleanPreferencesKey("setup_done")
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
