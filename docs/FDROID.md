# F-Droid readiness and Gradle-first builds

**Status: prepared, not submitted.** VictorBots is **not** submitted to F-Droid and is **not** listed on F-Droid. This document describes what is in the repository so a future submission is straightforward, and what still has to happen first. Nothing here has been built by F-Droid's build server or installed from F-Droid.

## What is in the repository

| Path | Purpose |
|---|---|
| `fastlane/metadata/android/en-US/title.txt` | Store title (F-Droid limit: 30 characters). |
| `fastlane/metadata/android/en-US/short_description.txt` | Short description (limit: 80 characters). |
| `fastlane/metadata/android/en-US/full_description.txt` | Full description (limit: 4,000 characters). |
| `fastlane/metadata/android/en-US/changelogs/2.txt` | Changelog for `versionCode` 2 (version 0.2.0). F-Droid reads changelogs named after the `versionCode`. |
| `fdroid/com.victorious.bots.yml` | Template of the F-Droid build recipe (the file fdroiddata would hold as `metadata/com.victorious.bots.yml`). |
| `gradle.properties` | Shared Gradle settings: UTF-8, no Gradle build cache. |
| `app/build.gradle` | Turns off the Google dependency-metadata block in APKs and bundles. |
| `tests/jvm/FdroidReadinessTest.java` | Checks the files above stay consistent. |

Fastlane-style metadata is the format F-Droid reads from the app's own source tree, so descriptions and changelogs can be maintained here.

## The recipe template

`fdroid/com.victorious.bots.yml` records:

* `License: MIT`, matching `LICENSE`.
* `SourceCode` and `IssueTracker` pointing at `Victorious93/VictorBots` on GitHub.
* `versionName: 0.2.0` and `versionCode: 2`, matching `app/build.gradle`.
* `subdir: app` and `gradle: yes`, so F-Droid would run the standard Gradle `assembleRelease` for the `app` module. The app has no third-party runtime libraries and no proprietary Google Play Services, Firebase, Crashlytics, ads or analytics dependencies.
* No `AntiFeatures`. VictorBots has no tracking, ads or analytics. Network use is limited to destinations the owner configures: DroidCommand AI on the same phone, or an optional HTTPS OpenAI-compatible provider or PC that the owner adds. Nothing is contacted by default, so the optional endpoint is explained here rather than marked as an anti-feature.
* `AutoUpdateMode: None` and `UpdateCheckMode: None`: automatic update checks and automatic build entries stay off until there is a real release tag to check against.

The `commit: v0.2.0` line is a **placeholder**. The repository has no tags yet.

## Clean Gradle builds

Requirements: JDK 17 or newer, Android SDK `platforms;android-35` and `build-tools;35.0.0`.

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew --no-daemon :app:assembleDebug     # -> app/build/outputs/apk/debug/app-debug.apk
./gradlew --no-daemon :app:assembleRelease   # -> app/build/outputs/apk/release/app-release-unsigned.apk (unsigned)
bash scripts/test-jvm.sh                     # pure-Java test suites, including FdroidReadinessTest
```

Notes:

* `scripts/build-sdk.sh` remains the supported, dependency-free build path. It uses the same `minSdk` 28, `targetSdk` 35, `versionCode` 2 and `versionName` 0.2.0 as `app/build.gradle`, and compiles Java with `-source 8 -target 8`, the same level as `compileOptions` in `app/build.gradle`. Both build with JDK 17.
* `dependenciesInfo { includeInApk = false; includeInBundle = false }` stops Android Gradle Plugin from adding Google's encrypted dependency-metadata block to the APK signing block. F-Droid's scanner flags that block, and the app has no dependencies to list anyway.
* The release build type is **not** signed with the public development debug key. `assembleRelease` produces an unsigned APK. The debug build type keeps using the public development key in `signing/victorbots-debug.jks`.
* No release keystore or private secret is stored in the repository.
* Byte-for-byte reproducible APKs are **not** claimed. The SDK script output is already known not to be byte-reproducible across runs (see `VERIFICATION.md`), and Gradle output has not been compared across machines.

## What still waits for a signed release

1. A production signing key kept outside the repository, and a signed release tag (for example `v0.2.0`). There is no GitHub Release yet.
2. Replacing the placeholder `commit` in the recipe with that tag, and deciding `AutoUpdateMode` / `UpdateCheckMode` (for example `Version` and `Tags`).
3. A decision by Victorious on whether to submit to F-Droid at all, and whether to aim for reproducible builds signed by the upstream key.
4. Store graphics (icon and screenshots in `fastlane/metadata/android/en-US/images/`) and a physical-device test. Neither is included here.

Until then, treat these files as preparation only.
