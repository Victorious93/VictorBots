# VictorBots changelog — Victorious Framework

## Unreleased (schema v13)

### Added (Compare mode; no schema change)
- **Compare 2–3 bots on one prompt (**More → Compare bots** or chat ⋮ → **Compare with another bot…**).** `CompareMode` + `CompareScreen` preview every selected bot's destination, model, policy mode, daily cloud budget, DroidCommand one-at-a-time serialization, and outside-content taint before sending. HTTPS (PC/cloud) bots go through `Gateway.run` with per-reply `CloudBudget` checks and usage logging; partial failures stay isolated per bot. DroidCommand `COMPANION_ASSIST` bots are queued one at a time via `CompareMode.DcaQueue` through `MainActivity`'s pin-verified `DcaBridge.request` helper. **Continue in chat** creates a fresh conversation for the chosen bot without editing existing chats, and **Export Markdown (redacted)…** copies or shares text-only Markdown with `Redact` on by default. Tests: `tests/jvm/CompareModeTest.java` (61 checks). *JVM-tested and SDK-APK-compiled; never run on a physical Android phone.*

### Added (Cerebras provider preset; no schema change)
- **One more preset in More → Providers → Add a cloud provider → Preset:** Cerebras. It fills only the base URL (`https://api.cerebras.ai/v1`, checked against Cerebras's own documentation on 24 December 2026) with two example model IDs as hints. Tests: `tests/jvm/ProviderPresetTest.java`. *Unit-tested only; no live provider or device run.*

### Added (VictorLaunch Island app requests; no schema change)
- **Bots can ask for app changes inside VictorLaunch's Island through DroidCommand** (droidcommand-AI Island app control; VictorLaunch #200). `island.apps.list` (no arguments), `island.app.set` (exactly `package` and `action`: freeze, unfreeze, hide or unhide) and `island.app.permission` (exactly `package`, a `permission` in `ActionGate.RUNTIME_PERMISSIONS` and `state`: granted, denied or default). A new optional tier, **VictorLaunch Island** (More → Capability tiers), is off by default and a discover report never turns it on; per-bot App & task access applies too (app `island`). DroidCommand asks for Allow and VictorLaunch asks again for every change. Only apps inside Island are reached. The Send confirmation says which app and what change. Tests: `tests/jvm/IslandExecTest.java` (new, 22 checks). *JVM-tested; never run on a phone.*

### Added (Shizuku runtime permission grant and revoke requests; no schema change)
- **`shizuku.permission.grant` and `shizuku.permission.revoke` can now be sent through DroidCommand** (droidcommand-AI #553). Each takes exactly `package` and `permission`, and the permission must be one of Android's runtime permissions (the ones Android itself asks about, such as camera, microphone, location or notifications; `ActionGate.RUNTIME_PERMISSIONS`, the same list DroidCommand checks). Development permissions such as `WRITE_SECURE_SETTINGS` and `READ_LOGS` are never sent. Same conditions as the other Shizuku actions: the Shizuku switch on, a fresh `available` report, then DroidCommand's Allow and its own approval. The job's OK text says which permission goes to or from which app, and that Android stops an app when a permission is taken away. Tests: `tests/jvm/ActionGateTest.java` (+8 checks). *JVM-tested; never run on a phone.*

### Tests (pin check guard for text chat requests; no behaviour change)
- New `tests/jvm/AssistPinCheckTest.java` source-scans that every `DcaBridge.request(` / `DcaBridge.modelsRequest(` (COMPANION_ASSIST) is preceded by `DcaBridge.verify(` in its method. All three current sites already comply. *JVM source scan only.*

### Fixed (pin check before the DroidCommand status check; no schema change)
- **"Check status" on a DroidCommand job now verifies DroidCommand's signing certificate against the pin before sending the receipt request**, like every other COMPANION_EXEC send (it was the one send path without it; the reply was already verified). A mismatch now shows the pin error and sends nothing. New `tests/jvm/ExecPinCheckTest.java` source-scans that every `new DcaExecSender(` is preceded by `DcaBridge.verify(` in its method. *JVM source scan only; not run on a device.*

### Added (first changing Shizuku action: APK install request; no schema change)
- **`shizuku.apk.install` can now be sent through DroidCommand.** Takes exactly `package` and `sha256`; VictorBots never sends a file. DroidCommand asks you to pick the APK, checks its SHA-256 and package, and installs only after your Allow. The job's OK text says what it installs. Tests: `tests/jvm/ActionGateTest.java` (+19). *JVM-tested; never run on a phone.*

### Added (character card lorebooks as memory suggestions; no schema change)
- **Character card import now keeps the lorebook.** Each enabled entry of a card's `character_book` (V2 and V3) becomes one or more short facts (keys first, split at sentence ends, at most four facts per entry, 100 entries and 200 facts per card) that are added to the new bot's memory as **suggestions** after Create. A suggestion never reaches a prompt until the owner taps Accept; the review lists every fact and a switch can leave them out. Trigger rules, order and depth are not imported, and the review says so. Memory shows these as "from a character card". Code: `CharacterCard`, `CardScreen`, `Memory`. Tests: `tests/jvm/CardLorebookTest.java`. *Unit-tested only; not run on a device.*

### Added (prompt variables; no schema change)
- **Prompt variables in a bot's instructions:** `{{date}}`, `{{time}}`, `{{weekday}}`, `{{datetime}}`, `{{model}}` and `{{bot}}`/`{{char}}`, filled in from the phone's clock, the model asked for and the bot's name each time a request is built (`PromptBuilder` for HTTPS, team and routine requests, and the DroidCommand path). Only the bot's own instructions are expanded; memory, summaries, attachments, history and tool results never are. `{{datetime}}` gives the UTC offset, never the time zone's name. The bot editor shows the list. Code: `PromptVars`. Tests: `tests/jvm/PromptVarsTest.java`. *Unit-tested only; not run on a device.*

### Added (third read-only Shizuku diagnostic; no schema change)
- **`shizuku.crash.lines` can now be sent through DroidCommand.** Reads the last few Java crashes of one app you name (at most 3, bounded by DroidCommand). Same conditions and the same single `package` argument rule as app info. Tests: `tests/jvm/ActionGateTest.java` (+9). *JVM-tested; never run on a phone.*

### Added (Anthropic and Google Gemini provider presets; no schema change)
- **Two more presets in More → Providers → Add a cloud provider → Preset:** Anthropic (Claude, through Anthropic's OpenAI compatibility layer) and Google Gemini (Google's OpenAI compatibility endpoint). Each fills only the base URL, checked against the provider's own page on 23 December 2026, with example model IDs as hints. The Anthropic note says to leave temperature and top_p blank, because newer Claude models refuse other values there. Tests: `tests/jvm/ProviderPresetTest.java`. *Unit-tested only; no live provider or device run.*

### Added (reply versions; no schema change)
- **Switch between versions of the last reply.** Regenerate and Edit & resend already kept the replaced messages hidden; the last reply of a direct chat now shows **‹ Reply 2 of 3 ›** to show an earlier or later version of that last exchange. One transaction hides the shown version and shows the chosen one, after checking the screen is not stale; nothing is sent, deleted or charged, and chat search follows through the existing index triggers. Versions that ended in an error or hold a notice are not offered; a pending reply blocks switching. Code: `ChatHistory.versions`/`switchTo`, `MainActivity`. Tests: `tests/jvm/ReplyVersionsTest.java`. *Unit-tested only; not run on a device.*

### Added (second read-only Shizuku diagnostic; no schema change)
- **`shizuku.package.info` can now be sent through DroidCommand.** Reads a short summary of one app you name (version, SDK levels, install and update times, installer, per-user state). Same conditions as the device state check, plus exactly one argument, `package`, checked against DroidCommand's package-name rule before sending. The job's OK text names the app. Tests: `tests/jvm/ActionGateTest.java` (+17). *JVM-tested; never run on a phone.*

### Added (first privileged action, read-only; no schema change)
- **`shizuku.device.state` can now be sent through DroidCommand.** `ActionGate` sends this one read-only Shizuku diagnostic (droidcommand-AI PR #540) when the Shizuku tier switch is on and DroidCommand's fresh tier report says Shizuku is available. It takes no arguments; any argument is refused before sending. All other Shizuku and root actions are still refused. The job's OK text names the tier and says it only reads. Tests: `tests/jvm/ActionGateTest.java` (+18). *JVM-tested; never run on a phone.*

### Tests (no behaviour change)
- `TiersTest` pins the exact COMPANION_EXEC `discover` reply droidcommand-AI now sends with tier reporting (droidcommand-AI PR #534): Shizuku `available`, root `unavailable`, browser capabilities kept, and the same reply without `tiers` reading both optional tiers as unavailable.
- `DcaExecTest` now pins the COMPANION_EXEC receipt terminal states (expired/denied -> cancelled, failed/refused -> failed, never completed) and `Confirm` expiry boundaries.

### Added (resource-aware job scheduling; no schema change)
- **Resource-aware job scheduling before dispatch and before start.** New `ResourceScheduler` compares a job's declared model and memory needs with a paired, owner-authorized device's recent capacity, thermal status, battery and charging state (stored in settings KV; database schema stays v13).
  * **Clear waiting & reconsideration reasons:** shows why a job is waiting (low battery, not charging, cooling down, insufficient memory, model unavailable, missing or stale telemetry) and when it will be reconsidered (capped at deadline / approval expiry).
  * **Strict guards:** respects deadlines, owner-selected devices (never silently reroutes to another device), existing approvals and approval expiry, and cancellations. Missing or stale measurements can never authorize a new destination.
  * **Recheck before start & pending reconciliation:** `JobMonitor.submitScheduled` and `JobsScreen` recheck eligibility immediately before starting. Disconnect after dispatch leaves the job in `UNKNOWN` pending reconciliation so neither this phone nor a second phone can repeat the work. Scheduling never grants shell access or permission to send a message.
  * **Optional PC runner telemetry:** `pc-runner/victorbots_runner.py` adds a read-only `resources` block to `GET /capabilities` (memory, power/battery, thermal zone, `measured_at`, leaving unreadable sensors null/`unknown`).
  * Code: `ResourceScheduler`, `JobMonitor`, `JobsScreen`, `pc-runner/victorbots_runner.py`. Tests: `tests/jvm/ResourceSchedulerTest.java`, `pc-runner/test_runner.py`. *JVM-tested, Python-tested and SDK-built; never run on a physical device.*

### Added (per-bot app & task access; no schema change)
- **Per-bot app and task switches, deny by default.** New `BotAppAccess` stores, in settings (KV, schema stays v13), an app-level switch and per-task switches for each bot. A bot may use a task only when its app switch and that task switch are both ON.