# VictorBots features

VictorBots 0.2.0 is a development build for Android 9 (API 28) and newer. This page lists what the app does today, based on the code in this repository. It does not claim anything was tested on a physical phone: see [VERIFICATION.md](../VERIFICATION.md) for what was and was not run, and the [README feature table](../README.md#features-in-detail) for the detailed behaviour of each area.

## Bots and chats

| Feature | Where | Notes |
|---|---|---|
| Create and edit bots | Bots tab, bot editor | Name, description, instructions, symbol and optional avatar image. |
| Prompt variables | Bot editor → Instructions | `{{date}}`, `{{time}}`, `{{weekday}}`, `{{datetime}}`, `{{model}}` and `{{bot}}` in a bot's instructions are filled in from the phone's clock, the model asked for and the bot's name each time a message is sent. Only the bot's own instructions; memory, files and history are never expanded. |
| Starter bots | Bots tab | Chief of Staff, Android Engineer, QA Auditor and Knowledge Keeper. |
| Separate conversations | Chat screen | Each conversation is stored on the phone. Unsent composer text is kept per conversation. |
| Chat through DroidCommand AI | Chat screen | Same-phone `COMPANION_ASSIST` text replies. See [How it pairs with DroidCommand AI](../README.md#how-it-pairs-with-droidcommand-ai). |
| Connect DroidCommand (guided setup) | More → Connect DroidCommand; also a first-run card on the Bots screen, the DroidCommand provider card and the chat's ⇄ picker | Four checks with a fix for each: installed, signing certificate against the pin, pairing and Allow in DroidCommand, and one fixed test ask. Not run on a device yet; see [MANUAL troubleshooting](../MANUAL.md). |
| Chat through an HTTPS provider | More → Providers | OpenAI-compatible `/chat/completions` over HTTPS, cloud or PC profiles. |
| Per-bot and per-chat provider | Bot editor, chat menu | A bot inherits the default profile or picks its own profile and model; a chat can switch provider. |
| Markdown replies | Chat and team chats | Small subset: bold, italic, inline code, code blocks, lists, headings, `http`/`https` links. No HTML. |
| Copy, Regenerate, Edit and resend | Chat screen | Replaced messages stay hidden on the phone and leave later prompts. |
| Reply versions | Chat screen, last reply: ‹ Reply 2 of 3 › | Switch between the versions of the last exchange that Regenerate or Edit & resend kept. Nothing is sent or deleted; the shown version is what later prompts and search use. Direct chats only. |
| Context budget | Chat screen | Token-aware budget per profile; omitted turns are counted and shown. |
| Attachments | Paperclip in the chat | Text, source, logs and images through the document picker, with size and type limits. |

## Teams, memory and knowledge

| Feature | Where | Notes |
|---|---|---|
| Team chats | Teams tab | 2 to 8 bots, @mentions, mute, reply modes, capped rounds, Stop button. |
| Team job status | Team chat | Jobs a team bot proposed show under its reply with the bot's name, state and evidence (only a DroidCommand or PC runner report confirms a result); sent jobs still in progress show as "Waiting: …" at the top. Stop offers, after a confirm, to cancel the chat's PC jobs (runner cancel request) and DroidCommand jobs still awaiting browser approval; running DroidCommand jobs keep going. Unit-tested only. |
| Memory | More → Memory | Per bot, editable, searchable, deletable. Optional project-shared memory, off by default. Suggestions are inert until accepted. |
| Selected memory preview | Direct or DroidCommand chat send confirmation | Counts of actually selected bot/project memories, with source type, pin state and up to five abbreviated plain-text samples. The same selected list builds the request. No new permission, network call, log, or write to preview. JVM-tested only; device dialog not verified. |
| Chat search | Bots screen → Search chats…, More → Search chats, chat ⋮ → Search this conversation | All chats or one chat. Bot or team, who, time and a highlighted snippet; tap to open the chat at the message. Whole-word prefix matching on finished messages (SQLite FTS4, schema v9). Search text is not saved or logged. See [MANUAL](../MANUAL.md). |
| Provider presets | More → Providers → Add a cloud provider → Preset | One tap fills in the base URL for OpenAI, OpenRouter, Groq, Mistral, Together AI, DeepSeek, xAI, Anthropic (Claude), Google Gemini or Cerebras (or Custom), plus example model IDs that are only hints and can be out of date. Bundled, never fetched, never fills a key; everything stays editable. See [PROVIDER_PRESETS](PROVIDER_PRESETS.md). |
| Daily cloud budget (optional) | More → Usage & requests → Daily cloud budget | Optional daily token and/or USD cost limit for direct cloud requests, off while blank. Warns from 80% of a limit and blocks at 100% with a notice saying how to raise or clear it. DroidCommand and PC requests are never counted or blocked. Cost uses the prices per 1M tokens on each cloud profile; unreported usage is estimated and labelled. UTC days, as in the daily usage list (schema v12). Unit-tested only. |
| Job destination and usage preview (read-only) | Chat send dialog; Jobs → unfinished job; More → Usage & requests → Job destination and usage preview (read-only); receipts in the chat footer and on finished jobs | Before a start: destination (on this phone via DroidCommand, named PC, named cloud provider), known paid cloud usage, price basis, remaining daily cloud budget. After a run: actual destination and provider-reported tokens; absent usage unknown; actual charge unknown (not reported). Preview sends nothing; blocked or changed routes never count as allowed paid cloud use. No schema change. Unit-tested only. Planned in the roadmap (PR #139). |
| PC session status by bot (read-only) | More → Usage & requests → PC session status by bot (read-only) | Latest saved PC job for the selected bot: host, job state, update time; model unknown (not stored in PC job records). Reported states are stored snapshots, labelled stale. Old status is cleared (unknown) when the PC profile for jobs is removed or switched. Bots are isolated. Read-only, no schema change. Unit-tested only. Planned in the roadmap (PR #141). |
| Model settings per bot | Bot editor → Model settings | Optional temperature, top_p, max_tokens and penalties for HTTPS providers. Blank = provider default (not sent); values are clamped. DroidCommand shows "Set by DroidCommand" and never receives them. Included in the workspace export (schema v10). See [MANUAL](../MANUAL.md). |
| Skills | More → Skills | Four bundled workflows plus your own. A skill is only text and grants nothing. |
| Bot packs | More → Bot packs | Official `Victorious93/victorbots-packs` store or a public GitHub repository, pinned to a commit, with a review screen. Installed bots start in Approval mode. |
| Character card import | Bots screen → Import character card… (also More → Bot packs) | Character Card V2, V1 and simple V3 from a `.json`, a `.png` with a `chara`/`ccv3` chunk, or pasted JSON. Every field is shown on a review screen; nothing is saved until you tap Create this bot. Optional avatar from the PNG. A lorebook is offered as memory suggestions for the new bot, each inert until you accept it. See [MANUAL](../MANUAL.md). |

## Work and automation

| Feature | Where | Notes |
|---|---|---|
| Jobs | Jobs tab | States come from the backend (PC runner or DroidCommand). Uncertain sends become "outcome unknown" and are never repeated automatically. |
| PC runner | `pc-runner/` | Optional authenticated HTTPS service on your PC: explicit workspaces, owner-defined commands, approvals, cancellation, routines. |
| Web search | More → Web search | A free engine (Tavily keyless, Tavily with your own free key, or your own SearXNG), switched on per bot. The bot's model may search during chats you start, on a profile with tool calls on. Results are outside content. See the [README](../README.md#features-in-detail). |
| MCP servers on the phone | More → MCP servers on this phone | Streamable HTTP or older HTTP+SSE servers, optional bearer token or OAuth sign-in, granted per bot; each tool call can ask first. Results are outside content. |
| Routines | More → Routines | Opt-in, created switched off. Templates: Morning brief, Evening wrap-up, Weekly review. Optional completion notifications. |
| Widget, shortcut, tile | Home screen, launcher, Quick Settings | Open a bot's chat with the keyboard up. Nothing is sent until you press Send. |
| Share text to a bot, Ask a bot | Share sheet and the text-selection menu in other apps | Plain text only. Pick a bot and the text opens in its chat as an unsent draft (optional quote format). Cut at one message with a visible notice; never sent, logged or written back. See [MANUAL](../MANUAL.md). |
| Capability tiers and audit log | More → DroidCommand link | Shows tiers; VictorBots only proposes privileged actions. DroidCommand runs them. |

## Privacy and data

| Feature | Notes |
|---|---|
| Keystore-encrypted keys | Non-exportable Android Keystore AES-GCM key; each key is bound to its profile and endpoint. |
| HTTPS only | Cleartext traffic is off; provider redirects are not followed. |
| Redaction | Common secret patterns are redacted in logs and job output. |
| Backup and restore | Backup v2 with preview and conflict handling. Excludes API keys and tokens, avatar images, job logs and artifacts, the usage ledger, and policy. |
| Markdown chat export (redacted by default) | Chat ⋮ and team chat ⋮ → *Export as Markdown (redacted)…* | Copy Markdown, Share Markdown as text, or Save .md to the bot folder (bot chats). Header metadata, roles User / Bot / System, timestamps, stored route/model receipts; `Redact` on by default and labelled; outside-content guard (#143) with Deny default; text only. |
| Bot folders | More → Bot folders: one folder chosen with the system picker; each bot writes new files only into its own subfolder. |
| Share to… | Standard Android share sheet, text only. |
| Outside-content send guard | After a chat takes in outside content (attachments, connector files, shared-in text, web/MCP/PC tool results, character-card instructions), outgoing actions ask first, naming the source, what is sent and where it goes, with Deny as the default. Clean chats unchanged. Schema v13. |
| Voice | Optional dictation through the phone's speech recognizer and per-reply read-aloud, both off by default. No microphone permission. |

## Communication agents (preview)

Writing-style profiles from your own messages, per-conversation bot assignment, Approval-mode default, and the `COMPANION_COMMS` client (More → DroidCommand AI). JVM-tested only.

## Not included

- On-device models and phone control: these belong to DroidCommand AI. (Web search and MCP servers are in VictorBots; see Work and automation.)
- Root, shell or accessibility automation in VictorBots.
- Privileged DroidCommand phone actions with two confirmations (planned).
- Remote or cross-device pairing.

## More screens

These are real, unmodified screenshots taken by the non-blocking [Emulator smoke test](https://github.com/Victorious93/VictorBots/actions/workflows/emulator-smoke.yml) in CI on `main` at commit `83ada6d` (run [49314783389](https://github.com/Victorious93/VictorBots/actions/runs/49314783389), Android 11 / API 30 emulator, 320×640). They are not from a physical device, and they show the first-run state with no provider configured, so no model replies appear.

<p align="center">
  <img src="screenshots/ci-83ada6d-03-bot-editor-dca-model.png" alt="Bot editor with provider and DroidCommand model pickers" width="200" />
  <img src="screenshots/ci-83ada6d-05-teams.png" alt="Teams screen with the New team chat button" width="200" />
  <img src="screenshots/ci-83ada6d-06-jobs.png" alt="Jobs screen explaining that a job is completed only when its backend says so" width="200" />
  <img src="screenshots/ci-83ada6d-07-more.png" alt="More screen listing providers, usage and memory" width="200" />
  <img src="screenshots/ci-83ada6d-23-droidcommand-link.png" alt="DroidCommand AI same-device link screen" width="200" />
</p>
<p align="center">
  <img src="screenshots/ci-83ada6d-08-bot-packs.png" alt="Bot packs screen with the official store button" width="200" />
  <img src="screenshots/ci-83ada6d-25-official-store-loaded.png" alt="Bot packs screen after the official store loaded" width="200" />
  <img src="screenshots/ci-83ada6d-17-routines.png" alt="Routines screen with the completion notification switch off" width="200" />
  <img src="screenshots/ci-83ada6d-19-settings-providers.png" alt="Providers and policy screen" width="200" />
  <img src="screenshots/ci-83ada6d-20-memory.png" alt="Memory screen for the Chief of Staff bot" width="200" />
</p>

## Per-bot app & task access

- Each bot: an app switch per app plus a switch per task, all OFF by default, stored in settings (`BotAppAccess`, KV; schema stays v13).
- Effective permission = global tier switch AND bot's app switch AND bot's task switch; DroidCommand Allow and `requires_confirm` still apply. Per-bot switches never widen access.
- Enforced in `ActionGate.preview/execute(..., botId)` for jobs tied to a bot (`JobsScreen` passes the job's bot). Jobs not tied to a bot use only the global switches. `device.apps.list` is not per-bot gated.
- Screens: bot editor → **App & task access**; More → Capability tiers → **App & task access for one bot** (bot picker).
- Apps: Victorious Browser (8 tasks, read/navigate vs interactive) always; other apps grouped by prefix from capabilities DroidCommand listed in `discover` (e.g. future `victorsms.*`), display only.
- VictorLaunch Island (`island.*`, listed once DroidCommand reports it) is sent, not display only: its own global tier switch (off by default) and the bot's app and task switches must all be on.
- Never enabled by discover, backup import, character cards, packs or starter bots. Deleted bots' switches are cleared. Not exported in backups.

## Resource-aware job scheduling

- Before dispatch and again immediately before starting, `ResourceScheduler` compares a job's declared model and memory needs with a paired, owner-authorized device's recent capacity, thermal status, battery and charging state (stored in KV settings; schema stays v13).
- Shows why a job is waiting (low battery, not charging, cooling down, insufficient memory, model unavailable, missing or stale telemetry) and when it will be reconsidered, in the **Resource scheduling** card on the job detail screen.
- Respects deadlines, owner-selected devices (never switches to another device), existing approvals and approval expiry, and cancellations. Missing or stale measurements cannot authorize a new destination.
- Disconnect after dispatch keeps the job in `UNKNOWN` pending reconciliation so neither this phone nor a second phone can repeat the work.
- `pc-runner` `GET /capabilities` optionally reports read-only host `resources` (memory, battery/charging/mains, thermal, timestamp) without inventing missing sensors.
- Scheduling is strictly a narrowing gate: it never grants shell access, never bypasses `ActionGate`, and never grants permission to send a message.

## Compare mode (built; unit-tested only, never run on a device)

- **More → Compare bots** and direct-chat ⋮ → **Compare with another bot…** let you send one prompt to 2–3 selected bots and compare replies with honest per-bot receipts (PC, Cloud, or DroidCommand). Each receipt shows the reply time and how many approved memory items went into that bot's request as separate facts; there is no score or ranking.
- Enforces `Gateway` policy, per-reply `CloudBudget` caps, `OutsideContent` send/copy/share guards, and DroidCommand's one-outstanding-request serialization.
- **Continue in chat** seeds a new conversation for the chosen bot without modifying existing chats; **Export Markdown (redacted)…** copies or shares text-only Markdown with `Redact` on by default. Schema stays v13.

## Capability browser (built; unit-tested only, never run on a device)

- **More → Capability browser** (also **More → Capability tiers → Capability browser (read-only)**) lists, read-only, the DroidCommand companion capabilities (read-only app list, Victorious Browser's 8 ops, VictorLaunch Island ops, named Shizuku read-only / APK install / permission ops, and capabilities DroidCommand listed in `discover`, grouped by app prefix such as future `victorsms.*`), the global tier switches, the paired PC runner, provider profiles and MCP servers on this phone.
- Each row shows the source, operation, risk / approval note, global tier state, discovery state and status (Ready, Off, Unavailable, Not sent by this version, Info). **Show access for a bot…** shows effective access for that bot from `ActionGate.preview(capability, botId)`, so it matches enforcement.
- Search by text, filter by source, and filter by status (All / Ready / Off). PC runner, provider and MCP rows keep configured, discovered / tested and not yet verified apart.
- Strictly read-only: no switch is changed, nothing is sent, and nothing is contacted. Schema stays v13. Code: `CapabilityBrowser`, `CapabilityBrowserScreen`; tests: `CapabilityBrowserTest`.

## TalkBack accessibility and tablet / wide-screen layout (built; unit-tested only, never run on a device)

- Width classes from `LayoutMetrics`: Compact (under 600 dp) is the unchanged single full-width column; Medium (600–839 dp) centres a readable column up to 640 dp; Expanded (840 dp and up) centres single-pane screens up to 760 dp and shows the Bots or Teams list beside the open chat.
- Chat bubbles on wide panes are capped at a readable width (at most 560 dp); your messages align right, bot replies left.
- Compare mode reply cards: stacked on Compact, 2 columns on Medium, up to 3 on Expanded.
- TalkBack: headings are accessibility headings, buttons and chips are at least 48 dp tall, status and result lines are polite live regions, and list rows (bots, teams, jobs, More menu, capability browser) are read as one summary. Schema stays v13. Tests: `LayoutMetricsTest`, `A11yTest`.

## Self-check (built; unit-tested only, never run on a device)

- **More → Self-check** shows read-only rows: app version and VictorBots signer, Android version, DroidCommand installed / signer / COMPANION_ASSIST and COMPANION_EXEC resolution, a throwaway Keystore round-trip, database schema, HTTPS provider host, daily cloud budget, bot counts, TalkBack, width class, and the outside-content guard.
- Each row is OK, Warning, Not set up, or Failed, with one plain sentence. **Copy report** copies a redacted plain-text report to the clipboard. Nothing is sent and no setting is changed. Schema stays v13. Code: `SelfCheck`, `SelfCheckScreen`. Test: `SelfCheckTest`.
