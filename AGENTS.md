# VictorBots development rules

Preserve existing bots, chats and task data. Add explicit database migrations when schema changes. Use the existing DroidCommand contract and permission boundaries; never label a task as executed from a text reply or a copy/open action. Keep provider credentials encrypted and out of exports/logs. Never silently reuse a key at a newly configured endpoint. No public release with the bundled debug key.

Read README.md, ARCHITECTURE.md and VERIFICATION.md first. Build with scripts/build-sdk.sh, run the pure Java validation checks and the isolated-emulator instrumentation tests appropriate to the change. Do not claim live-provider or DroidCommand integration unless actually tested. Any DCA integration change belongs in the droidcommand-AI repo (Victorious93/droidcommand-AI), must follow that repository's instructions, read its security documentation and keep the four excluded fleet apps excluded.

## 0.2.0 additions (read before changing these areas)
* Every model request goes through `Gateway` (policy first). `GatewayTest` scans the sources and fails if anything else calls `Provider.chat`; do not add a second path. Background work (routing, memory, summaries, routines, team turns) must never be allowed to fall back to cloud.
* Job completion may only come from `Jobs.applyRemote` (backend report). Never mark a job done from text, a copy/open action or a queue acknowledgement; never auto-resend an uncertain send.
* `pc-runner/` is the PC backend. Its tests (`test_runner.py`) and `tests/jvm/RunnerTest.java` must stay green. Keep the phone unable to pass argv or paths outside workspaces.
* Run `bash scripts/test-jvm.sh` and the instrumentation tests (isolated emulator only) before claiming a change works. Record what was and was not run in `VERIFICATION.md`.
* DroidCommand execution is the separate `COMPANION_EXEC` contract in droidcommand-AI (`docs/COMPANION_EXEC.md`). Do not add accessibility/root/shell code here.

## 0.4.0 additions: communications agents (read before changing these areas)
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

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).

## Open tasks

Concrete work an agent can pick up. Re-check the default branch, open pull requests, and these sources before starting, because another agent may already be on the item.

- P1. Bind a delegated step to one bot, paired device, run and owner approval. Show which agent is waiting. Stop cancels queued turns and requests cancellation of active work. Keep the status pending until acknowledged. (from `docs/ROADMAP.md`)
- P1. Display a minimal result with action type and status. Distinguish attempted, executed, verified, unverified, failed and cancelled. A model summary cannot prove success. Ignore stale or duplicate replies. Never repeat a send or device action to recover a missing receipt. (from `docs/ROADMAP.md`)
- P2. Use VictorRoute recommendations only within Gateway policy. Preserve explicit model selection and keep background turns off cloud. Keep raw screens and messages out of training data. (from `docs/ROADMAP.md`)
- Phase 5. Preview the selected turns, task state and model needs before handing a conversation to one approved worker. Exclude provider keys, unrelated memory and tool grants. Keep model requests behind Gateway and execution behind ActionGate and DroidCommand. VictorRoute may r... (from `docs/ROADMAP.md`)
- Test a synthetic conversation with a missing model, expired grant and dropped receipt. Preserve the source chat, prevent duplicate work and show success only for a confirmed execution receipt. *Progress (2026-12-26): the receipt side is pinned by `ContinuityHandoffReceiptTest`... (from `docs/ROADMAP.md`)

## Fleet rules for coding agents

- Attribute every file, commit, pull request, issue, and release note to Victorious <Victorious93@users.noreply.github.com>. Do not put a personal name in any repository file or public artifact.
- Use the dark neon theme: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. Do not use white backgrounds. Keep user-facing text in English.
- Work on a branch and open a pull request. Squash-merge only when every CI check is green and the pull request is mergeable, not a draft, and has no conflicts. If the repository has no CI checks, a docs-only pull request may merge.
- Whenever a feature is added, new code is added, or a pull request is merged, update this repo's README to mirror the change, and record the change for the Fleet Guide handbook.
- Keep fleet apps standalone. Cross-app integration stays optional.
- Never commit secrets.

## Report-back format

- What changed
- Files touched
- Pull request link
- CI result actually observed
- Merged, or still open and why
- What was tested, and what was not tested
- Claims labeled [Certain], [Likely], or [Guessing]
