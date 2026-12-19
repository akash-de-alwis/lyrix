# LYRIX

An Android music player by **Akash De Alwis**: music from YouTube (including new releases and
Sinhala songs), one-tap slowed + reverb, synced lyrics, offline downloads, equal volume for every
song, and Classic or Glass looks in ten colour palettes.

LYRIX is free software under the **GNU General Public License v3.0 or later** (see [LICENSE](LICENSE)
and [NOTICE](NOTICE)). This repository holds the full source code and every release.

## Download

**Latest version:** [github.com/akash-de-alwis/lyrix/releases/latest](https://github.com/akash-de-alwis/lyrix/releases/latest)

Open that page on your phone and tap the file named `lyrix-<version>.apk` under **Assets**.
Or scan this code with your phone's camera:

<img src="docs/qr-latest.png" alt="QR code to the latest LYRIX release" width="220" />

Needs Android 8.0 or newer.

## Install on Android

1. Download the `.apk` file (see above). Chrome may say "This type of file can harm your device": tap **Download anyway**.
2. Open the downloaded file (tap the notification, or open **Files** > **Downloads**).
3. The first time, Android asks to allow installs from this source. Tap **Settings**, switch on
   **Allow from this source** (on newer phones: **Always allow**), then go back.
4. Tap **Install**.
5. **Play Protect** may show "App scan recommended" or "Unsafe app blocked", because LYRIX is not from the
   Play Store. Tap **More details**, then **Install without scanning** (or **Install anyway**). **Scan app**
   also works but sends the app to Google first. The warning does not mean the app is harmful; Play Protect
   shows it for apps it hasn't seen before. It can appear again for some updates.

After the first install, LYRIX updates itself: it checks this repository for new versions and asks before
installing. Android always shows its own confirmation screen for each update.

## Checking a download

Every release lists the APK's SHA-256 and includes `update.json` with the same value. Before offering an
update, LYRIX checks this value and checks the file is signed with the same key as the installed app
(certificate owner `CN=Akash De Alwis`, SHA-256
`2D:62:BA:B9:DE:88:20:F6:2F:50:1B:5E:A8:37:63:FA:8B:73:3D:D8:80:5F:D7:72:52:E4:15:15:EC:AB:76:87`).
You can check it yourself with `apksigner verify --print-certs lyrix-<version>.apk`.

## Privacy

No account, no ads, no tracking, no analytics. LYRIX talks only to YouTube (music and covers, through
NewPipe Extractor), LRCLIB (lyrics), Wikipedia (artist info) and GitHub (update checks). Your likes,
playlists and history stay on your phone.

## Building from source

Needs JDK 17 and the Android SDK (compileSdk 37.2).

- Debug APK: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/lyrix-debug.apk`
- Unit tests: `./gradlew testDebugUnitTest`
- Release APK: `./gradlew lyrixRelease` → `app/build/dist/lyrix-<version>.apk`. Without the owner's
  signing key the release is unsigned; sign it with your own key to install it (it then installs as a
  separate copy only after uninstalling an official one, because Android requires the same key for updates).

Releases are built by GitHub Actions (`.github/workflows/release.yml`) from the tagged source, so every
APK matches the source code of its tag. Maintenance notes: [UPDATING.md](UPDATING.md).
What changed in each version: [CHANGELOG.md](CHANGELOG.md).
`CLAUDE.md` holds the project notes used by the coding assistant that writes LYRIX's code.

## Credits

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) by Team NewPipe (GPL-3.0) for YouTube search and playback.
- [LRCLIB](https://lrclib.net) for lyrics, Wikipedia for artist information.
- Fonts: Plus Jakarta Sans and Noto Sans Sinhala (SIL Open Font License). Icons: Phosphor (MIT).
- Every library and its licence is listed in the app under About > Open source licences.

LYRIX is not made by, endorsed by or connected to YouTube, Google or Spotify. All trademarks belong to their owners.

Copyright (C) 2026 Akash De Alwis.
