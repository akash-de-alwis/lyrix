package com.aura.music.data.update

/**
 * Where LYRIX looks for new versions. This is the ONE place the address lives.
 *
 * The file is `update.json`, published as an asset of the newest GitHub release of the
 * public `lyrix` repository (which also holds the source code, GPL-3.0). GitHub's
 * "latest/download" address always points to the newest release, so this never has to
 * change when a version is published.
 *
 * If hosting ever moves, either change [DEFAULT_MANIFEST_URL] in a new version, or (for an
 * already installed app) enter the new address in About > Developer options (tap the version
 * number 7 times). See UPDATING.md.
 */
object UpdateConfig {
    /** GitHub account that owns the repository (confirmed by the owner on 2026-12-19). */
    const val GITHUB_OWNER = "akash-de-alwis"

    /** The ONE public repository: source code (GPL-3.0) and the releases (APK + update.json). */
    const val REPO = "lyrix"

    /** The source code, shown on About ("Source code"). */
    const val SOURCE_CODE_URL = "https://github.com/$GITHUB_OWNER/$REPO"

    /** The licence text (GPL-3.0) in the repository, shown on About ("Licence"). */
    const val LICENSE_URL = "$SOURCE_CODE_URL/blob/main/LICENSE"

    const val DEFAULT_MANIFEST_URL = "$SOURCE_CODE_URL/releases/latest/download/update.json"

    /** The page where releases can also be downloaded by hand. */
    const val RELEASES_PAGE = "$SOURCE_CODE_URL/releases/latest"

    /** Automatic checks when the app opens: at most once in this time. */
    const val AUTO_CHECK_EVERY_MS = 12L * 60 * 60 * 1000

    /** The quiet background check (WorkManager). */
    const val BACKGROUND_CHECK_HOURS = 24L

    /** A manifest bigger than this is refused (it is a few hundred bytes). */
    const val MAX_MANIFEST_BYTES = 64 * 1024

    /** Space kept free on the phone besides the update itself. */
    const val SPARE_BYTES = 50L * 1024 * 1024
}
