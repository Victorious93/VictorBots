# CLAUDE.md — VictorBots

@AGENTS.md

The import above is the binding rule set for this repo; this file only adds a quick map.
Part of the [Victorious Framework](https://victorious-framework.pages.dev) fleet. Written
2026-12-12 from `main` at `04dcabe`.

## Read next

- [`ARCHITECTURE.md`](ARCHITECTURE.md): components and boundaries.
- [`VERIFICATION.md`](VERIFICATION.md): what has and has not been run. Update it with every change.
- [`docs/ROADMAP.md`](docs/ROADMAP.md): the phase plan. §10 is the PR order, §11 the owner's decisions.
- [`MANUAL.md`](MANUAL.md), [`docs/PACK_FORMAT.md`](docs/PACK_FORMAT.md), [`docs/VICTORLINUX.md`](docs/VICTORLINUX.md).

## Identity

- `applicationId` `com.victorious.bots`, `versionName` 0.2.0, `versionCode` 2 (`app/build.gradle`).
- `minSdk` 28, `targetSdk`/`compileSdk` 35.
- PC backend: `pc-runner/` (Python; `test_runner.py`).

## Build and test (from AGENTS.md and CI)

```sh
bash scripts/test-jvm.sh        # pure-Java suites (also tests/RulesTest.java in CI)
bash scripts/build-sdk.sh       # debug APK
bash scripts/build-test-sdk.sh  # instrumentation APK (build only in CI)
```

Instrumentation tests run only on an isolated emulator (`emulator-smoke.yml`). Never claim live
provider or DroidCommand integration unless it was actually tested.

## CI

- `android.yml` ("Android CI"): DroidCommand signer-pin check, rules checks, `test-jvm.sh`,
  `build-sdk.sh`, debug-signer check, instrumentation APK build, APK artifact.
- `emulator-smoke.yml`: emulator smoke test.
- `release.yml`: releases are the owner's call. No public release with the bundled debug key.

## Where the next work is

Per `docs/ROADMAP.md` §10 (2026-12-12), VictorBots' own items are built but not released or
device-tested. The remaining items wait on droidcommand-AI: the `discover` tier report and the
first privileged named capabilities (owner decides the list). Its PR #397 (`COMPANION_ASSIST`
model choice) merged on 2026-12-03; no paired reply has been observed on a device. Those changes
belong in droidcommand-AI, not here.

---
_Victorious Framework · VictorBots_

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
