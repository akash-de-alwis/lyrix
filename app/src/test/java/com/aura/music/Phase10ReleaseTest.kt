package com.aura.music

import com.aura.music.data.backup.AuraBackup
import com.aura.music.data.backup.BackupPlay
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.backup.mergedWith
import com.aura.music.data.local.PlayHistoryEntity
import com.aura.music.data.update.Changelog
import com.aura.music.data.update.UpdateConfig
import com.aura.music.data.update.UpdateManifest
import com.aura.music.data.update.UpdateRules
import com.aura.music.player.ExtractorTroubleCounter
import com.aura.music.ui.settings.LicenseList
import com.aura.music.ui.settings.LicensedLibrary
import com.aura.music.util.DeveloperInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 10: release build, in-app updater rules, changelog and About data. */
class Phase10ReleaseTest {
    private val root = listOf(File("."), File("..")).first { File(it, "CHANGELOG.md").exists() }
    private val main = File(root, "app/src/main")
    private val sha = "a".repeat(64)

    private fun manifestJson(
        code: Int = 10001,
        apk: String = "https://github.com/o/r/releases/download/v1.0.1/lyrix-1.0.1.apk",
        sha256: String = sha,
        size: Long = 5_000_000,
        min: Int = 0,
        mirrors: String = "[]",
        extra: String = "",
    ) = """{"versionName":"1.0.1","versionCode":$code,"apkUrl":"$apk","sha256":"$sha256","sizeBytes":$size,
        |"releaseNotes":["Fixed a thing.","  ",""],"minSupportedVersionCode":$min,"publishedAt":"2026-12-20T10:00:00Z",
        |"mirrors":$mirrors $extra}""".trimMargin()

    // ---------------------------------------------------------------- manifest

    @Test
    fun manifest_validIsReadAndTidied() {
        val m = UpdateRules.parse(manifestJson(sha256 = "A".repeat(64), extra = ""","futureField":1"""))
        assertNotNull(m)
        m!!
        assertEquals(10001, m.versionCode)
        assertEquals("a".repeat(64), m.sha256) // lower-cased
        assertEquals(listOf("Fixed a thing."), m.releaseNotes) // blanks dropped
        assertEquals("lyrix-1.0.1.apk", m.apkFileName)
    }

    @Test
    fun manifest_unsafeOrBrokenIsRefused() {
        assertNull(UpdateRules.parse(manifestJson(apk = "http://example.com/lyrix.apk"))) // not https
        assertNull(UpdateRules.parse(manifestJson(apk = "https://user:pw@example.com/a.apk")))
        assertNull(UpdateRules.parse(manifestJson(sha256 = "1234")))
        assertNull(UpdateRules.parse(manifestJson(size = 0)))
        assertNull(UpdateRules.parse(manifestJson(code = 0)))
        assertNull(UpdateRules.parse("not json"))
        assertNull(UpdateRules.parse("{}"))
        // http mirrors are dropped, https ones kept.
        val m = UpdateRules.parse(manifestJson(mirrors = """["http://bad.example/x","https://good.example/files/"]"""))!!
        assertEquals(listOf("https://good.example/files"), m.mirrors)
    }

    @Test
    fun versionCode_isMajorMinorPatchFormula_sameAsBuild() {
        assertEquals(10000, UpdateRules.versionCodeOf("1.0.0"))
        assertEquals(10001, UpdateRules.versionCodeOf("v1.0.1"))
        assertEquals(10203, UpdateRules.versionCodeOf("1.2.3"))
        assertEquals(20000, UpdateRules.versionCodeOf("2.0.0"))
        assertNull(UpdateRules.versionCodeOf("1.0"))
        assertNull(UpdateRules.versionCodeOf("1.100.0"))
        // Every later version has a bigger code.
        val order = listOf("1.0.0", "1.0.1", "1.0.99", "1.1.0", "1.99.99", "2.0.0").map { UpdateRules.versionCodeOf(it)!! }
        assertEquals(order.sorted(), order)
        // The build file uses the same formula.
        val gradle = File(root, "app/build.gradle.kts").readText()
        assertTrue(gradle.contains("parts[0] * 10000 + parts[1] * 100 + parts[2]"))
    }

    @Test
    fun offer_respectsSkipOnlyForAutomaticChecks() {
        val m = UpdateRules.parse(manifestJson(code = 10001))!!
        assertTrue(UpdateRules.shouldOffer(m, installedCode = 10000, skippedCode = 0, manual = false))
        assertFalse(UpdateRules.shouldOffer(m, installedCode = 10000, skippedCode = 10001, manual = false))
        assertTrue(UpdateRules.shouldOffer(m, installedCode = 10000, skippedCode = 10001, manual = true))
        assertFalse(UpdateRules.shouldOffer(m, installedCode = 10001, skippedCode = 0, manual = true)) // same version
        assertFalse(UpdateRules.shouldOffer(m, installedCode = 10002, skippedCode = 0, manual = true)) // older
    }

    @Test
    fun mustUpdate_onlyBelowMinimum() {
        val m = UpdateRules.parse(manifestJson(code = 10100, min = 10050))!!
        assertTrue(UpdateRules.mustUpdate(m, 10000))
        assertFalse(UpdateRules.mustUpdate(m, 10050))
        assertFalse(UpdateRules.mustUpdate(null, 10000))
        assertFalse(UpdateRules.mustUpdate(UpdateRules.parse(manifestJson(code = 10001, min = 0))!!, 10000))
    }

    @Test
    fun autoCheck_atMostEvery12Hours() {
        val h = 60 * 60 * 1000L
        assertTrue(UpdateRules.autoCheckDue(0, 1_000))
        assertFalse(UpdateRules.autoCheckDue(100 * h, 100 * h + 11 * h))
        assertTrue(UpdateRules.autoCheckDue(100 * h, 100 * h + 12 * h))
        assertTrue(UpdateRules.autoCheckDue(100 * h, 90 * h)) // clock went back
        assertEquals(12 * h, UpdateConfig.AUTO_CHECK_EVERY_MS)
    }

    @Test
    fun mirrors_buildManifestAndApkAddresses() {
        val m = UpdateRules.parse(manifestJson(mirrors = """["https://mirror.example/lyrix"]"""))!!
        assertEquals(
            listOf("https://github.com/o/r/releases/download/v1.0.1/lyrix-1.0.1.apk", "https://mirror.example/lyrix/lyrix-1.0.1.apk"),
            UpdateRules.apkUrls(m),
        )
        assertEquals(
            listOf(UpdateConfig.DEFAULT_MANIFEST_URL, "https://mirror.example/lyrix/update.json"),
            UpdateRules.manifestUrls(UpdateConfig.DEFAULT_MANIFEST_URL, m.mirrors),
        )
        assertTrue(UpdateConfig.DEFAULT_MANIFEST_URL.startsWith("https://github.com/"))
        assertTrue(UpdateConfig.DEFAULT_MANIFEST_URL.endsWith("/releases/latest/download/update.json"))
    }

    @Test
    fun hashAndSignature_mustMatchExactly() {
        assertTrue(UpdateRules.hashMatches(sha, sha.uppercase()))
        assertFalse(UpdateRules.hashMatches(sha, "b".repeat(64)))
        assertFalse(UpdateRules.hashMatches("", ""))
        val ours = setOf("ab12")
        assertTrue(UpdateRules.signersMatch(ours, setOf("ab12")))
        assertFalse(UpdateRules.signersMatch(ours, setOf("ff00"))) // a different key
        assertFalse(UpdateRules.signersMatch(ours, setOf("ab12", "ff00"))) // an extra unknown signer
        assertFalse(UpdateRules.signersMatch(ours, emptySet())) // unsigned
        assertFalse(UpdateRules.signersMatch(emptySet(), setOf("ab12")))
    }

    // ---------------------------------------------------------------- changelog

    @Test
    fun changelog_parsesVersionsDatesAndBullets() {
        val text = """
            # Changelog
            Intro text.

            ## 1.0.1 - 2026-12-20
            - Fixed playback of some songs.
            - Faster search
              on slow networks.

            ## [1.0.0] — 2026-12-19
            * First release.
        """.trimIndent()
        val entries = Changelog.parse(text)
        assertEquals(listOf("1.0.1", "1.0.0"), entries.map { it.versionName })
        assertEquals("2026-12-20", entries[0].date)
        assertEquals(listOf("Fixed playback of some songs.", "Faster search on slow networks."), entries[0].notes)
        assertEquals(listOf("First release."), Changelog.notesFor(entries, "v1.0.0")!!.notes)
        assertNull(Changelog.notesFor(entries, "9.9.9"))
    }

    @Test
    fun changelog_realFileHas100WithShortPlainLines() {
        val entries = Changelog.parse(File(root, "CHANGELOG.md").readText())
        val first = Changelog.notesFor(entries, "1.0.0")
        assertNotNull(first)
        assertTrue(first!!.notes.size >= 5)
        first.notes.forEach { assertTrue("Too long for the update sheet: $it", it.length <= 120) }
    }

    // ---------------------------------------------------------------- playback trouble

    @Test
    fun extractorTrouble_threeFailuresIn15Minutes() {
        val c = ExtractorTroubleCounter()
        val min = 60_000L
        assertFalse(c.failed(0))
        assertFalse(c.failed(5 * min))
        assertTrue(c.failed(10 * min))
        c.reset()
        assertFalse(c.failed(11 * min))
        // Spread out: the oldest ones fall out of the window.
        val d = ExtractorTroubleCounter()
        d.failed(0); d.failed(20 * min)
        assertFalse(d.failed(40 * min))
    }

    // ---------------------------------------------------------------- About

    @Test
    fun developer_nameEverywhere_linksEmptyUntilFilledIn() {
        assertEquals("Akash De Alwis", DeveloperInfo.NAME)
        // No made-up links: all empty for now (rows are hidden when empty).
        listOf(DeveloperInfo.WEBSITE, DeveloperInfo.GITHUB, DeveloperInfo.INSTAGRAM, DeveloperInfo.EMAIL)
            .forEach { assertEquals("", it) }
        assertTrue(File(root, "CLAUDE.md").readText().contains("Akash De Alwis"))
        assertTrue(File(root, "README.md").readText().contains("Akash De Alwis"))
        assertTrue(File(root, "NOTICE").readText().contains("Akash De Alwis"))
    }

    @Test
    fun licenses_searchByNameOrLicence() {
        val libs = listOf(
            LicensedLibrary("org.jsoup:jsoup", "jsoup", "1.0", "Jonathan Hedley", null, listOf("MIT License"), listOf("x")),
            LicensedLibrary("androidx.room:room-runtime", "Room", "2.8.5", "Google", null, listOf("Apache License 2.0"), listOf("y")),
        )
        assertEquals(2, LicenseList.filter(libs, "  ").size)
        assertEquals(listOf("jsoup"), LicenseList.filter(libs, "mit").map { it.name })
        assertEquals(listOf("Room"), LicenseList.filter(libs, "room").map { it.name })
        assertEquals(listOf("Room"), LicenseList.filter(libs, "google").map { it.name })
        assertTrue(LicenseList.filter(libs, "zzz").isEmpty())
    }

    @Test
    fun privacyText_namesEveryServiceTheAppContacts() {
        val strings = File(main, "res/values/strings.xml").readText()
        listOf("YouTube", "LRCLIB", "Wikipedia", "GitHub").forEach {
            assertTrue("Privacy text should name $it", Regex("about_privacy_\\w+\">[^<]*$it").containsMatchIn(strings))
        }
        assertTrue(strings.contains("no ads and no analytics"))
    }

    // ---------------------------------------------------------------- release build safety

    @Test
    fun releaseBuild_shrinksSignsOutsideGitAndKeepsExtractorRules() {
        val gradle = File(root, "app/build.gradle.kts").readText()
        assertTrue(gradle.contains("isMinifyEnabled = true"))
        assertTrue(gradle.contains("isShrinkResources = true"))
        assertTrue(gradle.contains("applicationId = \"com.aura.music\"")) // never changes
        assertFalse("No password in the build file", Regex("(?i)password\\s*=\\s*\"").containsMatchIn(gradle))
        val rules = File(root, "app/proguard-rules.pro").readText()
        assertTrue(rules.contains("-keep class org.mozilla.javascript.** { *; }"))
        assertTrue(rules.contains("org.schabi.newpipe.extractor.timeago.patterns"))
        // Found on the release emulator: without it every YouTube playlist failed ("browseId_ not found").
        assertTrue(rules.contains("-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }"))
        val ignore = File(root, ".gitignore").readText()
        listOf("*.jks", "*.keystore", "keystore.properties").forEach { assertTrue(ignore.contains(it)) }
        // No keystore files inside the project.
        val keys = root.walkTopDown().onEnter { it.name !in setOf("build", ".gradle", ".git", "node_modules") }
            .filter { it.isFile && (it.extension == "jks" || it.extension == "keystore") }.toList()
        assertTrue("Keystore inside the project: $keys", keys.isEmpty())
    }

    @Test
    fun manifest_installPartsAreLockedDown() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        val receiver = Regex("<receiver[^>]*UpdateInstallReceiver[^>]*>", RegexOption.DOT_MATCHES_ALL).find(manifest)!!.value
        assertTrue(receiver.contains("android:exported=\"false\""))
        val provider = Regex("<provider[^>]*FileProvider[^>]*>", RegexOption.DOT_MATCHES_ALL).find(manifest)!!.value
        assertTrue(provider.contains("android:exported=\"false\""))
        val paths = File(main, "res/xml/update_files.xml").readText()
        assertTrue(paths.contains("<cache-path name=\"updates\" path=\"updates/\" />"))
        assertFalse(paths.contains("files-path") || paths.contains("external"))
    }

    @Test
    fun localTestServer_onlyInLyrixDev() {
        // The real app: HTTPS only, even for the PC address the emulator uses.
        assertFalse(UpdateRules.isSafeUrl("http://127.0.0.1:8787/update.json", localTests = false))
        assertTrue(UpdateRules.isSafeUrl("https://127.0.0.1/update.json", localTests = false))
        // LYRIX Dev: that one plain address only.
        assertTrue(UpdateRules.isSafeUrl("http://127.0.0.1:8787/update.json", localTests = true))
        assertFalse(UpdateRules.isSafeUrl("http://example.com/update.json", localTests = true))
        // Unit tests build the debug app, which must behave like the real one.
        assertFalse(UpdateRules.isSafeUrl("http://127.0.0.1:8787/update.json"))
        // Plain http is never switched on in the main app's manifest.
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertFalse(manifest.contains("networkSecurityConfig") || manifest.contains("usesCleartextTraffic=\"true\""))
        val build = File(root, "app/build.gradle.kts").readText()
        assertEquals(2, Regex("LOCAL_UPDATE_TESTS").findAll(build).count())
        assertTrue(build.contains("buildConfigField(\"boolean\", \"LOCAL_UPDATE_TESTS\", \"false\")"))
    }

    @Test
    fun updateManifestModel_hasEveryRequiredField() {
        val fields = UpdateManifest::class.java.declaredFields.map { it.name }.toSet()
        listOf("versionName", "versionCode", "apkUrl", "sha256", "sizeBytes", "releaseNotes", "minSupportedVersionCode", "publishedAt", "mirrors")
            .forEach { assertTrue("missing $it", it in fields) }
    }

    @Test
    fun backup_keepsPlayHistory_andRestoringTwiceChangesNothing() {
        val play = BackupPlay("abc", "Nura Sandak", "Bathiya & Santhush", 200_000, null, playCount = 7, firstPlayedAt = 1_000, lastPlayedAt = 9_000)
        // Written to the file and read back.
        val text = BackupRepository.json.encodeToString(AuraBackup.serializer(), AuraBackup(app = AuraBackup.APP_MARK, createdAt = 1, history = listOf(play)))
        assertEquals(listOf(play), BackupRepository.parse(text).history)
        // A file from before 1.0.0 (no history) still opens.
        assertTrue(BackupRepository.parse("""{"app":"lyrix-music-backup","createdAt":1}""").history.isEmpty())
        // New phone: the song comes back with its count and dates.
        val fresh = play.mergedWith(null, time = 50_000)
        assertEquals(PlayHistoryEntity("abc", "Nura Sandak", "Bathiya & Santhush", 200_000, null, 7, 1_000, 9_000), fresh)
        // Same phone again: nothing changes (no double counting).
        assertEquals(fresh, play.mergedWith(fresh, time = 60_000))
        // Played more since the backup: the higher count and newer date stay.
        val later = fresh.copy(playCount = 9, lastPlayedAt = 20_000)
        assertEquals(later, play.mergedWith(later, time = 60_000))
    }

    // ------------------------------------------------------- open source (GPL-3.0)

    @Test
    fun gpl_licenceFileAndNotices_andOneRepository() {
        val license = File(root, "LICENSE").readText()
        assertTrue(license.contains("GNU GENERAL PUBLIC LICENSE") && license.contains("Version 3, 29 June 2007"))
        assertTrue(license.contains("END OF TERMS AND CONDITIONS"))
        val notice = File(root, "NOTICE").readText()
        assertTrue(notice.contains("GNU General Public License") && notice.contains("NewPipe Extractor"))
        assertTrue(notice.contains(UpdateConfig.SOURCE_CODE_URL))
        // One public repository for code AND releases.
        assertEquals("https://github.com/akash-de-alwis/lyrix", UpdateConfig.SOURCE_CODE_URL)
        assertEquals("https://github.com/akash-de-alwis/lyrix/releases/latest/download/update.json", UpdateConfig.DEFAULT_MANIFEST_URL)
        assertTrue(File(root, "README.md").readText().contains("github.com/akash-de-alwis/lyrix/releases/latest"))
        val workflow = File(root, ".github/workflows/release.yml").readText()
        assertFalse(workflow.contains("lyrix-releases"))
        assertFalse(workflow.contains("RELEASES_TOKEN"))
        assertTrue(workflow.contains("contents: write"))
        // About shows licence, source link and the NewPipe credit.
        val strings = File(main, "res/values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"about_licence_value\">GPL-3.0</string>"))
        assertTrue(strings.contains("<string name=\"about_newpipe\">NewPipe Extractor</string>"))
    }

    @Test
    fun everyShippedLibrary_hasAGplCompatibleLicence() {
        // AboutLibraries writes this list at build time (skipped when nothing has been built yet).
        val lists = listOf("release", "debug", "dev")
            .map { File(root, "app/build/generated/aboutLibraries/$it/res/raw/aboutlibraries.json") }
            .filter { it.exists() }
        org.junit.Assume.assumeTrue(lists.isNotEmpty())
        val allowed = setOf(
            "Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "MPL-2.0", "ISC",
            "LGPL-2.1-or-later", "LGPL-3.0-only", "LGPL-3.0-or-later", "GPL-3.0-only", "GPL-3.0-or-later",
        )
        // Listed without a licence by its fork; upstream nanojson is MIT / Apache 2.0.
        val checkedByHand = setOf("com.github.TeamNewPipe:nanojson")
        lists.forEach { file ->
            val libs = kotlinx.serialization.json.Json.parseToJsonElement(file.readText())
                .let { (it as kotlinx.serialization.json.JsonObject)["libraries"] as kotlinx.serialization.json.JsonArray }
            libs.forEach { lib ->
                val obj = lib as kotlinx.serialization.json.JsonObject
                val id = (obj["uniqueId"] as kotlinx.serialization.json.JsonPrimitive).content
                val licences = (obj["licenses"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                    .map { (it as kotlinx.serialization.json.JsonPrimitive).content }
                if (id in checkedByHand) return@forEach
                assertTrue("$id has no licence", licences.isNotEmpty())
                assertTrue("$id: $licences not GPL-3.0 compatible", licences.any { it in allowed })
            }
        }
    }
}
