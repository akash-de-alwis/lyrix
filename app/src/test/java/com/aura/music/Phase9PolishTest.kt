package com.aura.music

import com.aura.music.data.backup.BackupRepository
import com.aura.music.domain.model.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9: the "Reduce animations" setting. (The visualiser's analyser was replaced by BassMeter in Phase 9C.) */
class Phase9PolishTest {

    @Test
    fun `reduce animations is off by default and survives a backup`() {
        assertFalse(AppSettings().reduceAnimations)
        val json = BackupRepository.json
        val on = AppSettings(reduceAnimations = true)
        val back = json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), on))
        assertTrue(back.reduceAnimations)
        // Backups made before Phase 9 don't have the field: it just stays off.
        assertFalse(json.decodeFromString(AppSettings.serializer(), "{}").reduceAnimations)
    }
}
