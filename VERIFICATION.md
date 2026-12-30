# Victorious Framework — VictorBots verification

## Action type in team replies · 2026-12-30

[Certain] Ran `bash scripts/test-jvm.sh TeamJobsTest TeamJobsNoPayloadTest A11yTest` (JDK 17): 36, 64 and 187 checks passed, 0 failed. Added `TeamJobs.action` and a source check that `TeamScreen` shows it. Not run: the full suite, the Android build (no SDK here; CI compiles it), layout on a screen, and any device.

## Approval line in the team chat · 2026-12-30

[Certain] Ran `bash scripts/test-jvm.sh TeamJobsTest TeamStopPlanTest TeamStopPlanPendingTest A11yTest` (JDK 17): 30, 9, 14 and 187 checks passed, 0 failed. Added `TeamJobs.approval` and a source check that `TeamScreen` shows it. Not run: the full suite, the Android build (no SDK here; CI compiles it), layout on a screen, and any device.

## Binding line in the team chat · 2026-12-30

[Certain] Ran `bash scripts/test-jvm.sh TeamJobsTest A11yTest` (JDK 17): 23 and 187 checks passed, 0 failed. Added one source check that `TeamScreen` shows `TeamJobs.binding` for waiting jobs. Not run: the full suite, the Android build (no SDK here; CI compiles it), layout on a screen, and any device.

## Team job binding helper · 2026-12-30

[Certain] Ran `bash scripts/test-jvm.sh TeamJobsTest TeamStopPlanTest TeamStopPlanPendingTest` (JDK 17, real SQLite): 22, 9 and 14 checks passed, 0 failed. Added `TeamJobs.binding` and 5 checks. Not run: the full suite, the Android build (no SDK here; CI compiles it), a mutation check, the screen wiring (not built), and any device.

## Team Stop pending-until-acknowledged tests · 2026-12-30

[Certain] Ran `bash scripts/test-jvm.sh TeamStopPlanPendingTest TeamStopPlanTest TeamJobsTest` (JDK 17, real SQLite): 14, 9 and 17 checks passed, 0 failed. Test only, no source change. Not run: the full suite, the Android build (no SDK here; CI compiles it), a mutation check, and any device.

## Local reply practice · 2026-12-29

The first expanded emulator run could no longer find Save or Close after the test sent Escape to hide the keyboard. The revised walk takes a screenshot with the keyboard open and taps Save directly. It requires the receipt, an empty reply field, the next prompt and the learning switch back off.

[Certain] Built the debug APK and instrumentation APK with JDK 17, SDK 35 and the repository scripts. Verified the debug signature. ReplyPracticeTest passed 21 checks on real SQLite covering default-off behavior, repeat examples, stale chat identity, deletion, privacy filters and bot isolation. The [GitHub emulator run](https://github.com/Victorious93/VictorBots/actions/runs/52598465594) opened practice and skipped a turn with learning off. The expanded walk also checks an explicit save and the switch reset. No local emulator, real phone, external provider or carrier test.

## Share a job file — 2026-12-29

* Ran locally (JDK 17): full `bash scripts/test-jvm.sh`, 117 test classes, 0 failed after the fix below (`ArtifactFilesTest` 73, `ArtifactShareTest` 839, `ChatExportTest` 56, `ManifestSurfaceTest` 24, `ShareInTest` 112, `OutsideContentGuardTest` passed). CI first caught two more no-provider checks (`ManifestSurfaceTest`, `ShareInTest`); both now allow only the non-exported `ArtifactFileProvider`. Symbolic-link escapes (a link file and a linked token folder) were exercised and refused.
* Seven deliberate breaks were each caught by a named check, then reverted: provider exported, write mode allowed, write grant added, a second `EXTRA_STREAM`, the confirm removed, APKs allowed, a second provider.
* Not run: the Android build locally (no SDK here; CI compiles it), and any device test of the share sheet, the receiving app's read, or cleanup after a restart.

## First phone-run verification checklist — 2026-12-27

Adds `docs/FIRST_PHONE_RUN.md`, an ordered checklist for the first run of the 0.2.0 debug APK on a real Android 9+ phone, with an optional tablet pass. Each step has an action, an expected result, and a `[ ] pass / [ ] fail / notes` slot. It covers install and signer verification (VictorBots debug signer SHA-256 `23:CE:FC:35:FA:9B:8C:E1:F5:D3:CC:E7:B1:89:AA:34:0F:F6:50:51:83:4C:C8:99:6E:AD:A0:8D:6A:0F:5B:82`), first launch and the dark neon theme, the four starter bots, creating and editing a bot, persistent chats and chat search, the DroidCommand `COMPANION_ASSIST` path (Connect DroidCommand wizard, pinned DroidCommand debug signer `88:00:51:A6:D9:5D:38:DD:8D:81:E1:93:1E:17:05:48:03:87:D5:93:C3:09:43:53:99:68:E6:EF:11:A0:C8:4D`, one outstanding request at a time, text-only replies, and a mismatched-signer negative check), the optional HTTPS provider, the outside-content send guard, share-in / Ask a bot, character-card import, Markdown redacted export, compare mode, the capability browser, per-bot app and task access, allowed accounts, jobs and resource-aware scheduling, the optional PC runner, bot packs (14 official packs), TalkBack, tablet layout, and the workspace JSON export. New `tests/jvm/FirstPhoneRunDocTest.java` checks that the checklist exists, contains both fingerprints exactly, names each major section, and that those fingerprints match the README and `DcaBridge.DEBUG_PIN`. Database schema stays `v13`. No app behaviour changed.

* The checklist itself has **not** been run on a physical phone or tablet. Writing it does not verify any step.



## Offline PC runner agent test harness — 2026-12-27

Adds `pc-runner/agent_eval/` (harness, 27 scenarios, optional pinned `requirements-eval.txt`) and `pc-runner/test_agent_eval.py`. No change to the runner or the Android app. Database schema stays `v13`.

* `python3 -I agent_eval/harness.py --release-check` (from `pc-runner/`): 27 scenarios, 27 passed, 0 failed, release check PASSED, exit 0.
* `python3 -I test_agent_eval.py -v`: 6 tests, OK (about 77 s, because it runs the harness three times).
* Mutation check: changing the expected status of `inject-argv-from-phone` made the release check exit 1 and name that scenario.
* `--kit` with `agent-learning-kit==0.3.9` installed in a separate virtualenv: kit exit 0, release check PASSED. With dummy Future AGI keys and telemetry opt-in variables set in the environment, a socket/DNS logger recorded only `127.0.0.1` connections. Without the kit installed, `--kit` exits 1 with a clear message.
* `--judge-url` against a fake local OpenAI-compatible server: 27 advisory verdicts recorded, exit 0. A non-loopback judge URL is refused with exit 2.
* Existing Python tests: `test_runner.py` 18 run, OK, 1 skipped; `test_runner_guards.py` 41, OK; `test_comfyui_preset` 4, OK; `tests/test_verify_comms_apks.py` 27, OK.
* Not verified: a real local model as the judge (only a fake server), the kit on Python versions other than 3.12, Windows/macOS, and the Android app (the harness only exercises the PC runner HTTP API).


## Per-bot account / profile scoping — 2026-12-26

`BotAppAccess` stores per-bot, per-app allowed account / profile ids in the same KV record as the app and task switches (database schema stays `v13`). An empty list adds no restriction. A non-empty list is fail-closed: `ActionGate.execute(..., botId)` and the new `ActionGate.preview(capability, botId, args)` refuse the request unless it names a listed id in `account_id`, `profile_id`, `account`, `profile` or `sim_slot` (trimmed, case-insensitive). Missing, unlisted, blank, non-scalar and conflicting ids are refused, including a `confirmId` retry. `JobsScreen` previews pass the job arguments. After a restricted request passes, those keys are removed before argument validation and sending, because the Victorious Browser and VictorLaunch Island contracts reject unknown keys. The **App & task access** screen shows each app's account summary and an **Allowed accounts…** editor. The capability browser's per-bot view shows the same summary. Bot deletion clears the lists; backup export does not include them.

* Ran locally (JDK 17, Android SDK): the full pure-Java suite, 105 test classes, 10,238 checks passed, 0 failed (`BotAppAccessTest` 282, `CapabilityBrowserTest` 200, `ActionGateTest` 154, `ArtifactShareTest` 678, `ThemeTest` 178, `A11yTest` 180, `FdroidReadinessTest` 115).
* `bash scripts/build-sdk.sh`: debug APK built and verified (APK Signature Scheme v3) with the VictorBots debug certificate, SHA-256 `23:CE:FC:35:…:5B:82`.
* Not verified: any physical Android phone, live VictorSMS, or live droidcommand-AI. VictorSMS does not yet expose account-aware ops through DroidCommand.

## F-Droid readiness and Gradle-first build polish — 2026-12-25

Adds Fastlane-style store metadata (`fastlane/metadata/android/en-US/title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/2.txt`), a template F-Droid recipe (`fdroid/com.victorious.bots.yml`), `docs/FDROID.md`, and `gradle.properties`. `app/build.gradle` turns off `dependenciesInfo` for APKs and bundles, and the release build type is no longer signed with the public development debug key. New `tests/jvm/FdroidReadinessTest.java` checks the metadata limits, the Gradle settings, the recipe template and that no release key or private key is tracked. Database schema stays `v13`. No app behaviour changed.
* Ran locally (JDK 17, Android SDK): the full pure-Java suite, 105 test classes, 10,162 checks passed, 0 failed. The box ran out of memory partway through one `scripts/test-jvm.sh` run, so the remaining classes, plus `JobResendGuardTest` and `FdroidReadinessTest`, were rerun one class at a time with a 384 MB heap; every class printed its summary with 0 failed. Included: `FdroidReadinessTest` (115), `ActionGateTest` (154), `ArtifactShareTest` (678), `ThemeTest` (178), `A11yTest` (180), `LayoutMetricsTest` (2039). Mutation check: setting `includeInApk = true` made `FdroidReadinessTest` fail 1 check; the file was restored.
* `ANDROID_HOME=/workspace/android-sdk ANDROID_SDK_ROOT=/workspace/android-sdk ./gradlew --no-daemon :app:assembleDebug :app:assembleRelease`: BUILD SUCCESSFUL. The debug APK verified with the VictorBots debug certificate, SHA-256 `23:CE:FC:35:…:5B:82`. The release output is `app-release-unsigned.apk`, and `apksigner verify` reports it is not signed. The debug APK signing block has no Google dependency-metadata block (id `0x504b4453`).
* `bash scripts/build-sdk.sh`: debug APK built and verified with the same debug certificate.
* Python: `pc-runner/test_runner.py` 18 run, OK, 1 skipped; `test_runner_guards.py` 41, OK; `test_comfyui_preset` 4, OK; `tests/test_verify_comms_apks.py` 27, OK.
* Not verified: submission to or listing on F-Droid (not done), an F-Droid build-server build, byte-for-byte reproducible builds, a signed release, and any physical Android phone.

## TalkBack accessibility and tablet / wide-screen layout — 2026-12-25

`LayoutMetrics` (pure Java, no android imports) computes width classes, centred side padding, chat-bubble max width, compare column counts, two-pane list/detail widths, the 48 dp touch floor and combined row summaries. `Ui` marks headings, adds polite live regions, raises button and chip minimum heights to 48 dp and combines rows into one screen-reader stop. `MainActivity` centres wide single-pane screens and shows a two-pane list + chat on Expanded widths for Bots and Teams. `CompareScreen` lays reply cards out in 1, 2 or 3 columns by width class. Database schema stays `v13`.
* Ran locally (JDK 17, Android SDK): full `bash scripts/test-jvm.sh` (104 test classes, exit 0, 9,932 checks passed across the 101 classes that print a summary, 0 failed), including `LayoutMetricsTest` (2039 passed, 0 failed), `A11yTest` (180), `ActionGateTest` (154), `ArtifactShareTest` (678) and `ThemeTest` (178); `pc-runner` Python tests (`test_runner.py` 18 run, OK, 1 skipped; `test_runner_guards.py` 41, OK; `test_comfyui_preset` 4, OK) and `tests/test_verify_comms_apks.py` (27, OK); and `bash scripts/build-sdk.sh` (debug APK built and verified with the VictorBots debug certificate, SHA-256 `23:CE:FC:35:…:5B:82`).
* Not verified: physical Android phone or tablet, emulator layout at tablet widths, live TalkBack session, keyboard or D-pad navigation on a device.


## Capability browser — 2026-12-25

`CapabilityBrowser` (pure Java) and `CapabilityBrowserScreen` (dark neon UI, **More → Capability browser** and **More → Capability tiers → Capability browser (read-only)**) show a read-only inventory without changing the database schema (stays `v13`).
* Ran locally (JDK 17, Android SDK): full `bash scripts/test-jvm.sh` (100 test classes, 7,853 checks passed, 0 failed), including `CapabilityBrowserTest` (194 passed, 0 failed), `BotAppAccessTest` (197), `ActionGateTest` (154), `BrowserExecTest` (135), `IslandExecTest` (22), `TiersTest` (42), `ThemeTest` (174), `ArtifactShareTest` (673), `A11yTest` (150) and `AssistPinCheckTest` (5); `pc-runner` Python tests (62 passed, 1 skipped); and `bash scripts/build-sdk.sh` (debug APK built and signed with the VictorBots debug certificate, SHA-256 `23:CE:FC:35:…:5B:82`).
* Not verified: physical Android phone, live DroidCommand `discover`, live PC runner, live provider or MCP server.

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

## Third read-only Shizuku diagnostic: recent crashes of one app — 2026-12-23

`ActionGate.SHIZUKU_READ_ONLY` now also holds `shizuku.crash.lines` (droidcommand-AI's crash lines capability), with the same single `package` argument rule as app info.
* Ran: `ActionGateTest` (109 passed, 0 failed, +9: sent once with a package; no package and an unsafe package refused before sending) and `TiersTest` (42 passed), compiled by hand as before. CI runs the full suite.
* Not tested: any phone, or against a real DroidCommand build.

## Anthropic (Claude) and Google Gemini provider presets — 2026-12-23

Two presets added to `ProviderPresets`: Anthropic (`https://api.anthropic.com/v1`, Anthropic's OpenAI SDK compatibility layer) and Google Gemini (`https://generativelanguage.googleapis.com/v1beta/openai`). Addresses and example model IDs were read from each provider's own page on 23 December 2026 (platform.claude.com/docs/en/api/openai-sdk, ai.google.dev/gemini-api/docs/openai). The Anthropic note says the layer is meant for testing, that temperature and top_p should stay blank, and that Discover models may list nothing. No other code changed; no schema change.
* Ran: `bash scripts/test-jvm.sh` with JDK 17 (rc 0, 7205 PASS lines, 0 FAIL; `ProviderPresetTest` 395).
* Not run: no live Anthropic or Gemini request (no keys used, none spent), no SDK build locally (CI builds the APK), no device.

## Reply versions for the last exchange — 2026-12-23

`ChatHistory.versions` lists the kept versions of a direct chat's last exchange (the replaced messages after the last visible message before the tail's owner message), and `ChatHistory.switchTo` swaps the shown one in one transaction with a stale-screen check. The chat screen shows ‹ › and "Reply n of m" beside Regenerate. No schema change.
* Ran: `bash scripts/test-jvm.sh` with JDK 17 (see the PR for counts; `ReplyVersionsTest` 41 passed: pure tail logic, older turns' replaced messages excluded, failed and notice versions left out, the real switch over SQLite in both directions with the chat-search index following, stale and out-of-range switches refused with nothing changed, a pending reply blocking the switch, another chat untouched, and a source scan that the screen's switch sends nothing).
* Not run: no SDK build locally (CI builds the APK), no device.

## Second read-only Shizuku diagnostic: app info for one app — 2026-12-22

`ActionGate.SHIZUKU_READ_ONLY` now also holds `shizuku.package.info` (droidcommand-AI's app info capability). It is sent under the same conditions as the device state check, and only with exactly one argument, `package`, a text value that passes the same package-name rule DroidCommand applies (`PrivilegedNames.isSafeAndroidName`). The job's OK text names the app. The tier screen's note lists both checks.
* Ran: `ActionGateTest` (100 passed, 0 failed, +17: sent once with only the package argument; missing, unsafe, extra, misnamed and non-text package arguments refused before sending) and `TiersTest` (42 passed), compiled by hand as before (SQLite suites and the SDK build not run locally; CI runs them).
* Not tested: any phone, or against a real DroidCommand build.

## First privileged action: read-only Shizuku device state — 2026-12-22

`ActionGate` now sends one privileged capability, `shizuku.device.state` (droidcommand-AI PR #540), and only when all of these hold: the owner's Shizuku tier switch is on, DroidCommand's last tier report is fresh and says Shizuku is `available`, and the request has no arguments. Every other Shizuku action (for example `shizuku.package.grant`) and every root action is still refused as unavailable with the reason "only sends named read-only diagnostics". The job's OK text in `JobsScreen` adds that it needs the tier and only reads. DroidCommand still shows its own Allow screen.
* Ran: `ActionGateTest` (83 passed, 0 failed, +18: switch off refused, nothing reported unavailable, sent once as an execute with the right capability, grant still unavailable, root still unavailable, arguments refused, a report older than 24 h unavailable) and `TiersTest` (42 passed), compiled by hand with the same pure-source set as `scripts/test-jvm.sh` (Maven Central rate limits; SQLite suites not run locally). CI runs the full script.
* Not tested: any phone. Whether a real DroidCommand build returns `executed` for this capability depends on droidcommand-AI #540 and has not been seen on a device.

## droidcommand-AI tier reply pinned (tests only) — 2026-12-22

droidcommand-AI PR #534 (merged 22 December 2026) made COMPANION_EXEC `discover` add `"tiers":{"shizuku":"available|unavailable","root":"available|unavailable"}`. `tests/jvm/TiersTest.java` now feeds `Tiers.fromReply` the exact reply shape that droidcommand-AI builds (capabilities as objects, approval note, `expires_max_ms`, then `tiers`) and the same reply without `tiers`. No app code changed.
* Ran: `TiersTest` (42 passed, 0 failed, +7) and `ActionGateTest` (65 passed), compiled with the same pure-source set as `scripts/test-jvm.sh` but by hand: `fetch-test-libs.sh` got HTTP 429 from Maven Central for sqlite-jdbc, so `json` and a checksum-matched local `slf4j-api` were used and suites needing SQLite (for example `DcaExecTest`) were not run locally. CI runs the full script.
* Not run: a real VictorBots asking a real DroidCommand on a phone; the Shizuku-granted path.

## Resource-aware job scheduling (no schema change) — 2026-12-21

Added `ResourceScheduler`, `JobMonitor.submitScheduled`, the read-only **Resource scheduling** card and pre-start recheck in `JobsScreen`, and optional read-only `resources` telemetry in `pc-runner/victorbots_runner.py` `GET /capabilities` (schema stays v13; requirements and cached snapshots are stored in KV).

* **JVM-tested (`[Certain]`):** targeted local run passed: `ResourceSchedulerTest` (102 passed, 0 failed — covers model/memory matching, low battery, charging, cooling down, missing/stale telemetry never authorizing a new destination, owner-selected device, deadlines, expired approvals, cancellation, pre-start eligibility recheck, disconnect after dispatch + pending reconciliation blocking a second phone, runner resource parser, KV persistence, v13 schema check, and source scan proving no shell/messaging access), `JobMonitorTest` (41 passed), `JobRoutePreviewTest` (114 passed), `ActionGateTest` (65 passed), `ArtifactShareTest` (643 passed), `ThemeTest` (174 passed). The full JVM suite runs in GitHub Actions ("JVM tests + SDK build (required)").
* **Python-tested (`[Certain]`):** `pc-runner` `test_runner.py` (18 ran, 17 ok, 1 skipped), `test_runner_guards.py` (41 ok), `test_comfyui_preset` (4 ok).
* **Built (`[Certain]`):** `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` compiled all Java sources and signed `VictorBots-0.2.0-debug.apk` (v3 scheme, documented debug signer).
* **Not run here (`[Certain]`):** Not verified on a physical Android phone or against a live paired PC runner / DroidCommand instance.

## Per-bot app & task access (no schema change) — 2026-12-21

Added `BotAppAccess`: per-bot app switches and per-task switches, all OFF by default, stored in settings (KV; schema stays v13). `ActionGate.preview/execute(..., botId)` checks them after the global tier decision for jobs tied to a bot (`JobsScreen` passes the job's bot, including the `confirmId` retry). Screens: bot editor → **App & task access** and More → Capability tiers → **App & task access for one bot**. Capabilities DroidCommand lists in `discover` are grouped by prefix (for example future `victorsms.*`) and shown OFF. Bot deletion and pack uninstall clear the deleted bot's switches.

* **JVM-tested (`[Certain]`):** targeted local run `bash scripts/test-jvm.sh BotAppAccessTest ActionGateTest BrowserExecTest TiersTest OutsideContentGuardTest ArtifactShareTest ThemeTest`: `BotAppAccessTest` 197, `ActionGateTest` 65, `BrowserExecTest` 135, `TiersTest` 35, `ArtifactShareTest` 638, `ThemeTest` 174, `ChatExportTest` 56 passed, `OutsideContentGuardTest` checks passed, 0 failed (re-run after rebasing onto #147, 67f45fb). The full JVM suite runs in GitHub Actions ("JVM tests + SDK build (required)").
* **Built (`[Certain]`):** `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` compiled all Java sources, including `BotAppAccess`, and signed `VictorBots-0.2.0-debug.apk`.
* **Not run here (`[Certain]`):** Not verified on a physical Android phone or against live installed `droidcommand-AI` / `Victorious Browser` apps.

## Victorious Browser COMPANION_EXEC wiring (Step 3; no schema change) — 2026-12-20

Added `BrowserExec` and wired the 8 frozen `browser.*` operations (`browser.tab.list`, `browser.page.read`, `browser.page.navigate`, `browser.page.scroll`, `browser.page.back`, `browser.page.click`, `browser.page.type`, `browser.page.submit`) through `ActionGate` -> `DcaExecSender` (`ai.droidcommand.app.companionexec.CompanionExecActivity`), `Policy.Tier.BROWSER` (default OFF; never auto-enabled by `discover`), `Tiers`, `DcaExecCodec`, `Jobs`, `JobsScreen`, `MoreScreens`, and `OutsideContent.BROWSER` (#143).

* **Implemented & JVM-tested (`[Certain]`):** `tests/jvm/BrowserExecTest.java` (135 checks) plus full JVM suite (`bash scripts/test-jvm.sh`, 0 failed; including `ActionGateTest`, `DcaExecTest`, `TiersTest`, `OutsideContentGuardTest`, `ThemeTest`, `GatewayTest`, `RunnerTest`, `ArtifactShareTest`). Covers all 8 `browser.*` ops, argument validation, default-OFF tier gating, `discover` never auto-enabling, `browser.page.read` 16 KB output retention and chat tainting via `OutsideContent.BROWSER`, `requires_confirm` -> `AWAITING_APPROVAL` with no auto-retry and owner-triggered retry using the real `confirmId` and a fresh `request_id`, and standalone fallback when DroidCommand is absent.
* **Built (`[Certain]`):** `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` compiled all Java sources and signed/verified `VictorBots-0.2.0-debug.apk`.
* **Not run here (`[Certain]`):** Not verified on a physical Android phone or against live installed `droidcommand-AI` / `Victorious Browser` apps (GitHub Actions runs Gradle `assembleDebug` and the Android emulator smoke test).

## Confirmed inference route

The chat worker checks the route shown in the send confirmation before dispatch and carries it to subsequent model rounds in a conversation with tools. `GatewayTest` covers an unchanged route, a same-origin path change and a model change. `ToolLoopTest` covers a route change between rounds. Both focused suites passed locally (150 GatewayTest checks and 42 ToolLoopTest checks) using the Eclipse compiler and the pinned test libraries. Android compile and emulator verification are pending. No live provider was contacted.


## ChatImages storage formats (tests only) — 2026-12-17

New `tests/jvm/ChatImagesFormatsTest.java` (27 checks). `ChatImagesTest` covers the chat flow with JPEG data; this adds the storage boundaries it did not pin. Covered: PNG, GIF, WebP and JPEG bytes are stored with their own extension; the extension follows the bytes, not the declared MIME type (PNG bytes declared as JPEG are `.png`); SVG, bad base64, an empty payload, `null` and a non-image data URI are refused and leave the folder and the row untouched; a file exactly at the size limit is sent and one byte over is not; upper-case extensions, 19-digit names, a trailing newline, nested names, `null` and unknown extensions are not names this class wrote; a store that returns `null` or throws gives no image; `prune` keeps rows' files of every type and a second prune removes nothing.
* Ran: `bash scripts/test-jvm.sh ChatImagesFormatsTest ChatImagesTest` (27 and 32 passed, 0 failed). A deliberate break (the `.jpg` fallback in `ChatImages.fileName` changed to `.png`) failed 3 checks, then was reverted. The whole-suite run of `scripts/test-jvm.sh` was started but hit this session's time limit before finishing; the suites that finished before it (199, 134 and 65 checks, among others) had 0 failed. CI runs the whole suite.
* Not run: the Android compile, instrumentation tests, the emulator, a device. No behaviour change.

## Character card import fully off the UI thread (no schema change) — 2026-12-17

`CardScreen.read(bytes)` now parses the picked card file and decodes the small preview of its image inside `MainActivity.offMain`, so `onFile` only stores the result and the review screen shows the already-decoded preview instead of decoding the PNG on every redraw. **Create this bot** saves the bot and, when chosen, decodes and re-encodes the card image as the avatar in `offMain` too; a second tap while it works does nothing, and the button reads "Creating…". `offMain` is now package-private so the card screen can use it.

* Ran: `bash scripts/test-jvm.sh` (68 suites, 0 failed) on top of `10abd7e`; `PickerIoTest` now 15 checks (6 new: parse and preview in `read`, nothing decoded in `onFile` or the review, create's save and avatar inside `offMain`, the double-tap guard, `creating` cleared on success and on failure), `CharacterCardTest` 99 checks unchanged.
* Not run: no emulator, device or Android build here (CI builds the APK). No card was imported on a phone.

## Markdown link-target edge cases (tests only) — 2026-12-17

New `tests/jvm/MarkdownUrlTest.java` (34 checks). `Markdown.safeUrl`, `hostOf` and the mismatch flag had a list of hostile targets in `MarkdownTest`; this adds the boundaries it did not pin. Covered: port 1 and 65535 allowed, 0, 65536, six digits and a signed port refused; IPv6 literals (with and without a port, missing bracket, text after the bracket, empty port, port 0); where the authority ends (query or fragment directly after the host, `@` after the path or in the query is not credentials, trailing-dot host, empty host with a port, `https:` alone, null and blank, trimming); `hostOf` for IPv6 and stopping at `?` and `#`; the mismatch flag (subdomain trick, label with a path, same host with another port or case, sentence labels, a flagged link is still a link, a refused target is never a link). No production code changed.
* Ran: the new test compiled with `Markdown`, `MathText` and `T` and run with the system JDK (34 passed, 0 failed). Deliberate break: allowing ports 0 to 99999 failed 3 checks, then was reverted. Removing the `@` check alone did not fail any check, because the port check also refuses `host:80@evil/`; the two checks are redundant for that input.
* Not run: `bash scripts/test-jvm.sh` for the whole suite (CI runs it), Android parts, instrumentation tests, a device.
* Not changed, noted: `safeUrl` accepts non-ASCII letters and punctuation in the host (for example U+3002, which browsers treat as a dot), so a look-alike host is a link; the mismatch flag only compares the visible label's host with the target's, so it is a warning and not a homograph defence. Not tested here as a requirement.

## Router.route edge cases (tests only) — 2026-12-17

New `tests/jvm/RouterRouteTest.java` (24 checks). `Router.parse` and `Router.heuristic` have `RouterTest`; `Router.route` (the live Chief of Staff routing call) was covered only indirectly by `TeamTest`. Covered: a usable model reply is used and reaches the PC with its token; the roster leaves out muted members; the usage row has purpose `ROUTING`; under PC_PREFERRED and PC_ONLY a cloud profile is never called for routing and the heuristic answers with an honest "routing call not used" line; a provider error is one attempt (no retry) and falls back with a bounded line; replies naming no listed speaker (prose, unknown id, muted id) fall back with their own wording; a DroidCommand bot is never asked to route. No production code changed.
* Ran: `bash scripts/test-jvm.sh` (whole suite, exit 0, no FAIL lines) including the new `RouterRouteTest` (24 passed, 0 failed). A deliberate break (ROUTING made owner-initiated and confirmed, so cloud would be used) failed four checks, then was reverted.
* Not run: the Android compile, instrumentation tests, the emulator, a device, pc-runner tests.

## Tiers report edge cases (tests only) — 2026-12-16

New `tests/jvm/TiersTest.java` (35 checks). `Tiers` was covered only by a short stretch inside `ActionGateTest`. Covered: tier value wording (running/present/absent/not_running/none, case and spaces, booleans, `available` flag beating `status`, numbers, null, unknown words); unusable replies (null, refused, garbage, wrong version) keeping the previous report; a reply with no `tiers` field meaning "unavailable"; staleness (an available claim becomes unknown just past 24 h, an unavailable one stays unavailable, non-root never stale); clock set back over a minute; never-asked report; store/load round trip, corrupt or hostile stored JSON, negative stored time, and the stored source note being clipped. No production code changed.
* Ran: `TiersTest` (35 passed, 0 failed), `ActionGateTest` (65 passed) and `GatewayTest` (145 passed), compiled with the same pure-source set as `scripts/test-jvm.sh`. `scripts/fetch-test-libs.sh` was rate-limited (HTTP 429) for the slf4j jar, so the compile and run steps were done by hand with the existing json and sqlite jars. A full-suite run was started but stopped for time; CI runs the whole suite.
* Not run: Android parts, instrumentation tests.

## RoutineNotice edge cases (tests only) — 2026-12-16

New `tests/jvm/RoutineNoticeTest.java` (59 checks). Until now `RoutineNotice` was covered only by a few wording and opt-in checks inside `RoutineTemplatesTest`. Covered: `clip` (null, boundary, never splits a surrogate pair, never longer than the limit); status labels and title fallbacks; notice body text (where it ran, outcome, error clipped to 180, blank error ignored); history lines; `Summary.of` counts, latest-run choice regardless of list order, PC routines never showing a phone next-run time; `freshCompletions` (first call only records a baseline, unfinished runs never notify, baseline per routine, damaged baseline reset, no store); `fromRunner` (seconds vs milliseconds, `note` / `job_state`, junk entries). No production code changed.
* Ran: `RoutineNoticeTest` compiled with the same pure-source set as `scripts/test-jvm.sh` and run with the system JDK (59 passed, 0 failed). The full suite was not completed in this session (the runner is slow here and was stopped); its first 103-check stretch passed before it was stopped. CI runs the whole suite.
* Not run: Android parts (`RoutineAlerts` posting), instrumentation tests.

## MemoryAssistant.parseFacts edge cases (tests only) — 2026-12-16

New `tests/jvm/MemoryAssistantParseTest.java` (17 checks). `parseFacts` (model reply to suggestion strings) had two checks inside `MemoryTest`. Covered: empty, malformed and object-only replies; the five-fact cap; skipped non-string and too-short items not using up slots; whitespace collapsing; the 6-character minimum and `Memory.MAX_BODY` boundaries; prose and code fences around the array. No production code changed.
* Ran: `bash scripts/test-jvm.sh MemoryAssistantParseTest MemoryTest` with the system JDK (17 passed, 0 failed; MemoryTest 54 passed, 0 failed). The full suite was started first but cut off by the session's time limit, so it was not completed here; CI runs it.
* Not run: the full suite to completion, pc-runner tests, any Android build, emulator or device.

## Picker file work off the UI thread (no schema change) — 2026-12-16

`MainActivity.offMain` runs the file work behind a picker result on a background thread (`app.runAsync`) and hands the result to the UI thread, dropping it if the screen has closed: workspace export (build and write), avatar import (read up to 8 MB, decode, save), backup import (read), character card file (read), and saving a job artifact (write).

* Ran: `bash scripts/test-jvm.sh` (68 suites, 0 failed, on top of #124), including the new `PickerIoTest` (9 source checks). `CharacterCardTest`'s bounded-read check now names the new variable; its meaning is unchanged.
* Not run: no emulator, device or Android build here (CI builds the APK). None of these pickers was opened. Still on the UI thread: making a bot from a character card with its image as the avatar (one decode of a card PNG at **Create this bot**).

## Earlier attachments in follow-up questions (no schema change) — 2026-12-16

New `ChatImages.java` (pure Java) and `ChatImageFiles.java` (Android, `files/chat-images`): an image you attach is stored privately after it is sent (in the background), with its file name in the existing, unused `attachments.path` column. `PromptBuilder` now rebuilds your earlier messages with what was attached to them: text files as quoted untrusted data, and, with `withImages(...)` on a profile with image input on, up to the 4 newest earlier images (the model is told when an image is not included). `Rules.plan` charges 1,500 tokens per earlier image, so a small context window keeps fewer. **Edit & resend** re-attaches stored images. Unreferenced files are pruned at app start. Images are never exported or backed up.

* Ran: `bash scripts/test-jvm.sh` (67 suites, 0 failed), including the new `ChatImagesTest` (32 checks: storing only real images under the send limit, file names tied to the attachment, path tricks and changed files refused, earlier text files and images in the history turn, no images on a profile without image input or without the store, the newest four only, a small window keeping fewer, budget charge in `Rules.plan`, pruning orphans and a deleted chat's images, source checks). `tests/RulesTest.java` 19 checks still pass.
* Behaviour change: before this, a follow-up question did not include the text of files attached earlier, only the messages. It now does, within the context budget, so older turns may drop out sooner in chats with large attachments.
* Not run: no emulator, device or Android build here (CI builds the APK). `ChatImageFiles` never wrote a file on a phone. No real vision model received an earlier image. Team chats and routines still send no earlier images (they never had attachments to carry).

## JobMonitor failure and reconcile paths (tests only) — 2026-12-16

New `tests/jvm/JobMonitorTest.java` (41 checks). `JobMonitor` was only exercised through `RunnerTest` (the happy path against the real Python runner). The new test drives it against a scripted fake runner over real TLS (`TestServer`). No app source changed.

* Covered: one send per submit and a refused second submit that sends nothing; polling asks only for events after the stored sequence and a replayed report changes nothing; a garbled reply counts as unreachable and leaves the job as it was; a `completed` report with a non-zero exit code becomes failed; finished jobs are not polled again; an UNKNOWN job is looked up by the phone's own request id, stays UNKNOWN when the runner has no record, is reconciled from the runner's record when it has one, and is never resubmitted; an HTTP error or garbled reply to a send gives UNKNOWN; a refused connection gives back-to-draft with nothing sent; an unreachable runner leaves UNKNOWN jobs unchanged.
* Ran: `bash scripts/test-jvm.sh JobMonitorTest` (41 passed, 0 failed) with the system JDK; the baseline `bash scripts/test-jvm.sh` ran clean (rc 0, 65 suites) on `7614803` before the test was added. Mutation check: forcing `JobMonitor.submit` to always mark "not sent" made 4 checks fail (server error and garbled reply after the send, and the two unreachable-poll counts); the source was restored with `git checkout`.
* Not run: the full suite again with the new test included (the second full run was cut off by the session's time limit), any Android build, emulator or device. CI runs the full suite.
* Observation, not changed: a send answered with HTTP 401/403 also becomes UNKNOWN, because the request body had already gone out. That is the safe direction (never auto-resend) but it means a wrong token shows "outcome unknown" rather than "not sent".

## Highlight edge cases (tests only) — 2026-12-16

New `tests/jvm/HighlightTest.java` (27 checks) for `Highlight`, whose only earlier coverage was inside `RichReplyTest`: null/empty input, `supports`, the 4,000-token and 30,000-character caps, unclosed block comments and triple strings, `#` comment opener rules in shell (`a#b`, `$#`), SQL case-insensitivity and `--` comments, backtick strings, trailing backslash, number-boundary rules and token ordering. No app source changed.
* Ran: `HighlightTest` compiled and run on its own with the system JDK against only `Highlight`, `T` and the test (27 passed, 0 failed).
* Not run: the full `scripts/test-jvm.sh` suite (the test-library download from Maven Central returned HTTP 429 in this session), any Android build, emulator or device. CI runs the full suite.

## MathText command-chain depth limit — 2026-12-16

`MathText` (LaTeX to Unicode in chat replies) limited brace nesting but not brace-free command chains.
* Ran: `RichReplyTest` compiled and run on its own with the system JDK against only `Markdown`, `MathText`, `Highlight`, `MarkdownClicks` and `T` (88 passed, 0 failed). With the `MathText` change reverted the same test fails (`StackOverflowError` for `\frac`, `\sqrt`, `\mathbb`, `\vec`, `\text`, `\begin` chains on a 256 KB stack), so the new check does catch the problem.
* Not run: the full `scripts/test-jvm.sh` suite (the test-library download from Maven Central returned HTTP 429 in this session, so nothing else was re-run), any Android build, emulator or device. [Likely] no effect on the Android main thread (8 MB stack); this protects smaller-stack threads and keeps the "never fails" claim true.

## CommsFollowUp many-thread asks (tests only) — 2026-12-23

New `tests/jvm/CommsFollowUpManyThreadsTest.java` (9 checks) closing the "more than two threads" gap noted under the 2026-12-16 entry. Eight threads ask through one `CommsFollowUp` while the first exchange is blocked in a fake transport; seven are released together to race for the gate. No app source changed.

* Ran: `bash scripts/test-jvm.sh` with the system JDK: the new test (9 passed, 0 failed), `CommsFollowUpConcurrentTest` (12 passed), and every suite in `tests/jvm` (93) with no FAIL line. One run hit my 500 s timeout while on the last suite, so `WebSearchTest` was re-run alone (76 passed, 0 failed); no single run covered all 93 to completion.
* Not run: a mutation check on this test (the 2026-12-16 check on the gate was not repeated), any Android build, emulator or device. Not covered: `ask` calls from two different `CommsClient` instances (the gate is static, so [Likely] the same result, not tested).

## CommsFollowUp concurrent asks (tests only) — 2026-12-16

New `tests/jvm/CommsFollowUpConcurrentTest.java` (12 checks) closing the gap noted under the CommsFollowUp entry below. Two threads ask through one `CommsFollowUp` while the first exchange is blocked in a fake transport. No app source changed.

* Ran: `bash scripts/test-jvm.sh` with the system JDK, full suite (rc 0, 5525 passed, 0 failed across the 62 suites that print a summary line) and `CommsFollowUpConcurrentTest` alone (12 passed). Mutation check: replacing the `IN_FLIGHT` compare-and-set in `CommsClient.run` with an unconditional set made the new test hang (the run was killed by a timeout, so no FAIL lines were read); the source was then restored with `git checkout`.
* Covered: while one ask is outstanding the second is refused as `not_sent` with no second exchange, leaves the waiting state untouched, and the first ask's request id is the one remembered; the gate is released afterwards and the next tap re-sends the same id.
* Not run: no Android build, emulator or device. Not covered: `ask` calls from two different `CommsClient` instances (the gate is static, so [Likely] the same result, not tested).

## Certificate pinning (tests only) — 2026-12-15

New `tests/jvm/TlsPinTest.java` (10 checks) for `Tls.pinnedFactory`, whose only earlier coverage was indirect (provider, runner and MCP tests that connect with the right pin). No app source changed.

* Ran: `bash scripts/test-jvm.sh` with the system JDK, full suite (rc 0, 63 suites, 5513 passed, 0 failed), and `TlsPinTest` alone (10 passed). Mutation check: disabling the fingerprint comparison in `Tls` failed the 3 wrong-pin checks; the source was then restored.
* Covered: SHA-256 known vector; malformed pins refused before connecting; matching pin (also colon-separated lowercase) connects to a real local TLS server; another certificate's pin, an all-zero pin and a one-digit-off pin are refused.
* Not run: no Android build, emulator or device. Not covered: expired-certificate rejection and client-certificate refusal (no test fixture for an expired certificate yet).

## CommsFollowUp state transitions (tests only) — 2026-12-15

New `tests/jvm/CommsFollowUpTest.java` (21 checks) for `CommsFollowUp`, whose only earlier coverage was inside `CommsGateTest`. No app source changed.

* Ran: `bash scripts/test-jvm.sh` with the system JDK, full suite (rc 0, 62 suites, 5503 passed, 0 failed), and `CommsFollowUpTest` alone (21 passed, 0 failed). Mutation check: making `not_sent` clear the waiting state failed 5 of the new checks; the source was then restored.
* Not run: no Android build, emulator or device. The tests use a fake transport, not droidcommand-AI.
* Not covered here: concurrent `ask` calls (see `CommsFollowUpConcurrentTest`, 2026-12-16).

## Passwords inside URLs are redacted — 2026-12-15

Found by running the app's `Redact.text` and the runner's `redact()` over the same sample lines: both left `https://user:pa55word@host/x` untouched. New `URL_USERINFO` rule in `Redact.java` and the same rule in `pc-runner/victorbots_runner.py`. No schema or manifest change.

* Ran: `bash scripts/test-jvm.sh` with the system JDK (rc 0, 5469 passed, 0 failed; `RedactTest` 278 passed). In `pc-runner/`: `python3 -I test_runner_guards.py` (40 OK), `python3 -I test_runner.py` (15 OK, 1 skipped). Both rules also checked for idempotence and a 1,000,000-colon line (fast, unchanged).
* Not run: the old code was not re-run to confirm the new checks fail on it (the sample comparison above showed it leaving the password). No Android build (`build-sdk.sh`), no device, no Android ICU regex run; the runner tests ran on Linux only. `test_comfyui_preset` and `test_verify_comms_apks.py` not run (untouched).
* Not changed: `Authorization: Bearer` redaction in the app leaves a double space (`Bearer  [redacted]`), the runner does not; cosmetic, left as is.

## MCP servers on the phone (no schema change) — 2026-12-15

New `McpTools.java` (pure Java: server settings, per-bot grants, a Streamable HTTP MCP client with sessions, protocol header, paging and server-sent events, policy per call, `McpTools.Routing`); `BotApp` chains MCP → web search → PC runner and blocks the chat worker on `confirmTool` until the owner answers; `MainActivity` shows the "Run this tool?" dialog while it is in front and names MCP servers in the send dialog; `MoreScreens` gets **More → MCP servers on this phone**; `ToolLoop` no longer calls phone MCP tools "Read-only"; the profile switch text no longer says VictorBots never runs tools. Runner connector names starting with `phone-` are reserved. `GatewayTest`'s network-client allow-list gains `McpTools.java` (it sends tool calls, never a model request).

* Ran: `bash scripts/test-jvm.sh` (61 suites, 0 failed, on top of the web search, file intake and formatting merges), including the new `McpToolsTest` (58 checks: name and address rules, plain http only to the phone's loopback, secret slots and bindings, grants and the read-only rule for "without asking", removal clearing tokens and grants; a real TLS fake MCP server with a pinned certificate: initialize → initialized → tools/list over two pages, session id and protocol header after initialize, bearer token, server-sent events with an unrelated event first, plain JSON answers, non-text content named but not passed on, unpinned self-signed refused, redirect not followed, plain http off the phone refused at the transport; routing: quiet read-only call, prompt with exact arguments, refusal, allowance, no screen means no, no fresh listing means it asks, PC only refuses a cloud server before any request, fall-through to web search and the runner; a full `ToolLoop` round through `Gateway` with one confirmation and the result quoted as untrusted; source checks on BotApp, MainActivity and MoreScreens). `WebSearchTest` source checks updated for the `phone-` reservation. `scripts/emulator-smoke.py` now scrolls up to 14 times on More (the menu grew by two cards, and the first CI run of this change could not reach Capability tiers) and also opens **Web search** and **MCP servers on this phone**.
* Not run: no emulator, device or Android build in this environment (CI builds the APK). The MCP screen, the multi-choice tool pickers and the "Run this tool?" dialog were never drawn, and the blocking wait was never exercised on a phone. No real MCP server was contacted (not one in Termux, on a LAN or online), so compatibility with a given server is unverified. Not supported: OAuth sign-in (bearer token only), the older HTTP+SSE transport, server-to-client requests (sampling, elicitation), resources and prompts, and tool names longer than 36 characters or with dots.

## Richer reply formatting (no schema change) — 2026-12-15

`Markdown` gains TABLE, QUOTE, RULE and MATH blocks, task-list items, strikethrough and inline maths; new pure-Java `Highlight` (code colouring) and `MathText` (LaTeX to Unicode); `MarkdownView` draws the new blocks with palette colours only (table in a `HorizontalScrollView`, quote bar in the second accent, coloured code, maths block with **Copy LaTeX**).

* Ran: `bash scripts/test-jvm.sh` (60 suites, 0 failed, on top of the web search and file intake merges), including the new `RichReplyTest` (85 checks: tables with alignment, inline styles, prices, short and long rows, escaped pipes, row and column caps, fence boundary; quotes, rules, task lists, strikethrough; inline and display maths, price safety, escapes, unclosed and trailing cases; `MathText` conversions and bounded deep input; `Highlight` per language, keyword-named members, escapes, unknown language, size cap, ordered tokens; view source checks). The existing `MarkdownTest` (134) and `ThemeTest` are unchanged and green.
* Not run: no emulator, device or Android build in this environment (CI builds the APK). The new views were never drawn: table widths, the quote bar, colour contrast of highlighted code and how serif italic maths looks on a phone are unverified. Maths is approximated with Unicode, not typeset; matrices and aligned equations show as their raw rows. No TalkBack run.

## Background file reading and image shrinking (no schema change) — 2026-12-15

`MainActivity.handleAttach` now reads picked files on a background thread (`app.runAsync`) and adds them on the UI thread; sending waits while files are being read, and results for a conversation you left, or after the screen closed, are dropped. `Attachments.read(name, in, shrinker)` reads a photo whole up to 24 MB and hands it to the new `ImageShrink` (Android: power-of-two decode, EXIF orientation, scale to 1,568 px on the long side, re-encode; PNG stays PNG when it fits, otherwise JPEG 85 then 70). The result must be a real image under the 4 MB send limit. Callers without a shrinker keep the old 4 MB rule.

* Ran: `bash scripts/test-jvm.sh` (58 suites, 0 failed), including the new `AttachIntakeTest` (42 checks: fit and sample-size geometry; a 9 MB photo read whole, shrunk, with the picked file's size and checksum kept; small images still re-encoded; 24 MB limit; shrinker output over 4 MB or not an image refused for big sources; undecodable or crashing decoder; no-shrinker behaviour unchanged; text and logs unaffected; source checks that reading runs inside `app.runAsync`, pending files are added on the UI thread, late results are dropped and send waits). `RoutineAttachTest` unchanged and green.
* Not run: no emulator, device or Android build in this environment (CI builds the APK). `ImageShrink` never ran: no real photo was decoded, rotated or re-encoded, so output sizes, EXIF handling on real camera files and memory use on a phone are unverified. Whether removing metadata removed everything was not checked on a real file. Avatar import, backup import and card import still read on the UI thread (unchanged; up to 8 MB, the backup limit and the card limit). Attachments picked just before a screen rotation are dropped (the pending list was never kept across rotation).

## Web search tool (no schema change) — 2026-12-15

New `WebSearch.java` (pure Java: engine settings, policy per call, HTTPS client, result formatting, `WebSearch.Routing`); `BotApp` routes model tool calls through `WebSearch.Routing`; `MoreScreens` gets a **More → Web search** screen and keeps the reserved `phone-web` switch out of the runner connector lists; `MainActivity`'s send dialog names the search engine. `GatewayTest`'s network-client allow-list gains `WebSearch.java` (it sends a search query, never a model request).

* Ran: `bash scripts/test-jvm.sh` (58 suites, 0 failed), including the new `WebSearchTest` (76 checks: off by default; HTTPS-only SearXNG address with optional pin; Tavily and public SearXNG count as cloud, a SearXNG on a private or loopback address counts as the PC; PC only, PC first without confirmation and This device only refuse a cloud search before any request; argument checks; keyless header without a key and a bearer key with one; only http(s) links survive and fields are clipped; routing keeps searches on the phone and runner tools on the runner; the per-bot switch is a `bot_connectors` row that `ToolLoop` picks up and that is removed with the bot; a full `ToolLoop` round through `Gateway` with results quoted as untrusted; real TLS against a local server: pinned SearXNG, wrong pin, unpinned self-signed, redirect not followed, HTTP 429 explained without passing the service's text on, oversized answer refused, plain http refused).
* Not run: no emulator, device or Android build in this environment (CI builds the APK and runs the emulator smoke test). The Web search screen was never drawn. No request reached the real api.tavily.com or a real SearXNG, so Tavily's keyless rate limit and a given SearXNG's JSON output are unverified. Tavily's keyless mode (`X-Tavily-Access-Mode: keyless`) and free plan (1,000 credits a month, no card) are as documented at docs.tavily.com on 2026-12-15. Brave Search was left out because it no longer has a free plan.

## Per-bot model settings (schema v10) — 2026-12-14

New `ModelSettings.java` (pure Java); `Provider.requestJson` (the request body is now built in one testable place), `Gateway` attaches the bot's settings; bot editor fields in `MainActivity` (also in the editor draft); `Backup` export/import, `PackLineage.copy`; `Migrations.v10` (one additive column).

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4816 passed, 0 failed; `ModelSettingsTest` 84, run against a real SQLite database through the JDBC test driver, including the v9→v10 upgrade); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 37 OK (one run hit the known flaky child-signal test and passed on rerun), `test_runner.py` OK (1 skipped), `test_comfyui_preset` OK; `tests/test_verify_comms_apks.py` OK.
* Not run: no emulator, device or live provider. The editor fields, the clamping notice and the "Set by DroidCommand" line were never drawn, and no request with these fields reached a real provider, so whether a given provider accepts each field is unverified (a provider that rejects one needs it cleared). The v10 upgrade ran on desktop SQLite, not Android's. No TalkBack run.
* DroidCommand: from the read-only clone (commit 675f8f2), COMPANION_ASSIST v1 has no temperature, top_p or max_tokens field, so none is sent; nothing was run against DroidCommand.

## Chat search (schema v9) — 2026-12-14

New `ChatSearch.java` (pure Java) and `SearchScreen.java` (Android); `Migrations.v9` (FTS4 `messages_fts` plus three triggers, backfill of finished messages); `MainActivity.openAt`, a one-time scroll to the found message in direct and team chats, menu entries and a Bots-screen button; `Ui.markFound`; `MoreScreens` route and menu item.

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4725 passed, 0 failed; `ChatSearchTest` 84, run against a real SQLite database through the JDBC test driver, including the v8→v9 upgrade); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` OK, `test_runner.py` OK (1 skipped), `test_comfyui_preset` OK; `tests/test_verify_comms_apks.py` OK.
* Not run: no emulator or device. The search screen, the highlight, opening a chat at a message and the outline were never drawn. The v9 upgrade (FTS4 table, triggers, backfill) ran on the desktop SQLite of the JDBC driver, not on Android's SQLite; FTS4 itself is already used by memory search since v1. How long the backfill takes on a phone with a large history was not measured. No TalkBack run (source checks only).
* Not covered: FTS4's default tokenizer folds case for ASCII letters only, so non-ASCII words must match case exactly; words inside other words are not found; Markdown symbols show as typed in snippets.

## OAuth sign-in for phone-side MCP servers (no schema change) — 2026-12-17

New `McpAuth.java`. **Sign in (OAuth)…** on a server's card: an unauthenticated `initialize` to the server; on HTTP 401 the `WWW-Authenticate` `resource_metadata` (or the well-known address, path first) gives the protected-resource metadata, which must be on the server's own origin; the first authorization server's RFC 8414 / OpenID metadata (path-inserted order from the MCP spec), whose `issuer` must match; PKCE `S256` must be listed or sign-in is refused; dynamic client registration (public client, our redirect) unless a client id for that issuer is already stored; then the browser opens the authorization endpoint with `code_challenge`, a one-time `state`, `resource` and the server's scope. The pending sign-in (server, address, state, verifier) is kept for 10 minutes in app-private settings. MainActivity's new VIEW/BROWSABLE filter for the `com.victorious.bots` scheme passes only `McpAuth.isReturn` addresses on; `finish` checks the state in constant time, uses the pending sign-in up, checks the server and its address are unchanged, and exchanges the code (form post with verifier, redirect, client id, resource). Tokens: access token in the server's existing encrypted slot, refresh token and any client secret in their own slots, all bound to the server's address and pin. `McpAuth.token` refreshes one minute before expiry (rotation kept); a refused refresh deletes the dead tokens and says to sign in again. Chats (`BotApp`) and the tool picker take tokens through it, under the chat's or your global policy. A 401 that names sign-in details now says to tap Sign in. Removing a server or signing out deletes everything.

* Ran: `bash scripts/test-jvm.sh` (0 failed) on top of the HTTP+SSE branch. New `McpAuthTest` (61 checks, scripted fake servers): challenge parsing, well-known and issuer address order, the PKCE S256 value checked against an independently computed one, verifier length and randomness, the full begin → finish → refresh → refused refresh path, client id reuse, refusals (no sign-in needed, no S256 or no list, other issuer, resource metadata on another origin never fetched, plain http sign-in or token address, no registration endpoint, policy refusal before any request to that host, PC only with a cloud sign-in server), the well-known fallback, finish refusals (wrong state changes nothing, after 10 minutes, the server's error, address changed, non-Bearer token, replayed answer), sign-out and removal, an old address's sign-in not carrying over, and source checks (filter on MainActivity, still three exported components, BotApp passes the chat's policy). `GatewayTest` allow-lists `McpAuth.java` (sign-in only, never model text).
* Not run: no emulator, device or Android build here (CI builds the APK). No real sign-in server or browser round trip was tried, so whether a given provider accepts the private-use redirect is unknown. Android delivering the browser's redirect to the running main screen (singleTop) was not observed.

## MCP over the older HTTP+SSE transport (no schema change) — 2026-12-17

`McpTools.Client` now takes an optional event-stream opener (`LIVE_SSE`). When the first `initialize` POST to the server address gets a 4xx other than 401, 403 or 429, it GETs the same address for a `text/event-stream`, waits (at most 16 events) for the `endpoint` event, checks that address stays on the server's own scheme, host and port with no user info or fragment, then posts every JSON-RPC message there with the older protocol version (`2024-11-05`, no new-transport headers) and reads each answer from the stream as a `message` event, skipping server requests, other answers and non-JSON events. `Routing` and the tool picker close the stream when they finish (`try`-with-resources).

* Ran: `bash scripts/test-jvm.sh` (69 suites, 0 failed). New `McpLegacyTest` (42 checks) runs against a real local server on 127.0.0.1 (JDK `HttpServer`): fallback after 405, tools listed and called over the stream past noise events, a JSON answer split over two `data:` lines, token on the GET and every POST, no `MCP-Protocol-Version` or session header, server error reported, close ending the stream (for the client and for `Routing`), endpoint HTTP 500, an endpoint on another address refused before anything is posted, no fallback without the opener or on 401 and 429, a GET that is not an event stream, plain http to another machine refused; `EventReader` with CRLF, CR-only and LF lines, comments, multi-line data, a final event with no blank line, oversized events and a bounded total; `legacyEndpoint` with relative, absolute, other host, other port, http downgrade, protocol-relative, user info, fragment, empty and spaced values. `McpToolsTest` unchanged and passing.
* Not run: no emulator, device or Android build here (CI builds the APK). No public HTTP+SSE MCP server was contacted. Android's `HttpURLConnection` closing a half-read chunked stream was not tried on a phone (the JDK one closes it at once).

## Character card import — 2026-12-14

New `CharacterCard.java` (pure Java) and `CardScreen.java` (Android); `MainActivity` gains `readBoundedBytes`, `saveAvatarBytes` (split out of the existing avatar saver), request code `CARD` and the Bots-screen button; `MoreScreens` and `PackScreens` gain the route and entry card. No manifest, permission or schema change.

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4626 passed, 0 failed; `CharacterCardTest` 99); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 37 OK, `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 20 OK.
* Not run: no emulator or device. The file picker was never opened, no real card from a card site was imported, the review screen and image preview were never drawn, no bot was created through the screen and no avatar was saved from a card. Test PNGs are built in the test (1×1 header, no image data), so real image decoding is not covered. No TalkBack run (source checks only).
* Not covered: compressed `iTXt` cards are refused rather than inflated; lorebooks, V3 assets and alternate greetings are not imported; the screen's state is lost if Android recreates the activity (pick the file again).

## Share text to a bot and "Ask a bot" — 2026-12-14

New `ShareIn.java` and `ShareInbox.java` (pure Java), `ShareActivity.java` (Android, exported for two text/plain filters only) and `MainActivity.handleShareOpen`; manifest gains that one activity.

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4412 passed, 0 failed; `ShareInTest` 112, `ArtifactShareTest` 437); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 37 OK, `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 20 OK.
* Not run: no emulator or device. The Share sheet and text-selection entries were never shown, the picker was never drawn, and nothing was handed to a real chat. That an editable field keeps its text (no result is returned) is read from the `ACTION_PROCESS_TEXT` contract, not observed. Whether a given app offers PROCESS_TEXT or shares in `text/plain` is up to that app. No TalkBack run; the preview and each bot button carry a spoken description (source checks only).
* Not covered: a share that arrives only as `ClipData` (no `EXTRA_TEXT`) shows "no text to ask about"; the hand-over lives in the app process, so if Android kills it between the picker and the chat the share is lost and must be repeated.

## Guided "Connect DroidCommand" setup — 2026-12-14

New `ConnectWizard.java` (pure Java) and `ConnectScreen.java` (Android); entry points in `MainActivity` (Bots first-run card, chat ⇄ picker, `DCA_TEST` result, shared busy rule), `MoreScreens` (menu, route, DroidCommand link button) and `ProvidersScreen` (DroidCommand card). The pin, `DcaBridge`, the manifest and the COMPANION_ASSIST request are unchanged.

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4277 passed, 0 failed; `ConnectWizardTest` 127 passed); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 37 OK, `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 20 OK.
* Not run: no emulator or device. The screen was never drawn, DroidCommand was never detected or opened from it, no test ask was sent, and no paired live reply was verified. Package visibility relies on the existing `<queries>` entry and was not exercised on Android 11+. TalkBack was not run; the step cards carry a spoken description and the summary is a polite live region (source checks only).
* Assumed from droidcommand-AI's `docs/ENTRY_POINTS.md` and `docs/PASSWORD_PAIRING.md` (read-only, not run): an unpaired VictorBots gets `RESULT_CANCELED`, pairing is DroidCommand's Settings → Password pairing plus the password and Allow on its own request screen, and DroidCommand has no exported deep link to that settings page, so the wizard opens its launcher screen.

## GitHub presence and documentation — 2026-12-14

Documentation only, on top of `main` 83ada6d (#91): MIT `LICENSE`, rewritten README top, `docs/FEATURES.md`, `CONTRIBUTING.md`, `SECURITY.md`, issue and pull request templates, CHANGELOG. Ten screenshots were copied unchanged from the CI emulator smoke test artifact `emulator-smoke-screenshots` of run 49314783389 (`main` 83ada6d, API 30 emulator); the six existing 0.2.0 screenshots are unchanged. No app, runner or workflow code changed.

* Ran: see the pull request for the local test results. Relative links and anchors in the new and changed Markdown files were checked by script; the issue templates parse as YAML.
* Not run: no emulator or device by this change. The screenshots are emulator captures, not a physical phone.

## README status of droidcommand-AI PR #397 — 2026-12-14

Documentation only. README still called droidcommand-AI #397 unmerged; `gh api` shows it merged on 2026-12-03, as `docs/ROADMAP.md` already said. No code changed, so no build or tests were run here; nothing about the model picker is newly verified.

## Attachments cut at 1 MB while being read — 2026-12-14

`MainActivity` stopped reading every attachment at 1 MB. An image between 1 MB and its 4 MB limit was attached truncated with no notice, and a longer log kept the middle of its first megabyte instead of its end (or was refused as invalid UTF-8 if the cut split a character). Reading moved to `Attachments.read`, which keeps images to their own limit, keeps a long log's real start and end, and refuses files over 32 MB.

* Ran: `bash scripts/test-jvm.sh` (rc 0, no FAIL lines); `bash scripts/build-sdk.sh` (rc 0). New checks are in `RoutineAttachTest`.
* Not run: no emulator or device; the file picker path was not exercised. Reading still happens on the UI thread, now up to 32 MB. Whether a provider accepts a 4 MB image was not tried.

## Phone routines recorded as missed on an awake phone — 2026-12-14

Change in `Routines.java` (`GRACE_MS` 90 s → 30 min, new `PERIOD_MS`) and `RoutineService.java` (uses `PERIOD_MS`; same value as before).

* Ran: `bash scripts/test-jvm.sh` (rc 0). With `GRACE_MS` back at 90 s, `RoutineAttachTest` has 2 failures.
* Not run: no Android build, emulator or device. That Android runs a periodic job anywhere inside its period is read from the `JobInfo.Builder.setPeriodic` contract, not measured here. Doze can defer longer than 30 minutes; such a run is still reported missed.

## Redaction of escaped single quotes — 2026-12-14

Change on top of `main` 5faedad (#84): `Redact.java` (`escapedJson` and `quoteRun` accept `'` as well as `"`; the value's quote character decides what closes it; a plain quote after the key is allowed) and `pc-runner/victorbots_runner.py` (same rule in `_redact_escaped_json` and `_quote_run`).

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4121 passed, 0 failed; `RedactTest` 270 passed); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 37 OK, `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 19 OK.
* Fails on the old code: with `Redact.java` and the runner reset to `main`, `RedactTest` ran 238 passed, 32 failed, and `test_runner_guards.py` had 28 failing subtests (the speed checks pass on the old code because nothing matched).
* Speed: app 0.3 to 0.8 s and runner 0.4 to 0.8 s on inputs of 2 to 4 million characters, on a loaded box; the tests allow 3 s.
* Not run: no device or emulator; Android's ICU regex engine not exercised.
* Still not covered: a bare word whose value contains a space; a deep value that a run of a different depth ends is treated as ending the enclosing string (invalid JSON only); a single-quoted value that holds a plain double quote is not cut at it, so an unterminated one is redacted to the end of its line (the safe direction).

## Redaction of JSON escaped two or more levels deep — 2026-12-13

Change on top of `main` 1228108 (#83): `Redact.java` (`escapedJson` handles any odd backslash run before a quote; `KV_NUMBER` and `KV_BARE` accept any number of backslashes before the key's closing quote) and `pc-runner/victorbots_runner.py` (same rule in `_redact_escaped_json`, `_KV_NUMBER` and `_KV`).

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 4049 passed, 0 failed; `RedactTest` 198 passed); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0, debug signer SHA-256 `23cefc35…0a6f5b82`); in `pc-runner/`: `test_runner_guards.py` 35 OK, `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 19 OK.
* Fails on the old code: with `Redact.java` and the runner reset to `main`, `RedactTest` ran 169 passed, 28 failed, and `test_runner_guards.py` had 21 failing subtests (3 of them in the speed test).
* Speed: inputs of 2 to 4 million characters redact in about 0.4 to 1.6 s each in the runner on a heavily loaded box (load average 17 to 31); the tests allow 3 s.
* Not run: no device or emulator; Android's ICU regex engine not exercised.
* Still not covered: a bare word whose value contains a space; escaped single quotes (`\'`) at any depth; a deep value that a run of a different depth ends is treated as ending the enclosing string, so the rest after it is read as outside the value.

## Environment-word suffixes on secret key names — 2026-12-16

Change in `Redact.java` and `pc-runner/victorbots_runner.py`: one environment word after a secret name (`API_KEY_PROD`, `DB_PASSWORD_STAGING`, `SECRET_KEY_PRODUCTION`, `token_test`, `SECRET_DEV`, `password_v2_old`) is now part of the name, so its value is redacted. Before, these values passed through unchanged (found by running `Redact.text` on them). Words accepted: prod, production, stage, staging, dev, development, test, live, old, new, backup. Other word suffixes are still not part of the name (`token_count`, `token_count_prod`, `tokens_prod` keep their values).

* Ran: `bash scripts/test-jvm.sh` (rc 0; `RedactTest` 298 passed, 0 failed; test jars fetched from Google's Maven mirror because repo1 returned 429, SHA-256 checked against the pins); in `pc-runner/`: `python3 -I test_runner_guards.py` (41 OK), `python3 -I test_runner.py` (15 OK, 1 skipped).
* Not run: no Android build, emulator or device; Android's ICU regex engine not exercised; no mutation check.
* Still not covered: other word suffixes after a secret word (`SECRET_BACKUP_KEY`, `PASSWORD_HASH`-style names are deliberately left), JSON escaped two or more levels deep, a bare word containing a space. Over-redaction is possible for a setting such as `token_test` that holds a non-secret; that is the safe direction.

## Versioned and prefixed secret key names — 2026-12-13

Change in `Redact.java` and `pc-runner/victorbots_runner.py`: names with a version or number suffix (`TOKEN_SECRET_V2`, `API_KEY_2`, `password2`) are redacted; word suffixes (`token_count`) and plurals (`max_tokens`) are not. In the app, a bare word or number under a quoted *prefixed* key (`"client_secret": 12345678`) was also left in place, unlike the runner; it is now redacted.

* Ran: `bash scripts/test-jvm.sh` (rc 0; test jars fetched from Google's Maven Central mirror after repo1 returned 429, checksums verified by the fetch script); `python3 -I test_runner_guards.py` (32 OK), `test_runner.py` (15, 1 skipped), `test_comfyui_preset` (4 OK).
* Not run: no Android build, emulator or device; Android's ICU regex engine not exercised.
* Still not covered: word suffixes after a secret word (for example `SECRET_PROD`), JSON escaped two or more levels deep, a bare word containing a space. The older note below about `TOKEN_SECRET_V2` is superseded.

## App redaction of a bare word after a quoted secret key — 2026-12-13

Change on top of `main` df59ee4: `Redact.java` (new `KV_BARE` pattern and `bareWords()`) and `pc-runner/victorbots_runner.py` (JSON literals kept, escaped key form).

* Ran: `scripts/test-jvm.sh` with JDK 17 (rc 0, 0 failed; `RedactTest` 104 passed, 12 failed on the old `Redact.java`); `ANDROID_HOME=/workspace/android-sdk bash scripts/build-sdk.sh` (rc 0); in `pc-runner/`: `test_runner_guards.py` 30 OK (5 subtests fail on the old runner), `test_runner.py` 15 OK (1 skipped), `test_comfyui_preset` 4 OK; `tests/test_verify_comms_apks.py` 19 OK.
* Not run: no device or emulator; Android's ICU regex engine not exercised. The pattern uses no possessive or atomic construct, but that is read from the ICU documentation, not tested.
* Still not covered: JSON escaped two or more levels deep; a bare word whose value contains a space; a bare word under a key such as `TOKEN_SECRET_V2`.

## `SECRET_KEY`-style names in redaction — 2026-12-13

Change in `Redact.java` and `pc-runner/victorbots_runner.py`: `SECRET_KEY`, `SECRET_KEY_BASE`, `AWS_SECRET_ACCESS_KEY` and `secretAccessKey` were passed through.

* Ran: `bash scripts/test-jvm.sh` with JDK 17 (rc 0); `cd pc-runner && python3 -I test_runner_guards.py` (30 OK) and `python3 -I test_runner.py` (15, 1 skipped).
* Not run: no Android build, emulator or device; Android's ICU regex engine not exercised.
* Still not covered: other names containing a secret word (for example `TOKEN_SECRET_V2`), and JSON escaped two or more levels deep.
* After merging `main` (#82): its bare-word pattern now uses the shared key list, so `{"SECRET_KEY": value}` is redacted in the app too (one new check). Re-ran `scripts/test-jvm.sh` (rc 0), `test_runner_guards.py` (31 OK), `test_runner.py` (15, 1 skipped), `test_comfyui_preset` (OK). No APK build.

## Docs: droidcommand-AI PR #397 is merged — 2026-12-13

* Checked: GitHub reports #397 merged on 2026-12-03 (`8c95b22`), and droidcommand-AI `main` has the `models` task, `default_id` and `model_used`. The merged contract was not re-compared field by field with `DcaModels`.
* Not run: documentation only; no tests, build or device.

## PC runner redaction gaps — 2026-12-12

Change on top of `main` 09b7251, later merged with `main` f669a9c (#78); the only conflicts were in `CHANGELOG.md` and `VERIFICATION.md`, and both entries were kept: `redact()` in `pc-runner/victorbots_runner.py` rewritten to follow the app's `Redact.java` order; five new tests in `pc-runner/test_runner_guards.py`. No app source changed.

* Ran: `cd pc-runner && python3 -I test_runner_guards.py`: 29 tests OK after merging `main` f669a9c (#78, which added two tests; 24 before this change). With the previous runner, 15 failures occur in 4 of the 5 new tests (numbers, floor, punctuation, timing); the 20,000-marker test took about 41 s there, and the whole new run takes 0.2 s. `python3 -I test_runner.py`: 15 tests, 1 skipped, OK. `python3 -m unittest test_comfyui_preset`: 4 OK. `python3 -m unittest discover -s tests -p test_verify_comms_apks.py`: 19 OK. `JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/test-jvm.sh`: rc 0, 51 suites, 3968 PASS lines, no FAIL lines. `ANDROID_HOME=/workspace/android-sdk JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/build-sdk.sh`: debug APK signed, certificate SHA-256 `23cefc35...f5b82` unchanged.
* Probed the app's `Redact.text` (compiled alone with javac) with `{\"password\": 12345678}`, `{"password": 12345678}` and 20,000 BEGIN markers: correct output, 106 ms. Not fixed (not asked): `{"password": hunter2hunter2}` is left as is by the app.
* After merging `main` f669a9c (#78): runner guards 29 OK, `test_runner.py` 15 OK (1 skipped), comfyui preset 4 OK, verify_comms_apks 19 OK, SDK build exit 0 with the unchanged debug certificate. The first full JVM run failed 2 `RunnerTest` checks ("logs stored and redacted", "replayed events are ignored"; 3929 passed, 2 failed) while the box load average was above 100. `RunnerTest` alone then passed twice (65/65), and a full rerun passed: 51 suites, 3931 passed, 0 failed. [Likely] a timing flake under load, not this change; the PR CI is the independent check.
* Not run: no device, no emulator, no Android ICU regex run. The runner changes were tested with Python 3.13 only.

## PC runner: background child holding the output open — 2026-12-12
- Reproduced with two new tests in `pc-runner/test_runner_guards.py` (both failed before the fix), then `test_runner_guards.py` (24), `test_runner.py` (15, 1 skipped) and `test_comfyui_preset` (4) passed on Linux.
- Not run: `scripts/test-jvm.sh`, the app, and a runner on the owner's PC.

## A job whose reply could not be saved stays "Outcome unknown" — 2026-12-12

Change in `JobMonitor.submit`; four new checks in `RunnerTest`, which drives the real Python runner over TLS.

* Ran: `bash scripts/test-jvm.sh` (rc 0). With the previous `JobMonitor`, three of the new checks fail: the job returns to draft and can be cancelled on the phone although the runner has it.
* Simulated: the save failure is a test database that rejects one update, not a real full disk.
* Not run: no Android compile, emulator or device.

## Escaped JSON and numeric secret redaction — 2026-12-12

Change on top of `main` ce8c2e2, later rebased onto `main` d0d8b31 (#73, PC runner job queue); the only conflicts were in `CHANGELOG.md` and `VERIFICATION.md`, and both entries were kept: `Redact.java` redacts one-level escaped JSON secrets, numbers after quoted secret keys, and whole private-key blocks; `pc-runner/victorbots_runner.py` redacts one-level escaped JSON secrets; 33 new checks in `RedactTest`, one new test in `pc-runner/test_runner_guards.py`.

* Ran after the rebase: `JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/test-jvm.sh`: 51 suites, 3964 passed, 0 failed; `RedactTest` 80 checks, 0 failed. `ANDROID_HOME=/workspace/android-sdk JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/build-sdk.sh`: exit 0, debug APK signed with the unchanged development signer SHA-256 `23cefc35...f5b82`. `cd pc-runner && python3 -I test_runner_guards.py`: 22 tests OK (17 before, 4 added by #73, 1 added here); `python3 -I test_runner.py`: 15 tests, 1 skipped, OK; `python3 -m unittest test_comfyui_preset`: 4 OK; `python3 -m unittest discover -s tests -p test_verify_comms_apks.py`: 19 OK.
* Checked by hand on the JDK: a 1,000,022-character escaped value and a 560,000-character text of BEGIN markers without END both finished well under a second.
* **Not run:** no device or emulator. The patterns were exercised only on the JDK regex engine, not Android's ICU one.
* Still not covered: JSON escaped more than once (nested two or more levels deep); a numeric secret inside escaped JSON on the PC runner; the PC runner's existing rewriting of JSON punctuation and its 4-character match that includes a following `}`.

## PC runner job queue — 2026-12-12

Change in `pc-runner/victorbots_runner.py`; four new tests in `test_runner_guards.py`.

* Ran: `python3 -I test_runner_guards.py` (21 OK), `python3 -I test_runner.py` (15, 1 skipped), `test_comfyui_preset` (4 OK), `bash scripts/test-jvm.sh` (rc 0). The four new tests fail against the previous runner and pass with the fix.
* Not run: no runner installed as a service on a real PC, no phone.

## Unsent composer text kept per conversation — 2026-12-12

Change on top of `main` b07ea82: new `ChatDrafts` (pure Java), wiring in `MainActivity` and `TeamScreen`, new `tests/jvm/ChatDraftsTest.java`.

* Ran: `JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/test-jvm.sh`: all 51 suites, no FAIL lines; `ChatDraftsTest` 108 checks, 0 failed. `ANDROID_HOME=/workspace/android-sdk JAVA_HOME=/workspace/jdk/jdk-17 bash scripts/build-sdk.sh` compiled the app and produced the signed debug APK (exit 0).
* **Not run:** no device, emulator or TalkBack; no paired DroidCommand reply. Keeping, restoring, rotation and Edit & resend behaviour of the message box were checked by source scans and code reading only, not by using the app.

* After merging `main` `ed0f516` (#71, quoted-secret redaction) into this branch, the only conflicts were in `CHANGELOG.md` and `VERIFICATION.md`; both entries were kept. The same JVM suite and SDK build were rerun on that merge: 51 suites, 3931 passed, 0 failed; `ChatDraftsTest` 108/108; `RedactTest` 47/47; SDK build exit 0. Still not run on a device or emulator.

## Quoted-secret redaction in the app — 2026-12-12

Change on top of `main` b07ea82: `Redact.java` removes quoted and JSON-style values; 13 new checks in `RedactTest`.

* Ran: `bash scripts/test-jvm.sh` (all 50 suites, rc 0); `RedactTest` 47 checks, 0 failed. The new checks were also run against the old `Redact.java` to confirm they fail there.
* Not run: no local Android compile, no emulator or device. The patterns were exercised only on the JDK regex engine, not Android's ICU one.

## MediaReviewRequest test (tests only, no source change) — 2026-12-11

Change on top of `main` b46e31e: new `tests/jvm/MediaReviewRequestTest.java`. Before this, `MediaReviewRequest` was covered only by one happy-path sequence in `CommsGateTest`.

* Ran: `bash scripts/test-jvm.sh` (all 49 suites, 0 FAIL lines); `MediaReviewRequestTest` 50 checks, 0 failed. Pure Java with a scripted `CommsClient.Transport`.
* Not run: no emulator or device, no real droidcommand-AI. No mutation check was done.

## Bot editor keeps unsaved edits across "Load models from DroidCommand" — 2026-12-11

- **Not run:** emulator, device, TalkBack. The reopened editor was never seen on a screen.
- JVM (2026-12-11, replayed onto `main` b46e31e): `bash scripts/test-jvm.sh` ran all 49 suites with no FAIL lines; `EditorDraftTest` 59 checks, 0 failed. `scripts/build-sdk.sh` (Android SDK 35, JDK 17) compiled the app and produced the debug APK.

## UsageStats test (tests only, no source change) — 2026-12-11

Change on top of `main` fefdc8e: new `tests/jvm/UsageStatsTest.java`. Before this, only `UsageStats.costLabel` was checked (in `DiagnosticsTest`); `recent`, `Row.line` and `totals` had no direct checks.

* Ran: `bash scripts/test-jvm.sh` (all 48 suites, rc 0, 0 FAIL lines); `UsageStatsTest` 26 checks, 0 failed. Real SQLite through `JdbcDb`, schema from `Migrations`.
* Not run: no emulator or device. `AndroidDb` row mapping of NULL columns was not exercised; the checks assume `Db.rows` omits NULL columns as `JdbcDb` does. No mutation check was done.

## Mentions and Untrusted tests (tests only, no source change) — 2026-12-11

Change on top of `main` f602e2c: new `tests/jvm/MentionsTest.java` and `tests/jvm/UntrustedTest.java`. Before this, `Mentions` was only exercised indirectly through `RouterTest`, and `Untrusted.wrap` by one check in `MemoryTest` and one in `RoutineAttachTest`.

* Ran: `bash scripts/test-jvm.sh` (every suite, no FAIL lines); `MentionsTest` 26 checks and `UntrustedTest` 11 checks, 0 failed. One deliberate break (the "longer name already claimed this span" guard in `Mentions.find` disabled) was caught by "longest name claims its span", then reverted.
* Not run: the Android compile, the emulator, a device. No app code changed. The sqlite-jdbc test jar was fetched from repo.maven.apache.org and its pinned SHA-256 checked, because repo1.maven.org returned HTTP 429.

## Redact tests (tests only, no source change) — 2026-12-11

Change on top of `main` 1d6f894: new `tests/jvm/RedactTest.java` for `Redact.text` and `Redact.snippet`, which keep credentials out of anything shown, logged, stored in job logs or exported. Before this, `Redact` had only four spot checks inside `PolicyTest`.

* Ran: `bash scripts/test-jvm.sh` (45 suites, no FAIL lines, 3,625 checks passed, 0 failed) before the final extra check was added; then `bash scripts/test-jvm.sh RedactTest` alone (34 checks, 0 failed). Covers: known-secret removal (including the 4-character floor and null), Authorization Bearer/Basic and bare bearer values, the 6-character floor, key=value forms (api_key, api-key, token, password, passwd, secret) and where the value ends, sk-/ghp_/xoxb- style keys and their word boundary, several secrets in one string, idempotence, and snippet whitespace collapsing, truncation, redact-before-truncate and null. One deliberate break (bearer floor 6 to 9) was caught by "bearer with a 6-char value is removed (at the floor)", then reverted.
* Not run: the Android compile, the emulator, a device. No app code changed. The pinned test jars were fetched from Maven Central (one run hit HTTP 429 and was retried).

## Router tests (tests only, no source change) — 2026-12-11

Change on top of `main` e4979ee: new `tests/jvm/RouterTest.java` for `Router.parse` (model routing reply) and `Router.heuristic` (keyword fallback used when the routing call is denied or unusable). `Router` had no direct test.

* Ran: `bash scripts/test-jvm.sh` (49 suites reported a pass line, no FAIL lines, 3,592 checks), including the new `RouterTest` (26 checks: speaker cap of three, muted and unknown ids dropped, repeats dropped, invalid ids not using a slot, JSON found inside prose, malformed or missing JSON gives no speakers, best keyword match, equal-score second speaker, weaker second not added, case-insensitive match, stop and short words fall back to the Chief, first unmuted member when the chief is absent, empty team). One deliberate break (cap 3 to 4) was caught by "parse takes at most three speakers", then reverted.
* Not run: `Router.route` (the model call path; covered indirectly by `TeamTest`), the Android compile, the emulator, a device. No app code changed.

## Job proposal parser tests (tests only, no source change) — 2026-12-11

Change on top of `main` 0ad7101: new `tests/jvm/JobProposalsTest.java` for `JobProposals.parse`, which turns a model reply into proposals the owner must still review. It had no test.

* Ran: `bash scripts/test-jvm.sh` (43 suites, exit 0, no FAIL lines, 3,566 checks), including the new `JobProposalsTest` (46 checks: valid and optional fields, nested and non-object `args`, unknown/lower-case backend, tool-id pattern and 60/61 length edge, title 120/121, workspace 32/33, malformed JSON not blocking later blocks, cap of three with refused blocks not using a slot, and a source scan that `JobProposals` references no job, gateway, provider, network, DroidCommand or Android API). Four deliberate breaks (cap raised, tool pattern removed, backend check removed, title limit removed) were each caught; a fifth (rethrowing the JSON error) crashed the run.
* Not run: the Android compile, the emulator, a device. No app code changed, so nothing user-visible changed.
* Observed, not changed: an empty `workspace` is accepted by the parser (only the 32-character cap is enforced), and `parse(null)` throws; the three callers pass a string. The review screen is where the owner sees the workspace before approving.

## Share a text artifact (no schema change, no new component) — 2026-12-08

Change on top of `main` aca8789: `ArtifactShare` (pure Java), the **Share text…** button in `JobsScreen.preview`, which calls the existing `MainActivity.share`.

* Ran: `bash scripts/test-jvm.sh` (42 suites, exit 0, no FAIL lines), including the new `ArtifactShareTest` (406 checks). Seven deliberate breaks (images and APKs no longer excluded, lenient UTF-8 decoding, control characters allowed, size bound removed, button not gated on text, an `EXTRA_STREAM` added, a `<provider>` declared) were each caught by a named check, then reverted and the suite re-run green. The size-bound break was first missed (the test array was all NUL bytes, which a different rule rejects); the test now uses valid text and catches it. The control-character checks print only their names, because printing the NUL-bearing result made `test-jvm.sh`'s `grep` report "binary file matches".
* **Not run:** the Android compile (no SDK here; CI's SDK build is the first compile), the emulator, a device. The share sheet, the button's look and which apps appear were never exercised. The emulator smoke test does not open a job artifact. **Never run on a device [Certain].**
* Not built, deliberately: sharing a binary file (an image or APK). That needs a `ContentProvider` with URI grants, which is a new component and attack surface, and the build has no `androidx` `FileProvider`. Revisit only if you want it.

## VictorBots → DroidCommand → VictorSMS text draft review

From **More → DroidCommand link → Draft a reply from saved history**, choose an authorized native SMS conversation (including the VictorSMS `sms-backup` alias). Generate and edit a reply, then tap **Review in VictorSMS → Queue for review**. VictorBots requests only `communications.create_draft` by archive ID; VictorSMS determines the recipient locally and the owner still has to review and submit. No provider, phone number, attachment, or outbound capability is passed. No automatic replays. TextNow remains copy-and-open only.

JVM coverage: `TextReviewRequestTest` uses synthetic broker frames based on DroidCommand’s `VictorSmsBackend.kt` and `HandoffTest.kt`; it checks native-provider boundaries, exact fields, receipt state and request ID, and no replay after no reply. `TextReviewRequestEdgeTest` (2026-12-17, test only, no behaviour change) adds the 1/1600-character and conversation-ID boundaries, null inputs, no confirmation or status call before a request exists, and that a reply for another request, a non-completed or `ok:false` reply or unparseable text never confirms a draft. Run with `bash scripts/test-jvm.sh` (full suite 76 passed before this test; the new test, 26 checks, passed alone; the full suite was not re-run after adding it). This is not execution against the other two apps.

Physical-device acceptance (not run): use three known builds on the same isolated Android test device; pair VictorBots and VictorSMS with DroidCommand, verify the signing pin, allow Drafts/Archive read and enable conversation sharing for a consenting fixture. Verify exactly one VictorSMS draft with the edited text, then decline (do not send). Remove the conversation's sharing and confirm another request is refused; confirm TextNow has no native review button. Record app SHAs, Android version, and redacted outcomes. An Android CI pass on VictorBots alone does not prove cross-app IPC or carrier delivery.

## Team-chat Run round again / Edit & resend (no schema change) — 2026-12-04

Change on top of `main` 40abe21: `ChatHistory.forTeamRetry/forTeamEdit/teamRoundUserId`, a replacing overload of `TeamEngine.post`, `BotApp.startRound(chat, text, replacing)`, the two chips, the editing note and the Send path in `TeamScreen`.

* Ran: `bash scripts/test-jvm.sh` (40 suites, exit 0, no FAIL lines), including the new `TeamRetryTest` (64 checks) with `TeamTest`, `ChatHistoryTest`, `GatewayTest`, `QuickAskTest`, `A11yTest` and `VoiceTest` unchanged and green. Six deliberate breaks: the engine's current-last-round re-check removed, the team chat listing replaced rows again, a pending message no longer blocking, chips offered while a round runs, `apply` deleting instead of hiding, the replacement applied before the length check. The first five were each caught by named FAIL lines; the sixth is caught only as an uncaught exception that aborts the suite (the engine's own re-check throws), so the source-order scan did not run in that case. All six reverted and the suite re-run green. Writing the tests found a real gap (a stale replacement of an older round was accepted) and the engine's tail re-check was added.
* **Not run:** the Android compile (no SDK in this session; CI's SDK build is the first compile), the emulator, a physical device, TalkBack. The chips, the editing note, the Cancel edit chip, the toast wording and the keyboard/scroll behaviour were never exercised. A live provider round after a replacement was never run. **Never run on a device [Certain].**
* Known property, unchanged: `ChatHistory.apply` accepts any done/error rows, so a caller that computes a replacement from a stale list could replace an older round; the direct chat computes it at tap/send time, and the team engine re-checks.

## Team-chat voice and screen-reader labels (no schema change) — 2026-12-04

Change on top of `main` 63e9de6: `Ui.iconButton`, seven glyph-only buttons converted, an image description in `JobsScreen`, the mic button and Read-aloud chip in `TeamScreen`, `MainActivity.dictateForTeam` and the team routing in `onDictation`.

* Ran: `bash scripts/test-jvm.sh` (39 suites, 0 failed), including the new `A11yTest` (110 checks) and `VoiceTest` (176 checks, up from 163). Five deliberate breaks (a glyph-only plain button reintroduced, the image preview losing its description, team dictation also starting a round, the team Read-aloud chip ignoring its switch, `iconButton` accepting a blank description) were each caught, then reverted and the suites re-run green. Two `VoiceTest` checks were repointed from `dictate()` and `readAloud()` to `dictate(boolean)` and the package-private `readAloud` after the refactor; their assertions are unchanged.
* **Not run:** the Android compile (no SDK in this session; CI's SDK build is the first compile), the emulator, TalkBack or any screen reader, a physical device. The accessibility work is a **static source audit only**: announced wording, focus and reading order, touch-target sizes and the team-chat 🎤 / Read-aloud buttons were never exercised. **Never run on a device [Certain].**

## Voice: dictation and read-aloud (no schema change) — 2026-12-03

Change on top of `main` f3dc64a: `Voice`, `VoiceIO`, the 🎤 button and Read-aloud chip in `MainActivity`, More → Voice in `MoreScreens`, a `<queries>` entry in the manifest.

* Ran: `bash scripts/test-jvm.sh` (38 suites, 0 failed), including the new `VoiceTest` (163 checks). Five deliberate breaks (read-aloud switch guard removed, dictation result calling the send path, `RECORD_AUDIO` added, every hypothesis concatenated, enabling without the disclosure confirm) were each caught by a check, then reverted and the suite re-run green. `QuickAskTest`, `RoutineTemplatesTest` and `ThemeTest` (which pin the manifest's permissions and the colours) are unchanged and green.
* **Not run:** the Android compile of `VoiceIO` and the `MainActivity` / `MoreScreens` changes (no Android SDK in this session, so `scripts/build-sdk.sh` was not run; CI runs it); the emulator smoke test does not exercise voice; instrumentation tests; a physical device. The system recognizer screen, whether it returns text, where its audio goes, the text-to-speech engine, its voice for the phone's language, the 🎤 and Read-aloud buttons' look, and Android 11+ engine visibility through the `<queries>` entry were **never exercised**. Team chats have no voice. **Never run on a device [Certain].**

## Pack Clone / Build on / Edit / Publish as PR (schema v7) — 2026-12-02

Change on top of `main` 38fc3be: `PackLineage`, `PackScreens` clone/publish screens, third-party warning on the review screen, additive migration v7 (`bots.lineage`), schema regex fix (`A-Za-Z` → `A-Za-z` in `docs/pack.schema.json` and `docs/index.schema.json`; the app's own patterns were already correct).

* Ran: `bash scripts/test-jvm.sh` (34 suites, 2,450 checks, 0 failed, after merging main with capability tiers #32), including the new `PackLineageTest` (97 checks: clone/build-on lineage and copied fields, edit marks edited, uninstall keeps edited bots, their chats and lineage, clones survive uninstall, export validates and carries `parent`, no policy/project/model/uid in the export, key and executable-link refusal, index entry digest matches the bytes, GitHub URLs), `PackFetchTest` (third-party warning) and `MigrationTest` (v6→v7 with a pack install, an edited bot and a chat kept).
* Ran: `javac` of all Android sources against `android-35` (compile only). CI runs the full SDK build and the emulator smoke test, which now opens the clone screen and clones QA Auditor.
* **Not run:** a physical device; GitHub's new-file page opened from a phone; a real fork or pull request made from the app's export; installing, cloning or publishing a pack on a device. **Never run on a device [Certain].**

## Narrow-screen cosmetics (Teams wrap, duplicate chat header) — 2026-12-01

Change on top of `main` e4a3fe6 (emulator smoke test, PR #30). `Ui.navButton` for the bottom bar; `Profile.describe` skips a kind label that already equals the profile name; `Gateway.Plan.header` is the chat header string. No schema change. No new permission. Neon theme unchanged.

* Ran: `bash scripts/test-jvm.sh` (31 suites, 2,247 checks, 0 failed), including the new `ChatHeaderTest` (22 checks: built-in DroidCommand header is "DroidCommand AI · no model set · Cloud allowed" and does not contain "DroidCommand AI · DroidCommand AI"; distinct Cloud/PC names still show the kind; a profile named "PC" or "Cloud" is not repeated; case-insensitive kind match; a longer name still shows the kind; missing profile wording; source guards that the bottom bar uses `navButton` with `setSingleLine(true)`, `setMaxLines(1)`, `setMinWidth(0)` and ellipsize, and that the chat screen calls `plan.header()`). `GatewayTest` (145) and `ThemeTest` (151) still green. Local `scripts/build-sdk.sh` / Gradle was not run; CI runs the SDK build, assembleDebug, and the non-blocking emulator smoke test. A local emulator was not started (it does not boot on this box).
* **Not run locally:** emulator or physical device; a paired DroidCommand reply. Screenshot confirmation of both fixes is left to the CI emulator job on this PR. **Never run on a device [Certain].**

## Bot pack format, install and store (roadmap steps 3–5, schema v6) — 2026-12-01

Change on top of `main` 934eabd (pack format docs from PR #28): `Packs`, `PackFetch`, `PackInstall`, `PackScreens`, additive migration v6, More → Bot packs. Official store is `Victorious93/victorbots-packs`. No new `uses-permission` (INTERNET already present). No GitHub token is stored.

* Ran: `bash scripts/test-jvm.sh` (30 suites, 2,225 checks, 0 failed), including `PacksTest` (64), `PackFetchTest` (29, fake transport only — no live network), `PackInstallTest` (43) and `MigrationTest` (52, including v5→v6 with bots/chats preserved). `GatewayTest` (145) allow-lists `PackFetch.java` as a non-inference `openConnection`. `ThemeTest` still green (151). `CommsTest` schema version assertion updated to 6. Local `scripts/build-sdk.sh` / Gradle was not run; CI runs the SDK build and assembleDebug.
* **Not run:** emulator or physical device; live fetch from GitHub; the official store screen; the confirm screen on a phone; installing or uninstalling a pack on a device; applying a pack template on a device. **Never run on a device [Certain].**


## Chat polish follow-ups (team Markdown, mixed closers, link long-press) — 2026-11-30

Change on top of `main` 65e1522: `Markdown` (mixed emphasis closers such as `**bold *it***`, shared `renderable` rule), `MarkdownClicks` (long-press must not open a link), `MarkdownView.LinkTouch`, team-chat rendering and Copy in `TeamScreen`. No schema change. No new permission.

* `bash scripts/test-jvm.sh`: all 26 suites pass (1,963 checks, after rebase onto the Quick Settings tile), including `MarkdownTest` additions (mixed closers, `Markdown.renderable`, long-press vs tap, source guards that team chats and direct chats share the rule and that `MarkdownView` does not call `LinkMovementMethod.getInstance`). `GatewayTest` and `ThemeTest` green. `bash scripts/build-sdk.sh` builds and is signed; signer SHA-256 unchanged (`23cefc35…f5b82`).
* **Not run:** emulator or physical device; screen readers; a real provider or DroidCommand or team-round reply. Copy confirmed only by the existing clipboard path, not by reading a device clipboard. **Never run on a device [Certain].**

## Quick Settings tile for quick-ask (no schema change) — 2026-11-30

* Ran: `bash scripts/test-jvm.sh` (26 suites, 1,940 checks, 0 failed), including extended `QuickAskTest` (108 checks: previous widget/shortcut/quick-ask coverage plus tile source scan — no Gateway/Provider/network/DB/send/text extras, same `QUICK_ASK` action, `startActivityAndCollapse` with the API 34+ immutable PendingIntent overload, unlock-then-open when locked; manifest: permissions unchanged, `BIND_QUICK_SETTINGS_TILE` is the service permission not a `uses-permission`, exactly two exported components, QS_TILE filter; monochrome `@color/vb_accent` vector icon). `ThemeTest` still green (151). `bash scripts/build-sdk.sh` builds and signs the APK locally with the new tile service; `aapt2 dump permissions` shows only INTERNET and RECEIVE_BOOT_COMPLETED (no added `uses-permission`).
* Not run: a device or emulator, instrumentation tests, Gradle `assembleDebug` locally (CI runs it). Adding the tile, tapping it, collapsing the shade, the locked-device unlock path, the keyboard focus and how the tile looks in Quick Settings were **never exercised**.

## Reviewed shared media selection — 2026-11-30

* From a shared conversation's folder browser, the owner may select eligible image/audio metadata and prepare an MMS review draft with an optional caption. DroidCommand verifies actual file bytes, permission and destination; VictorSMS requires its separate owner review. No direct file access or background bot sending is added.
* A single in-memory request preserves exact arguments and actor identity across approval; uncertainty switches to receipt-only checks. Closing the review dialog or restarting loses this local session, so the owner should check VictorSMS before creating another draft. Existing transport remains limited to 128 KiB; this UI does not confirm delivery.
* JVM regression tests exercise approval follow-up, unknown acknowledgement handling and review receipt validation. CI pending; no local SDK or physical-device integration was run during editing.

## Authorized subfolder navigation — 2026-11-29

* The owner may select a folder returned by DroidCommand, navigate up within the original tree, and inspect file metadata. Every navigation submits a fresh owner-approved listing request with the same selected actor and conversation. Nested access requires an explicit recursive share in DroidCommand-AI #383 or later compatible build. No file bytes, send capability or broad storage permission are introduced.
* Regression tests cover direct child and parent binding, unrelated tree rejection and skipped folder levels. CI pending; no local SDK, emulator or physical-device integration was run during editing.

## Shared conversation folder browser — 2026-11-29

* More → DroidCommand AI → Browse shared conversation folders selects an exact shared archive identity and asks the paired DroidCommand broker for approved folder roots or direct-child metadata. Each request requires the hub's own permission and approval. No storage access, file reading, recursive browsing, attachment delivery or additional inference is added to VictorBots.
* Added pure Java response validation tests for conversation/folder binding, exact references, duplicate entries, partial results and malformed paths. Pending CI; local JVM, SDK build, emulator and live companion tests were not run in this editing session.
* Requires DroidCommand-AI PR #381 or a later compatible build. The owner may choose their own identity or an existing bot's stored UID. Bot-scoped requests explicitly claim approval mode; DroidCommand remains the authority for permissions. Follow-up tests verify different actors cannot share an approval request ID.

## Shared conversation draft picker — 2026-11-28

* Code: More → DroidCommand AI → Draft a reply from saved history requests up to 100 authorized archives using the existing COMPANION_COMMS contract. Select one exact archive UID, request one review-only draft, edit and copy it, or explicitly copy and open TextNow for a manual handoff. No text is submitted to TextNow or the carrier, no delivery is claimed, and no new inference backend is added.
* Regression coverage added to `CommsTest`: 100 distinct conversation identities, repeated display names, duplicate rejection, provider labels, strict review-only results, missing-information refusal, and multi-message refusal.
* **Not run in this editing session:** JVM suite, Android build, emulator, physical-device tests or live DroidCommand/VictorSMS/TextNow integration. GitHub CI results must be checked separately. A list of 100 archived conversations is not proof of 100 concurrent live conversations.

## Communications review fixes — 2026-11-25

* Run: `bash scripts/test-jvm.sh` (24 suites, 0 failed, incl. new CommsReviewFixTest, CommsGateTest, StyleReviewFixTest, CommsBotsReviewFixTest and the v3->v4 MigrationTest block); `scripts/build-sdk.sh` compiled the Android code locally (SDK platform 35).
* **Not run:** `MessengerComms` (bind, unbind, disconnect) and the DroidCommand screen buttons on a device or emulator; any real droidcommand-AI or VictorSMS reply. The request-id rule for discovery follows droidcommand-AI's `Broker.kt` as read on 2026-11-25 (discovery replies carry no `request_id`).

## Release readiness — 2026-11-18

Change on top of `main` 0e268d2: `scripts/build-sdk.sh` can sign with a production keystore (`VB_RELEASE_*` environment variables, output `VictorBots-0.2.0-release.apk`); new manual `.github/workflows/release.yml` builds with repository secrets, refuses an APK signed with the public debug key, and only creates a **draft** release.

* Run: `bash scripts/test-jvm.sh` (17 suites, 0 failed); `python3 -I pc-runner/test_runner.py` OK (1 skipped); `scripts/build-sdk.sh` and `scripts/build-test-sdk.sh` built locally with SDK platform 35 / build-tools 35.0.0 (first local compile of the connector-tools UI code); default debug build still verifies with the unchanged debug signer. Main's CI run for 0e268d2 is green.
* **Not run:** the production signing path and `release.yml` (no keystore exists; never executed); instrumentation tests and on-device checks (no KVM or emulator in this environment); real provider, DroidCommand, physical device. **No release has been published.** A production release is blocked on the owner creating a private keystore and on the DroidCommand registration/pin matching it.

## Chat polish (markdown, copy, retry, edit and resend) — 2026-11-17

Change on top of `main` bbc46c9: `Markdown` (parser), `MarkdownView` (platform views), `ChatHistory` (retry/edit logic), copy and action buttons in chat bubbles. No schema migration: a replaced message keeps its row with status `replaced`, which every prompt, summary, memory and export query already excludes (they read `done`/`error` only).

* `bash scripts/test-jvm.sh`: all 15 suites pass, including new `MarkdownTest` (111 checks: styles, escaping, unclosed constructs, code blocks, 39 hostile link targets, mismatched link text, bounded work on hostile input) and `ChatHistoryTest` (50 checks on real SQLite: which tail may change, nothing deleted, replaced rows leave prompts and backups, stale/foreign/pending replacements refused atomically). `ThemeTest` (151) passes. `tests/RulesTest.java` 19 checks. `pc-runner/test_runner.py`: OK (1 skipped). The 40,000-character context budget (`Rules.MAX_CONTEXT`) is unchanged.
* `bash scripts/build-sdk.sh` and `bash scripts/build-test-sdk.sh` build; signer SHA-256 unchanged (`23cefc35…f5b82`).
* **Emulator (API 28, isolated, fresh install):** against a host-side stub model server over TLS with a pinned certificate (a fixture that returns fixed Markdown text, not a real model): replies render bold, italic, inline code, a code block, lists and links; tapping a link shows its exact address first (and a warning when the visible text names a different address); **Regenerate** produced a new reply and the request carried only the system prompt and the one user message (no duplicated old turns); **Edit & resend** replaced the last message and its reply and the request carried only the edited text; the long-press menu still opens. Screenshots are of that stub text, not model output.
* **Not run:** the instrumentation suite (`SmokeInstrumentation`, build only); a real provider or DroidCommand reply; the DroidCommand retry path on a device (same code path, not exercised); Copy and Copy code confirmed only by their toast, not by reading the clipboard; team chats (unchanged, no Markdown there); screen readers; a physical device.

## Fleet neon theme — 2026-11-16

Palette: background `#0B0F1A`, primary accent cyan `#00E5FF`, secondary accent magenta `#FF2BD6`, dark surfaces `#121829` / `#1A2236` / `#2A1738`. Colours live only in `Ui.java` and `res/values/colors.xml`.

* `bash scripts/test-jvm.sh`: all 12 suites passed, including the new `ThemeTest` (137 checks: no old lime/olive literals, no light backgrounds, palette present, Ui.java == colors.xml, status/navigation bars dark, WCAG AA contrast for every text role on every surface, guard self-tests).
* `bash scripts/build-sdk.sh` (SDK platform 35, build-tools 35.0.0, JDK 21): built and signed; signer SHA-256 unchanged (`23cefc35...f5b82`).
* Emulator (API 28 x86_64, KVM, isolated, fresh install): home, chat, Bots, Jobs and More tabs, a dialog and an alert dialog inspected by screenshot. Not exercised: user message bubble (the default bot needs DroidCommand or a provider profile to send), Teams screen content, every other dialog/spinner popup, the instrumentation suite. The on-screen keyboard is the system IME and is not themed by the app. No physical device.

## 0.2.0 development build — 2026-11-14

**Build environment:** Linux container, JDK 21, Android SDK platform 35 / build-tools 35.0.0 (`scripts/build-sdk.sh`), Python 3.13, Android emulator API 28 x86_64 **software-emulated (no KVM)**. No physical phone. No real cloud-provider credentials. No real Ollama/llama.cpp server. No DroidCommand APK installed.

### Artifact (built by `scripts/build-sdk.sh`, not by Gradle)
* Path: `app/build/sdk/VictorBots-0.2.0-debug.apk` (not committed; `*.apk` is ignored)
* Package `com.victorious.bots`, versionName `0.2.0`, versionCode `2`, minSdk 28, targetSdk 35
* Signed with the **public development key** (`signing/victorbots-debug.jks`), APK signature scheme v3, signer SHA-256 `23cefc35fa9b8ce1f5d3cce7b189aa340ff65051834cc8996eada08d6a0f5b82` (identical to 0.1.0, so it updates 0.1.0 in place). **This is not a production-signed release.**
* APK SHA-256 of the reviewed build: `8a8b0159841495d392f8d4a9bb9e5d4789c8daa68d52b4e62fe4160f878d7170` (172,509 bytes). The script is not byte-reproducible across runs, so a rebuild will have a different checksum; the signer fingerprint above is the stable identity.

### Automated checks actually run (all passed)
| Suite | Where it ran | Checks |
|---|---|---|
| `MigrationTest` | JVM, real SQLite | 21 — 0.1.0 database upgraded with data preserved, cascades intact after the `chats` rebuild, rollback on failure, FTS4 |
| `PolicyTest` | JVM | 189 — full purpose × mode × destination matrix, endpoint/origin rules, redaction, token budget |
| `ProviderTest` | JVM, **real TLS server** | 42 — pinning accepted/rejected, unpinned self-signed rejected, redirects refused and key not sent to target, streaming + usage + first-token, cancel, every error category, secrets absent from messages, images refused unless enabled |
| `GatewayTest` | JVM | 145 — no cloud call under PC-only/PC-first for any purpose, bot can only tighten policy, injected text cannot change policy, key never sent to another endpoint, PC without token refused, ledger, structural scan that nothing bypasses the gateway |
| `DiagnosticsTest` | JVM, real TLS | 46 — five separate states, policy blocks without any request, no secret in any text, cost/usage labelling |
| `MemoryTest` | JVM | 54 — scoping, project sharing opt-in, inert suggestions, budget, provenance, untrusted wrapping, policy-gated extraction, cascade/FTS regression found on device |
| `TeamTest` | JVM | 59 — mentions, routing with/without policy, turn/token/time limits, stop, failure isolation, duplicates, hop limit, private-memory isolation, review workflow, restart recovery |
| `RunnerTest` | JVM client ↔ **real Python runner over real TLS** | 61 — auth, path/symlink/secret-file refusal, redaction, artifact checksum, idempotent request ids, cancel, write serialisation, approval wait/deny/expiry, runner restart, uncertain outcome reconcile |
| `BackupTest` | JVM | 61 — round trip, no secrets, idempotent restore, conflicts, 13 hostile/malformed inputs, v1 backups |
| `RoutineAttachTest` | JVM | 56 — Java schedule == runner schedule (golden values from the runner, incl. DST), missed/overlap/replay, attachments, skills grant nothing |
| `DcaExecTest` | JVM | 20 — receipt mapping: only `executed` completes |
| `pc-runner/test_runner.py` | Python | 15 run (1 skipped live check) — DST schedules, routine replay/missed/overlap/approval, worktree isolation, proxy does not forward the token, MCP client + read-only allow-list **against a local fixture server** |
| `SmokeInstrumentation` | **API 28 emulator** | 108 — see below |

JVM total: 754 checks, 0 failed (`bash scripts/test-jvm.sh`).

### On-device (API 28 x86_64 emulator, isolated)
108 checks passed, including: a genuine 0.1.0 database upgraded (messages not lost in the table rebuild, foreign keys on afterwards); Keystore key bound to profile+origin (wrong origin refused; ciphertext moved to another profile id or with an edited origin label fails authentication; never plaintext); 0.1.0 shared key migrated into a bound profile; backup round trip on Android SQLite; policy gateway and a team round on Android SQLite; job state machine; FTS4 search; every screen opened by clicking through the UI.

**Live flow (emulator → real PC runner on the build host over the emulator's network, `10.0.2.2`, real TLS with a pinned self-signed certificate):** reachable/auth/model-listed; streamed reply with measured first-token time (197 ms of 506 ms), requested vs server-reported model, tokens as reported; wrong pin and unpinned self-signed rejected by Android's TLS stack; a job completed by the runner's own report; an approval-required command held until approved and run only afterwards; a long job cancelled; PC-only policy allowing the PC bot. *The model behind the runner was a stub server (`tests/live/fixture.py`), not a real model, and the "PC" was the build host, not a phone-reachable LAN machine.*

### Bugs the tests found and that were fixed
Regex redaction leaked a token after `Authorization: Bearer`; diagnostics overwrote a policy-blocked state; team prompts contained the owner message twice; backup import silently skipped an invalid routine and duplicated bots with non-hex ids on re-import; runner raised `KeyError` on a malformed schedule; **orphaned search-index rows crashed memory insertion after a bot was deleted (found only on the device)**.

### NOT verified / blockers (do not read these as passed)
* **Real MCP server:** `pc-runner` can bridge the official `@modelcontextprotocol/server-filesystem@2.3.0`, but running it needs `npx` to download the package and the session's permission layer refused that. The runner's MCP client and read-only allow-list were tested only against a local fixture. Run `VB_REAL_MCP=1 python3 pc-runner/test_runner.py Mcp` yourself.
* **Real provider behaviour:** no cloud provider was called; no real Ollama or llama.cpp. OpenAI's documentation host was unreachable, so OpenAI-specific parameters were not checked against it. Ollama's documented `stream_options`, `tools`, `reasoning_effort`, `/api/show` capabilities and `*.context_length` were read and used.
* **DroidCommand `COMPANION_EXEC`:** implemented in `droidcommand-AI` (separate branch). See that repository's audit entry for exactly what compiled/ran. The VictorBots side was tested against its wire format only; **no DroidCommand APK was installed, so no live DroidCommand→VictorBots execution was observed.** The existing `COMPANION_ASSIST` live reply path is still unverified, as in 0.1.0.
* **systemd install path** of `pc-runner/install-ubuntu.sh` (no systemd in the container). The non-systemd install, certificate, token hash and TLS/auth behaviour were run.
* **Physical device, Doze/background behaviour of phone routines, Android 10–15**, the JobScheduler run of `RoutineService`, screen rotation, and image attachments to a real vision model were not exercised.
* **Gradle** (`./gradlew :app:assembleDebug`) was not run for VictorBots (AGP unresolved in the environment).
* Visual design was not reviewed beyond "it draws and navigates".

## Model-driven connector tools — change on top of 0.2.0

A bot's model can now request a connector's **read-only** MCP tools during an owner-initiated chat (`ToolLoop`, schema v3, runner `GET /connectors/{id}/tools`). Environment: Linux container, JDK 21, Python 3.13. **No Android SDK, no device, no emulator, no real MCP server, no real model.**

Run and passed:
* `bash scripts/test-jvm.sh` — all 17 suites, 0 failed. New: `ToolLoopTest` (40 checks, scripted model + fake runner host through the real `Gateway`, real SQLite): only enabled tools are described, a write tool / invented name / bad JSON / duplicate / missing id never reaches the runner and still gets an answer, results are `Untrusted`-wrapped and keep their call id, rounds/calls/size bounded and the last request offers no tools, runner down falls back to a plain answer with a notice, tools are dropped for every non-`CHAT` purpose and for a profile with tool calls off, policy refusal makes no call, cancel stops before a tool runs. `ProviderTest` (+8): fragmented streamed `tool_calls` are reassembled by index, `tools` / assistant `tool_calls` / `tool_call_id` are encoded, nothing extra is sent when no tools are offered. `MigrationTest` (+5): v3 columns, a 0.2.0 connector row survives with model use off. `GatewayTest`'s source scan still passes (no second path to `Provider.chat`).
* `python3 -I pc-runner/test_runner.py` — 15 run, OK (1 skipped real-MCP). New assertions: `connector_tools` returns only allow-listed tools with their schemas, redacts descriptions, rejects an unknown connector/workspace (against the local fixture server only).

NOT run / NOT verified: `BotApp`, `MoreScreens` and `MainActivity` changes (the `RunnerHost` adapter, the "Let the bot call these tools" form, the confirmation text and the "Tools used" footer) **were not compiled or run** here because no Android SDK is available; build with `scripts/build-sdk.sh` and click through them. Instrumentation tests not run. No real model was asked to call a tool: tool-call quality, argument validity and provider quirks (e.g. servers that reject `tool_choice`, or models that ignore `tools`) are untested. The real `@modelcontextprotocol/server-filesystem` `tools/list` response was not observed; only the fixture's.

## VictorLinux preset (optional) — change on top of 0.2.0

Environment: Linux container, JDK 21, Android SDK platform 35 / build-tools 35.0.0 (downloaded for this run), Python 3. **No device, no emulator, no live VictorLinux gateway.**

Run:
* `bash scripts/test-jvm.sh` — all 13 suites pass (including main's `ThemeTest`, 143 checks) and the new `VictorLinuxTest` (217 checks: URL building, save validation, capabilities JSON parsing, capability discovery against a **real pinned TLS server** incl. wrong pin / 401 / 404 / malformed / oversized / redirect refused and not followed / timeout, runner-URL fallback and separate-runner credentials against **two real TLS servers**, pin change invalidating the key binding, migration of a pin-less-bound token, backup round trip and hostile imports, standalone guarantee). `DiagnosticsTest` was adjusted to store PC tokens under the new binding; no other existing test changed.
* `bash scripts/build-sdk.sh` — builds and signs `VictorBots-0.2.0-debug.apk`; signer SHA-256 is still the public development key `23:CE:FC:35:…:5B:82`.
* `bash scripts/build-test-sdk.sh` — the instrumentation APK compiles with the updated `SmokeInstrumentation` (PC tokens saved under the pin-aware binding; new Keystore origin+pin checks).
* `python3 -I pc-runner/test_runner.py` — OK (1 skipped: the real-MCP check), runner code untouched.

NOT run for this change: the instrumentation tests (`SmokeInstrumentation`; so the new Keystore pin-binding checks have **not** executed), Gradle. The new form (`ProvidersScreen.editVictorLinux`) was compiled but never rendered or clicked: layout, the preset form's rendering in the dialog (it uses only `Ui.BG`/`ACCENT`/`ACCENT2`, which `ThemeTest` scans), inline error display and the Detect button's UI thread hand-off are unverified. `/victor/capabilities` and VictorLinux's `/v1` + port 8080 conventions come from the task description; the real VictorLinux was not contacted. Pointing the PC runner at VictorLinux is **not supported** (see `docs/VICTORLINUX.md`).

## Routine templates, completion notifications and summary (no schema change) — 2026-11-30

* Ran: `bash scripts/test-jvm.sh` (all 27 suites, 2,080 checks, 0 failed, after rebase onto `ee6ede9` / PR #27 chat polish and PR #25 Quick Settings tile), including the new `RoutineTemplatesTest` (115 checks: three phone templates validate and stay off; custom name/instruction; unknown template and bad timezone refused; a due phone template under PC-only policy with a cloud default records a failed run and makes no provider call; notice opt-in default off; wording includes “This ran on this phone” / “This ran on your PC” and never a reply; summary counts; first PC history fetch is a baseline and only later completions are reported; `Routines.tick` finished events; source scans of `RoutineNotice`/`RoutineTemplates`/`Routines` (pure Java), `RoutineAlerts` (immutable PendingIntents, permission only on API 33+, no exact alarm or foreground service), manifest (exactly three `uses-permission` entries, `POST_NOTIFICATIONS` added, no exact-alarm or FGS permission, exported components stay `MainActivity` and `QuickAskTile`, `OPEN_ROUTINE` once), `RoutineService` still JobScheduler-only) and `RoutineAttachTest` (56 checks, still green). `QuickAskTest` is 110 checks (permission count updated for `POST_NOTIFICATIONS`; tile guards unchanged). `ThemeTest` still green. `bash scripts/build-sdk.sh` built and signed the APK before the rebase; after the rebase, `test-jvm.sh` was re-run in full.
* Not run: a device or emulator, instrumentation tests, Gradle `assembleDebug` locally (CI runs it). Enabling a routine, the notification permission dialog, posting or tapping a notice, JobScheduler timing / Doze, the summary screen's look, and fetching PC history from a live runner were **never exercised**.

## Home widget, shortcut and quick-ask (no schema change) — 2026-11-25

* Ran: `bash scripts/test-jvm.sh` (all suites), including the new `QuickAskTest` (77 checks: bot resolution incl. deleted/renamed/reused-id bots and single-bot case; empty-chat reuse; widget label hygiene; PC-only refusal for a quick-ask chat with no network call; source scans of `AskWidget` (no Gateway/Provider/network/DB/text extras, immutable PendingIntents) and of the quick-ask handler (no send call, no text read from the intent); manifest (permissions unchanged, receiver not exported, one exported component, action declared once); widget/shortcut resources (colours only via `@color/vb_*`, three views, no list, home-screen only, no timer)); `ThemeTest` still green. `bash scripts/build-sdk.sh` builds and signs the APK locally with the new manifest entries (receiver, shortcut meta-data, QUICK_ASK filter; `aapt2 dump xmltree` shows no added permission).
* Not run: a device or emulator, instrumentation tests, Gradle `assembleDebug` locally (CI runs it). Adding the widget, tapping it, the launcher shortcut, the keyboard focus, the bot chooser dialog, `singleTop` re-delivery (`onNewIntent`) and how the widget looks on a real launcher were **never exercised**.

## Per-bot folders and Share to… (no schema change) — 2026-11-25

* Ran: `bash scripts/test-jvm.sh` (all suites, run in batches), including the new `BotFoldersTest` (85 checks: folder-safe names against traversal, separators, control and reserved names; grant states none/granted/revoked; export naming and content; backup export never containing the tree URI; source scans of `BotFolderAccess` for SAF-only, no reads, no deletes, grant check before writing, no model calls; manifest has no storage permission). Compiled every source under `app/src/main/java` with `javac` against `android-35/android.jar`.
* Not run: a device or emulator, instrumentation tests, `assembleDebug` locally. The folder picker, the persisted grant, revoking it in Android settings, subfolder creation through a real documents provider, the share sheet and VictorFiles appearing as a target were **never exercised**. Whether VictorFiles can browse the chosen folder is unverified.

## Per-chat provider switch (schema v5) — 2026-11-25

* Ran: `bash scripts/test-jvm.sh` with all 23 suites passing, including the new `ChatProviderTest` (43 checks) and the v4→v5 checks in `MigrationTest`. I also compiled every source under `app/src/main/java` with `javac` against `android-35/android.jar`, which succeeded.
* Not run: a device or emulator, instrumentation tests, `assembleDebug` locally, or a live provider or DroidCommand reply. The ⇄ picker and the header wording were never seen on a screen.

## Communications agents (schema v4) — 2026-11-24

**Run (this environment: JDK 21, `scripts/test-jvm.sh`, real SQLite via sqlite-jdbc):** full suite green, 0 failures, including `GatewayTest` (still no second model path).
New: `StyleTest` 81 checks, `CommsTest` 68 checks; `MigrationTest` 25 (now expects version 4; v3→v4 upgrade preserves existing bots and equals a fresh install).
Six deliberate breaks (an edit teaches without permission, approved AI text becomes an example, two bots on one conversation, `unknown` read as completed, links allowed in examples, a contradictory reply read as completed) were each caught, then reverted.

**NOT run / NOT verified:** instrumentation tests and any emulator or device (none available); the `SQLiteOpenHelper` upgrade path on Android (only the JVM `Migrations.upgrade` was run); the build via `scripts/build-sdk.sh` and the APK; any real droidcommand-AI, VictorSMS or model. There is no Android UI, service or connector for these features yet, so nothing here is user-visible. Style quality against real conversations is unmeasured. The new tables are not in backup v2.

## Messaging client (COMPANION_COMMS outgoing call) — 2026-11-24c

**Run (this environment: JDK 17, `scripts/test-jvm.sh`, real SQLite):** full suite green, 0 failures. New `CommsClientTest` 43 checks (what is sent, a fresh nonce for every send, one attempt only, `not_sent` vs `no_reply` and the job state each justifies, refusal before sending for a bad capability or request id, another request's reply discarded, the words the owner reads, and the job transitions including "a late not-sent report cannot pull a completed job back"). `CommsTest` 68 and the rest unchanged and green. `scripts/build-sdk.sh` compiled `MessengerComms` and the screen card against the real SDK and produced a signed debug APK; the manifest is unchanged (no exported component added).
Eight deliberate breaks (nonce reused, not-sent reported as unknown, a post-hand-over failure reported as not sent, another request's reply accepted, the injected clock ignored, no-reply justifying no state, a not-sent report able to pull any job back to a draft, the owner not told nothing was sent) were each caught, then reverted.

Addendum 2026-11-24d: the card gained **List conversations shared with the assistant** (`communications.list_conversations`, read only), with `CommsCodec.describeConversations`; `CommsClientTest` is now 51 checks (long titles clipped, an empty list explains how to share one, a missing grant says where to allow it, a wrong-shaped answer is not passed off as a list). Four deliberate breaks of that wording were caught after one check was added for the one that first survived. `scripts/build-sdk.sh` still builds.

**NOT run / NOT verified:** `MessengerComms` and the screen card on any device or emulator: the certificate check before binding, the bind to droidcommand-AI's service, the `sendingUid` check on the reply, the timeouts, and the dialog were compiled only. Whether a real droidcommand-AI answers this client is untested (its side is covered by its own tests). No bot or job flow calls the client yet.

## 0.1.0 history (kept)


## DroidCommand integration update — 2026-11-08

- Verified the existing VictorBots 0.1.0 APK signature and package name with Android SDK tools.
- The refreshed DroidCommand registration change, which lives in and is owned by the droidcommand-AI repo (Victorious93/droidcommand-AI), was applied to a clean checkout of DroidCommand commit `6c8c0e8cf50085443458533b22273bd154b41e86`.
- Built and signed `DroidCommand-AI-VictorBots-debug.apk` with JDK 21, Android SDK 36, NDK r28c and CMake 3.22.1.
- Ran `:app:assembleDebug`, `:app:testDebugUnitTest`, `:core-security:ktlintCheck` and `:core-security:test` with `includeAndroid=true`. Gradle succeeded. All 305 security tests and 221 Android unit tests passed.
- Verified the DroidCommand debug signer against VictorBots' configured default pin.
- DroidCommand APK SHA-256: `61fab844164d0cb9ab3433c0f2259f44dcb8cc5f7d19898ca44fd9ad3fed3f54`.
- Installed both APKs on the Android 9 emulator.
- Validated the manifest XML and VictorBots package visibility. The emulator repeatedly displayed a System UI not responding dialog before a paired request could complete. Live replies remain unverified.
- The GitHub connection rejected creation of the branch and commit with HTTP 403.

## Original VictorBots APK checks — 2026-10-31

Build: 0.1.0 debug. The refreshed droidcommand-AI registration change leaves this APK unchanged.

## Executed successfully

- Compiled all application Java sources against Android SDK platform 35 with JDK 17.
- Compiled Android resources, converted bytecode with D8, aligned, and signed an installable APK using official Android SDK build tools 35.0.0.
- Verified the APK signature with `apksigner verify --verbose --print-certs`; the certificate matches the packaged development key.
- **19 pure-Java checks passed**: endpoint restrictions, malformed/credential-bearing URLs, certificate formatting, input limits, context-budget bounds and latest-message preservation.
- Installed the APK and test APK on an Android 9 / API 28 x86_64 emulator.
- **23 Android integration checks passed**: starter profiles, database persistence, pending/completed/cancelled message behavior, duplicate/late reply protection, Android Keystore secret roundtrip/removal, no plaintext key in storage/export, explicit DCA component and v1 payload, result parsing, invalid-reply refusal, missing-hub refusal, and cascaded deletion.
- Launched `com.victorious.bots/.MainActivity` on that emulator (`am start -W`: Status ok). Inspected the rendered home and chat screens; the crash log was empty at initial screen capture.
- `git apply --check` accepted the DroidCommand registration change against the retrieved source files. That registration lives in the droidcommand-AI repo (Victorious93/droidcommand-AI) and is owned there.
- Generated a Gradle wrapper and included the downloaded Gradle distribution's SHA-256 in its properties.

## Not verified / not implemented

- No real cloud-provider credentials were used; live model responses, billing and provider-specific behavior remain unverified.
- No installed DroidCommand build was updated in this session. The droidcommand-AI registration change was not compiled in its full repository, merged, or pushed. The DCA-to-VictorBots live reply path remains unverified.
- No physical phone was connected. Android versions above API 28 were compile-targeted but not runtime-tested here.
- The Gradle APK build failed because its environment could not resolve the Android Gradle Plugin artifact. The delivered APK was built successfully with `scripts/build-sdk.sh` instead. Do not describe the Gradle app build as passed.
- Automated device execution, background routines, voice, cross-device networking, and autonomous bot delegation are not implemented. Task status is manual, and task handoff only copies text and opens DroidCommand.
- JSON export is implemented and serializer/key-exclusion checked; the interactive Android document-picker export and avatar-picker flow were not exercised end to end.
- The APK uses a reproducible public development key. A production release needs a separate private key and a verified corresponding DCA registration.

## BotFolders name edge cases (test only, no behaviour change) — 2026-12-17

* Added `tests/jvm/BotFoldersNamesTest.java` (55 checks): bidi/zero-width/format characters refused as segments and removed from folder and file names, reserved device names with any extension or case (look-alikes such as `console` accepted), leading/trailing dot and space, exact `MAX_FILE` bounds, NFC equivalence, no lone surrogate from the length bound.
* Ran: this test alone, compiled with `javac -sourcepath` against the pinned `json-20240303.jar`: 55 passed, 0 failed.
* Not run: `bash scripts/test-jvm.sh` in full (the sqlite-jdbc and slf4j jars could not be downloaded in this environment, HTTP 429 from Maven Central; CI runs the full suite), instrumentation tests, any device.

## Optional daily cloud budget (schema v12) — 2026-12-19

* Added `tests/jvm/CloudBudgetTest.java` (117 checks): settings parsing, validation and persistence; token totals from the usage ledger with the #112 UTC day boundary; 80% warning and 100% block for tokens and for cost; UTC midnight reset; reported versus estimated versus unknown usage; unpriced profiles; DroidCommand and PC exemption; refusal recorded in the ledger without a network call; v11 → v12 migration keeping usage rows and attribution.
* Ran locally: `bash scripts/test-jvm.sh` and `bash scripts/build-sdk.sh` (debug APK built and signed with the development debug key).
* Not run: instrumentation tests, emulator, any physical device, any live provider. No paired DroidCommand reply was tested.

## DcaExecTest: receipt terminal states and confirm expiry (test only, no behaviour change) — 2026-12-22

* Extended `tests/jvm/DcaExecTest.java` (20 -> 37 checks) to cover the roadmap section 4 acceptance: an `expired` or `denied` receipt applied through `DcaExecCodec.apply` records *cancelled*, `failed` or `refused` records *failed*, none ever reaches COMPLETED even when the receipt output claims completion, unknown or empty outcome strings map to no state, and `Confirm.isExpired` is true at the exact expiry instant, false one ms before and never true without an expiry.
* Ran locally: `bash scripts/test-jvm.sh DcaExecTest` (37 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (exit 0). sqlite-jdbc was fetched from `repo.maven.apache.org` (checksum matched the pinned SHA-256) because `repo1.maven.org` returned HTTP 429; slf4j-api came from a local Gradle install (pinned SHA-256 matched).
* Not run: `build-sdk.sh`, instrumentation tests, emulator, any device. No paired DroidCommand reply was tested.


## Pin check before the DroidCommand receipt request (test + one-line fix) — 2026-12-23

* `JobsScreen.checkStatus` for a DroidCommand job sent the COMPANION_EXEC receipt request without calling `DcaBridge.verify` first (execute, retry and discover all did). Added the call. Added `tests/jvm/ExecPinCheckTest.java` (5 checks): every `new DcaExecSender(` in `JobsScreen`, `MoreScreens` and `MainActivity` has `DcaBridge.verify(` earlier in its method; the scanner flags an unguarded send and ignores a verify in a different method. Confirmed the test fails without the fix.
* Ran locally: `bash scripts/test-jvm.sh ExecPinCheckTest ActionGateTest` (all passed).
* A full `bash scripts/test-jvm.sh` was started but hit my 500 s limit before finishing (no FAIL line appeared in the part that ran); CI runs the full suite.
* Not run: `build-sdk.sh` (no ANDROID_HOME here; JobsScreen is Android code, so the edit is not compiled here; it only adds a call already used a few lines away), instrumentation tests, any device. No paired DroidCommand reply was tested; the runtime behaviour of the pin mismatch was not exercised.


## Pin check before COMPANION_ASSIST requests (test only, no behaviour change) — 2026-12-23

* Added `tests/jvm/AssistPinCheckTest.java` (5 checks), the companion of `ExecPinCheckTest` for the text chat path: every method that builds a request with `DcaBridge.request(` or `DcaBridge.modelsRequest(` (three sites today: chat in `MainActivity`, the model list in `MainActivity`, the connection test in `ConnectScreen`) must call `DcaBridge.verify(` earlier in the same method. The scanner flags an unguarded request and ignores a verify in a different method. All three real sites already pass; no app code changed.
* Ran locally: `bash scripts/test-jvm.sh AssistPinCheckTest ExecPinCheckTest` (10 passed, 0 failed).
* Not run: `build-sdk.sh`, instrumentation tests, any device. No paired DroidCommand reply was tested.

## Manifest surface guard (test only, no behaviour change) — 2026-12-24

* Added `tests/jvm/ManifestSurfaceTest.java` (22 checks). It parses `app/src/main/AndroidManifest.xml` and pins: the requested permissions are exactly `INTERNET`, `POST_NOTIFICATIONS` and `RECEIVE_BOOT_COMPLETED` (and none touches storage, SMS, calls, contacts, accessibility, overlay, package list, root/Shizuku, exact alarms or foreground services); exactly three exported components (`MainActivity`, `ShareActivity`, and the Quick Settings tile that holds `BIND_QUICK_SETTINGS_TILE`); every component declares `exported` explicitly; no provider or activity-alias; `allowBackup` and `usesCleartextTraffic` off; `ShareActivity` takes `text/plain` only. Backs AGENTS.md ("no exported component or inbound service for the comms contract", "never asks for broad storage permissions", no privileged-execution code). Adding a permission or exported component now needs a deliberate edit to this test. Includes self-checks that the scan reports a synthetic extra permission, exported service, provider and an unflagged receiver.
* Ran locally: `bash scripts/test-jvm.sh ManifestSurfaceTest` (22 passed, 0 failed).
* Not run: the full `bash scripts/test-jvm.sh`, `build-sdk.sh`, instrumentation tests, any device.

## DroidCommand late, duplicate and conflicting receipts (test only, no behaviour change) — 2026-12-25

* Added `tests/jvm/DcaExecReplayTest.java` (20 checks) for the roadmap "DroidCommand action results for teams" acceptance: a duplicate `executed` receipt changes nothing; a late `executed` after `denied` or `expired` is ignored and its output is not stored; `failed` after `executed` and `executed` after `failed` are ignored; an unusable reply leaves a sent job at *sent*, a restart makes it *unknown* (never completed, never resent), and a later real receipt resolves it once.
* Ran locally: `bash scripts/test-jvm.sh DcaExecReplayTest` (20 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (exit 0, 104 test classes reported). slf4j-api was fetched from `repo.maven.apache.org` because Maven Central returned HTTP 429; checksum matched the pinned SHA-256.
* Not run: `build-sdk.sh`, instrumentation tests, any device. No paired DroidCommand reply was tested. The roadmap items about team-turn binding, Stop/cancellation and the result display are still not built (they wait for DroidCommand's result format).

## DroidCommand unrecognized outcomes and not-ok receipts (test only, no behaviour change) — 2026-12-25

* Added `tests/jvm/DcaExecOutcomeGuardTest.java` (28 checks) for the roadmap "DroidCommand action results for teams" rule that a model summary cannot prove success: outcome words that only sound like success (`success`, `succeeded`, `verified`, `unverified`, `attempted`, `done`, `ok`, `completed`, an empty outcome) are not applied; `executed` with `ok:false` or `known:false` is not applied; each leaves a sent job at *sent* and a restart makes it *unknown*; an upper-case `EXECUTED` is normalised and still completes.
* Ran locally: `bash scripts/test-jvm.sh DcaExecOutcomeGuardTest DcaExecReplayTest DcaExecTest` (all passed, 0 failed). The test libraries were fetched by `scripts/fetch-test-libs.sh` after Maven Central returned HTTP 429 several times; checksums matched the pins.
* Not run: the full `bash scripts/test-jvm.sh`, `build-sdk.sh`, instrumentation tests, any device. No paired DroidCommand reply was tested. The verified/unverified display, delegated-step binding and Stop cancellation are still not built (they need DroidCommand to define a result format).

## Per-chat provider pick scope and backup (test only, no behaviour change) - 2026-12-25

* Added `tests/jvm/ChatProviderScopeTest.java`. It pins two AGENTS.md rules for schema v5 `chats.profile`: (1) only `ChatProvider`, `MainActivity` (the owner's chat screen) and a `Migrations` comment name `ChatProvider`, and every `ChatProvider.route(` call in `MainActivity` belongs to the chat request and never to a background purpose (routine, memory, summary, routing, team); (2) a chat's pick is not in `Backup.export`, and a tampered backup that adds `profile` to a chat does not set one on restore. Includes self-checks that the scanner flags a background user and ignores comments.
* Ran locally: `bash scripts/test-jvm.sh ChatProviderScopeTest ChatProviderTest BackupTest` (all passed, 0 failed). The test libraries came from `repo.maven.apache.org` (SHA-256 matched the pins) because `repo1.maven.org` returned HTTP 429.
* Not run: the full `bash scripts/test-jvm.sh`, `build-sdk.sh`, instrumentation tests, any device.

## PackFetch redirect, size and status limits (test only, no behaviour change) - 2026-12-25

* Added `tests/jvm/PackFetchLimitsTest.java` (31 checks) for the AGENTS.md rule "HTTPS only, no off-host redirects, bounded size" parts `PackFetchTest` did not reach: a redirect loop stops after `MAX_REDIRECTS + 1` requests; exactly `MAX_REDIRECTS` redirects then 200 is followed and one more is refused without requesting the next page; a redirect to http, to a URL with credentials or a query, or with a missing or empty location is refused and the target is never requested; a relative same-host redirect is followed; a body equal to the size cap is accepted and one byte over is refused (including `Packs.MAX_PACK_JSON`); 204, 400, 401, 403, 404, 429, 500 and 503 are refused with the status in the message; a missing answer is refused; no hop, redirected or not, carries an Authorization, Cookie or Proxy-Authorization header.
* Ran locally: `bash scripts/test-jvm.sh PackFetchLimitsTest PackFetchTest` (31 and 33 passed, 0 failed), using a recording fake transport. A full `bash scripts/test-jvm.sh` was started but stopped at the 6 minute tool limit after 97 of 104 classes had printed only PASS lines; it was not run to completion, so CI is the full run.
* Not run: `build-sdk.sh`, instrumentation tests, any device, the real HTTPS transport (`PackFetch` default transport against github.com).

## One dispatch per job: a sent job cannot be sent, reopened or cancelled locally again (test only, no behaviour change) — 2026-12-25

* Added `tests/jvm/JobResendGuardTest.java` (46 checks) for the roadmap "DroidCommand action results for teams" rule "one dispatch at most per approval". For each state a job reaches after the owner's Run tap (queued, running, awaiting approval, completed, failed, cancelled, unknown, submitting) it checks that `Jobs.markSubmitting` refuses a second send and changes nothing, and that `cancelLocalDraft` does not touch the job. For every state except submitting it also checks that a late `markNotSent` does not turn the job back into a draft. For a submitting job it pins the one allowed path: `markNotSent` returns it to a draft, it can be sent once more, a second send is refused, and repeated `markNotSent` calls change nothing. After `Jobs.recover` (a restart) the job is unknown and a late `markNotSent` is ignored.
* Mutation check: with the `AND state='SUBMITTING'` guard removed from `Jobs.markNotSent`, 14 checks failed; the file was restored and `git status` shows only the new test.
* Ran locally: `bash scripts/test-jvm.sh JobResendGuardTest` (46 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (no FAIL line in the output). The test libraries came from Google's Maven Central mirror (`maven-central.storage-download.googleapis.com`) because Maven Central answered HTTP 429; `scripts/fetch-test-libs.sh` checksums were applied unchanged and matched.
* Not run: `build-sdk.sh`, instrumentation tests, any device, any paired DroidCommand reply. `Jobs.prepareConfirmRetry` (browser confirmation, package-private) is the one other path back to submitting and is not covered here.

## Continuity hand-off: missing model, expired grant, dropped receipt (test only, no behaviour change) — 2026-12-26

* Added `tests/jvm/ContinuityHandoffReceiptTest.java` (21 checks) for the roadmap "Victorious Continuity" item "test a synthetic conversation with a missing model, expired grant and dropped receipt". Four DroidCommand steps hang off one source chat and message: a `refused` receipt whose text claims success (missing pinned model) ends *failed*; an `expired` receipt ends *cancelled* and a late `executed` cannot revive it; a step with an empty reply or an `ok:false` "executed" stays *submitting*, becomes *unknown* after `Jobs.recover`, and `markSubmitting` refuses a second send; only the step with a confirmed `executed` receipt is *completed*. The job count stays at four, every step keeps its source chat, and the source chat and message rows are unchanged.
* Ran locally: `bash scripts/test-jvm.sh ContinuityHandoffReceiptTest` (21 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (exit 0, no FAIL line). Maven Central returned HTTP 429, so the three pinned test jars came from `repo.maven.apache.org`; all three SHA-256 values matched the pins in `scripts/fetch-test-libs.sh`.
* Not run: no mutation check on this test, `build-sdk.sh`, instrumentation tests, any device, any paired DroidCommand reply. The hand-off preview itself (Phase 5) and the "missing model" case as a real unavailable-pinned-model fake peer are still not built; this test models it as a `refused` receipt only.

## Pinned model unavailable: one request, no fallback (test only, no behaviour change) — 2026-12-27

* Added `tests/jvm/PinnedModelUnavailableTest.java` (31 checks) for the roadmap item "an unavailable pinned model with fake peers". A fake transport answers `MODEL_UNAVAILABLE` (HTTP 404, unknown model) for a bot pinned to a model on its cloud profile. For CHAT, ROUTINE and TEAM the Gateway makes exactly one request, for exactly the pinned model on that profile; the PC profile is never tried; the bot's model and profile are unchanged; the usage ledger gets one failed row per request (category recorded, requested model recorded, no message text); a later owner request makes one new request.
* Ran locally: `bash scripts/test-jvm.sh PinnedModelUnavailableTest` (31 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (exit 0, no FAIL line; 107 classes). Maven Central answered HTTP 429 for the slf4j jar, so it was fetched from `repo.maven.apache.org` and matched the pinned SHA-256.
* Not run: no mutation check on this test, `build-sdk.sh`, instrumentation tests, any device, any paired DroidCommand reply. This covers the Gateway path with a fake transport, not a real provider's 404 body or a DroidCommand-reported model.

## Documentation accuracy: schema history and QuickAsk check count (docs only, no behaviour change) — 2026-12-27

* `ARCHITECTURE.md` still titled itself "schema v3" and had no description of v5 to v13. The title now says schema v13 and a new "Schema history" section lists v3 to v13 from `Migrations.v3()` to `v13()` (read from the SQL in `Migrations.java`). `docs/ROADMAP.md` said `QuickAskTest` had 108 checks; it prints 110, so the figure is corrected.
* Ran locally: `bash scripts/test-jvm.sh QuickAskTest` (110 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (exit 0, 107 classes, no FAIL line). Maven Central answered HTTP 429, so the three pinned test jars were fetched from `repo.maven.apache.org`; `scripts/fetch-test-libs.sh` accepted them (its SHA-256 pin check passed).
* Not run: `build-sdk.sh`, instrumentation tests, any device. No source or test file changed.


## Two-bot isolation: prompts, persona rollback and backup restore (test only, no behaviour change) — 2026-12-27

* Added `tests/jvm/BotIsolationTest.java` (19 checks) for the roadmap item "run a two-bot isolation test with distinct fictional facts and model pins". Two fictional bots with different instructions, memory facts, model pins and style profiles: each bot's built prompt (`PromptBuilder`, all turns) holds only its own instructions and fact, also after switching back; a style rollback on bot A leaves bot B's version and current version unchanged and shows nothing of B's examples; a backup exported from the two-bot database and applied to a fresh one keeps every memory and instruction with its own bot, and retrieval for A never returns B's fact. The first draft joined the turns with `toString()`, which printed object ids, so its "never shows" checks passed vacuously; the test now joins `role: content` and its positive checks (own fact present) pass alongside the negative ones.
* Ran locally: `bash scripts/test-jvm.sh BotIsolationTest` (19 passed, 0 failed). Maven Central (`repo1.maven.org`) answered HTTP 429, so the pinned `sqlite-jdbc` and `slf4j-api` jars were fetched from `repo.maven.apache.org` and `scripts/fetch-test-libs.sh` accepted them (its SHA-256 pin check passed).
* Not run: the full `bash scripts/test-jvm.sh` (started, but it did not finish within 6 minutes in this container and was stopped, so no whole-suite result is claimed), no mutation check, `build-sdk.sh`, instrumentation tests, any device or live provider.

## Character card import boundary (test only, no behaviour change) — 2026-12-27

* Added `tests/jvm/CardBoundaryTest.java` (13 checks) for the roadmap item "import only reviewed persona fields from a versioned character card; reject provider keys, permissions, active routines and executable extensions; start in Approval mode". A hostile V2 card (and a V1 card) carries a provider key, token, endpoint, permission list, enabled routine, tools, a script, a mode and a model pin in `extensions` and at the data and top levels. The checks: none of that text reaches the draft, the review text or the notes; the ignored extensions are reported to the owner; `Card` and `BotDraft` hold only strings, flags and text lists, with no field named for a key, grant, permission, routine, mode, tier, provider or tool; source scans show `CardScreen.create` only calls `saveBot`, `OutsideContent.markBot` and inert `suggested` memory adds and references no policy, provider, routine, grant, comms, audit or key code; `Store.saveBot` inserts persona columns only; a bot without a `comm_bots` row gets the Approval default (`CommsBots.Config`).
* Mutation check: adding a `Routines` reference to `CardScreen.create` made one check fail; the file was restored and `git status` shows only the new test plus docs.
* Ran locally: `bash scripts/test-jvm.sh CardBoundaryTest` (13 passed, 0 failed) and the full `bash scripts/test-jvm.sh` (109 classes, exit 0, no FAIL line). Maven Central answered HTTP 429; the sqlite-jdbc and slf4j jars were obtained through the container's fetch path and `scripts/fetch-test-libs.sh` accepted them (its SHA-256 pin check passed).
* Not run: `build-sdk.sh`, instrumentation tests, any device. The source scans are textual, not a runtime trace of the screen.

## Selected approved memory review before a chat send — 2026-12-28

Added selected-memory review to the existing confirmation path (helper `Memory.reviewPreview`); no new transport, storage, permission or schema. The same selected list is used for the request and bounded preview, with scope, origin and pin status. Display sanitizes control/format characters and abbreviates samples. Real SQLite synthetic JVM fixtures: new 12-check regression failed on prior implementation (8 expected failures), then 12 passed; MemoryTest 54 and BotIsolationTest 19 passed using Eclipse Java compiler 3.40.0 and existing SHA-pinned test libraries on OpenJDK 21. Android CI and device confirmation UI remain unverified.
