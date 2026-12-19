package com.aura.music.data.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.aura.music.BuildConfig
import java.net.URI

/**
 * The small file (update.json) that describes the newest version. Written by the release
 * workflow (tools/release/make_update_json.py), read by the app. Unknown fields are ignored,
 * so later versions can add some.
 */
@Serializable
data class UpdateManifest(
    val versionName: String,
    val versionCode: Int,
    /** Where the APK is (https only). */
    val apkUrl: String,
    /** SHA-256 of the APK, 64 hex characters. */
    val sha256: String,
    val sizeBytes: Long,
    /** Short lines for the update sheet. */
    val releaseNotes: List<String> = emptyList(),
    /** Versions below this should update (a banner on Home asks). */
    val minSupportedVersionCode: Int = 0,
    /** ISO date-time, e.g. 2026-12-19T10:00:00Z. */
    val publishedAt: String = "",
    /** Other base addresses that hold the same files ("<base>/update.json", "<base>/<apk name>"). */
    val mirrors: List<String> = emptyList(),
) {
    /** The APK's file name, e.g. lyrix-1.0.1.apk. */
    val apkFileName: String get() = apkUrl.substringAfterLast('/').substringBefore('?').ifBlank { "lyrix-$versionName.apk" }
}

/** Plain rules of the updater, kept apart from Android so they can be unit-tested. */
object UpdateRules {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val hex64 = Regex("^[0-9a-f]{64}$")

    /** Reads and checks a manifest; null if it is broken or unsafe (then the check fails politely). */
    fun parse(text: String): UpdateManifest? {
        val m = runCatching { json.decodeFromString(UpdateManifest.serializer(), text) }.getOrNull() ?: return null
        val tidy = m.copy(
            sha256 = m.sha256.trim().lowercase(),
            mirrors = m.mirrors.map { it.trim().trimEnd('/') }.filter(::isSafeUrl),
            releaseNotes = m.releaseNotes.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
        )
        return tidy.takeIf { isValid(it) }
    }

    fun isValid(m: UpdateManifest): Boolean =
        m.versionCode > 0 &&
            m.versionName.isNotBlank() &&
            isSafeUrl(m.apkUrl) &&
            hex64.matches(m.sha256) &&
            m.sizeBytes in 1..(500L * 1024 * 1024) &&
            m.minSupportedVersionCode >= 0

    /** Only https addresses with a host are used, for the manifest, the APK and every mirror. */
    fun isSafeUrl(url: String): Boolean = isSafeUrl(url, BuildConfig.LOCAL_UPDATE_TESTS)

    /**
     * HTTPS only. [localTests] (LYRIX Dev only) also lets the emulator reach a plain test server
     * on the PC through http://127.0.0.1 (`adb reverse tcp:8787 tcp:8787`), so the update flow can be tried without publishing anything.
     */
    fun isSafeUrl(url: String, localTests: Boolean): Boolean = runCatching {
        val u = URI(url.trim())
        if (u.host.isNullOrBlank() || u.userInfo != null) return@runCatching false
        u.scheme.equals("https", ignoreCase = true) ||
            (localTests && u.scheme.equals("http", ignoreCase = true) && u.host == "127.0.0.1")
    }.getOrDefault(false)

    /** The manifest offers something newer than what is installed. */
    fun isNewer(m: UpdateManifest, installedCode: Int): Boolean = m.versionCode > installedCode

    /**
     * Should the owner be told about [m]? Automatic checks respect "Skip this version";
     * a manual check always shows what is there.
     */
    fun shouldOffer(m: UpdateManifest, installedCode: Int, skippedCode: Int, manual: Boolean): Boolean =
        isNewer(m, installedCode) && (manual || m.versionCode != skippedCode)

    /** The installed version is too old to keep working well (persistent banner on Home). */
    fun mustUpdate(m: UpdateManifest?, installedCode: Int): Boolean =
        m != null && installedCode < m.minSupportedVersionCode && isNewer(m, installedCode)

    /** Automatic check on app start: at most once every 12 hours (and again if the clock went back). */
    fun autoCheckDue(lastCheckMs: Long, nowMs: Long, everyMs: Long = UpdateConfig.AUTO_CHECK_EVERY_MS): Boolean =
        lastCheckMs <= 0L || nowMs - lastCheckMs >= everyMs || nowMs < lastCheckMs

    /** Where to look for the manifest: the main address first, then each known mirror. */
    fun manifestUrls(primary: String, knownMirrors: List<String>): List<String> =
        (listOf(primary) + knownMirrors.map { "${it.trimEnd('/')}/update.json" }).filter(::isSafeUrl).distinct()

    /** Where to download the APK: the manifest's address first, then each mirror. */
    fun apkUrls(m: UpdateManifest): List<String> =
        (listOf(m.apkUrl) + m.mirrors.map { "${it.trimEnd('/')}/${m.apkFileName}" }).filter(::isSafeUrl).distinct()

    /** "1.0.1" -> 10001: the same formula as the build (major*10000 + minor*100 + patch). */
    fun versionCodeOf(versionName: String): Int? {
        val p = versionName.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
        if (p.size != 3 || p.any { it !in 0..99 }) return null
        return p[0] * 10000 + p[1] * 100 + p[2]
    }

    /** Does the downloaded file's SHA-256 match the manifest? (case and spaces ignored) */
    fun hashMatches(expected: String, actual: String): Boolean =
        expected.trim().equals(actual.trim(), ignoreCase = true) && hex64.matches(actual.trim().lowercase())

    /**
     * Is the downloaded APK signed by the same key as the installed app? Both are sets of
     * SHA-256 certificate fingerprints. The new APK's signers must all be known to the installed
     * app (its current key, or an older one it rotated from), and there must be at least one.
     */
    fun signersMatch(installed: Set<String>, downloaded: Set<String>): Boolean =
        installed.isNotEmpty() && downloaded.isNotEmpty() && installed.containsAll(downloaded)
}
