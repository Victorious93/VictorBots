# Contributing to VictorBots

Thanks for helping. VictorBots is an independent Android companion app for DroidCommand AI. Please read [AGENTS.md](AGENTS.md) before changing code; it is the binding rule set for this repository.

## Build and test

Prerequisites: JDK 17 or newer, Python 3, and the Android SDK with `platforms;android-35` and `build-tools;35.0.0`.

```bash
export ANDROID_HOME=/path/to/android-sdk
bash scripts/build-sdk.sh                     # debug APK -> app/build/sdk/VictorBots-0.2.0-debug.apk
bash scripts/test-jvm.sh                      # pure-Java suites on real SQLite and real TLS
(cd pc-runner && python3 -I test_runner_guards.py && python3 -I test_runner.py)
python3 -m unittest discover -s tests -p test_verify_comms_apks.py
bash scripts/build-test-sdk.sh                # instrumentation APK (run only on an isolated emulator)
```

These match the required CI checks, "JVM tests + SDK build" and "PC runner Python tests". "Gradle assembleDebug" and "Emulator smoke test" also run but are non-blocking.

## Branches and pull requests

- Branch from `main` and open the pull request against `main`.
- Keep each pull request focused on one change.
- Update [CHANGELOG.md](CHANGELOG.md) under **Unreleased** and record in [VERIFICATION.md](VERIFICATION.md) what you ran and what you did not.
- Never claim a device run, a live provider reply or a paired DroidCommand reply unless it actually happened.
- Wait for CI. Both required checks must pass.
- Preserve existing bots, chats and task data. Add an explicit database migration when the schema changes.

## Rules for the app

- **Theme:** dark neon only. Background `#0B0F1A`, cyan `#00E5FF` for primary actions and links, magenta `#FF2BD6` for secondary accents. No white or light backgrounds. `tests/jvm/ThemeTest.java` checks this.
- **English-only UI.**
- **No secrets:** never commit API keys, tokens, passwords or release signing keys. `signing/victorbots-debug.jks` is a public development-only key; do not use it for a release.
- **Stay a companion:** DroidCommand AI owns device execution, tools and hub pairing. Do not add root, shell, `su`, Shizuku or accessibility automation here.
- **Keep third-party license notices.**
- `ArtifactFileProvider` is the only content provider and `MainActivity.shareFile` the only file share; do not add another, export it, or grant write access. `ArtifactShareTest` and `ArtifactFilesTest` enforce this.

## Reporting bugs and ideas

Use the issue templates. For security problems, follow [SECURITY.md](SECURITY.md) instead of opening a public issue.

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
