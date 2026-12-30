# VictorBots roadmap

**Everything below is PLANNED. None of it is built**, except where a section says "Already in the app" and cites the file. This document is a proposal for Victorious to accept, change or reject; it is not a promise and not a release schedule.

Basis: `main` at `0aa52ba` (VictorBots 0.2.0 debug build, neon theme, VictorLinux preset, README screenshots), plus a read-only look at Victorious93/droidcommand-AI `main`, Victorious93/VictorFiles and Victorious93/ShizukuV on 2026-11-17. Nothing here was run on a device.

Labels used for every claim:

* **[Certain]** read directly in code, tests or docs of the named repository.
* **[Likely]** follows from what was read, not exercised end to end.
* **[Guessing]** an assumption about something not read or not decided.

## Rules this roadmap must not break

These come from `AGENTS.md`, `ARCHITECTURE.md` and `README.md`. Each planned item below is written to fit them.

* **[Certain]** Every model request goes through `Gateway` (policy first). `GatewayTest` scans sources and fails if anything else calls `Provider.chat`. Background work (routing, memory, summaries, routines, team turns) can never fall back to cloud.
* **[Certain]** A job is only *completed* by a backend report (`Jobs.applyRemote`). Never from text, a copy/open action or a queue acknowledgement; an uncertain send is never resent.
* **[Certain]** `AGENTS.md`: "Do not add accessibility/root/shell code here." DroidCommand execution is the separate `COMPANION_EXEC` contract in droidcommand-AI. This matters a lot for item 9.
* **[Certain]** The DroidCommand signer pin in `DcaBridge.DEBUG_PIN` and the hub pairing are not touched by anything below.
* **[Certain]** Provider credentials stay encrypted and out of exports and logs; a key is never reused at a newly configured endpoint.
* **[Certain]** Schema changes need explicit migrations and must preserve existing bots, chats and task data.
* **[Certain]** The four fleet apps that droidcommand-AI excludes (VictoryPed, VictorLink64, MatchVictorious, VictorOps Zombies) stay excluded. No pack, widget or integration below may target them.
* **[Certain]** Dark neon only (`#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`), English only, no white backgrounds. `ThemeTest` enforces the colours for code that lands.

---

## 1. Better chat: streaming, markdown, copy, retry — BUILT (not released, never run on a device)

**Built [Certain]** in PR #9, with follow-ups in the chat-polish-2 PR (`Markdown`, `MarkdownView`, `MarkdownClicks`, `ChatHistory`, `TeamScreen`, `MainActivity`):

* Streaming was already in the app (`Provider.readSse`, pending message updates, per-profile `streaming` switch, **Stop** that stops waiting locally).
* Finished bot replies render a small Markdown subset (paragraphs, bold/italic including mixed closers such as `**bold *it***`, inline code, fenced code, lists, headings, `http`/`https` links). No HTML, no images from the model, no auto-opened links: a tap shows the exact address first.
* The same rendering applies in **team chats**. The owner's messages, notices, failures and in-flight (streaming) text stay plain.
* Per-bubble **Copy**, per-code-block **Copy code**, and a long-press menu. A long-press on a link opens the message menu and does not open the address (`MarkdownClicks`). Team-chat long-press offers Copy text and Share to… only (no single bot for memory, jobs or folders).
* **Retry / Regenerate** and **Edit & resend** in a direct chat, through `Gateway` as a normal `CHAT` request, with the same confirmations. Replaced rows stay on the phone with status `replaced`. Team chats have the same for the last round: **Run round again** and **Edit & resend** on the last owner message (not while a round runs), through `TeamEngine.post` and `Gateway` (`TEAM`); `TeamEngine` re-derives and refuses a stale replacement. Unit-tested only.
* After a PC failure under "PC first", **Retry with cloud** (`retryOnFallback`) is unchanged.

**Not built:** markdown on the owner's messages, notices, failures or streaming text (plain on purpose); device verification. A static screen-reader label audit is done (`Ui.iconButton`, `A11yTest`); a real TalkBack review (focus and reading order, touch targets) is not.

**Acceptance:** parser tests (escaping, unclosed fences, mixed closers, hostile markup, bounded work); `Markdown.renderable` and long-press-vs-tap rules; `GatewayTest` green; source scan that team chats and direct chats share the renderable rule and that `MarkdownView` does not use stock `LinkMovementMethod.getInstance`.
**Needs Victorious?** No.
**Never run on a device [Certain]** for the follow-up work (PR #9 had an emulator pass against a stub server; this follow-up was not run on an emulator or a phone).

## 2. Voice — BUILT (not released, never run on a device; Android parts not compiled locally)

**Built [Certain]** (`Voice`, `VoiceIO`, More → Voice, `VoiceTest`; see `CHANGELOG.md`): system dictation into the composer through `RecognizerIntent` and per-reply read-aloud through `TextToSpeech`, both off by default behind a disclosure confirm. No `RECORD_AUDIO`; one `<queries>` entry for the engine. Team chats got the same mic and read-aloud in a follow-up (`TeamScreen`). Not built: anything run on a device. The text below is the original plan.

**Plan (original):**

* **Dictation** through Android's `RecognizerIntent` (the system's own screen), so VictorBots needs no `RECORD_AUDIO` permission and receives text only, which lands in the composer for you to edit and send. **[Likely]** works on API 28.
* **Read aloud** through the platform `TextToSpeech` engine, off by default, per message.
* **[Certain, general Android behaviour]** the system recognizer is provided by another app and can send audio to its vendor's servers depending on the device. VictorBots cannot verify that. The UI must say so before first use, and voice stays off until you turn it on.
* Voice never bypasses policy: dictated text is sent like typed text, through `Gateway`, with the same confirmation.
* Not planned: wake word, always-listening, sending raw audio to any provider.

**Acceptance:** with voice off, no code path touches speech APIs; with it on, a dictated sentence appears in the composer and nothing is sent until you tap Send.
**Needs Victorious?** Only to confirm "system recognizer, disclosed" is acceptable. **[Guessing]** that is acceptable.

## 3. Scheduled background bots — BUILT in the routines-templates PR (not released, never run on a device)

**Already in the app, and extended [Certain]** (`Routines`, `RoutineService`, `RoutineTemplates`, `RoutineNotice`, `RoutineAlerts`, More → Routines; checks in `RoutineAttachTest` and `RoutineTemplatesTest`):

* Opt-in **Routines**. They are created switched off. PC routines run on the PC runner's clock, so they continue when the phone is off. Phone routines use `JobScheduler` with a 15-minute periodic job (inexact, minimum 15 minutes, enforced in `Routines.validate`) and the same policy. A run is *succeeded* only after its work finished; missed and overlapping runs are handled and tested (`RoutineAttachTest`). Background work can never use cloud under "PC first".
* **Templates** (`RoutineTemplates`) on top of the existing scheduler: Morning brief (daily 08:00), Evening wrap-up (daily 21:00) and Weekly review (Monday 09:00). Applying one only calls `Routines.create`, so the routine stays *off* until you switch it on. Templates never set a provider, a model or a policy.
* **Completion notifications**, opt-in (a preference, not a database column). The first time you enable a routine, or when you turn on the Routines toggle, the app may ask; on Android 13+ that is when `POST_NOTIFICATIONS` is requested, never at launch. A notice names the outcome and says “This ran on this phone” or “This ran on your PC”; it does not include the model's reply. Phone notices are posted from `RoutineService` after `Routines.tick`. PC notices are posted when the phone next fetches that routine's history (opening the summary); there is no extra poller.
* A **per-routine summary** (counts, last run, ran-on label, recent history).
* No exact alarms, no foreground service, no new background permission, **no schema change**.

**Acceptance:** `RoutineAttachTest` stays green; a template creates a routine that is *off* until you switch it on; a phone routine under PC-only policy with the PC unreachable records a refusal and sends nothing (`RoutineTemplatesTest`).
**Never run on a device [Certain]:** enabling a routine, the permission dialog, posting or tapping a notification, JobScheduler timing and the summary screen's look are unverified.
**Needs Victorious?** No.

## 4. DroidCommand phone actions with an explicit OK each time — PLANNED

**Already in the app [Certain]:** `DcaExecCodec` encodes the `COMPANION_EXEC` v1 contract (`discover`, `execute`, `receipt`); a job marked "DroidCommand" is sent only after VictorBots' own pinned-signer check; the **Allow tap happens inside DroidCommand**; only a receipt with `outcome: executed` completes the job; denied/expired become *cancelled*, failed/refused become *failed*; an uncertain send becomes *outcome unknown* and is never resent.

**What the other side offers today [Certain, from `docs/COMPANION_EXEC.md` in droidcommand-AI]:** the catalogue has **one read-only capability**, `device.apps.list`. The caller cannot name a tool or pass commands. That document itself says the contract is **on disk, unverified, not compiled or run**.

**Plan:**

1. VictorBots adds nothing that executes on the phone. It only *proposes* a job from a capability DroidCommand's `discover` returns, shows the capability, arguments and expiry in a VictorBots confirmation, then hands over to DroidCommand's own Allow screen. Two taps, every time. No "remember my choice", no auto-approve, no scheduling of DroidCommand jobs (**[Certain]** the README already says DroidCommand cannot take part in unattended work).
2. Any new capability (for example "list installed apps with versions", "read battery state") is added **in droidcommand-AI**, in its `ExecCatalog`, under that repository's instructions and security docs, with its own tests.
3. Only the existing IPC (`COMPANION_EXEC`) is used. No new exported component in VictorBots.

**Acceptance:** a job never reaches COMPLETED without an `executed` receipt (`DcaExecTest` extended); expiry while waiting records *cancelled* and nothing runs; the pin check failing blocks the send.
**Needs Victorious?** Yes, for which capabilities DroidCommand should expose first (see PR order).

## 5. Home widget plus quick-ask — BUILT (not released, never run on a device)

**Built [Certain]** (`AskWidget`, `QuickAsk`, `QuickAskTile`, `MainActivity.handleQuickAsk`, `res/layout/widget_ask.xml`, `res/xml/ask_widget_info.xml`, `res/xml/shortcuts.xml`, `res/drawable/ic_qs_ask.xml`; 110 checks in `QuickAskTest`):

* A **home-screen widget** (`AppWidgetProvider`, home screen only, no timer updates) shows the pinned bot's **name**, a name tap that opens the bot chooser, and an **Ask…** button. It renders **no message content** and holds no database access: it reads only the pinned bot's name from app preferences.
* **Ask…**, the launcher **long-press shortcut "Ask a bot"**, and the **Quick Settings tile "Ask a bot"** open VictorBots on that bot's chat with the composer focused. If the bot's newest conversation is empty it is reused, otherwise a new conversation starts. Sending is the normal **Send** button: `Gateway` (policy first), the "To / Model / Policy" confirmation and the cloud confirm dialog all apply unchanged; there is no second send path.
* The intent carries **no text and no bot id**; the target comes from local preferences, and the pinned bot is used only while it still exists under the same name (otherwise the chooser opens; one bot needs no chooser).
* The **Quick Settings tile** (`QuickAskTile` / `TileService`) launches the same `QUICK_ASK` intent via `startActivityAndCollapse` (API 34+ uses an immutable `PendingIntent`). It is exported with `BIND_QUICK_SETTINGS_TILE` because Android requires that so the system can bind the tile; that permission is not added as a `uses-permission`. If the device is locked the tile asks the user to unlock first. The icon is a monochrome neon-accent vector.
* No new `uses-permission`, no database change, no third-party library. The only exported components are `MainActivity` and `QuickAskTile` (the widget receiver is not exported).

**Acceptance:** tapping the widget or the tile never causes a network request by itself (source-scanned: `AskWidget` and `QuickAskTile` have no `Gateway`, `Provider.`, `java.net`, runner or DroidCommand reference); quick-ask under PC-only with no allowed destination shows the refusal (`QuickAskTest` and the existing `ChatProviderTest`); the widget renders no chat text; the tile is exported only with `BIND_QUICK_SETTINGS_TILE`.
**Never run on a device [Certain]:** pinning the widget, tapping it, the launcher shortcut, adding or tapping the Quick Settings tile, the keyboard appearing and the widget's or tile's look on a real launcher or shade are unverified.
**Needs Victorious?** No.

## 6. Bot pack store (Victorious's own packs) — BUILT (not released, never run on a device)

**Built [Certain] in the pack format + install/store PRs (not released, never run on a device).** The formal v1 specification, JSON Schema and an example pack are in `docs/PACK_FORMAT.md`, `docs/pack.schema.json`, `docs/index.schema.json` and `docs/examples/pack-example/`. Open questions for Victorious remain at the end of `docs/PACK_FORMAT.md`. More → Bot packs loads the official store (`Victorious93/victorbots-packs`, now a public MIT repo) or installs from a public GitHub repository, pinned to a commit, after a confirm screen. Additive schema v6. The sketch below is the earlier proposal; where it disagrees, the formal document and the shipped code win.

### What exists today [Certain]

* A bot is: name (≤ 80), description (≤ 240), instructions (≤ `Rules.MAX_INSTRUCTIONS`), avatar symbol (≤ 16 characters), optional avatar image file, uid, plus per-bot profile, model, policy, project, reasoning and role hint (`Migrations`, `Backup`).
* `Backup` already validates all of those fields with hard limits and has a preview, conflict handling and an idempotent restore. **[Likely]** the pack validator can reuse that code.
* **Skills** already exist (versioned instruction text that grants nothing). A pack could later include skills; this proposal keeps v1 to bots only.
* The repository `Victorious93/victorbots-packs` **exists** (public, MIT), seeded with `index.json` and the QA Auditor starter pack.

### Design inspiration only: the newest starred repo

The newest item in Victorious93's GitHub stars is **RLBot/RLBotPack** (https://github.com/RLBot/RLBotPack), starred 2026-11-17, license **MIT**. It is a pull-request-based collection of community Rocket League bots. **[Certain]** it is a different domain (game bots that run code), so nothing technical applies.

What it inspires, in idea only: a *single curated repository* people contribute to by pull request, with a short qualification checklist and human review before merge. **No code, files, text, names or branding are copied.** If that ever changes, MIT requires keeping its copyright and licence notice, and it would be credited in `NOTICE.md`. Packs here are plain data, never code, which RLBotPack's are not.

### Pack format (v1) — JSON, no executable code

One file per pack, `packs/<id>/pack.json`, UTF-8, at most 64 KB:

```json
{
  "schema": 1,
  "id": "fleet-droidcommand-coach",
  "name": "DroidCommand Coach",
  "description": "Helps phrase safe device requests.",
  "instructions": "You are ...",
  "symbol": "◎",
  "avatar": { "file": "avatar.png", "sha256": "<hex>" },
  "version": "1.0.0",
  "author": "Victorious93",
  "license": "<SPDX id chosen by Victorious>",
  "parent": { "id": "…", "version": "…", "sha256": "…" },
  "sha256": "<hex>"
}
```

* `avatar` and `parent` are optional (`null` or absent). The avatar is a PNG of at most 256 KB, decoded and size-checked; anything else is refused.
* `sha256` is the digest of the pack's canonical JSON (sorted keys, no whitespace, `sha256` field omitted). The repository's `index.json` also lists the digest of the exact file bytes. **Both** must match before anything is shown as installable. **[Certain]** this proves integrity, not authorship; authorship rests on HTTPS to the repository and on Victorious's review of every merge. Signing packs is a possible later step. **[Guessing]** it is not needed for a first-party-only store.
* A pack **cannot** set a provider, a model, a policy, tools, connectors, memory, jobs or routines. Installed bots inherit the workspace default provider and your policy. Unknown fields are rejected, not ignored.

### Install: HTTPS with a review screen

1. Fetch `index.json` and `pack.json` over HTTPS only, from a fixed allow-listed repository path pinned to a tag or commit (same host checks as `Hosts.base`; no redirects off-host; bounded size). **[Certain]** this request carries no model text, so like the VictorLinux capability probe it does not go through `Gateway`; it must still be explicit and owner-initiated.
2. Show a **review screen**: name, author, license, version, lineage, the digests, and the **full instructions text**. State plainly: "This installs text instructions only. It gives the bot no tools and no permissions. Your policy still applies."
3. Install only after you tap Install. Pack instructions become the bot's own instructions (the highest-trust text in its prompt), which is exactly why you read them in full first.
4. Needs an explicit schema migration (planned **v3**): store `pack_id`, `pack_version`, `pack_sha256` and the parent reference on `bots`; extend `Backup` to export and import them (reading v1 and v2 backups unchanged).

### In-app: Clone, Edit, Build-on, Publish back as a PR

**Built [Certain] in the clone/publish PR (not released, never run on a phone; the CI emulator smoke test opens the clone screen).** `PackLineage` + More → Bot packs → *Clone, edit or publish a bot*. Lineage lives in `bots.lineage` (schema v7). Publish opens GitHub's new-file page in the browser with the file name, and the text when short enough; no token, no network write from the app.


* **Clone** makes an independent local copy (new uid) and records where it came from.
* **Edit** changes a local bot; if it came from a pack, the edit is marked "modified" and the original digest is kept for comparison.
* **Build-on** creates a new bot whose `parent` points at the pack and version it was built on. The parent reference is kept on export and publish.
* **Publish back as a PR** exports the pack JSON and opens GitHub's web editor for `Victorious93/victorbots-packs` in the browser, so GitHub offers a fork and a pull request. **VictorBots stores no GitHub token.** **[Likely]** GitHub's web flow forks automatically for people without write access. A direct API publish with a stored token is deliberately not proposed.

**Acceptance:** validator tests (oversized, unknown fields, bad digest, bad avatar, hostile Unicode, duplicate id); migration test from a real v2 database with data preserved; install of a tampered pack is refused; no pack field can change policy or profile (negative tests); `Gateway` untouched.
**Needs Victorious?** Yes: create the repository, choose the pack licence, approve the schema.

### Proposed starter set (original, first-party) — **written** in `Victorious93/victorbots-packs` PR #1, with a CI validator

Each is a *text-only* helper. None claims it can act on a device or a PC. None targets an excluded fleet app. Only the facts verified in this review are used (DroidCommand's consent model, VictorFiles' features, VictorLinux as a PC profile, ShizukuV's description).

| Pack id | What it helps with |
|---|---|
| `fleet-droidcommand-coach` | Phrasing requests for DroidCommand AI, explaining that its Allow screen decides, never claiming something ran. |
| `fleet-victorfiles-organizer` | Planning folder clean-ups and archive tasks for VictorFiles; produces a plan you carry out. |
| `fleet-victorlinux-admin` | Explaining steps for a VictorLinux PC; commands are for you to read and run, never claimed as executed. |
| `fleet-shizukuv-explainer` | Explaining what ADB-level access through ShizukuV can and cannot do, and the risks. |
| `fleet-release-notes` | Drafting release notes and checklists from a diff or commit list you paste. |
| `fleet-readme-polisher` | Applying the fleet README standard to a README you paste. |
| `fleet-android-crash-triage` | Reading a pasted crash log and listing hypotheses versus evidence. |
| `fleet-pack-author` | Helping write a new pack in this format. |

**[Guessing]** the instruction texts themselves do not exist yet; they would be written new, reviewed by Victorious, and kept under whatever licence Victorious picks.

## 7. Fleet apps: per-bot folders and safe intents — BUILT in the per-bot folders PR (not released, never run on a device)

**Built [Certain]:** `BotFolders` (pure rules, `BotFoldersTest`) and `BotFolderAccess` (SAF): More → Bot folders, *Save to the bot folder* for messages and job artifacts, conversation export to the bot folder, and a text *Share to…* through the standard chooser. No schema change: the tree URI lives in app preferences, so backups cannot include it. Artifact files (not APKs) can now be shared through `ArtifactFileProvider`, a non-exported, read-only provider with a one-time read grant per share (`ArtifactFilesTest`). The text below is the original plan.


**Already in the app [Certain]:** attachments come from `ACTION_OPEN_DOCUMENT` with size and type limits; saving an artifact uses `ACTION_CREATE_DOCUMENT`; backups export through the document picker. There is no folder tree access and no per-bot folder today.

**Verified about VictorFiles (Victorious93/VictorFiles, application id `ai.victorious.filemanager`):**

* **[Certain]** It is a standalone file manager; its README describes browsing, archives, editors, and root/Shizuku tools.
* **[Certain]** Its manifest exports an `ACTION_SEND`/`SEND_MULTIPLE` (`*/*`) receiver and `VIEW` filters for some media types, and a `FileProvider`.
* **[Certain]** Its "fleet bridge" (external control) is **off by default and accepts only DroidCommand AI's packages**. VictorBots cannot use it directly and this roadmap does not ask it to.
* **[Certain]** DroidCommand's inbound catalogue lists File-Manager as a `CODE_ASSIST` entry (`ai.victorious.filemanager`).

**Plan:**

1. **Per-bot folders.** You pick one folder once with `ACTION_OPEN_DOCUMENT_TREE` (for example `Documents/VictorBots`); VictorBots keeps the persisted URI grant and creates one subfolder per bot (`<bot-name>-<short-uid>`). Bot-produced files and chat exports are written only there. Reading a file *into* a chat still goes through the existing attachment picker and limits, so the bot never gets silent read access.
2. **[Likely]** VictorFiles can browse that folder like any other storage on the phone, once VictorFiles itself has storage access. That is unverified; no VictorFiles change is required or proposed.
3. **Other fleet intents:** a "Share to…" action using the standard `ACTION_SEND` chooser, so VictorFiles can appear as a target (**[Likely]** it will, given its manifest). No other fleet app's intents were verified, so none are proposed. Other apps are added to this list only after their manifests and docs are read.
4. **[Certain]** the minimum is Android 9 (API 28), where tree access works through the Storage Access Framework; no `MANAGE_EXTERNAL_STORAGE`, no broad storage permission.

**Acceptance:** with no folder chosen nothing is written; revoking the grant in Android settings is detected and the UI says so; a bot name with path separators cannot escape its folder (tests on the name-to-folder function); backup export never includes the tree URI.
**Needs Victorious?** No.

## 8. Per-bot chat models — part a built, part b BUILT against droidcommand-AI PR #397 (merged; not device-tested)

### (a) Each bot picks its own provider, with a workspace default — largely built

**[Certain]** Already in the app: profiles of three kinds (cloud HTTPS, PC HTTPS including the optional VictorLinux preset, and DroidCommand), a workspace default profile, and per-bot profile **and** model (`bots.profile`, `bots.model`, "Edit bot (provider, model, policy)"). The bots list shows the effective provider and model (see the first screenshot in the README). Policy can only get stricter per bot.

**BUILT in the per-chat provider PR (not released, never run on a device):** `ChatProvider` and the chat header's **⇄** picker. It needed one additive column after all (`chats.profile`, schema v5) so the choice persists per chat. Policy tests are unchanged and `ChatProviderTest` checks that the switch never edits the bot.

### (b) DroidCommand bots choose a specific model — BUILT in VictorBots against droidcommand-AI PR #397 (merged, not device-tested)

**BUILT [Certain] (not released; JVM-tested and emulator-smoke-tested only; never run against a real DroidCommand).** Built against PR #397's real code and `docs/ENTRY_POINTS.md` (`models` list with `{id,label,provider}` and optional `default_id`; optional `model` on assist; `unknown_model`; `model_selection_disabled_by_policy`; optional `model_used`, omitted under a routed policy). The final contract differs from the proposal below (the list uses `provider`, not `where`; `default_id`, not `default`). In VictorBots: bot editor → **DroidCommand model** picker, filled by an owner-initiated **Load models from DroidCommand** (one DroidCommand request at a time; it needs DroidCommand's Allow tap; nothing from any chat is sent). The list is cached with its load time and the default choice is **DroidCommand default** (no `model` sent). `model` is sent only when the bot has one. The chat header names the model only from `model_used` (label from the cache, else the raw id); with none it says **DroidCommand chose the model**, and a choice that was never confirmed reads "Model requested". `unknown_model` and the policy refusal show a clear message, offer *reload* or *clear the choice*, and never retry or switch models. Older DroidCommand (cancelled, ignored task, no models) means the default path unchanged. Per-bot id stored in `bots.dca_model` (additive schema **v8**) and exported as an id only. Code: `DcaModels` (pure Java codec), `DcaBridge`, `MainActivity`; tests: `DcaModelsTest`, `MigrationTest`. #397 was merged on 3 December 2026 (`8c95b22`). An older installed DroidCommand [Likely] answers the list request with a cancel or ignores it, and everything falls back. **Not done:** nothing is verified against a device or a paired reply, and the picker is shown (with only the default) on older DroidCommand rather than hidden, so the owner can always try loading.

The sections below are the original analysis and proposal, kept for history.

### (b, original) DroidCommand bots choose a specific model — was NOT possible before PR #397

**Finding [Certain]** (read from `core-security/.../InboundEntryPoints.kt` and `CompanionAssistActivity.kt` in droidcommand-AI `main`, plus `DcaBridge.java` here):

* A `COMPANION_ASSIST` v1 **request** can carry only `v`, `task` (`assist` or `pair`), `capability`, `prompt` (≤ 60,000 characters), `context`, `instruction`, `destructive`, and the pairing proof. There is **no model field**.
* The **reply** carries only `v`, `ok` and either `text` or `error`. It cannot list models and does not say which model answered.
* DroidCommand picks the model itself: its own policy router if one is set, otherwise the provider or local model **its chat screen last used**. The caller has no say.
* **[Certain]** DroidCommand parses with `ignoreUnknownKeys = true`, so a `model` key sent today would be **silently ignored**. VictorBots must not add one and imply it was honoured. Today VictorBots correctly shows "model not set (default)" for DroidCommand bots.
* `COMPANION_EXEC`'s `discover` returns executable capabilities, not models.

**Minimal hub-side contract droidcommand-AI would need (proposal, additive, v1 stays valid) — PLANNED, in the droidcommand-AI repo:**

1. New task `models`: request `{ "v": 1, "task": "models" }`. Same caller verification as `assist`. Reply `{ "v": 1, "ok": true, "default": "<id>", "models": [ { "id": "<opaque id>", "label": "<display name>", "where": "device" | "cloud" } ] }`. No keys, no endpoints, no provider secrets. Whether this needs an Allow tap is DroidCommand's call; **[Likely]** a read of names only could be tap-free, but it does reveal which providers you use, so asking is the safer default.
2. `assist` gets an optional `model` string (≤ 160). DroidCommand must show the chosen model on its consent screen. The reply gains `model_used` (what actually answered) so VictorBots can display it truthfully. An unknown id returns `ok: false, error: "unknown_model"`; DroidCommand never silently substitutes a *different cloud destination*.
3. **Fallback in VictorBots:** if the bot has no model, or `models` is unsupported (an older DroidCommand answers with a cancel or ignores the task), or the reply lacks `model_used`, VictorBots omits `model`, uses DroidCommand's default, and says "DroidCommand chose the model."

That change belongs in `Victorious93/droidcommand-AI`, must follow its instructions and security docs, and must keep the four excluded apps excluded. VictorBots makes no change until it exists and is tested there.

**Acceptance (VictorBots side):** old DroidCommand (no `models` support) → picker hidden, chat unchanged; new DroidCommand → picker lists returned models, the chosen id is sent, `model_used` is shown, mismatch is displayed not hidden; the signer pin check still runs first.
**Needs Victorious?** Yes (approve the contract; see the questions).

## 9. Capability tiers (non-root, Shizuku, root) — display, ActionGate and audit BUILT; privileged proposals PLANNED

### Who owns what [Certain]

* droidcommand-AI **already has** Shizuku and root support: a Shizuku host and privileged shell, a `ShizukuToolboxBackend` (shell user) and a `RootToolboxBackend` (`su -c`), a `ShellTool` and `RootTool` behind its `SecureToolExecutor` with approval and an `AuditLog`. Root is detected only by looking for an `su` binary; nothing calls `su` until you confirm a command.
* VictorBots has **none** of that, and `AGENTS.md` says not to add accessibility/root/shell code here. The README also says "No third-party runtime libraries".
* **ShizukuV** (https://github.com/Victorious93/ShizukuV, application id `com.victorious.shizukuv`) is a fork of RikkaApps/Shizuku. **[Certain]** per its README: the Shizuku manager code is **Apache-2.0** and the vendored Shizuku-API is **MIT**. Note that the API is MIT, not Apache-2.0: ShizukuV's own `api/UPSTREAM.md` and the upstream RikkaApps/Shizuku-API repository both say MIT. Both licences would need crediting (in `NOTICE.md`) if any of this were ever used here.

### Recommendation

**VictorBots does not execute anything privileged. DroidCommand does.** VictorBots shows the tiers, proposes actions, and routes them through the existing `COMPANION_EXEC` IPC. This keeps `AGENTS.md`, the "no third-party libraries" claim and the one-place-for-execution design intact. Direct use of the Shizuku API inside VictorBots is possible but is a policy change for Victorious (question 1).

### The tiers

| Tier | State | Default | How it is detected |
|---|---|---|---|
| 0 Non-root | Required, always on | Yes | n/a |
| 1 Shizuku / ShizukuV | Optional, ADB-level | Off | **[Built in droidcommand-AI #534]** DroidCommand's `discover` reports whether Shizuku is usable by DroidCommand; if absent or unknown, VictorBots shows "not available" and nothing else changes |
| 2 Root | Optional, `su` | Off | Same; **[Planned]** DroidCommand reports "su present / absent". Nothing is requested until you grant it, per action |

All tiers are opt-in, detected at runtime and degrade gracefully: if a tier disappears (Shizuku stops, root revoked), actions that need it show "unavailable" and stay un-run; the app and all lower tiers keep working. **[Certain]** `COMPANION_EXEC` v1 today reports no tier information, so the detection above needs a small additive field in droidcommand-AI.

### Built in VictorBots (step 12) and what still needs droidcommand-AI

**[Certain]** Built, not released, never run on a device: the tier model (`Tiers`), More → Capability tiers, `ActionGate` with `DcaExecSender` as its only transport, owner tier switches in `Policy` (off by default), and a local `AuditLog` (settings store, no schema change). `ActionGateTest` source-scans that nothing else reaches the sender.

**Built in droidcommand-AI PR #534 (merged 22 December 2026, CI and emulator only, never run on a phone; additive, protocol v1 unchanged):** the `discover` reply may add an optional object `"tiers":{"shizuku":"available|unavailable","root":"available|unavailable"}` (booleans or `{"available":true}` are also read). VictorBots treats a missing object as "unavailable", a missing or unrecognised value as "unknown", and a report older than 24 h as "unknown". A report never enables anything by itself: `ActionGate` sends a privileged action only when the owner's tier switch is on, the report is fresh and says `available`, and the action is one of the named read-only diagnostics listed under item 13 below. droidcommand-AI reports Shizuku as `available` only when its own Shizuku permission is granted, and root as `unavailable` in every current build (its root tool is a null executor), so VictorBots will show root as unavailable even on a rooted phone. `TiersTest` pins that exact reply.

### Proposed features per tier (first Shizuku diagnostic BUILT, the rest PLANNED)

**Tier 0, non-root:** everything in this roadmap that needs no privileges (items 1–8); DroidCommand's own non-privileged read-only capabilities (starting with `device.apps.list`).

**Tier 1, Shizuku or ShizukuV (DroidCommand executes):**

* Read-only diagnostics for the APK-crash-diagnosis skill, one named capability at a time. **Built:** `shizuku.device.state` (droidcommand-AI PR #540; no arguments) `shizuku.package.info` and `shizuku.crash.lines` (one argument each, `package`, checked against the same package-name rule DroidCommand uses). VictorBots sends them only with the Shizuku switch on and a fresh `available` report. APK install and permission grant/revoke are built too (below).
* Install an APK **you** selected whose SHA-256 matches. **Built:** `shizuku.apk.install` with `package` and `sha256` only (droidcommand-AI #543). VictorBots never sends a file or path; DroidCommand asks you to pick the APK and turns Allow on only when the file's SHA-256 and package match, then its own approval runs.
* Grant or revoke one runtime permission for a named app. **Built:** `shizuku.permission.grant` and `shizuku.permission.revoke` with `package` and `permission` only (droidcommand-AI #553). Only Android's runtime permissions are sent; development permissions such as `WRITE_SECURE_SETTINGS` are refused by VictorBots and again by DroidCommand.
* Grant or revoke a runtime permission for a named package.
* Each is a **named capability with an argument allow-list** in DroidCommand's catalogue. The model never supplies a raw command line.

**VictorLaunch Island (DroidCommand sends, VictorLaunch acts; Victorious's pick on 24 Dec 2026):** apps inside VictorLaunch's Island work profile only, through VictorLaunch's profile-owner powers, so no Shizuku or root is needed. **Built:** `island.apps.list`, `island.app.set` (freeze, unfreeze, hide, unhide) and `island.app.permission` (granted, denied, default) under their own optional tier, off by default, with exact argument checks in `IslandExec`. DroidCommand asks for Allow, then VictorLaunch asks again with the exact change. [Likely, not checked on a phone] Android 12 and later may ignore a grant of a sensor permission in a work profile.

**Tier 2, root (DroidCommand executes):** the same named capabilities plus things Shizuku cannot do, only after an explicit grant and per-action approval. No arbitrary `su -c` from model text. **[Guessing]** a short initial list; Victorious should pick it.

### Per-action OK, audit and the policy gateway

1. A bot may only **propose** (`PROPOSED` job). Only you can approve, as today.
2. **OK screen 1, in VictorBots:** exact operation, capability id, every argument, target package/path, tier required, "this can change your phone", and an expiry. Nothing is sent until you confirm.
3. **OK screen 2, in DroidCommand:** its existing Allow screen. Two independent approvals for every privileged action; no standing grants; nothing scheduled or automatic.
4. **Audit:** VictorBots writes an entry (capability, args hash, tier, decision, receipt outcome) to a local, bounded, redacted audit log. DroidCommand writes its own `AuditLog` entry. A receipt other than `executed` is never shown as success.
5. **"Through the policy gateway":** `Gateway` handles model text, so privileged actions would pass through a new sibling choke point, `ActionGate`, driven by the same owner settings in `Policy` (tier switches, per-action allow). **[Likely]** that is what is intended. A source-scan test, like `GatewayTest`, would fail if anything other than `ActionGate` calls the `COMPANION_EXEC` sender. **[Guessing]** Victorious may want a different shape; this is open for review.

### What DroidCommand owns versus VictorBots

| Concern | DroidCommand | VictorBots |
|---|---|---|
| Running any privileged command | Yes | **Never** |
| Detecting Shizuku/root | Yes (reports it) | Displays what is reported |
| Capability catalogue and argument allow-lists | Yes | Reads `discover`; adds none |
| Allow screen and its audit log | Yes | No |
| Proposal, first OK screen, local audit entry, job record | No | Yes |
| Treating a reply as proof | No | Never; only an `executed` receipt completes a job |

**Acceptance:** `ActionGate` source-scan test; with Shizuku and root both absent every privileged proposal shows "unavailable" and sends nothing; a tier switch off by default; a receipt `denied`/`expired` never reads as success; the pin check runs before every send.
**Needs Victorious?** Yes, first and foremost for question 1.

## 10. Recommended PR order (small, shippable, each with an acceptance test)

Each is its own PR. Items marked **[Victorious]** need his decision before work starts.

| # | PR | Acceptance test | Victorious? |
|---|---|---|---|
| 1 | Chat polish (PR #9) and follow-ups (team Markdown, mixed closers, link long-press) — **built (not released)** | Parser tests; `GatewayTest` green; retry creates exactly one request | No |
| 2 | Per-chat provider switch and inheritance wording (item 8a) | Policy tests unchanged; switch never edits the bot | No |
| 3 | Pack format, validator, additive schema v6 — **built (not released)** (`docs/PACK_FORMAT.md`); Clone/Edit/Build-on and publish-as-PR **built (not released)** with additive schema v7 (`bots.lineage`) | Validator tests; v5→v6 migration with data kept; no pack field can change policy | Open questions in `docs/PACK_FORMAT.md` |
| 4 | Create `Victorious93/victorbots-packs` — **repo created (public, MIT)** with the QA Auditor example pack; CI validator and further starter packs still later | Packs contain no executable content; official index is fetched over HTTPS | Repo created |
| 5 | Pack install over HTTPS with the review screen and official store UI — **built (not released)**; publish-as-PR browser hand-off still later | Tampered pack refused; nothing installs without the Install tap; no token stored | No |
| 6 | (droidcommand-AI) COMPANION_ASSIST `models` task and optional `model` / `model_used` — **PR #397 merged 3 December 2026, not device-tested** | That repo's JVM tests incl. old-client compatibility; excluded apps still refused | **[Victorious]** contract |
| 7 | VictorBots DroidCommand model picker with default fallback — **built (not released) against PR #397, not device-tested** (additive schema v8, `bots.dca_model`) | Old DroidCommand → "DroidCommand chose the model", nothing breaks; `model_used` shown; `DcaModelsTest` | No |
| 8 | Per-bot SAF folders, folder-safe names, "Share to…" — **built (not released)** | Name-escape tests; revoked grant detected; backup excludes URIs | No |
| 9 | Widget, quick-ask and Quick Settings tile — **built (not released)** | Widget/tile never send; quick-ask obeys policy and confirmation | No |
| 10 | Voice: system dictation and read-aloud, off by default — **built (not released)** | No speech API touched while off (`VoiceTest` source scans) | Disclosure accepted |
| 11 | Routine templates and completion notifications — **built (not released)** | `RoutineAttachTest` green; templates start switched off | No |
| 12 | Tier display and `ActionGate` with no privileged execution — **VictorBots side built (not released)**; (droidcommand-AI) `discover` reports tiers — **built in droidcommand-AI PR #534 (merged 22 Dec 2026; not device-tested)** | Source-scan test; absent tiers → "unavailable", nothing sent | Decided: question 1 = A |
| 13 | (droidcommand-AI) first privileged named capabilities; VictorBots proposal flow with two OK screens and audit entries — **first slice built (not released, never run on a phone):** `shizuku.device.state`, `shizuku.package.info`, `shizuku.crash.lines`, `shizuku.apk.install` and runtime permission grant/revoke only (droidcommand-AI, VictorBots `ActionGate.SHIZUKU_READ_ONLY`); every other Shizuku or root action is still refused | Receipt mapping; denied/expired never success; audit entries written; args refused | Decided 22 Dec 2026: read-only diagnostics first, then APK install, then permission grant/revoke |

Items 6, 12 (DroidCommand part) and 13 are changes to **droidcommand-AI**, which has its own repository, instructions and security docs; VictorBots' side waits for them.

## 11. Top 3 open questions for Victorious

1. **Who runs privileged actions (Shizuku/ShizukuV/root)?** **DECIDED by Victorious on Dec 2, 2026: option A, DroidCommand only.** VictorBots has no Shizuku or root code and adds no library; it proposes, shows the tiers and keeps the audit trail. Built in VictorBots (step 12): the tier screen, `ActionGate` and the audit log. Options as offered: (A, recommended) DroidCommand only; VictorBots proposes, displays tiers and keeps the audit trail, with no Shizuku or `su` code in VictorBots. (B) VictorBots integrates the Shizuku API itself (needs `AGENTS.md` and the "no third-party libraries" claim changed, adds an MIT dependency to credit). (C) No privileged tiers for now.
2. **How should DroidCommand bots pick a model?** (A, recommended) Add the additive `models` task and optional `model` / `model_used` to `COMPANION_ASSIST` in droidcommand-AI, with VictorBots falling back to DroidCommand's default. (B) Leave it as is; VictorBots only says "DroidCommand chooses the model". (C) Carry model choice through `COMPANION_EXEC` instead.
3. **Where do bot packs live, and under what licence?** (A, recommended) A new public `Victorious93/victorbots-packs` repo, pinned-tag HTTPS install, pull-request publishing through the browser, and an MIT licence for the packs (your call on the licence). (B) Bundle the starter packs inside the APK only, no network install yet. (C) Defer packs and do chat polish, folders and widget first.

## Show job destination and usage (built)

**Built** as route previews in the chat send dialog and on unfinished jobs, the **Job destination and usage preview (read-only)** card under More → Usage & requests, and receipts in the chat footer, on that card and on finished jobs. No schema change. *Unit-tested only; not run on a device or against a live provider.*

[Design reference: Clever AI Hub makes usage visible](https://cleverai.app/faqs). Extend the existing [daily per-bot cloud-token readout](https://github.com/Victorious93/VictorBots/pull/112), not a coin wallet or a new billing system.

- Before a job starts, show the selected destination: on this phone, named PC, or named cloud provider. Identify known paid cloud usage and show remaining daily budget where available; label a missing route, price or metering result as unknown. Don't equate self-hosted with zero cost or make any cloud request from the preview.
- After the run, show the actual destination and provider-reported tokens (and actual charges only when reported). Keep unknown usage distinct from zero. Separate starting a job from allowing paid cloud use; keep existing routing, approvals, limits and in-flight reservations unchanged. No automatic paid fallback, credits or purchases.
- Acceptance: with synthetic providers, verify the preview doesn't dispatch, local and cloud receipts stay distinct, absent usage is unknown, and a blocked or changed route can't turn into an unapproved paid request.

## PC session status per bot (built)

**Built** as More → Usage & requests → *PC session status by bot (read-only)*. The status comes from this phone's saved PC job records for the selected bot. Model is always *unknown* because those records store no model.

Extend **Usage & requests** with a read-only status card from the existing VictorLinux session record for the selected bot. Show the reported host, model, job state and update time. Missing data is unknown; an offline snapshot is stale. Preserve the existing [planned-versus-actual route guard](https://github.com/Victorious93/VictorBots/pull/140). Opening status never sends a prompt or message, changes provider, or starts or retries a job.

Acceptance: synthetic sessions prove that revoked or switched bot associations clear old status, one bot cannot see another bot's record, and opening the card dispatches nothing. VictorLinux owns sessions and VictorSMS owns review and sending.

## Resource-aware job scheduling (built)

**Built [Certain]** (JVM-tested, Python-tested and SDK-built only; never run on a physical device). `ResourceScheduler` + `JobMonitor.submitScheduled` + `JobsScreen` scheduling card + optional read-only `pc-runner` `/capabilities` `resources` snapshot. No DB schema change (stays v13). Code: `ResourceScheduler`, `JobMonitor`, `JobsScreen`, `pc-runner/victorbots_runner.py`; tests: `ResourceSchedulerTest`, `pc-runner/test_runner.py`.

Original plan:

Before dispatch, compare a job's declared model and memory needs with a paired device's recent capacity, thermal status, battery and charging state. Show why a job is waiting and when it will be reconsidered. Respect deadlines, owner-selected devices and existing approvals. Missing or stale measurements cannot authorize a new destination.

Test low battery, cooling down, expired approval, cancellation and disconnect after dispatch. Recheck eligibility before starting. Keep an unknown outcome pending reconciliation so a second phone cannot repeat the work. Scheduling never grants shell access or permission to send a message.

## Markdown / redacted chat export (built)

**Built [Certain]** (JVM-tested and SDK-built only; never run on a device). A conversation, direct or team, can be exported as readable Markdown that hides recognised secrets by default: chat ⋮ → *Export as Markdown (redacted)…* with *Copy Markdown*, *Share Markdown as text*, or *Save .md to the bot folder* (bot chats only). This replaces the earlier unredacted *Export this conversation to the bot folder* and *Share this conversation…*. The header records redaction status; messages are grouped by role with timestamps and stored route/model receipts. Outside-content chats (#143) confirm every copy, share or save with Deny as the default. Text only, no schema change (v13). Code: `ChatExport`; tests: `ChatExportTest`.


## Compare mode (built)

**Built** (`CompareMode`, `CompareScreen`, `CompareModeTest`; no schema change, stays v13). Send one prompt to 2–3 selected bots via **More → Compare bots** or a chat's ⋮ → **Compare with another bot…**, with per-bot PC/Cloud/DroidCommand receipts, `Gateway` policy, per-reply `CloudBudget` enforcement, `OutsideContent` taint propagation, serialized one-at-a-time DroidCommand requests, **Continue in chat** into a fresh conversation, and redacted Markdown export (text-only share). *Unit-tested only; not run on a device or against a live provider.*
## DroidCommand action results for teams (2026-12-24, planned)

Extend the phone action plan in section 4 after DroidCommand defines its result format. [OpenUltron review](https://github.com/codeWithNitish01/OpenUltron/tree/81de965a08a1bfbfb7838745d6d1d7ab04ad233a) informed this follow-up.

- [ ] P1. Bind a delegated step to one bot, paired device, run and owner approval. Show which agent is waiting. Stop cancels queued turns and requests cancellation of active work. Keep the status pending until acknowledged. *Progress (2026-12-29): a team proposal now keeps its proposing bot (it was saved with no bot), and the team chat lists "Waiting: …" for each sent job not yet final, with the bot's name (`TeamJobs`, `TeamJobsTest`). Progress (2026-12-29, Victorious: "You decide"): Stop now offers to stop the chat's sent jobs after a confirm: PC runner jobs get the runner's cancel request and show Cancelled only when it reports so, a DroidCommand job awaiting browser approval is cancelled locally, and a running DroidCommand job or an unanswered send is named and left running (DroidCommand has no cancel request once it runs). `TeamJobs.stopPlan`, `TeamStopPlanTest`. Progress (2026-12-30): `TeamStopPlanPendingTest` (14 checks, test only) pins that a Stop request stays pending until the runner reports `cancelled`, that an unknown-outcome job is never cancelled, and that planning is repeatable and changes nothing. Progress (2026-12-30): `TeamJobs.binding` words the bot, paired device and run id (pure Java, `TeamJobsTest`). Progress (2026-12-30): the team chat now shows that binding line under each "Waiting:" job (`TeamScreen`; source-wiring check in `TeamJobsTest`). Progress (2026-12-30): `TeamJobs.approval` words where the owner's approval stands (not given, accepted but not run, you sent it, or waiting in DroidCommand's browser approval) from the job state, and the team chat shows it after the binding line (`TeamJobsTest`, 30 checks). Progress (2026-12-30): `RunnerLateResultAfterCancelTest` (test only, 16 checks) pins that a late completed, failed, running or queued runner report after a job is cancelled or completed cannot move it or change its result, error or finish time. Progress (2026-12-30): `TeamJobsNoPayloadTest` (64 checks, test only) pins that none of those words, nor the Stop summary, show a job's arguments, result, error text, tool name or ids. Progress (2026-12-30): `TeamJobsStateMatrixTest` (365 checks, test only) walks every job state for both backends and each state source and pins that only a backend-reported completion reads "Confirmed", a local or unanswered job never reads as done, and no team word says "verified" or "success". Still open: a screenshot check; approval is derived from state, not stored; not on a device.*
- [x] P1. Display a minimal result with action type and status. Distinguish attempted, executed, verified, unverified, failed and cancelled. A model summary cannot prove success. Ignore stale or duplicate replies. Never repeat a send or device action to recover a missing receipt. *Built 2026-12-29 (not on a device): each team reply lists its jobs with state and evidence; only a backend report confirms a result, a sent job with no answer reads "not confirmed", an unknown outcome says it was not repeated, and a local dismissal reads "Cancelled here" (`TeamJobs`, `TeamJobsTest`). Stale and duplicate receipts were already ignored (`DcaExecReplayTest`).*
- [ ] P2. Use VictorRoute recommendations only within Gateway policy. Preserve explicit model selection and keep background turns off cloud. Keep raw screens and messages out of training data.

Check denial, disconnect after dispatch, late success after cancellation, duplicate results and an unavailable pinned model with fake peers. *Progress (2026-12-25): late, duplicate and conflicting receipts and disconnect-after-dispatch are pinned by `DcaExecReplayTest` (test only); receipts that are not `ok`/`known`, and success-sounding outcome words (`success`, `verified`, `attempted`, ...), are pinned as never moving a job by `DcaExecOutcomeGuardTest` (test only). `JobResendGuardTest` (test only) pins that a job in any state after dispatch cannot be sent again, reopened as a draft by a late "not sent" report, or cancelled locally. The delegated-step binding, Stop-cancels-queued-turns, the verified/unverified display and the unavailable-pinned-model fake peer are not built. Progress (2026-12-27): the pinned-model-unavailable case is pinned by `PinnedModelUnavailableTest` (test only): a fake peer answers "unknown model", and for chat, routine and team purposes the Gateway makes one request for exactly the pinned model, fails as MODEL_UNAVAILABLE, tries no other model or profile, leaves the bot's pin unchanged and records a content-free ledger row.* Require one dispatch at most per approval, no direct device control here and no cloud traffic from background turns.

## Victorious Continuity

Planned under the [shared fleet roadmap](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md#victorious-continuity). Phase numbers follow the fleet plan.

- [ ] **Phase 5.** Preview the selected turns, task state and model needs before handing a conversation to one approved worker. Exclude provider keys, unrelated memory and tool grants. Keep model requests behind Gateway and execution behind ActionGate and DroidCommand. VictorRoute may recommend a model, subject to user choice and destination policy.
- [ ] Test a synthetic conversation with a missing model, expired grant and dropped receipt. Preserve the source chat, prevent duplicate work and show success only for a confirmed execution receipt. *Progress (2026-12-26): the receipt side is pinned by `ContinuityHandoffReceiptTest` (test only): a refused, expired or dropped step never completes, nothing is duplicated, the source chat and message are untouched. *Progress (2026-12-28): `HandoffPreview` and `HandoffPreviewTest` add the preview logic (selected turns, task state, model need; a missing model, worker or selection blocks it; keys, memory and tool grants cannot enter it). Unit-tested only; no screen shows it yet and no real unavailable-pinned-model fake peer exists. Progress (2026-12-29): `HandoffPreview` also blocks on an expired or revoked worker grant (`HandoffPreviewTest`, 26 checks); with `ContinuityHandoffReceiptTest` the missing-model, expired-grant and dropped-receipt cases are each pinned in tests. Still no screen and not on a device. Progress (2026-12-29): the dropped-receipt case now also has logic: `HandoffPreview.of(..., earlierSendUnconfirmed)` blocks a second hand-off while an earlier send has no confirmed receipt, so the work is not repeated and the first one is not marked done or failed (`HandoffPreviewTest`, 33 checks). Still no screen and not on a device.*

## Capability browser (built)

**Built** (`CapabilityBrowser`, `CapabilityBrowserScreen`, `CapabilityBrowserTest`; no schema change, stays v13). **More → Capability browser** (also linked from More → Capability tiers) is a read-only, searchable and filterable inventory of DroidCommand companion capabilities (wired ops and capabilities reported by `discover`, grouped by app), global tier switches, per-bot effective access (global tier AND bot app switch AND bot task switch, via `ActionGate.preview`), and the paired PC runner, provider profiles and MCP servers, distinguishing configured, discovered / tested and not yet verified. It never enables a tier or bot switch and never sends a request. *Unit-tested only; not run on a device or against live DroidCommand, a PC runner or an MCP server.*

## TalkBack accessibility and tablet / wide-screen layout (built)

**Built** (`LayoutMetrics`, `Ui`, `MainActivity`, `CompareScreen`, `CapabilityBrowserScreen`, `JobsScreen`, `MoreScreens`, `TeamScreen`; `LayoutMetricsTest`, `A11yTest`; no schema change, stays v13). Width classes Compact / Medium / Expanded, centred readable columns on wide screens, two-pane list + chat on Expanded widths, side-by-side compare cards, accessibility headings, polite live regions, 48 dp touch targets and combined row summaries. *Unit-tested and SDK-compiled only; not run on a physical phone or tablet and not reviewed with TalkBack.*

## F-Droid readiness and Gradle-first build polish (built)

**Built** (preparation only; `fastlane/metadata/android/en-US/`, `fdroid/com.victorious.bots.yml`, `docs/FDROID.md`, `gradle.properties`, `app/build.gradle`; `FdroidReadinessTest`; no schema change, stays v13). Fastlane-style store metadata (title, short and full description, changelog for `versionCode` 2), a template F-Droid build recipe that is not an fdroiddata entry, and Gradle polish: `dependenciesInfo` disabled for APKs and bundles, release builds no longer signed with the public development debug key, and shared `gradle.properties` (UTF-8, no build cache). *Not submitted to F-Droid and not listed there.* A signed release tag, a decision on submission, store graphics and a physical-device test are still open. See [docs/FDROID.md](FDROID.md).

## Per-bot account / profile scoping (built)

**Built** (`BotAppAccess`, `ActionGate`, `JobsScreen`, `MoreScreens`, `CapabilityBrowser`; `BotAppAccessTest`, `CapabilityBrowserTest`; no schema change, stays v13). One VictorBots per phone stays the model. On one phone, a bot can be limited to specific accounts, profiles or SIM slots of one app: **Allowed accounts…** in the bot's **App & task access**. An empty list changes nothing; a non-empty list allows a request only when it names a listed id (`account_id`, `profile_id`, `account`, `profile`, `sim_slot`), otherwise it is blocked, including on a `confirmId` retry. *Unit-tested only; not run on a phone and not tested against live VictorSMS, which does not yet expose account-aware ops through DroidCommand.*

## First phone-run verification checklist (built; device run still pending)

**Built** (documentation and a JVM doc test only; `docs/FIRST_PHONE_RUN.md`, `FirstPhoneRunDocTest`; no schema change, stays v13). An ordered checklist you can follow on a real Android 9+ phone, and optionally a tablet, with the 0.2.0 debug APK. Each step has an action, an expected result, and a pass / fail / notes slot, and the page ends with how to report results without secrets. *The checklist is written. It has not been run on a physical phone or tablet.*

## Self-check screen (built; device run still pending)

**Built** (`SelfCheck`, `SelfCheckScreen`, **More → Self-check**; `SelfCheckTest`; no schema change, stays v13). A read-only in-app status screen. Each row has a label, a status (OK / Warning / Not set up / Failed) and one plain sentence. **Copy report** copies a redacted plain-text report to the clipboard. *Unit-tested only; not run on a physical phone.*

## Mobile AI · per-bot evaluation

Planned · 26 December 2026 · [Fleet comparison protocol](https://github.com/Victorious93/fleet-manifest/blob/main/docs/specs/MOBILE_AI.md)

- [ ] Import only reviewed persona fields from a versioned character card. Show example text before saving. Reject provider keys, permissions, active routines and executable extensions. Start in Approval mode. *Progress (2026-12-27): the import itself is built (see Character card import in `docs/FEATURES.md`); `CardBoundaryTest` (13 checks, JVM) pins the boundary: keys, tokens, permissions, routines, tools, scripts, mode and provider fields placed anywhere in a hostile card never reach the draft or review, the card and draft types hold text only, `CardScreen.create` touches no policy, provider, routine, grant or comms code, `saveBot` writes persona columns only, and a bot with no communications row defaults to Approval. Not on a device.*
- [ ] Run a two-bot isolation test with distinct fictional facts and model pins. Confirm that switching bots, restoring a backup and rolling back a persona do not reveal the other bot’s facts. *Progress (2026-12-27): `BotIsolationTest` (19 checks, JVM): two fictional bots with distinct instructions, facts and model pins; each bot's built prompt holds only its own, a persona rollback on one bot leaves the other's versions unchanged, and a backup restored into a fresh database keeps every fact with its own bot. Not on a device; the pins are checked as stored, not through a live provider. Progress (2026-12-30): `BotIsolationScopesTest` (20 checks, JVM, test only) adds the memory scopes: with project sharing off (the default) no project memory reaches a prompt; with it on, two bots in different projects see only their own bot and project memory, a third bot in the same project shares the project memory but not the first bot's own, and suggested and dismissed memories never reach a retrieval, review list or built prompt. Not on a device. Progress (2026-12-30): `BotIsolationChatsTest` (9 checks, JVM, test only) adds chat history: a bot's chat history, replies and attached file text never reach another bot's prompt or another chat of the same bot, and pending or failed messages are not replayed. Not on a device.*
- [ ] Compare task success, latency and memory independently. Pass a VictorRoute suggestion through Gateway and simulate an unavailable pinned model. Keep background cloud fallback disabled and never retry uncertain sends. *Progress (2026-12-29): Compare mode now keeps the result (answered, failed, blocked, cancelled), the reply time and the number of approved memory items that went into each bot's request as separate facts, shown side by side in the receipt with no score or ranking (`CompareMode.SlotResult.memoryItems`, `CompareMetricsTest`, 21 checks). A failed, blocked or cancelled slot has no time or memory count. Not done: whether the answer solved the task is still the owner's call and is not recorded; DroidCommand slots do not report a memory count; the VictorRoute suggestion and unavailable-pinned-model parts are covered by `PinnedModelUnavailableTest`, and VictorBots has no VictorRoute consumer yet. Not on a device.*


## 50-product competitive review · 28 December 2026

Approved direction: build native Victorious features independently, not competitor forks. In addition to the existing [mobile AI comparison protocol](https://github.com/Victorious93/fleet-manifest/blob/main/docs/specs/MOBILE_AI.md), use the following grouped priorities rather than 50 separate implementations. Do not remove existing milestones.

- **P0 — Core Fleet acceptance.** Complete the synthetic VictorBots → DroidCommand → VictorSMS draft-and-decline receipt and revocation, plus real paired-worker read-only checksum. Preserve the separate hardware gates and unknown outcome state. See the existing DroidCommand action results and Continuity sections above. References: [Botpress handoff](https://botpress.com/features/human-handoff), [OpenClaw](https://github.com/openclaw/openclaw).
- **P1 — Bot Studio and context transparency.** Reuse existing character cards, per-bot memory, project memory, model pins, persona/pack review, Compare and capability browser. First slice (implemented, JVM-tested, Android CI pending): direct and DroidCommand chat confirmation shows the actually selected approved memory's scope, origin, pin state and bounded plain-text samples, with counts of additional facts. No network call, log, DB write or policy change to preview. Next: versioned scope/prompt inspector, owner-reviewed summaries, deliberate branching and pack diffs. References: [SillyTavern](https://docs.sillytavern.app/usage/core-concepts/worldinfo/), [RisuAI](https://github.com/kwaroran/RisuAI), [Agnai](https://github.com/agnaistic/agnai), [RikkaHub](https://github.com/rikkahub/rikkahub), [LibreChat](https://www.librechat.ai/docs/features), [LobeHub](https://github.com/lobehub/lobehub), [Cherry Studio](https://github.com/CherryHQ/cherry-studio), [ChatGPT Projects](https://help.openai.com/en/articles/10169521-projects-in-chatgpt).
- **P1 — Evaluation and budget.** Expand Compare with task rubrics and explicit selection, not automatic model promotion. Preserve actual/estimated/unknown usage. The current shared threshold is not a per-bot strict cap: only enforce one after proving a provider's maximum billable bound with atomic reservations and restart tests. References: [big-AGI](https://github.com/enricoros/big-AGI), [Msty Model Matchmaker](https://docs.msty.ai/studio/v3/managing-models/model-matchmaker).
- **P1 — Durable recipes and teams.** Build on existing Jobs/Teams/ActionGate/routines and VictorLinux coordinator. Typed parameters, planner/worker/reviewer roles, bounded run IDs, explicit stop/approval, receipt per step, resume without repeating uncertain side effects. Suggest a recipe only from a verified result; inert until reviewed. References: [Buddy](https://github.com/ghorbelhamdi/buddy-android), [Cline](https://github.com/cline/cline), [Goose recipes](https://goose-docs.ai/docs/guides/recipes/session-recipes/), [Dify](https://github.com/langgenius/dify), [n8n](https://github.com/n8n-io/n8n), [Hermes Agent](https://github.com/NousResearch/hermes-agent).
- **P1 — Research/artifacts.** Source passage/page and provenance tied to actual retrieval; reviewable static documents/diagrams, no arbitrary active HTML or automatic external shares. Reference [Open WebUI](https://docs.openwebui.com/features/knowledge/), [AnythingLLM](https://github.com/Mintplex-Labs/anything-llm), [Perplexity](https://www.perplexity.ai/help-center/en/articles/13600190-what-s-new-in-advanced-deep-research), [Claude artifacts](https://support.claude.com/en/articles/17153992-what-are-artifacts-and-how-do-i-use-them).
- **P2 — Polish and optional experiments.** Flow visualizer, routine input prompts, branch history, imported persona preview; compare against current implementations before any dependency. Physical release and accessibility tests remain ahead of extra runtimes. No third-party executable extensions, no privilege widening, no live-provider or SMS tests without separate authorization.

All PRs should report actual CI, tested limitations and any outstanding real-device gates. VictorBots owns bot proposal, memory and workflow UI; DroidCommand owns device policy and VictorLinux owns worker dispatch. No competing scheduler or automatic send.
