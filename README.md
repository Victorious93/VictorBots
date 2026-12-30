<div align="center">

<img src="docs/assets/logo.png" alt="VictorBots logo: a glass robot head with a neon V visor, linked to a network of small bots" width="512" />

# VictorBots

**Custom AI bots on Android that pair with DroidCommand AI.**

Give each bot a name, a role and its own instructions. Chat with it, put several bots in a team, and keep every conversation on your phone. When DroidCommand AI is installed on the same phone, a bot can ask it for text replies.

<p>
  <a href="https://github.com/Victorious93/VictorBots/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Victorious93/VictorBots/android.yml?branch=main&style=flat-square&label=CI&labelColor=0B0F1A&color=00E5FF" alt="Android CI status" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-00E5FF?style=flat-square&labelColor=0B0F1A" alt="MIT license" /></a>
  <img src="https://img.shields.io/badge/Android-9%2B_(API_28)-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="Android 9 and newer (API 28)" />
  <img src="https://img.shields.io/badge/Version-0.2.0_debug-00E5FF?style=flat-square&labelColor=0B0F1A" alt="Version 0.2.0 development build" />
  <a href="https://victorious-framework.pages.dev"><img src="https://img.shields.io/badge/Fleet-Victorious_Framework-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="Victorious Framework fleet" /></a>
</p>

</div>

## What it is

VictorBots is an independent Android companion app for [DroidCommand AI](https://github.com/Victorious93/droidcommand-AI), written in native Java with no third-party runtime libraries. It runs on Android 9 (API 28) and newer and does not need root. It works on its own, with an OpenAI-compatible HTTPS provider or your own PC; pairing with DroidCommand is optional.

Version **0.2.0** is a **development build**, not a production release. Nothing in this repository has been run on a physical phone; see [VERIFICATION.md](VERIFICATION.md) for exactly what was and was not tested.

VictorBots owns bot profiles, conversations, team coordination, memory controls and result presentation. DroidCommand AI owns Android device execution and its permission boundary. An optional PC (the **PC runner** in `pc-runner/`) can own heavy inference and development work.

## Screenshots

<p align="center">
  <img src="docs/screenshots/0.2.0-bots-list.png" alt="Bots list: home screen with the Chief of Staff and Android Engineer starter bots" width="240" />
  <img src="docs/screenshots/0.2.0-chat.png" alt="Chat screen for the Chief of Staff bot, empty conversation with the message box and Send button" width="240" />
  <img src="docs/screenshots/0.2.0-chat-menu-dialog.png" alt="Bot and conversations menu dialog opened from a chat" width="240" />
  <img src="docs/screenshots/0.2.0-jobs.png" alt="Jobs screen with no jobs yet and a New job button" width="240" />
  <img src="docs/screenshots/0.2.0-more.png" alt="More screen listing Providers, Usage and Memory" width="240" />
  <img src="docs/screenshots/0.2.0-providers-policy.png" alt="Providers and policy screen showing the inference policy and default profile" width="240" />
</p>

Real captures of the 0.2.0 debug build (built with `scripts/build-sdk.sh`, fresh install) on an Android 9 (API 28) emulator, not a physical device. They show the empty first-run state: the default starter bots, no conversations or jobs, and no provider configured, so no model replies appear. More real emulator captures from the CI smoke test are listed in [docs/FEATURES.md](docs/FEATURES.md#more-screens).

## Key features

- **Practice as this bot.** Write replies to fictional texts. Save individual examples in that bot’s memory or skip without saving. The keyboard closes after each turn and learning resets to off. Practice works offline and leaves the conversation unchanged.

- **Your own bots.** Create named bots with a description, instructions, a symbol and an optional avatar. Four starter bots ship with the app: Chief of Staff, Android Engineer, QA Auditor and Knowledge Keeper.
- **Separate chats per bot.** Each conversation is saved on the phone. Unsent text stays with its conversation.
- **Memory review before sending.** The direct and same-phone DroidCommand chat confirmation shows selected approved memory counts by bot/project scope, source type and up to five abbreviated local samples. It does not change retrieval, permissions, routing or send anything by showing the preview. See the [competitive development priorities](docs/ROADMAP.md#50-product-competitive-review--28-december-2026). JVM-tested; phone UI not yet verified.
- **Two chat paths.** Same-phone text replies from DroidCommand AI (`COMPANION_ASSIST`), or an optional OpenAI-compatible HTTPS `/chat/completions` provider (cloud or your PC).
- **Teams.** Group chats of 2 to 8 bots with @mentions, mute, reply modes, capped rounds and a Stop button. A job a team bot proposes is listed under its reply with the bot's name, its state, the action type (tool name) and what confirms it (only a DroidCommand or PC runner report does), and sent jobs still in progress show as "Waiting" at the top of the chat, each with a line naming its bot, device and run id and where your approval stands. Stop can also stop the chat's PC jobs, after a confirm. *Unit-tested only, never run on a device.*
- **Memory, skills and files.** Per-bot memory you can edit, search and delete; saved workflows; attachments through the document picker.
- **Model settings per bot.** Optional temperature, top_p, max_tokens and penalties for HTTPS providers; blank means the provider default and nothing is sent. DroidCommand picks its own.
- **Self-check.** More → Self-check is a read-only status list (version, signer, DroidCommand, Keystore, schema, provider host, bots). **Copy report** copies a redacted plain-text report. Nothing is sent.
- **Chat search.** Search every bot and team chat, or one chat; results show the bot, a highlighted snippet and the time, and a tap opens the chat at that message.
- **Readable replies.** Markdown with tables, quotes, task lists, strikethrough, coloured code and maths shown as readable symbols, Copy buttons, Regenerate / Retry, Edit and resend, and ‹ › to switch between kept versions of the last reply.
- **Bot packs.** Install bots from the official `Victorious93/victorbots-packs` store or a public GitHub repository, after a review screen.
- **Character cards.** Import a Character Card (V1, V2 or simple V3) from a `.json` or `.png` file, or pasted JSON, as a bot. You review every field before it is created; the card image can become the avatar if you choose, and a lorebook is offered as memory suggestions that wait for your Accept.
- **Routines, widget and quick-ask.** Opt-in scheduled routines (off until you switch them on), a home-screen widget, a launcher shortcut and a Quick Settings tile that open a bot's chat. Select text in any app and choose **Ask a bot**, or share plain text to it, to start a draft in a bot's chat (you press Send).
- **Policy in one place.** Every model request goes through one gateway that applies your inference policy.
- **Jobs with honest states.** A job counts as completed only when its backend reports it.

The full list, with where each feature lives in the app, is in **[docs/FEATURES.md](docs/FEATURES.md)**. The detailed table is [further down](#features-in-detail).

## How it pairs with DroidCommand AI

- **Same phone only.** VictorBots talks to DroidCommand AI (package `ai.droidcommand.app`) on the same device through the `COMPANION_ASSIST` contract and gets **text replies**.
- **Pinned signer.** VictorBots checks that the installed DroidCommand is signed with the expected certificate (the debug signer pin is in [Signing and DroidCommand pin](#signing-and-droidcommand-pin)) before it connects.
- **DroidCommand stays in charge of the phone.** Tools, device control and hub pairing belong to DroidCommand AI. VictorBots has no root, shell or accessibility code.
- **Device work needs your Allow in DroidCommand.** DroidCommand jobs use a separate contract (`COMPANION_EXEC`): DroidCommand shows the request and runs it only after you tap **Allow** there. VictorBots has no approve button of its own. Optional **Victorious Browser** actions (`browser.tab.list`, `browser.page.read`, `browser.page.navigate`, `browser.page.scroll`, `browser.page.back`, `browser.page.click`, `browser.page.type`, `browser.page.submit`) are switched OFF by default under More → Capability tiers; `browser.page.read` taints linked chats as untrusted outside content, and click/type/submit pause for Approve/Reject inside Victorious Browser (`requires_confirm`) before an owner-triggered retry with a fresh `request_id`. Privileged Shizuku/root actions are still never sent by this version.
- **Per-bot app & task access (deny by default).** Each bot has its own switches for which apps it may use and which tasks inside each app, stored in settings (no schema change, stays v13). Open a bot's editor → **App & task access**, or More → Capability tiers → **App & task access for one bot**. Every app and every task is OFF for every bot until you turn it on. A bot can use a task only when the global switch (for Victorious Browser: More → Capability tiers), that bot's app switch **and** that bot's task switch are all ON; DroidCommand's **Allow** and Victorious Browser's Approve/Reject still apply. `ActionGate` checks this for every job tied to a bot, including a `confirmId` retry, and refuses with a message naming the bot, the app and the task. Victorious Browser's 8 tasks are always listed, grouped as read/navigate and interactive; other apps appear automatically, grouped by capability prefix, once DroidCommand lists their capabilities in a `discover` reply (for example future `victorsms.sms.send` or `victorsms.email.read` tasks), all OFF. This version still sends only Victorious Browser actions and DroidCommand's read-only app list, so other apps' tasks stay unsent even when switched on. Discover, backup import, character cards, packs and starter bots never turn these switches on, and deleting a bot (or uninstalling a pack that deletes it) forgets its switches so a later bot reusing the id inherits nothing. Backup export does not include these switches.
- **Per-bot account / profile scoping (no schema change, stays v13).** In a bot's **App & task access** (bot editor, or More → Capability tiers → **App & task access for one bot**), each app shows **Accounts: any allowed account** or the allowed ids, with an **Allowed accounts…** button to add, edit or clear ids separated by commas or new lines (up to 32 ids, 64 characters each; letters, digits, spaces and `. _ - @ + : /`). An empty list adds no restriction. When the list is not empty, a request from that bot for that app is sent only if it names a listed id in `account_id`, `profile_id`, `account`, `profile` or `sim_slot` (trimmed, ignoring case). A missing, unlisted, blank, non-scalar or conflicting id is blocked with a “Blocked: …” message, including a `confirmId` retry. Requests not tied to a bot are unaffected. The app and task switches, the global tier switch, DroidCommand's Allow and the target app's approval still apply. Deleting a bot clears its lists; backups do not include them; discover, imports and starter bots never add any. **More → Capability browser → Show access for a bot…** shows each app's account scope. VictorSMS does not yet offer account-aware ops through DroidCommand, so nothing here sends through VictorSMS. *Unit-tested only, never run on a device.*
- **Compare mode (no schema change, stays v13).** Open **More → Compare bots** or a chat's ⋮ → **Compare with another bot…** to send one prompt to 2–3 selected bots side by side. Each bot keeps its own instructions, approved memory, provider policy and daily cloud budget check, with honest per-bot receipts (PC, Cloud or DroidCommand) and isolated partial failures. DroidCommand requests are serialized one at a time, outside-content taint is propagated with Deny-default confirmation, any completed reply can start a fresh chat (**Continue in chat**), and the comparison exports as redacted Markdown by default (copy or text-only share).
- **Capability browser (read-only; no schema change, stays v13).** Open **More → Capability browser** (or **More → Capability tiers → Capability browser (read-only)**) to search and filter one inventory of what VictorBots can and cannot ask for right now: DroidCommand companion capabilities (the read-only app list, Victorious Browser's 8 ops, VictorLaunch Island ops, named Shizuku ops, and capabilities DroidCommand listed in `discover`, grouped by app), the global tier switches, and a per-bot view of effective access (global tier AND the bot's app switch AND its task switch, decided by `ActionGate.preview`). It also summarises the paired PC runner, provider profiles and MCP servers on this phone, keeping *configured*, *discovered / tested* and *not yet verified* apart. It never turns a switch on, never sends a request and never contacts anything. *Unit-tested only, never run on a device.*
- **Resource-aware job scheduling (no schema change, stays v13).** Before dispatch and again right before starting, VictorBots compares a job's declared model and memory needs with a paired, owner-authorized device's recent capacity, thermal status, battery and charging state, showing why a job is waiting and when it will be reconsidered. Deadlines, owner-selected devices, existing approvals (including expiry) and cancellations are respected; missing or stale measurements cannot authorize a new destination; disconnect after dispatch keeps the job in `UNKNOWN` pending reconciliation so a second phone cannot repeat the work; and scheduling never grants shell access or permission to send a message.
- **Pairing is set up in DroidCommand.** VictorBots cannot allow itself; if DroidCommand has not allowed it, it tells you where to allow it.

## Quick start (build from source)

There is no GitHub Release yet, so build the debug APK yourself.

Prerequisites: JDK 17 or newer, Python 3, and the Android SDK with `platforms;android-35` and `build-tools;35.0.0`.

```bash
git clone https://github.com/Victorious93/VictorBots.git
cd VictorBots
export ANDROID_HOME=/path/to/android-sdk
bash scripts/build-sdk.sh        # -> app/build/sdk/VictorBots-0.2.0-debug.apk
adb install -r app/build/sdk/VictorBots-0.2.0-debug.apk
```

The APK is signed with the bundled **public development key**, so install it only if you understand the risk. Then, in the app: **More → Providers, policy & connection tests** to add a cloud provider or your PC (see [MANUAL.md](MANUAL.md) §2–3), or pair with DroidCommand AI on the same phone. Other ways to get the APK are under [Install / download](#install--download).

## Privacy and security highlights

- **Keys stay encrypted and bound.** Provider keys are encrypted with a non-exportable Android Keystore AES-GCM key, and each key is bound to its profile and endpoint, so editing an endpoint cannot send the old key to a new host.
- **HTTPS only, no redirects.** Provider requests must use HTTPS, redirects are not followed, and the app does not allow cleartext traffic.
- **Redaction.** Logs and job output are redacted for common secret patterns before they are shown or stored.
- **Backups without secrets.** The workspace export (backup v2) leaves out API keys and tokens, avatar images, job logs, the usage ledger and your policy. Android auto-backup is off (`allowBackup="false"`).
- **Few permissions.** The manifest asks only for internet access, receiving the boot-completed broadcast, and notifications (requested only when you opt in to routine notifications). VictorBots holds no microphone permission; dictation uses the phone's own speech recognizer.
- **Outside content asks before sending out.** Once a chat has taken in attached files, shared-in text, web/MCP/PC tool results or character-card instructions, sends out of VictorBots (model requests, team rounds, copy, share, bot-folder saves, links) ask you first, with Deny as the default. Clean chats are unchanged. See the changelog.
- **Untrusted text stays text.** Model replies, attachments and bot-to-bot messages cannot change policy, grant anything or mark work as done.

Report a security problem privately; see [SECURITY.md](SECURITY.md).

## Documentation

| Document | What it covers |
|---|---|
| [docs/FEATURES.md](docs/FEATURES.md) | Feature list and more screenshots |
| [MANUAL.md](MANUAL.md) | Setup, security, backup and troubleshooting |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Components, boundaries and invariants |
| [VERIFICATION.md](VERIFICATION.md) | What was and was not tested |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Plan, open questions and decisions |
| [docs/PACK_FORMAT.md](docs/PACK_FORMAT.md) | Bot pack format |
| [docs/VICTORLINUX.md](docs/VICTORLINUX.md) | Optional VictorLinux PC preset |
| [docs/PROVIDER_PRESETS.md](docs/PROVIDER_PRESETS.md) | Provider presets: verified base URLs and example model IDs |
| [docs/FDROID.md](docs/FDROID.md) | F-Droid readiness: store metadata, recipe template and Gradle build notes (not submitted) |
| [docs/FIRST_PHONE_RUN.md](docs/FIRST_PHONE_RUN.md) | First phone-run verification checklist: ordered steps for a real Android 9+ phone (checklist written; device run still pending) |
| [pc-runner/README.md](pc-runner/README.md) | Optional PC runner |
| [CONTRIBUTING.md](CONTRIBUTING.md) | How to build, test and send a pull request |
| [SECURITY.md](SECURITY.md) | How to report a vulnerability |
| [CHANGELOG.md](CHANGELOG.md) | Changes by version |

## Features in detail


| Area | Behaviour |
|---|---|
| **Accessibility and wide screens** | TalkBack: headings are accessibility headings, buttons and chips are at least 48 dp tall, status lines are polite live regions, and list rows are read as one summary. Wide screens: Medium widths (600–839 dp) centre a readable column, and Expanded widths (840 dp and up) show the Bots or Teams list beside the open chat; compare replies sit side by side on wide screens. Portrait phones keep the existing layout. *Unit-tested only; never run with TalkBack or on a tablet.* |
| **Look** | Fleet neon theme: dark surfaces only, background `#0B0F1A`, cyan `#00E5FF` for primary actions and links, magenta `#FF2BD6` for secondary accents, English-only UI. Colours live in `Ui.java` and `res/values/colors.xml`; `tests/jvm/ThemeTest.java` fails on light backgrounds, the old lime/olive colours or low text contrast. Checked on an Android 9 (API 28) emulator only, not a physical device. |
| **Chat** | Replies render Markdown (bold, italic, strikethrough, inline code, code blocks with keyword/string/comment colours for common languages, bullet, numbered and task lists, headings, block quotes, rules, pipe tables that scroll sideways, LaTeX maths shown as Unicode such as `\frac{a}{b}` → a⁄b with **Copy LaTeX**, `http`/`https` links; no HTML), including mixed emphasis such as `**bold *it***`. Links open only when tapped, after a dialog that shows the exact address; a long-press on a link opens the message menu instead. Each bubble has a **Copy** button (code blocks have **Copy code**). The last reply can be **Regenerated** (or **Retried** after a failure) and the last message **Edited and resent**: the replaced messages stay on the phone, hidden, and leave every later prompt. Both go through the same policy gateway and confirmations as a normal send. The same Markdown and Copy apply in team chats, and the last owner message of a finished team round can be **Run again** or **Edited and resent** the same way (the replaced round stays hidden on the phone). *Unit-tested only for the follow-ups, never run on a device.* |
| **Providers** | Several named profiles: cloud (OpenAI-compatible HTTPS) and PC (authenticated HTTPS). Each bot inherits the default or picks its own profile **and** model. Model discovery when the server supports it; manual id otherwise. Keys are encrypted with Android Keystore and cryptographically bound to *profile + endpoint origin*: editing an endpoint can never send the old key to a new host. |
| **Policy** | Owner policy (`Cloud allowed` / `PC first, cloud only if I confirm` / `PC only`; `This device only` is shown but unavailable). Enforced in **one place** (`Gateway`) for every kind of request: chat, routing, memory suggestions, summaries, routines, team turns, diagnostics, fallback. A bot can only make policy *stricter*. Background work never falls back to cloud. |
| **Diagnostics** | Five separate states: configuration saved · host reachable · credentials accepted · model available · **real reply received**. Owner-initiated live test names the destination and possible cost. Categorised errors (timeout, TLS, auth, model unavailable, malformed, unsupported). Requested vs server-reported model, tokens in/out (`unknown` when not reported), latency, first-token time. Capabilities shown as *configured / advertised / tested*. |
| **Daily cloud usage** | More → Usage & requests shows successful direct cloud calls by bot for the current UTC day. Unknown usage is marked separately; older unattributed rows remain in the historical log. This is not a spending limit. |
| **Daily cloud budget (optional)** | More → Usage & requests → *Daily cloud budget*: an optional daily token limit and/or daily USD cost limit for direct cloud requests. Both are off while blank. The card shows today's tokens and estimated cost against each limit. From 80% of a limit, the cloud send dialog shows a warning; at 100% the request is not sent and the notice says how to raise or clear the limit. The check runs in `Gateway` before any bytes are sent, so team turns, routines, memory and connection tests are covered too. DroidCommand and PC requests are never counted or blocked. Cost uses the USD prices per 1M input and output tokens entered on each cloud profile. When a provider does not report usage, an estimate is counted and labelled "partly estimated". Days follow UTC, like the daily usage list, and reset at 00:00 UTC. Schema v12 adds estimate columns to the usage ledger. Inspired by the per-turn daily budget idea in cosmicstack-labs/mercury-agent (MIT); no code copied. *Unit-tested only; no live provider or device run.* |
| **Job destination and usage preview (read-only)** | Before a request or job starts: the destination (on this phone through DroidCommand, a named PC, or a named cloud provider), whether it is known paid cloud usage, the price basis, and the remaining daily cloud budget when a limit is set. Shown in the chat send dialog, on an unfinished job (Jobs → job → *Route preview*), and under More → Usage & requests → *Job destination and usage preview (read-only)*. After a run, a receipt shows the actual destination and provider-reported tokens (chat footer, the Usage card, finished jobs). Local and cloud receipts are labelled differently; absent usage and unreported charges read unknown. Showing a preview sends nothing. A route blocked by policy or the daily budget, or changed since it was shown, never counts as allowed paid cloud use. No schema change. *Unit-tested only; not run on a device.* |
| **PC session status by bot (read-only)** | More → Usage & requests → *PC session status by bot (read-only)*: pick a bot to see its latest saved PC job: the PC profile's host, the job state and when it was last updated. PC job records store no model, so the model shows as unknown. A state the PC runner reported is a stored snapshot, labelled stale, because opening the card never contacts the PC. If the PC profile for jobs was removed or switched, or the job's PC profile is gone, the old status is cleared and shown as unknown. One bot never sees another bot's record. Opening the card sends nothing and starts or retries no job. No schema change. *Unit-tested only; not run on a device.* |
| **Context** | Token-aware budget per profile (your configured window; chars-per-token learned from the server's own reported usage). Reply space reserved; omitted turns counted and shown. Instructions and your message are never silently clipped: if they cannot fit, nothing is sent. |
| **Memory** | Per bot, editable, searchable (SQLite FTS4), deletable, with provenance. Optional project-shared memory (off by default). Suggestions are inert until you accept them and are produced only through the policy gateway. |
| **Chat search** | Bots screen → *Search chats…*, More → *Search chats*, or a chat's ⋮ → *Search this conversation*. SQLite FTS4 index over finished messages (schema v9, kept in step by triggers; replaced and deleted messages drop out). Every word must appear, matched from the start of words; newest 100 results with bot or team, who, time and a snippet with the match in the neon accent (also bold and underlined). Tap to open the chat scrolled to the message. Snippets are redacted like logs; the search text is not saved or logged. *Unit-tested only, never run on a device.* |
| **Provider presets** | *More → Providers → Add a cloud provider → Preset*: OpenAI, OpenRouter, Groq, Mistral, Together AI, DeepSeek, xAI, Anthropic (Claude), Google Gemini, Cerebras or Custom. Picking one fills in the base URL (each checked against the provider's docs, see [docs/PROVIDER_PRESETS.md](docs/PROVIDER_PRESETS.md)); **Example model IDs…** offers a few hints that can be out of date. Static, bundled, never fetched, never a key. No schema change. *Unit-tested only; no live provider or device run.* |
| **Model settings** | Bot editor → *Model settings (HTTPS providers)*: temperature (0–2), top_p (0–1), max_tokens (1–200,000), presence and frequency penalty (−2–2). Blank = provider default, the field is not sent; values are clamped on save. Applies to the OpenAI-compatible HTTPS path only; for DroidCommand the editor says *Set by DroidCommand* and COMPANION_ASSIST (which has no such fields) never receives them. In the workspace export (schema v10, additive column). *Unit-tested only; no live provider or device run.* |
| **Teams** | Group chats with @mentions, mute, reply modes (mentions only / Chief of Staff routing / all / developer→QA review). Finished bot replies use the same Markdown subset and **Copy** as a direct chat; a long-press offers Copy text or Share to…. Every round is capped by turns, tokens, time and hand-off depth, has a Stop button, suppresses duplicate answers, survives rotation and process death. Bot messages are untrusted text: they cannot change policy, grant anything or start work. |
| **Jobs** | Persistent records with correlation ids, states reported by the backend (queued / running / awaiting approval / completed / failed / cancelled), redacted bounded logs, artifacts with SHA-256 verification, safe previews. **Completion only ever comes from a backend report.** Uncertain sends become *outcome unknown* and are never repeated automatically. |
| **VictorLinux preset (optional)** | *More → Providers → Add VictorLinux PC*: host + port (default 8080), `https://<host>:<port>/v1`, model `victor-local`, token **and** certificate pin required, optional capability detection and an optional separate runner URL. Opt-in; see `docs/VICTORLINUX.md`. **Not verified against a live VictorLinux gateway or on a device** (see `VERIFICATION.md`). |
| **PC runner** | Small authenticated HTTPS service (`pc-runner/`, Python stdlib): explicit workspaces, owner-defined commands only, approvals with expiry, cancellation, per-workspace write lock (or git-worktree isolation), routines, inference pass-through, optional read-only MCP bridge. An optional offline test harness (`pc-runner/agent_eval/`) replays scripted and red-team scenarios against a throw-away runner and applies a release-check gate; see `pc-runner/README.md`. |
| **DroidCommand** | Text chat via `COMPANION_ASSIST` (unchanged). Execution via the **new separate `COMPANION_EXEC` contract** implemented in the droidcommand-AI repo (branch `feature/companion-exec-contract`). VictorBots has no approve button of its own. |
| **Skills & files** | Four bundled workflows (repo review, APK crash diagnosis, release prep, project plan) plus your own, with versions and declared needs; a skill is only text and grants nothing. Attach text/source/logs/images through the document picker with size/type limits; unsupported formats (PDF, Office, archives) are refused with a reason. File content is quoted as untrusted data. |
| **Bot packs** | More → Bot packs: install from the official `Victorious93/victorbots-packs` store or a public GitHub repository, pinned to a commit, after a review screen that shows the source, digest, license and full instructions. Packs are text (and optional images) only: no keys, no tools, no policy change. Installed bots start in Approval mode; routine templates stay off until you apply them. *Unit-tested only, never run on a device.* |
| **Character card import** | Bots screen → *Import character card…* (also More → Bot packs): Character Card V2, V1 and simple V3 from a `.json`, a `.png` (`chara`/`ccv3` text chunk) or pasted JSON, read once through the system picker (8 MB cap, no lasting access). Fields are mapped into labelled instructions (cut at 8,000 characters with a notice), `{{char}}`/`{{user}}` replaced, and shown on a review screen; the bot is created only when you tap *Create this bot*. Optional avatar from the PNG (shrunk, never exported). Lorebook entries become memory suggestions (inert until accepted). Hardened PNG reader; nothing in a card runs or is logged. *Unit-tested only, never run on a device.* |
| **Compare mode** | **More → Compare bots** or a chat's ⋮ → **Compare with another bot…**: send one prompt to 2–3 selected bots and read each reply with its own PC / Cloud / DroidCommand receipt (reply time and the number of approved memory items used are shown separately, with no score). Enforces `Gateway` policy, per-reply `CloudBudget` caps, `OutsideContent` taint (from the source chat or selected bots), and DroidCommand's one-outstanding-request rule. **Continue in chat** opens a new conversation for the chosen bot without editing existing chats; **Export Markdown (redacted)…** copies or shares text-only Markdown with `Redact` on by default. No schema change (stays v13). *Unit-tested only, never run on a device.* |
| **Capability browser** | **More → Capability browser** (also linked from More → Capability tiers): read-only, searchable inventory of DroidCommand companion capabilities, global tier switches, per-bot effective access, the PC runner, providers and MCP servers, with All / Ready / Off filters and source filter. Status comes from `ActionGate.preview`, saved discover reports and saved test results; nothing is enabled or sent. No schema change (stays v13). *Unit-tested only, never run on a device.* |
| **Markdown chat export** | ⋮ → **Export as Markdown (redacted)…** in a direct chat (and ⋮ → the same in a team chat): **Copy Markdown**, **Share Markdown as text** (standard share sheet, `text/plain`), or, for a bot chat, **Save .md to the bot folder**. The `.md` starts with a header (bot symbol and name or team members, chat title, export time, message count, redaction label), then each finished message under **User**, **Bot (name)** or **System** with its time and, where stored, a short route/provider/model/token receipt. Secrets are hidden with `Redact` by default (the header says *Redaction: ON*); *Not redacted* is a separate explicit choice. No API keys, provider credentials or avatar images are read. If the chat holds outside content (#143), copying, sharing or saving asks first with **Deny** as the default. Text only: no provider, no file URI. No schema change. *Unit-tested only, never run on a device.* |
| **Bot folders & sharing** | More → Bot folders: pick one folder with the system picker; each bot writes new files only into its own `<bot-name>-<short-uid>` subfolder (*Save to the bot folder* for a message or job artifact, *Export as Markdown (redacted)…* → *Save .md to the bot folder*). Nothing is written without a folder; a removed grant is detected; no storage permission; never read, overwritten or deleted. *Share to…* uses the standard Android share sheet (text). *Unit-tested only, never run on a device.* |
| **Home widget & quick-ask** | Add the VictorBots widget (pinned bot name + **Ask…**), long-press the app icon → *Ask a bot*, or add the **Ask a bot** Quick Settings tile (swipe down twice → edit tiles). All three only open the chat for that bot with the keyboard up; the widget shows no messages and makes no network request, and nothing is sent until you press Send (policy and confirmations as usual). Tap the widget's bot name to choose another bot. *Unit-tested only, never run on a device.* |
| **Share text / Ask a bot** | Plain text from the Share sheet or the text-selection menu (`ACTION_SEND` and `ACTION_PROCESS_TEXT`, `text/plain` only; no images, files or streams). A dark neon picker chooses the bot; its chat opens with the text as an unsent draft. Cleaned, cut at one message with a visible notice, never sent, logged or written back. Handled by one minimal exported `ShareActivity` (no Recents, no history). JVM-tested only. |
| **Voice** | More → Voice: two separate opt-ins, both off by default. **Dictation** opens your phone's own speech recognizer and puts the text in the message box to edit; VictorBots never records you and holds no microphone permission, and nothing is sent until you press Send. **Read aloud** speaks a reply you tap. The recognizer and speech engine belong to other apps and may use servers; VictorBots cannot check. *Unit-tested only, never run on a device.* |
| **Backup** | Versioned export (v2); restore with preview, conflict handling (keep mine / add copies), validation, one transaction, integrity check. Never exports keys, avatars, logs or policy. Reads 0.1.0 (v1) backups. |
| **Routines** | Opt-in, created switched off. Ready-made templates (Morning brief, Evening wrap-up, Weekly review) pre-fill a phone routine that stays off until you switch it on. PC routines run on the PC runner's clock (continue when the phone is offline). Phone routines use Android's inexact JobScheduler (≈15 min at best) and the same policy. A run is *succeeded* only after its work finished. Optional completion notifications (off until you accept them) name the outcome and whether the run was on this phone or your PC; they do not include the model's reply. Each routine has a summary beyond the run history. On Android 13+ the app asks for `POST_NOTIFICATIONS` only when you opt in, never at launch. *Unit-tested only, never run on a device.* |
| **MCP servers on the phone** | More → MCP servers on this phone: add an MCP server speaking Streamable HTTP or the older HTTP+SSE transport (on the phone, for example in Termux, on your home network, or online over https; optional bearer token and pin) and choose per bot which tools it may use. Each call asks you first with the exact arguments, unless the server marks the tool read-only and you chose "without asking". Owner-initiated chats only, policy per server, results quoted as untrusted. Servers that need an OAuth sign-in: tap Sign in and finish it in your browser (PKCE, tokens encrypted and refreshed). *Unit-tested only against fake servers, not run on a device.* |
| **Web search** | More → Web search: pick a free engine (Tavily keyless, Tavily with your own free key, or your own SearXNG) and switch it on per bot. The bot's model may search during chats you start, on a profile with tool calls on; only the search words leave the phone, your policy decides each search, results are quoted as untrusted data and listed under the reply. *Unit-tested only, not run on a device or against the real engines.* |
| **Connectors** | Read-only access through MCP servers *your PC runner is configured to expose*, enabled per bot, revocable. Owner-driven attach, or (opt-in per bot, workspace chosen by you) the bot's model can call the allow-listed read-only tools itself, bounded and listed under each reply. No write/exec tools. VictorBots installs nothing. *Model-driven calls: unit-tested only, not run on a device or with a real model.* |
| **Communication agents (preview)** | Writing-style profiles from your own messages (versions, rollback, corrections that never learn from unapproved AI text), per-conversation bot assignment, Approval-mode default, and the `COMPANION_COMMS` client (More → DroidCommand AI: connection check, conversation list, review-only draft picker, shared-folder browser). **JVM-tested only; the screens were never run on a device or against a live droidcommand-AI.** The backup (v2) carries style profiles and communication-bot settings (unattended modes restore as Approval); contacts, assignments and activity are not exported. See `ARCHITECTURE.md`, `MANUAL.md` §10, `VERIFICATION.md`. |

## Install / download

Development build, not finished software and not a production release. Install it only if you understand the risk.

- **GitHub Releases:** there are none yet, so there is no release APK to link.
- **CI artifact:** every run of the [Android CI workflow](https://github.com/Victorious93/VictorBots/actions/workflows/android.yml) uploads `VictorBots-0.2.0-debug.apk` as the `VictorBots-debug-apk` artifact. GitHub requires you to be signed in to download artifacts, and they expire.
- **Or build it yourself:** see [Build from source](#build-from-source).

The APK is signed with the bundled **public development key**; it is *not* a production release.

1. Install `VictorBots-0.2.0-debug.apk` on Android 9+.
2. More → Providers: add a cloud provider and/or your PC (see [MANUAL.md](MANUAL.md) §2–3).
3. Bots → open one, or edit it to choose its provider/model/policy.

Upgrading from 0.1.0 keeps all bots, chats and tasks (database migration v1→v2) and moves your single provider key into a profile bound to its endpoint. The same signing key is used, so Android updates it in place.

### Signing and DroidCommand pin

`signing/victorbots-debug.jks` is a public, development-only key (alias `androiddebugkey`, password `android`). Use a private release key for production and re-pair with DroidCommand after changing the signer.

- VictorBots debug signer SHA-256: `23:CE:FC:35:FA:9B:8C:E1:F5:D3:CC:E7:B1:89:AA:34:0F:F6:50:51:83:4C:C8:99:6E:AD:A0:8D:6A:0F:5B:82`
- DroidCommand debug signer pin (`DcaBridge.DEBUG_PIN`, the default trusted certificate SHA-256 for DroidCommand AI): `88:00:51:A6:D9:5D:38:DD:8D:81:E1:93:1E:17:05:48:03:87:D5:93:C3:09:43:53:99:68:E6:EF:11:A0:C8:4D`

## Build from source

Prerequisites: JDK 17+ (tested with 21), Python 3, Android SDK `platforms;android-35` and `build-tools;35.0.0`.

```bash
export ANDROID_HOME=/path/to/android-sdk
bash scripts/build-sdk.sh                 # -> app/build/sdk/VictorBots-0.2.0-debug.apk
bash scripts/test-jvm.sh                  # pure-Java suites on real SQLite + real TLS (fetches pinned test jars)
(cd pc-runner && python3 -I test_runner.py)   # runner tests (set VB_REAL_MCP=1 for the real-MCP live check)
bash scripts/build-test-sdk.sh            # instrumentation APK
adb install -r app/build/sdk/VictorBots-0.2.0-debug.apk && adb install -r build/instrumentation/tests.apk
adb shell am instrument -w com.victorious.bots.test/com.victorious.bots.test.SmokeInstrumentation
```

`./gradlew :app:assembleDebug` also exists (`app/build/outputs/apk/debug/app-debug.apk`). CI runs it as a non-blocking job. The SDK script is the supported path. `./gradlew :app:assembleRelease` builds an unsigned release APK; release builds are not signed with the public development debug key. Gradle builds turn off Google's dependency-metadata block in the APK. Store metadata for a possible future F-Droid submission is in `fastlane/metadata/android/en-US/`, with notes in [docs/FDROID.md](docs/FDROID.md). VictorBots is **not** submitted to or listed on F-Droid.

⚠ Run the instrumentation tests only on an **isolated emulator**: they create and delete their own fixtures in the app database.

## Manual

How-to: [MANUAL.md](MANUAL.md) (setup, security, backup and troubleshooting). What was and was not tested: [VERIFICATION.md](VERIFICATION.md).

## Roadmap

The full proposal, with what is built, the open questions and the suggested pull-request order, is in **[docs/ROADMAP.md](docs/ROADMAP.md)**. "Built" below means implemented and JVM-tested (some also emulator smoke-tested in CI); **nothing here has been run on a physical device**, see [VERIFICATION.md](VERIFICATION.md).

**Planned, not built:**

- DroidCommand phone actions with two OKs (VictorBots confirmation, then DroidCommand's Allow screen). `ActionGate` sends three read-only Shizuku diagnostics (`shizuku.device.state`, `shizuku.package.info` and `shizuku.crash.lines`) and an APK install request (`shizuku.apk.install`), all built and never run on a phone; permission changes come next, and need new named capabilities in droidcommand-AI first.
- Conversation hand-off to one approved worker (Phase 5). Only the preview logic exists (`HandoffPreview`, JVM-tested): selected turns, task state and model need, blocked when the worker, turns or needed model are missing, the worker grant has expired, or an earlier hand-off of the same turns has no confirmed receipt. No screen shows it yet and nothing is handed off.
- A real TalkBack review (only a static label audit exists), and the **Share file…** button for job artifacts (built: a non-exported, read-only share point with a one-time read grant per share; APKs excluded; never run on a device).

**Built, not released, never run on a device:** voice (dictation through the system recognizer and per-reply read-aloud, both off by default, in direct and team chats), static screen-reader labels on icon-only buttons, bot packs (official store, GitHub install, clone/publish as PR, avatars), per-bot folders and Share to…, per-chat provider switch, per-bot DroidCommand model picker (written against droidcommand-AI PR #397, merged 3 December 2026; never tried against a real DroidCommand), capability tiers display, `ActionGate` and the audit log, widget / launcher shortcut / Quick Settings tile, routine templates and notifications.

## Victorious fleet

VictorBots is part of the [Victorious Framework](https://victorious-framework.pages.dev), a family of Android and PC tools by Victorious. **It works standalone; fleet integrations are optional.** Related: [droidcommand-AI](https://github.com/Victorious93/droidcommand-AI) (fleet controller, optional DroidCommand bots), [VictorLinux](https://github.com/Victorious93/VictorLinux) (optional PC provider preset), [victorsms](https://github.com/Victorious93/victorsms) (optional shared-conversation bridge). The full roster is in [victorious-fleet](https://github.com/Victorious93/victorious-fleet); live status is in [fleet-manifest](https://github.com/Victorious93/fleet-manifest).

## Contributing

Issues and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md) first, keep changes focused, never commit secrets or release keys, and keep fleet integrations optional. Open a PR against `main` and wait for CI to pass.

## License

VictorBots is licensed under the [MIT License](LICENSE), © 2026 Victorious Framework.

Third-party notices are kept:
- The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) is Apache-2.0 and keeps its license headers and `META-INF/LICENSE` inside `gradle-wrapper.jar`. Apache-2.0 code may be redistributed with MIT-licensed code as long as its notices stay.
- `tests/pack-validator/validate.py` is a copy of the pack validator from `Victorious93/victorbots-packs` (MIT, © 2026 Victorious Labs) and is used only by tests.
- Test-only libraries fetched by `scripts/fetch-test-libs.sh` are never packaged in the APK.

The app itself bundles no third-party runtime libraries. See [NOTICE.md](NOTICE.md).

## Credits

Design ideas were studied from MIT-licensed OnlyTerp/opengrok and Z4YT0N/OpenGrokBot; no code was copied or installed (see [NOTICE.md](NOTICE.md)). Upstream names remain their owners'.

## Security checks

`.github/workflows/security-scan.yml` scans for committed secrets (gitleaks, full git history) and known-vulnerable dependencies (osv-scanner, plus direct Gradle dependencies) on every pull request, on pushes to `main` and weekly. It is report-only: findings show as warnings and in the run summary, with secret values redacted, and never block a merge.
