# Updating LYRIX: notes for later changes

The product is called LYRIX. Code names (package `com.aura.music`, `AuraActivity`, `AuraTheme`, palette id `aura`, `aura.db`) still say Aura on purpose: see "Name" in CLAUDE.md.

## App icon variants ("Match app icon to palette")

**How it works**

- Android can't recolour an app's home-screen icon on the fly. Instead, the app has one
  launcher entry per palette ("activity-alias" in `app/src/main/AndroidManifest.xml`), each with its
  own icon. Exactly one of them is switched on at any time; all of them open the same screen
  (`AuraActivity`).
- The default entry is called `.MainActivity` (the old name of the app's screen), so home-screen
  icons made before Phase 11B keep working. The default palette (shown as LYRIX) and Material You use this default icon
  (Material You gets its colours from Android's themed icons, via the one-colour layer).
- The switch is OFF by default (Settings > Look and feel). When it is on, the icon changes only
  after the app has been in the background for 2 seconds, to the palette chosen at that moment,
  and never more than once every 10 seconds. The new icon is switched on first, then the old
  one off. Every app start checks that exactly one icon is on and goes back to the default one
  if not. All of this is in `data/LauncherIconSwitcher.kt`; the rules are in `util/LauncherIcons.kt`.
- Switching the icon makes Android drop the app from Recent apps (the music keeps playing; the
  player service knows this isn't a swipe-away).
- Colours: piece A = the palette's own accent if it stands out at least 3:1 against the palette's
  background, else the lighter accent; piece B = the palette's second colour, same rule. The
  default LYRIX icon is the original off-white (#F2F2F2) on near-black (#050503). The in-app
  logo uses the same rule (`ui/theme/LogoColors.kt`); the launcher logo is drawn 10% bigger.

**Adding an icon for a new palette**

1. Add the palette as usual (see the Phase 9I note in CLAUDE.md: `AuraPalettes.fixed`, splash styles).
2. In `tools/launcher-icons/generate.py`, add a line to `PALETTES` with the background and the two
   logo colours (use the colour rule above; `LogoColors.forPalette` gives the same answer).
3. Add an `<activity-alias>` to `AndroidManifest.xml` (copy an existing palette one, change the
   name and icon, keep `android:enabled="false"`), and add the palette to
   `LauncherIcons.aliasByPalette`.
4. Run `python tools/launcher-icons/generate.py` (writes the icon files), then
   `./gradlew testDebugUnitTest` (`Phase11BLogoTest` checks colours, sizes and the manifest).

No shrinking (ProGuard/R8) rules are needed: the aliases and icons are only referenced from the
manifest, which the build always keeps. (Code shrinking is off in this project anyway.)

---

# Releases and in-app updates

Everything below is written for the owner (Akash De Alwis). You never need to edit code:
ask Claude, using the prompts in this file.

ONE public repository: **github.com/akash-de-alwis/lyrix**. It holds the source code (GPL-3.0) AND the
releases (APK + update.json). The app downloads its updates from its newest release.

## The release signing key and its password (the most important files)

- Where: the folder `LYRIX-keys` in your Windows user folder (File Explorer address bar: `%USERPROFILE%\LYRIX-keys`).
  It is outside the project folder and never goes into git.
  - `lyrix-release.jks` = the key that signs every LYRIX release (owner `CN=Akash De Alwis`, valid until 2056).
  - `lyrix-signing.properties` = a small text file with the PASSWORD (one random 32-character password, used
    for both the store and the key) and the alias `lyrix`. Open it with Notepad to see the password.
- Why it matters: Android only installs an update when it is signed with the SAME key as the installed app.
  If the key or its password is lost, no future version can update the installed app: you would have to
  uninstall LYRIX (losing everything not in a backup) and start again with a new key.
- Back them up in TWO separate places (do this once, and again only if the key ever changes):
  1. Open File Explorer, paste `%USERPROFILE%\LYRIX-keys` into the address bar, press Enter.
  2. Copy BOTH files to a USB stick (right-click > Copy, open the stick, right-click > Paste). Keep the stick at home.
  3. Also put BOTH files in a private cloud folder you control (for example Google Drive > My Drive > a folder
     called "LYRIX keys", not shared with anyone). Better: put them in a password-protected zip first
     (7-Zip > Add to archive > set a password you will remember).
  4. Also save the password itself in a password manager (Google Password Manager, Bitwarden…): new entry
     "LYRIX signing key", paste the password from `lyrix-signing.properties`.
  5. Never email them, never put them in a GitHub repository, never send them in a chat.
- The same key is also stored (encrypted) in the repository's Actions secrets, so GitHub can sign releases.
  That copy can't be downloaded back, so it is NOT a backup.

## One-time setup: GitHub (free)

Two repositories:
- `lyrix` = PUBLIC. Source code (GPL-3.0) + releases. Started from ONE clean first commit (no old history:
  the old commits carry a personal email address).
- `lyrix-history` = PRIVATE. Backup of the full development history before the public start. Never made public.

Steps (Claude does the typing; you click where it says "you"):
1. You: sign in at github.com as `akash-de-alwis`. Turn on two-factor authentication (picture > Settings >
   Password and authentication > Enable two-factor authentication).
2. You: hide your email in commits: picture > Settings > Emails > tick "Keep my email addresses private" and
   "Block command line pushes that expose my email". Claude sets this repository's commit email to the
   `…@users.noreply.github.com` address shown there.
3. Claude: installs the GitHub command-line tool (`winget install --id GitHub.cli`).
4. You: in VS Code's terminal run `gh auth login`, choose GitHub.com > HTTPS > Yes > Login with a web browser,
   copy the 8-character code, press Enter, paste the code in the browser page and click Authorize.
5. Claude (after your OK): creates `lyrix-history` (private) and pushes the old history there, scans the clean
   copy again, creates `lyrix` (public), pushes the single clean commit.
6. Claude: stores the 4 secrets with `gh secret set` (nothing copied by hand, nothing printed):
   `LYRIX_KEYSTORE_BASE64` (the .jks file as base64 text), `LYRIX_STORE_PASSWORD`, `LYRIX_KEY_PASSWORD`
   (both = the password in `lyrix-signing.properties`), `LYRIX_KEY_ALIAS` = `lyrix`.
   You can see their NAMES (never their values) at github.com/akash-de-alwis/lyrix > Settings >
   Secrets and variables > Actions.
   No personal access token is needed: the workflow publishes with its own temporary token.

Free tier: GitHub Actions is free and unlimited for PUBLIC repositories; one release takes about 6-10 minutes.
Release files are free (each under 2 GB; LYRIX is ~5.5 MB). Nothing is paid and no card is needed.

## How to publish a new version

Paste this to Claude (change the version and the notes):

> Release LYRIX 1.0.1. Notes: "Fixed songs that stopped after 3 minutes." and "Faster search."
> Follow UPDATING.md > "How to publish a new version".

What Claude does:
1. Adds a section at the top of `CHANGELOG.md`: `## 1.0.1 - <date>` with one short line per change
   (plain words, these are shown in the app's update sheet and in "What's new").
2. Runs `./gradlew assembleDebug testDebugUnitTest`, checks for secrets/personal data, commits.
3. Creates the tag and pushes it: `git tag -a v1.0.1 -m "LYRIX 1.0.1"` then `git push origin main v1.0.1`.
   Version numbers: `major.minor.patch`, each 0-99. The build number is calculated
   (`major*10000 + minor*100 + patch`, 1.0.1 = 10001), so it always goes up.
4. GitHub builds, tests, signs, and publishes `lyrix-1.0.1.apk` + `update.json` as a release of `lyrix`
   (watch it: `gh run watch` or the repository's Actions tab). The build stops if a test fails or the
   CHANGELOG section is missing, so nothing half-finished is published. GitHub attaches the source code of
   that tag to the release by itself (this is what the GPL asks for).
5. Within 12 hours of opening LYRIX (or at once with About > Check for updates) the phone offers the update.

Building by hand (no GitHub): `./gradlew lyrixRelease` makes `app/build/dist/lyrix-<version>.apk` and a
`.sha256` file, signed with the key from `%USERPROFILE%\LYRIX-keys`.

Forcing everyone to update (rare: only when an old version can no longer play music): put the oldest still
working version in `tools/release/min-supported-version.txt` before tagging. Older installs then show a
banner on Home ("This version of LYRIX is too old to keep working well. Please update.").

## Rolling back a bad release

The app never installs an OLDER build number, so "rolling back" means publishing a fixed NEWER version:
1. Ask Claude: "1.0.2 is broken, roll back to how 1.0.1 worked and release it as 1.0.3."
   Claude reverts the bad change in git, adds a CHANGELOG entry, and tags v1.0.3.
2. Meanwhile, stop more phones from taking the bad version: on github.com open `lyrix` > Releases >
   the bad release > Edit (pencil) > untick "Set as the latest release" (or tick "Set as a pre-release") >
   Update release; then open the previous good release > Edit > tick "Set as the latest release" > Update.
   `releases/latest/download/update.json` then points to the good release again.
On your own phone, if the bad version is already installed and you can't wait: install the older APK by hand
only after uninstalling (Android refuses downgrades), which wipes data, so make a backup first (see below).

## Rotating secrets

- The signing password is only in `lyrix-signing.properties`, your backups and the repository secrets.
  If a secret value is ever exposed: ask Claude to run `gh secret set` again for it.
- GitHub password / 2FA: change it on github.com; `gh auth login` again on this PC.
- `gh` login on this PC: `gh auth status` shows it; `gh auth logout` removes it.
- The signing key itself can't simply be replaced (see above). If it ever leaks, ask Claude about Android's
  key rotation (APK Signature Scheme v3 "lineage"); the old key is needed for that, another reason to keep
  the two backups.

## If GitHub removes or blocks the repository

The app finds updates through one address (`UpdateConfig.DEFAULT_MANIFEST_URL` =
`https://github.com/akash-de-alwis/lyrix/releases/latest/download/update.json`). Options, easiest first:
1. Mirrors: add another https host (for example a second free account or a static site) to
   `tools/release/mirrors.txt` (one base address per line) and re-release. Each new update.json then lists
   them, and the app tries them when GitHub fails.
2. Developer option on an already installed phone: About > tap the version number 7 times > Developer options >
   "Update address (update.json)" > paste the new https address of update.json > Save.
   ("Use built-in address" goes back.)
3. Change `DEFAULT_MANIFEST_URL` in a new version (needs the phone to install that version once, by hand if
   needed: download the APK in the phone's browser, open it, Update).
The private `lyrix-history` repository and this PC's folder are copies of the code if `lyrix` disappears.

## Moving to a new phone / reinstalling (restore from backup)

What Settings > Your library > Back up saves in ONE file (`lyrix-backup-<date>.json`): liked songs (with
dates), playlists in order, play history (Recently played, used for Daily Mixes), all settings, sound effect
settings, the profile (nickname, photo, interests) and each song's measured loudness.
NOT included: downloaded songs (too big: download them again), recent searches, the queue that was playing,
cached covers/lyrics, and finished Spotify imports' review state (the playlists they made ARE included).
1. Old phone: Settings > Your library > Back up > choose Downloads > Save. Copy the file somewhere outside the
   phone (Google Drive, or email it to yourself).
2. New phone: install LYRIX, skip or finish setup, Settings > Your library > Restore from backup > pick the
   file > Restore. Restoring ADDS: nothing on the phone is deleted; same-name playlists get missing songs;
   settings and profile are replaced by the backup's.

## Testing updates without publishing (for Claude)

The dev build ("LYRIX Dev", `com.aura.music.dev`) may read update files from the PC: `BuildConfig.LOCAL_UPDATE_TESTS`
lets it use plain `http://127.0.0.1` (the real app is https only; `Phase10ReleaseTest` guards this). Android 17
blocks apps from the PC's emulator address 10.0.2.2 ("local network" protection), so use
`adb reverse tcp:8787 tcp:8787` and a small server on the PC on port 8787. Build two versions with
`./gradlew assembleDev -PlyrixVersion=1.0.1`, write an update.json (`make_update_json.py` with
`--apk-url http://127.0.0.1:8787/...`), then in LYRIX Dev: About > tap version 7 times > Update address >
`http://127.0.0.1:8787/update.json` > Save > Check for updates.

## Licences

LYRIX is licensed under the GNU GPL v3.0 or later (`LICENSE`, `NOTICE`). Because it is shared publicly, the
GPL asks that anyone who gets the APK can get the matching source code: every release is built by GitHub
Actions from its tag in this same public repository, and GitHub attaches that source to the release.
Rules for changes:
- Every library added later must have a GPL-3.0-compatible licence (Apache 2.0, MIT, BSD, MPL 2.0, LGPL, GPL-3.0
  are fine; "non-commercial", "no modification" or proprietary SDKs are NOT). Fonts under the SIL OFL are fine
  as separate font files. `Phase10ReleaseTest` lists the allowed licences of the shipped libraries.
- Never commit anything you don't own: screenshots (album artwork), the Figma reference kit
  (`aura-figma-ref/`, git-ignored), other apps' logos, song files, backups, your profile photo, keys.
  `.gitignore` already blocks screenshots, the Figma folder, keys, APKs and backups.
This is not legal advice; it is what the licence texts say.
