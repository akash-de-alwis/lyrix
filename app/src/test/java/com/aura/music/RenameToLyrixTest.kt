package com.aura.music

import com.aura.music.data.backup.AuraBackup
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.backup.NotABackupException
import com.aura.music.domain.model.AppSettings
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.util.AppIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * The product is called LYRIX. Everything the owner sees says LYRIX; internal names that would
 * break updates, saved data or backups (package, database, DataStore keys, palette id "aura")
 * stay as they were.
 */
class RenameToLyrixTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
    private val dev = File(main.parentFile, "dev")

    @Test
    fun appName_isLyrixInCapitals() {
        val strings = File(main, "res/values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"app_name\">LYRIX</string>"))
        assertTrue(strings.contains("<string name=\"palette_default_name\">LYRIX</string>"))
        assertTrue(File(dev, "res/values/strings.xml").readText().contains(">LYRIX Dev<"))
    }

    @Test
    fun noVisibleTextSaysAura() {
        for (file in listOf(File(main, "res/values/strings.xml"), File(dev, "res/values/strings.xml"))) {
            val values = Regex("<string[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(file.readText())
            for (v in values) {
                assertTrue("Still says Aura: ${v.value}", !Regex("(?i)\\baura\\b").containsMatchIn(v.groupValues[1]))
            }
        }
        // Every launcher entry takes its name from app_name (no own label that could say Aura).
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertTrue(!Regex("android:label=\"[^@\"]*\"").containsMatchIn(manifest))
    }

    @Test
    fun defaultPalette_showsLyrix_butKeepsItsSavedId() {
        assertEquals("LYRIX", AuraPalettes.Aura.name)
        assertEquals("aura", AuraPalettes.Aura.id)
        assertEquals("aura", AppSettings.DEFAULT_PALETTE)
    }

    @Test
    fun backup_newNameAndOldFilesStillOpen() {
        assertEquals("lyrix-backup-2026-12-17.json", BackupRepository.fileName(LocalDate.of(2026, 12, 17)))
        assertEquals("lyrix-music-backup", AuraBackup.APP_MARK)
        // A file made by the app when it was still called Aura.
        val old = BackupRepository.parse("""{"app":"aura-music-backup","createdAt":1,"likes":[]}""")
        assertEquals("aura-music-backup", old.app)
        // A file made now.
        val now = BackupRepository.json.encodeToString(AuraBackup.serializer(), AuraBackup(app = AuraBackup.APP_MARK, createdAt = 2))
        assertEquals(2L, BackupRepository.parse(now).createdAt)
        // Anything else is still refused.
        assertThrows(NotABackupException::class.java) { BackupRepository.parse("""{"app":"something-else","createdAt":1}""") }
    }

    @Test
    fun userAgent_saysLyrixAndVersion() {
        assertEquals("LYRIX/${BuildConfig.VERSION_NAME} (Android; personal music player)", AppIdentity.USER_AGENT)
    }
}
