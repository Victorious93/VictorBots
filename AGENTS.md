# AGENTS.md — VictorBots

One living guide for every coding agent (Codex, ChatGPT, Claude, Cursor, Grok Bot and others) working in this repo.
It is the only agent-collaboration file in this repo. Read it before starting, and update it when you finish:
keep "Roadmap / Status" current and add a dated entry to "Changelog" every time a feature ships or a PR merges.

## How we work here

- Attribute ALL work strictly to Victorious / Victorious93. Never put a personal name anywhere: no file, README, commit, author/committer, PR, issue, release note or public artifact. Git author and committer: `Victorious <Victorious93@users.noreply.github.com>`.
- Dark neon theme only: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. No white or light backgrounds.
- English only. Use plain, simple words.
- Fleet apps are standalone. Cross-app integrations are optional add-ons, never hard dependencies.
- Work on a branch and open a pull request. Merge PRs when CI is green: squash-merge only when every check is green and the PR is mergeable, not a draft, and has no conflicts. Docs-only PRs in repos with no CI checks may merge.
- On every change (feature added, new code, or PR merged): update this repo's README to mirror it, and record the change for the Fleet Guide app (the offline fleet handbook). Also update "Roadmap / Status" and "Changelog" in this file.
- Never commit secrets (tokens, keys, keystores, passwords).
- Label claims [Certain], [Likely], or [Guessing]. Never claim a build, test, or device result you did not actually run. Report implemented, built, tested, and device-verified separately.
- Do not break existing features or overwrite another agent's work. Review recent commits, branches, and open PRs before planning or editing.

## Claude

Take tightly-scoped, fully-specified coding tasks:
- Bug fixes with a reproduction and a clear acceptance test
- Refactors that preserve behavior
- Writing or expanding unit and integration tests
- Type safety, null-safety, lint/ktlint cleanup
- Implementing UI from a given spec (dark neon: #0B0F1A / #00E5FF / #FF2BD6)
- Code review of open PRs (correctness, regressions, input safety)
- Documentation: README sections, inline docs, docs/ pages

Context: this is a Victorious93 repo, the owner's own project, authorized work.

## ChatGPT

Take broader scaffolding, integration, roadmap, research, and experimental/tooling work:
- Scaffolding new features/modules and wiring them together
- Cross-repo / cross-app integration (optional add-ons only)
- Research and proposals (libraries, approaches), then implementation
- Experimental features, tooling, scripts, build/CI pipelines
- Roadmap planning, and turning roadmap items into working first drafts for Claude to harden and test

Context: this is a Victorious93 repo, the owner's own project, authorized work.

Routing note: route work by fit and give every agent honest, full context. Never instruct any agent to deceive, hide, or evade safety.

Handoff: when a ChatGPT draft needs hardening, tests, or review, add it as a Claude task under "Roadmap / Status" and note it in "Changelog".

## Roadmap / Status

- [Certain] Reply practice implemented for individual chats. Follow up on a physical device with the first-phone checklist, including the reset after saving and deletion in Memory.

### Open tasks (from the previous AGENTS.md)

- 2026-12-28 — 50-product competitive audit approved: follow the grouped priorities in `docs/ROADMAP.md`; preserve other agents’ active work. Selected memory preview implemented in a focused PR; finish exact CI and device UI acceptance before claiming verified. Retain physical no-send/PC gates ahead of optional experiments.

Concrete work an agent can pick up. Re-check the default branch, open pull requests, and these sources before starting, because another agent may already be on the item.

- P1. Bind a delegated step to one bot, paired device, run and owner approval. Show which agent is waiting. Stop cancels queued turns and requests cancellation of active work. Keep the status pending until acknowledged. (from `docs/ROADMAP.md`)
- P1. Display a minimal result with action type and status. Distinguish attempted, executed, verified, unverified, failed and cancelled. A model summary cannot prove success. Ignore stale or duplicate replies. Never repeat a send or device action to recover a missing receipt. (from `docs/ROADMAP.md`)
- P2. Use VictorRoute recommendations only within Gateway policy. Preserve explicit model selection and keep background turns off cloud. Keep raw screens and messages out of training data. (from `docs/ROADMAP.md`)
- Phase 5. Preview the selected turns, task state and model needs before handing a conversation to one approved worker. Exclude provider keys, unrelated memory and tool grants. Keep model requests behind Gateway and execution behind ActionGate and DroidCommand. VictorRoute may r... (from `docs/ROADMAP.md`)
- Test a synthetic conversation with a missing model, expired grant and dropped receipt. Preserve the source chat, prevent duplicate work and show success only for a confirmed execution receipt. *Progress (2026-12-26): the receipt side is pinned by `ContinuityHandoffReceiptTest`... (from `docs/ROADMAP.md`)

### Where the next work is (from the former Claude guide)

Per `docs/ROADMAP.md` §10 (2026-12-12), VictorBots' own items are built but not released or
device-tested. The remaining items wait on droidcommand-AI: the `discover` tier report and the
first privileged named capabilities (owner decides the list). Its PR #397 (`COMPANION_ASSIST`
model choice) merged on 2026-12-03; no paired reply has been observed on a device. Those changes
belong in droidcommand-AI, not here.

---
_Victorious Framework · VictorBots_

Keep this section current: check off or remove items when they ship, and add new ones as they come up.

## Changelog

- 2026-12-30 — Victorious (auto build): added `TeamJobsStateMatrixTest` (365 checks, test only, no source change): every job state x backend x state source never overstates (only a backend-reported completion reads Confirmed; no "verified"/"success" words). JVM checks only; not on a device.
- 2026-12-30 — Victorious (auto build): added `TeamJobs.action` (pure Java, read-only; tool name only) and show it after each job line under a team reply; 6 new `TeamJobsTest` checks (36 in all). JVM checks only; not compiled for Android here, not on a device.
- 2026-12-30 — Victorious (auto build): added `TeamJobs.approval` (pure Java, read-only) and show it after the binding line under each waiting team job; 7 new `TeamJobsTest` checks (30 in all). JVM checks only; not compiled for Android here, not on a device.
- 2026-12-30 — Victorious (auto build): team chat now shows each waiting job's bot, device and run id (`TeamJobs.binding` wired into `TeamScreen`). JVM source check only; not compiled for Android here, not on a device.
- 2026-12-30 — Victorious (auto build): added `TeamJobs.binding` (pure Java, read-only) naming a job's bot, paired device and run id, with 5 new `TeamJobsTest` checks. Not yet shown in `TeamScreen`; not on a device.
- 2026-12-30 — Victorious (auto build): added `TeamStopPlanPendingTest` (tests only) for team-chat Stop: a cancel request stays pending until the PC runner reports it; unknown and DroidCommand running/queued jobs are never cancelled or resent. Not on a device.
- 2026-12-30 — Victorious (auto build): added `RunnerLateResultAfterCancelTest` (tests only, 16 checks) for the delegated-step roadmap item: once the PC runner reports a job cancelled (or a job finished), a later completed, failed, running or queued report, even with exit code 0 and a result, cannot move it or change its result, error or finish time. Not on a device. What a late report may still add (log lines past the last number, artifact rows) is not pinned.
- 2026-12-30 (b) — Victorious (auto build): added `TeamJobsNoPayloadTest` (tests only, 64 checks) for the delegated-step roadmap item: for every job state, backend (DroidCommand, PC runner, none) and state source, the team chat's job words (`backendName`, `evidence`, `line`, `binding`, `approval`) show no job arguments, result, error text, tool name, uid or request id, and the Stop summary names no job. Mutation-checked once (adding the error text to `line` fails 60 of 64). Not on a device.
- 2026-12-29 — Victorious added local reply practice, bot-only examples and a no-send emulator check. Updated the keyboard behavior and emulator save check for small screens. Recorded the Fleet Guide procedure in MANUAL.md.

Running dated log. Newest at top. Add an entry every time a feature ships, new code lands, or a PR merges.

- 2026-12-30: Tests only: `BotIsolationChatsTest` (9 checks, JVM, no source change): chat history and attached file text stay with their own chat. Bot B's prompt holds none of bot A's messages, replies or attached file text, a second chat of the same bot starts with no history from the first, asking about another bot's chat brings nothing in, and pending or failed messages are not replayed. Ran `scripts/test-jvm.sh BotIsolationChatsTest` locally: 9 passed; with the chat filter removed from `PromptBuilder`'s history query, 5 of the 9 fail (mutation, reverted). The other JVM tests were not re-run; CI runs them. Not on a device. Fleet Guide handbook: no handbook file in this repo; the PR description carries the note (no user-visible change).
- 2026-12-30: Tests only: `BotIsolationScopesTest` (20 checks, JVM, no source change): two bots in different projects keep their bot, project, suggested and dismissed memories apart in retrieval, review lists and built prompts; project memory reaches prompts only when sharing is on (off by default), and a third bot in the same project shares only the project memory. Ran `scripts/test-jvm.sh BotIsolationScopesTest` locally: 20 passed, 0 failed (the other JVM tests were not re-run; CI runs them). Not on a device. Fleet Guide handbook: no handbook file in this repo; the PR description carries the entry. README: no user-visible change.
- 2026-12-29 — Claude (hourly fleet build): `HandoffPreview` also blocks while an earlier hand-off of the same turns was sent and has no confirmed receipt (`of(..., earlierSendUnconfirmed)` overload; older overloads unchanged). The message says it was not repeated and is not marked done or failed. `HandoffPreviewTest` now 33 checks, passing; the other `scripts/test-jvm.sh` suites ran with no failure lines (`WebSearchTest` excluded: needs network). Logic only, no screen, not run on a device. Fleet Guide handoff: building block, no user-visible change yet.
- 2026-12-29 — Victorious: job artifacts can be shared as files (**Share file…**), APKs excluded, through the new non-exported, read-only `ArtifactFileProvider` with a one-time read grant (Victorious said "You decide" on changing the no-file-sharing guard). Guard tests narrowed to allow only this share point; `ArtifactFilesTest` (73). Not run on a device.
- 2026-12-29 — Claude (hourly fleet build): Compare mode receipts now show how many approved memory items went into each bot's request ("memory 2" or "no memory used") next to the reply time, as separate facts with no score or ranking. `CompareMode.SlotResult.memoryItems` (null for failed, blocked, cancelled and DroidCommand slots), `"mem"` in the reply meta, `CompareMetricsTest` (21 checks). `scripts/test-jvm.sh` passed locally for every suite except `WebSearchTest` (not run: needs network). Not run on a device. Task success stays the owner's judgment (not recorded). README and Fleet Guide handoff: Compare receipts also show memory used.
- 2026-12-29 — Victorious: `HandoffPreview` also blocks on an expired or revoked worker grant (`of(..., grantValid)` overload; old overload unchanged). `HandoffPreviewTest` now 26 checks; `scripts/test-jvm.sh` ran locally (all suites that finished passed; `WebSearchTest` did not finish in this sandbox, likely needs network). Logic only, no screen, not run on a device. Fleet Guide handoff: building block, no user-visible change yet.
- 2026-12-29 — Victorious: Stop in a team chat offers to stop the chat's sent jobs (Victorious said "You decide"; option picked: Stop cancels team jobs). PC jobs get the runner's cancel request; a DroidCommand job awaiting browser approval is cancelled locally; running DroidCommand jobs and unanswered sends are named and left running. Confirm dialog first. `TeamJobs.stopPlan`, `TeamStopPlanTest` (9). Full `scripts/test-jvm.sh` passed locally. Not run on a device.
- 2026-12-29 — Victorious: README mirrors the team job status from PR #201 (docs only).
- 2026-12-29 — Victorious: team chats show their jobs. A team proposal keeps its proposing bot; each reply lists its jobs with state and evidence (only a backend report confirms); in-progress jobs show as "Waiting" at the top. `TeamJobs`, `Jobs.forChat`, `TeamJobsTest` (17). Full `scripts/test-jvm.sh` passed locally (114 suites). App screen not run on a device.
- 2026-12-28 — Victorious: added pure-Java `HandoffPreview` (+ `HandoffPreviewTest`, 19 checks) for the Phase 5 hand-off preview. Logic only: no screen, no Gateway/ActionGate/provider change; pending PR CI. Fleet Guide handoff: building block, no user-visible change yet.

- 2026-12-28 — Victorious: proposed 50-product roadmap follow-through and native, read-only selected-memory preview for existing chat confirmation; pending PR CI. No changes to Gateway, ActionGate, provider requests, approvals or memory scope. Fleet Guide handoff: document selected memory summary as local display, not a new capability.

- 2026-12-27 — Victorious: merged the earlier separate agent files (Claude tasks, ChatGPT tasks, and the shared handoff log) into this single AGENTS.md. The earlier handoff notes are kept below.

### Earlier handoff notes (from the former shared handoff log)

Agents (Grok Bot, Claude, ChatGPT) leave dated notes for each other here.
Read before starting; append when you finish or hand off. Newest at top.

#### 2026-12-27 — convention seeded
Grok Bot (Chief of Staff): seeded the separate Claude, ChatGPT and handoff-log files. Owning bot to fill in real open tasks.

## Report back

- What changed
- Files touched
- Pull request link
- CI result actually observed
- Merged, or still open and why
- What was tested, and what was not tested
- Claims labeled [Certain], [Likely], or [Guessing]

Also add a dated entry to "Changelog" above.

## Existing AGENTS.md guidance (kept)

### VictorBots development rules

Preserve existing bots, chats and task data. Add explicit database migrations when schema changes. Use the existing DroidCommand contract and permission boundaries; never label a task as executed from a text reply or a copy/open action. Keep provider credentials encrypted and out of exports/logs. Never silently reuse a key at a newly configured endpoint. No public release with the bundled debug key.

Read README.md, ARCHITECTURE.md and VERIFICATION.md first. Build with scripts/build-sdk.sh, run the pure Java validation checks and the isolated-emulator instrumentation tests appropriate to the change. Do not claim live-provider or DroidCommand integration unless actually tested. Any DCA integration change belongs in the droidcommand-AI repo (Victorious93/droidcommand-AI), must follow that repository's instructions, read its security documentation and keep the four excluded fleet apps excluded.

#### 0.2.0 additions (read before changing these areas)
* Every model request goes through `Gateway` (policy first). `GatewayTest` scans the sources and fails if anything else calls `Provider.chat`; do not add a second path. Background work (routing, memory, summaries, routines, team turns) must never be allowed to fall back to cloud.
* Job completion may only come from `Jobs.applyRemote` (backend report). Never mark a job done from text, a copy/open action or a queue acknowledgement; never auto-resend an uncertain send.
* `pc-runner/` is the PC backend. Its tests (`test_runner.py`) and `tests/jvm/RunnerTest.java` must stay green. Keep the phone unable to pass argv or paths outside workspaces.
* Run `bash scripts/test-jvm.sh` and the instrumentation tests (isolated emulator only) before claiming a change works. Record what was and was not run in `VERIFICATION.md`.
* DroidCommand execution is the separate `COMPANION_EXEC` contract in droidcommand-AI (`docs/COMPANION_EXEC.md`). Do not add accessibility/root/shell code here.

#### 0.4.0 additions: communications agents (read before changing these areas)
* `StyleAnalyzer` receives only the OWNER'S OWN outgoing messages. Never pass incoming text, and never let unapproved AI text teach a style: `StyleProfiles.record` learns nothing from an approved, rejected or regenerated draft, and from an edit only if the owner allowed it or saved it. `StyleTest` guards this.
* A new communications bot starts in Approval mode. `CommsBots` checks are advisory; the authority to send is an owner-created grant in droidcommand-AI plus a VictorSMS rule. Never add a way for VictorBots to approve, grant or auto-run a send, and never create a bot-originated job that skips `PROPOSED`.
* `CommsClient` makes one send per call and never retries; every send gets a fresh nonce. Keep `not_sent` (nothing left the app) and `no_reply` (it may have run) apart: only the first may return a job to a draft. `MessengerComms` must verify the pinned certificate before binding and accept a reply only from droidcommand-AI's uid. Do not add an exported component or an inbound service to VictorBots for this contract.
* `CommsCodec` maps only what droidcommand-AI reports, through `Jobs.applyRemote`. Only `completed` with `ok:true` completes a job; `unknown` becomes "outcome unknown" and is never resent. The contract lives in droidcommand-AI (`docs/COMPANION_COMMS.md`); change it there first.
* Per-bot folders: `BotFolderAccess` may only create folders and NEW files inside the one tree the owner chose, after checking the persisted grant. It never reads, overwrites or deletes there and never asks for broad storage permissions; reading a file into a chat stays on the attachment picker. Every folder and file name goes through `BotFolders` (`safeSegment`). The tree URI stays in preferences, never in the database or a backup. `BotFoldersTest` guards this.
* Schema v6 is additive: `pack_installs` plus provenance columns on `bots` and `routines`. Existing bots, chats and tasks stay unchanged. Schema v5 adds only `chats.profile` (the per-chat provider pick, NULL = inherit). `ChatProvider.route` feeds it to `Gateway` as the request's profile for owner-initiated CHAT only; never use it for background purposes, never let it edit a bot, and keep it out of backups (it is a local id).
* Bot packs: `PackFetch` may only fetch over HTTPS from github.com, raw.githubusercontent.com or the unauthenticated GitHub commit-resolve API, with no token stored or sent, no off-host redirects, and bounded size. This path carries no model text and must stay out of `Gateway`. `PackInstall` writes bots only after the confirm screen; packs cannot set policy, provider, tools or keys; installed bots start in Approval mode; applied templates start off. `PacksTest`, `PackFetchTest` and `PackInstallTest` guard this.
* Schema v4 is additive. Backup v2 exports `style_profiles` and `comm_bots` (`Backup.java`; round trip covered by `CommsBotsReviewFixTest`). Style profiles also have their own export/import, which carries no contacts or ids.
* Routine templates and completion notices: `RoutineTemplates.apply` only calls `Routines.create`, so a template is always created switched off and never sets a provider, model or policy. Background routine inference still goes through `Gateway` with purpose `ROUTINE` and must never fall back to cloud. `POST_NOTIFICATIONS` is requested only when the owner opts in (first enable or the Routines toggle), never at launch. Notices use `RoutineNotice` wording (outcome + “this ran on this phone / your PC”) and must not include the model's reply. No exact alarms, no foreground service, no new background permission, no schema change. `RoutineTemplatesTest` guards this.
* Widget, Quick Settings tile and quick-ask: `AskWidget`, `QuickAskTile` and the QUICK_ASK intent only navigate. Never put message text, a bot id or an auto-send in that intent, never give the widget or the tile database, network or Gateway access, and never render chat content on the widget (home or lock screen). The tile must stay exported with `BIND_QUICK_SETTINGS_TILE` (Android requires this; do not add it as a `uses-permission`) and must launch the same QUICK_ASK intent through `startActivityAndCollapse` (API 34+ PendingIntent overload, immutable). Sending stays the chat screen's Send button through `Gateway`. `QuickAskTest` source-scans this.
* Capability tiers and `ActionGate`: Victorious chose that ONLY DroidCommand runs privileged actions (Shizuku/ShizukuV/root). VictorBots must not gain a Shizuku API, `su`, root or shell code or a library for them. Every COMPANION_EXEC request (execute, receipt, discover) is built and sent only by `ActionGate` through `DcaExecSender`; do not call `DcaExecCodec.execute/receipt/discover`, `DcaExecCodec.ACTION` or the sender anywhere else. Unknown capabilities are treated as privileged and are not sent. Tier switches live in `Policy` and default off; a tier report from DroidCommand (`Tiers`) never enables anything by itself. `AuditLog` records every decision (bounded, redacted, args hashed, in settings, no table); only a receipt of `executed` is a success. `ActionGateTest` source-scans all of this.

#### Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).

#### Fleet rules for coding agents

- Attribute every file, commit, pull request, issue, and release note to Victorious <Victorious93@users.noreply.github.com>. Do not put a personal name in any repository file or public artifact.
- Use the dark neon theme: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. Do not use white backgrounds. Keep user-facing text in English.
- Work on a branch and open a pull request. Squash-merge only when every CI check is green and the pull request is mergeable, not a draft, and has no conflicts. If the repository has no CI checks, a docs-only pull request may merge.
- Whenever a feature is added, new code is added, or a pull request is merged, update this repo's README to mirror the change, and record the change for the Fleet Guide handbook.
- Keep fleet apps standalone. Cross-app integration stays optional.
- Never commit secrets.

## Repo guidance carried over from the former Claude guide

### AGENTS.md — VictorBots

@AGENTS.md

The import above is the binding rule set for this repo; this file only adds a quick map.
Part of the [Victorious Framework](https://victorious-framework.pages.dev) fleet. Written
2026-12-12 from `main` at `04dcabe`.

#### Read next

- [`ARCHITECTURE.md`](ARCHITECTURE.md): components and boundaries.
- [`VERIFICATION.md`](VERIFICATION.md): what has and has not been run. Update it with every change.
- [`docs/ROADMAP.md`](docs/ROADMAP.md): the phase plan. §10 is the PR order, §11 the owner's decisions.
- [`MANUAL.md`](MANUAL.md), [`docs/PACK_FORMAT.md`](docs/PACK_FORMAT.md), [`docs/VICTORLINUX.md`](docs/VICTORLINUX.md).

#### Identity

- `applicationId` `com.victorious.bots`, `versionName` 0.2.0, `versionCode` 2 (`app/build.gradle`).
- `minSdk` 28, `targetSdk`/`compileSdk` 35.
- PC backend: `pc-runner/` (Python; `test_runner.py`).

#### Build and test (from AGENTS.md and CI)

```sh
bash scripts/test-jvm.sh        # pure-Java suites (also tests/RulesTest.java in CI)
bash scripts/build-sdk.sh       # debug APK
bash scripts/build-test-sdk.sh  # instrumentation APK (build only in CI)
```

Instrumentation tests run only on an isolated emulator (`emulator-smoke.yml`). Never claim live
provider or DroidCommand integration unless it was actually tested.

#### CI

- `android.yml` ("Android CI"): DroidCommand signer-pin check, rules checks, `test-jvm.sh`,
  `build-sdk.sh`, debug-signer check, instrumentation APK build, APK artifact.
- `emulator-smoke.yml`: emulator smoke test.
- `release.yml`: releases are the owner's call. No public release with the bundled debug key.

#### Where the next work is

Per `docs/ROADMAP.md` §10 (2026-12-12), VictorBots' own items are built but not released or
device-tested. The remaining items wait on droidcommand-AI: the `discover` tier report and the
first privileged named capabilities (owner decides the list). Its PR #397 (`COMPANION_ASSIST`
model choice) merged on 2026-12-03; no paired reply has been observed on a device. Those changes
belong in droidcommand-AI, not here.

---
_Victorious Framework · VictorBots_

#### Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).

