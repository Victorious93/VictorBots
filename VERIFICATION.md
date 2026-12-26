# Victorious Framework — VictorBots verification


## Compare mode — 2026-12-25

`CompareMode` (pure Java) and `CompareScreen` (dark neon UI, accessible from **More → Compare bots** and direct-chat ⋮ → **Compare with another bot…**) let the owner compare 2–3 bots on one prompt without changing the database schema (stays `v13`).
* Ran locally (JDK 17, Android SDK): `CompareModeTest` (61 passed, 0 failed), `ChatDraftsTest` (108 passed, 0 failed), `GatewayTest`, `AssistPinCheckTest`, `ThemeTest`, `ArtifactShareTest`, `A11yTest`, `OutsideContentGuardTest`, `CloudBudgetTest`, `ChatExportTest`, and `bash scripts/build-sdk.sh` (debug APK built and verified with the VictorBots debug certificate). CI runs the full JVM suite, PC runner Python tests, Gradle `assembleDebug`, and Emulator smoke test.
* Not verified: physical Android phone, live provider call, or live paired DroidCommand reply.
## Cerebras provider preset — 2026-12-24

New `cerebras` entry in `ProviderPresets` (base URL `https://api.cerebras.ai/v1`, example IDs `gpt-oss-120b` and `qwen-3.8-27b`). The address and IDs were read on 24 December 2026 from Cerebras's own pages (inference-docs.cerebras.ai `resources/openai` and `models/overview`). The preset fills only the base URL and hints; no key, no schema change. `ProviderPresetTest` now expects ten documented providers plus Custom and the Cerebras chat endpoint.
* Ran: `bash scripts/test-jvm.sh` (JDK 17, rc 0, 0 FAIL lines; the slf4j test jar was fetched from Google's Maven Central mirror because Maven Central answered 429, checksum-verified against the pinned SHA-256).
* Not run: Android compile, a device, any live Cerebras request (no key used), CI.

## VictorLaunch Island app requests — 2026-12-24

`IslandExec` names `island.apps.list`, `island.app.set` and `island.app.permission`; `ActionGate.tierFor` puts them in the new `Policy.Tier.ISLAND` (optional, off by default) and `ActionGate.execute` checks their arguments with `IslandExec.validateArgs` before anything is built. `Tiers.Report.islandListed` records whether DroidCommand's last discover listed them; it changes the shown status only. `scripts/test-jvm.sh` includes `IslandExec.java` explicitly for the same reason as `ActionGate.java`.

**Verified (this container):** `scripts/test-jvm.sh` (with its pinned, checksum-checked libraries) passed every test class, exit 0; the new `IslandExecTest` has 22 passing checks (switch off refuses; a discover report never turns it on; exact arguments; VictorLaunch's own package, unknown actions, development permissions, short names and extra arguments are refused before sending; per-bot switches narrow it).

**Not verified:** the Capability tiers card, the per-bot card text and the Jobs confirmation were not compiled for Android or shown on a device; nothing has been sent to a real DroidCommand or VictorLaunch.

## Runtime permission allow-list pin (test only) — 2026-12-24

New `RuntimePermissionListTest` pins the 39 `android.permission.*` names `ActionGate` will send for `shizuku.permission.grant` and `shizuku.permission.revoke` (read by reflection from `ActionGate.RUNTIME_PERMISSIONS`), checks that 17 development, signature or special-access permissions (for example `WRITE_SECURE_SETTINGS`, `READ_LOGS`, `DUMP`, `MANAGE_EXTERNAL_STORAGE`) are absent, and that the set cannot be changed at run time. The list is a copy of droidcommand-AI's `RuntimePermissions.ALLOWED`; on 2026-12-24 the two were compared by script and are identical. The test does not read that repo, so it cannot notice a later change there; a change must be made in both places. No behaviour change.
* Ran: `bash scripts/test-jvm.sh` (whole suite, JDK 17; 92 classes, 7363 checks passed, 0 failed), with `build/libs` jars fetched from Google's Maven Central mirror because Maven Central answered 429. `RuntimePermissionListTest` alone: 21 passed. A temporary mutation that added `READ_LOGS` to the list made 2 of its checks fail (restored).
* Not run: Android compile, instrumentation tests, a device, a real droidcommand-AI, CI.

## MessengerComms structure guard (test only) — 2026-12-23

New `MessengerCommsTest` source-scans `MessengerComms` (the COMPANION_COMMS transport, which uses `android.*` and so cannot run in the JVM suite) and the manifest against the AGENTS.md 0.4.0 rules: `DcaBridge.verify` runs before the single `bindService`, the bind is restricted to droidcommand-AI's package, the reply handler accepts only that package's `sendingUid` and the result type, no main-thread use, unbind after any bind call, no broadcast/startService path, no COMPANION_COMMS component in the manifest, the only exported service is the Quick Settings tile, and the transport is constructed in exactly two places. No behaviour change.
* Ran: `bash scripts/test-jvm.sh MessengerCommsTest` with JDK 17 (16 passed, 0 failed). The full suite was not re-run (it exceeded this session's time limit); CI runs it.
* Not run: Android compile, instrumentation tests, a device, a real droidcommand-AI. This guards structure only; it does not prove the transport works.

## Shizuku runtime permission grant and revoke requests — 2026-12-24

`ActionGate.SHIZUKU_CHANGING` adds `shizuku.permission.grant` and `shizuku.permission.revoke` (droidcommand-AI #553). They are sent under the same conditions as the APK install request and only with exactly `package` and a `permission` in `ActionGate.RUNTIME_PERMISSIONS` (Android's runtime permissions; it must match droidcommand-AI's `RuntimePermissions.ALLOWED`, and DroidCommand checks again).

**Verified (this container):** `tests/jvm/ActionGateTest.java` compiled with `javac` against `json-20240303.jar` and the app sources, and run: 154 passed, 0 failed. With the runtime-permission check removed from `validateShizukuArgs`, 2 checks fail (a development permission gets sent), so the test guards it. `scripts/test-jvm.sh` now includes `ActionGate.java` explicitly, like `CommsCodec.java`: its runtime permission names (`android.permission.CAMERA` and so on) made the source scanner treat it as Android code, so CI's first run left it out and 71 test lines failed to compile. Reproduced here with the script's own scan and `javac` line: 71 errors before, 0 after.

**Not verified:** the Jobs screen text was not compiled or shown on a device; nothing has been sent to a real DroidCommand.

## First changing Shizuku action: APK install request — 2026-12-23

`ActionGate.SHIZUKU_CHANGING` holds `shizuku.apk.install` (droidcommand-AI #543). It is sent under the same conditions as the read-only checks (Shizuku switch on, a fresh `available` report) and only with exactly `package` and a 64-character lower-case `sha256`; VictorBots never sends a file or path. The job's OK text says it installs the named app, gives the SHA-256, and that DroidCommand asks for the file and checks it.
* Ran: `ActionGateTest` (128 passed, 0 failed, +19: refused with the switch off; sent once with exactly two arguments; missing, upper-case, short, unsafe-package, extra `apk_path` and non-text arguments refused before sending) and `TiersTest` (42 passed), compiled by hand as before. CI runs the full suite.
* Not tested: any phone, the DroidCommand file pick, or a real install.

## Character card lorebooks as memory suggestions — 2026-12-23

`CharacterCard` reads `character_book.entries` into `Card.lore` (memory-sized facts), the review lists them, and `CardScreen.create` adds them with `Memory.add(..., "card", "suggested", ...)` only after the bot is saved. `Memory.Item.provenance` names the card. No schema change.
* Ran: `bash scripts/test-jvm.sh` with JDK 17 (0 FAIL; new `CardLorebookTest` 40: entry mapping, macros, disabled/empty/non-object entries, sentence splitting and the four-fact cut, entry, fact and key limits, control characters, missing, empty, unreadable, string and null books, V3, suggestions kept out of `Memory.retrieve` until accepted, duplicates not added twice, and source scans of the create path; `CharacterCardTest` 99 and `MemoryTest` 54 unchanged).
* Not run: no SDK build locally (CI builds the APK), no device, no real card from a card site.

## Prompt variables in bot instructions — 2026-12-23

New `PromptVars` expands `{{date}}`, `{{time}}`, `{{weekday}}`, `{{datetime}}`, `{{model}}` and `{{bot}}`/`{{char}}` in the bot's own instructions when `PromptBuilder` builds a request and on the DroidCommand path in `MainActivity`. The bot editor shows a one-line hint. No schema change; the stored instructions are unchanged.
* Ran: `bash scripts/test-jvm.sh` with JDK 17 (see the PR for counts; `PromptVarsTest` 36 passed: fixed clock in two zones and a half-hour offset, unknown and malformed names left alone, `$` and backslash copied literally, no second expansion, and the real `PromptBuilder` over SQLite expanding only the instructions, never the summary, extra system text, the message, attachments or history).
* Not run: no SDK build locally (CI builds the APK), no device, no live provider.
