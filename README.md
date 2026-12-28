<div align="center">

  <img src="media/ic_launcher_round_512.png" alt="Mood Cairns icon: a stacked cairn of colorful round stones topped by a smiling brown stone" height="300" width="300">
  <br>
  <img src="https://img.shields.io/github/downloads/lcdcode/mood-cairns/total?label=Downloads&style=for-the-badge&color=aac7ff&labelColor=0a305f">
  <br>
  <a href="https://f-droid.org/packages/com.lcdcode.moodcairns"><img alt="F-Droid" src="https://f-droid.org/badge/get-it-on.png" height="80"/></a>
  <a href="https://github.com/lcdcode/mood-cairns/releases"><img alt="GitHub" src="https://user-images.githubusercontent.com/69304392/148696068-0cfea65d-b18f-4685-82b5-329a330b1c0d.png" height="80"/></a>

</div>

# Mood Cairns

A private, fully offline Android mood tracker. Log how you're feeling against your own scales, with your own tags, in your own time windows, on your own device. View charts to track your feelings over time. Nothing is ever uploaded to any cloud service and there is no tracking. Backup sync, if you want to, is your responsibility (Syncthing works well - encrypted exported backups can be found in `Documents/MoodCairns/`).

## Notes about SDK and Methodology

This project was developed as a proof of concept to *write, compile, and install all on-device using Termux.* I wanted the challenge of a self-contained mobile development platform.

It targets Android SDK 35 and is still built entirely on-device, using Termux's native aapt2. Release builds are reproducible: a clean Termux build is byte-identical to a desktop Linux build.

## AI Declaration

Written with assistance from Claude Code and Opus 4.7.

**All code is human reviewed and approved.**

For more information, see [AI-DECLARATION.md](AI-DECLARATION.md)

## What it does

- **Custom scales.** Five built-in scales (Happiness, Anxiety, Stress, Boredom,
  Pain), each numeric and color-tagged. Add your own; archive the ones you
  don't want.
- **Prompt windows.** Define time-of-day windows (e.g. morning 08:00–12:00,
  evening 18:00–20:00). The app fires one notification per window per day at
  a randomized time inside it. Tap the notification to jump straight to the
  log entry screen.
- **History and charts.** Browse past entries, see per-scale trends over time.
- **Encrypted backups.** Manual export writes an AES-GCM-encrypted JSON file
  to `Documents/MoodCairns/`. The encryption key is derived from a backup
  passphrase you choose (minimum 8 characters) with PBKDF2-HMAC-SHA256 (600k
  iterations) and a fresh per-backup salt embedded in the envelope, so any
  install — including a fresh one — can decrypt with the same passphrase.
  Backups from older versions, which were encrypted with the app PIN, still
  import — just enter that PIN as the passphrase. Drop a file manager or
  Syncthing on that folder if you want off-device copies.
- **PIN + biometric lock.** PIN-gated app entry, with optional biometric
  unlock. The PIN is hashed (PBKDF2, 600k iterations) before being stored, and
  the database key is wrapped under a key derived from it. Biometric unlock uses
  a hardware-backed Android Keystore key that requires a strong (Class 3)
  biometric for every unlock.

## Privacy contract

The app declares **no network permissions**. Without `INTERNET` the process
literally cannot open a socket — phone-home is impossible regardless of what
any included library tries to do. The build enforces this:

```
./gradlew :app:verifyNoNetworkDebug
```

fails if any merged-manifest permission ever names `INTERNET`,
`ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_NETWORK_STATE`, or
`CHANGE_WIFI_STATE`. This task is wired into every `assemble*` build.

If you want backups synced off-device, point Syncthing (or any file manager
that can sync a folder) at `Documents/MoodCairns/`.

## Translations

Mood Cairns is ready for translation: every on-screen string, including the names
of the built-in scales and tags, comes from Android string resources, and dates,
times, and numbers follow each language's conventions. The language can be set in
Settings → Language, or on first launch, independently of the phone's language.

In addition to English, the app currently ships in German, Hindi, Polish, Russian, Spanish, Swedish, and Ukrainian.
Translations are welcome as pull requests; [TRANSLATING.md](TRANSLATING.md) explains how, 
and partial translations are fine.

## Contact

The best way to get in touch with me for issues, feature requests, etc. is right here on github.
Just open an issue and I will usually respond within 3 business days.

## Tech stack

- Kotlin + Jetpack Compose, Material 3
- Hilt for DI, Room for storage, WorkManager for the daily rollover task,
  AlarmManager for the actual prompt fires (WorkManager's delayed work isn't
  reliable enough under Doze)
- Vico for charts
- commonmark-java for parsing journal Markdown (rendered by the app's own Compose code)
- AndroidX Security Crypto (`EncryptedSharedPreferences`) for PIN material
- `kotlinx.serialization` for the backup JSON envelope

## Building for yourself

### Requirements

- JDK 21
- Android SDK with platform 34+ and build-tools 34+
- Gradle 8.10+ (the wrapper handles this)

### Configure the SDK

Create `local.properties` in the repo root pointing at your Android SDK:

```
sdk.dir=/path/to/your/android-sdk
```

### Build a debug APK

```
./gradlew :app:assembleDebug
```

Output lands at:

```
app/build/outputs/apk/debug/mood-cairns-x.x.x-debug.apk
```

This is what's used for personal-use installs — it's signed with the standard
debug keystore but installs under the real `com.lcdcode.moodcairns` application id.

**NOTE:** If using your own build, you will need to uninstall any other version first - 
      YOU WILL LOSE ANY DATA YOU HAVE LOGGED ALREADY, so back up first.

### Useful Gradle tasks

```
./gradlew :app:compileDebugKotlin       # type-check only, fast iteration
./gradlew :app:verifyNoNetworkDebug     # verify privacy guard
./gradlew :app:assembleDebug            # build Debug APK
```

## Project layout

```
app/src/main/java/com/moodcairns/
  MainActivity.kt              # Compose host, handles deep-link from notifications
  MoodApp.kt                   # hilt integration / notif setup
  backup/                      # Encrypted JSON export/import
  data/                        # Room entities, DAOs, repositories
  notifications/               # PromptAlarmReceiver + channels
  receivers/                   # boot receiver
  security/                    # PIN hashing, lock state, db key crypto
  ui/                          # Compose screens (entry, history, charts, settings, backup, lock)
  widget/                      # Home-screen "Log mood" widget
  work/                        # PromptScheduler + DailyScheduleWorker
```

## Screenshots

<div align="center">

  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Mood Cairns screenshot 1 - Entry screen with Mood scales" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Mood Cairns screenshot 2 - Top of Charts screen with chart type selectors" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Mood Cairns screenshot 3 - Scrolled-down Charts screen showing chart key" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Mood Cairns screenshot 4 - Bottom of Entry screen showing Tags" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Mood Cairns screenshot 5 - History screen showing latest entries" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="Mood Cairns screenshot 6 - Tags edit screen with reordering handles" width="400">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" alt="Mood Cairns screenshot 7 - Main menu screen" width="400">
  <br>

</div>

## License

Copyright (C) 2026 lcdcode

Mood Cairns is free software: you can redistribute it and/or modify it under the terms 
of the GNU General Public License as published by the Free Software Foundation, either 
version 3 of the License, or (at your option) any later version. It is distributed 
WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or 
FITNESS FOR A PARTICULAR PURPOSE.

See LICENSE for details.

Bundled third-party components and their licenses are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), which is also shown in the app under
About > Open-source licenses.
