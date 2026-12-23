# VictorBots 0.2.0 — owner manual

Plain rules first: **a bot's words are never proof that work happened**, **nothing leaves the phone unless your policy allows that destination**, and **only a backend's own report marks a job complete**.

## 1. Where things run (and what if that device is offline)

| Thing | Runs on | If that device is offline |
|---|---|---|
| Chat with a cloud profile | the provider's servers | Request fails with a category (timeout/unreachable). Nothing is retried. |
| Chat with a PC profile | your PC's model server | Same. Under "PC first" you may be offered a one-request cloud retry. |
| Chat via DroidCommand | this phone, then wherever DroidCommand sends it | DroidCommand missing → the request is refused; nothing assumed. |
| Team rounds, memory suggestions, summaries | each bot's own profile | A bot whose profile is unreachable reports its failure; others continue. |
| PC jobs and PC routines | your PC runner | Phone offline: they keep running; the phone shows the last reported state and catches up when it reconnects. PC offline: a job you start fails to send (you are told); a routine's scheduled time is *missed* or run once later, per its setting. |
| DroidCommand jobs | this phone, in DroidCommand, after you tap **Allow** there | DroidCommand missing/old: refused, job becomes *outcome unknown*, never repeated. |
| Phone routines | this phone, when Android wakes the app (about every 15 min at best; later in battery saver) | A run can start up to 30 minutes after its set time. Later than that (for example the phone was off), it is *missed* (or run once when it wakes). |

## 2. Provider profiles (cloud)

More → Providers → *Add a cloud provider*. The **Preset** picker at the top can fill in the base URL for OpenAI, OpenRouter, Groq, Mistral, Together AI, DeepSeek, xAI, Anthropic (Claude) or Google Gemini (choose **Custom** to type your own); **Example model IDs…** puts one of a few example model IDs in the model box. The examples are only hints from each provider's docs and can be out of date: providers rename and retire models, so check the provider's own list (after saving, **Discover models**) and type any ID you want. A preset never fills in or changes your API key, and you can edit every field afterwards; see [docs/PROVIDER_PRESETS.md](docs/PROVIDER_PRESETS.md). Otherwise enter the API base URL (must be `https://`, usually ending in `/v1`), the model id (or **Discover models** after saving), and the key. Notes:

* The key is stored encrypted and bound to that endpoint. **Changing the endpoint to another host deletes the key** and asks you to enter it again.
* "Context window" is what *you* set from your provider's documentation; VictorBots does not guess it. Until you set it, it assumes 4096 tokens and says so.
* Streaming, tools, images and reasoning effort are switches *you* turn on. Only what you enable is sent. **Check connection** shows what the server answered; **Live test** sends one tiny message (it shows the destination and warns that a provider may bill it). "Accepted" is not "effective": a server accepting `reasoning_effort` does not prove it did anything.
* Prices are optional, entered by you, and only produce a labelled **estimate**. For a flat subscription the number is shown as "API-equivalent, NOT a charge".

### Outside-content send guard

Once a conversation has taken in outside content, anything that sends its data out of VictorBots asks you first. Outside content is: attached files or images, files read from a repository connector, text shared in from another app (share sheet or *Ask a bot* text selection), web search results, MCP tool results, PC connector tool results, and instructions imported from a character card (for every chat of that bot). The chat header then shows *Outside content in this chat* with the sources.
* Chats that never took in outside content are unchanged and are not asked extra.
* Sends that already ask (cloud/PC send dialog, DroidCommand send, memory suggestions, summaries, opening a link, the MCP per-call prompt) get the warning added to that same dialog instead of a second one. The warning says why it asks, what would be sent and where it goes.
* Actions that sent without asking (team chat send, edit and resend, run again; Copy; Share to…; saving a message or conversation to the bot folder) ask first when the chat holds outside content.
* **Deny** is the default and takes focus; dismissing the dialog denies. There is no "always allow".
* The marks survive app restarts. Deleting the conversation removes them; a shared-in draft that you empty before sending is forgotten. Schema v13 adds `chats.outside` and `bots.outside` for shared-in text and character cards; attached files and tool results are read from existing rows. The stored markers are in the workspace export (no keys).
* The route guard and the daily cloud budget keep working as before. Inspired by cosmicstack-labs/mercury-agent (MIT); no code copied. *Unit-tested only; not run on a device.*

### Daily cloud budget (optional)

More → Usage & requests → **Daily cloud budget**. Set a daily token limit, a daily cost limit in USD, or both; leave a field blank to switch that limit off. Nothing is limited until you set one.

* The card shows today's direct cloud tokens and estimated cost against each limit, and says how many requests were provider-reported, estimated, unknown or (for cost) sent to a profile without prices.
* From 80% of a limit, the cloud send dialog shows a warning. At 100%, the cloud request is not sent, and the notice says where to raise or clear the limit. There is no hidden bypass.
* Cost uses the USD prices per 1M input and output tokens you entered on each cloud profile. Requests to a profile without both prices cannot be costed and are listed as unpriced.
* If a provider does not report token usage, VictorBots counts an estimate (prompt size and the reply text) and labels the total "partly estimated".
* Days follow UTC, like the daily usage list above the budget, and reset at 00:00 UTC.
* DroidCommand and PC requests are never counted or blocked by this budget.
* A request that is already running can finish past a limit; the next cloud request is then blocked. This is a limit kept by this app on this phone, not a provider billing cap.

* Provider behaviour was checked against Ollama's current documentation. OpenAI's documentation host could not be reached from the build environment, so OpenAI-specific parameters are not asserted; only the minimal request (`model`, `messages`, `stream`, and `stream_options.include_usage` when streaming) is sent by default.

## 3. Connecting your PC securely

"localhost" and "127.0.0.1" on a phone mean **the phone**. Use your PC's LAN address, VPN address (Tailscale/WireGuard) or DNS name.

1. On the PC (Ubuntu 22.04/24.04): `sudo bash pc-runner/install-ubuntu.sh --host <pc-ip-or-name> --workspace ~/work/myrepo --inference-upstream http://127.0.0.1:11434` (the last flag is only for Ollama/llama.cpp). It prints, **once**, the HTTPS address, an access token and the certificate SHA-256 fingerprint. It does not touch your firewall; allow the port only from your phone or VPN.
2. In VictorBots: *Add my PC*. Address `https://<pc>:8443/v1`, the token, and (because the installer's certificate is self-signed) the fingerprint. Only that exact certificate is trusted, only for that profile. A publicly trusted certificate (for example from `tailscale cert`) needs no fingerprint.
3. Press **Check connection**. You should see saved ✓ reachable ✓ credentials accepted ✓ model available ✓. "Real reply received" stays "not run" until you press **Live test**.

**VictorLinux (optional).** If you run VictorLinux on a PC, *Add VictorLinux PC* fills in the endpoint for you (host, port, token and certificate fingerprint are all required). See `docs/VICTORLINUX.md` for how to get the fingerprint, what capability detection does, and the runner-URL rules. A PC token is stored bound to the address **and** the certificate fingerprint: if you change either, enter the token again. After updating from an earlier 0.2.0 build, a PC profile that has a fingerprint asks for its token once more.

VictorBots never enables app-wide cleartext, never trusts all certificates, and refuses a PC profile that has no token. Ollama itself has no authentication: expose it only through the runner (or your own TLS+auth proxy), not directly on `0.0.0.0`.

**Text model ≠ execution.** A PC-hosted model only answers text. Running commands requires the runner's *jobs*, which are limited to the workspaces and commands in its config file. Provider CLIs (Claude Code, Codex, Gemini CLI) are **not** integrated; if you add one as a runner command, its login stays on the PC and VictorBots never sees it.

## 4. Policy

More → Providers → *Change policy*:

* **Cloud allowed** — any configured profile.
* **PC first, cloud only if I confirm** — PC profiles work normally. Cloud (or DroidCommand) is used only after you confirm *that one request* in a dialog. Unattended work (routing, memory, summaries, routines, team rounds) never goes to cloud.
* **PC only** — only PC profiles; cloud and DroidCommand are refused.
* **This device only** — listed but unavailable: VictorBots has no on-device model and cannot see where DroidCommand sends text.

A bot may be set stricter than your policy, never looser. Text inside messages, files, memories, skills or backups cannot change policy. Every request (allowed or refused) is listed in More → Usage with its destination.

## 5. Memory

Open a bot → ⋮ → Memory for this bot (or More → Memory). Long-press a reply → *Remember this* saves it. *Suggest memories from this chat* sends your messages to the bot's provider (policy applies, destination shown) and stores suggestions **inactive** until you accept each one. Edit, pin, search and forget at any time. Project memory is shared between bots with the same *project* name only while you switch sharing on. Memory is quoted to the model as background, not commands.

**Search chats.** On the Bots screen tap **Search chats…** (also in the More menu) to search every bot and team chat, or use ⋮ → **Search this conversation** in a chat (team chats: ⋮ → **Search this chat**). Type one or more words and tap **Search** (or the keyboard's search key). Every word must appear; words match from their start, so "deploy" also finds "deployment" but "ployment" finds nothing. Only finished messages from you and your bots are searched, not waiting replies, errors, notices or messages you replaced with Edit & resend or Regenerate. Results are newest first (up to 100) and show the bot or team, who wrote it, when, and a snippet with the match highlighted. Tap one to open the chat at that message (outlined in cyan). Keys and tokens in snippets are hidden the same way as in logs. What you type is not saved or logged; leaving the app may clear it. *Not yet tried on a device.*

**Model settings.** In the bot editor (⋮ → Edit bot), the **Model settings (HTTPS providers)** section has Temperature (0 to 2), Top P (0 to 1), Max reply tokens (1 to 200,000), Presence penalty and Frequency penalty (−2 to 2). Leave a box blank to keep the provider's own default: VictorBots then does not send that field. Type a value to send it with every request from this bot to a cloud, PC or VictorLinux provider. A value outside its range is brought into range when you save, and a message tells you. Not every provider accepts every field; if yours rejects one, clear it. If the bot's provider is DroidCommand, the editor says "Set by DroidCommand": DroidCommand chooses its own settings, and these values are never sent to it. They are included in the workspace export (they are not secrets) and copied when you clone a bot. *Not yet tried on a device or against a live provider.*

## 6. Team chats

Teams → New team chat. Pick 2–8 bots and a reply mode. Address a bot with `@Name` (this overrides mute). Limits per round (turns, hand-offs, tokens, seconds) are editable; **Stop** ends a round. Notice lines show how routing decided, what was suppressed as a duplicate, and why a round ended. A bot that cannot answer (policy, provider down, DroidCommand profile) says so and the others continue. A bot may write a ```` ```victorbots-job {...}``` ```` block; it only appears as **Review proposed job** and does nothing until you approve and run it. Finished bot replies use the same Markdown, **Copy** and (long-press) **Copy text** / **Share to…** as a direct chat. When a round has finished, the last message you sent shows **Run round again** and **Edit & resend**: the round is replaced (its messages stay hidden on the phone, they are not deleted) and a new round starts under the same policy and confirmations as any send. They are not offered while a round is running or on an older message. *Not yet tried on a device.*

**Chat replies.** Finished bot replies (direct and team) render Markdown: tables (swipe sideways when wide), quotes, task lists (☐/☑, display only), strikethrough, code blocks coloured for common languages (Java, Kotlin, JavaScript/TypeScript, C/C++, Go, Rust, Python, shell, SQL, JSON, YAML; other languages stay plain), and maths written in LaTeX shown as readable symbols (x², α, a⁄b, √x). Maths is not typeset: complex formulas may read roughly, so a maths block has **Copy LaTeX** for the original. A price such as $5 is never taken for maths. Tap a link to see the exact address before it opens in your browser; a long-press on the reply, including on a link, opens the message menu and does not open the address. Each bubble has **Copy**; code blocks have **Copy code**. In a direct chat, **Regenerate** / **Retry** and **Edit & resend** go through the usual Send path (old messages stay hidden on the phone). Your own messages, notices, errors and text still arriving stay plain. *Not yet tried on a device.*

## 7. Jobs and approvals

Jobs tab. Create a draft (PC runner tool, DroidCommand capability, or manual note), then **Run**. States you will see: *Draft/Proposed* (nothing sent) → *Sent, no answer yet* → *Queued/Running/Awaiting approval/Completed/Failed/Cancelled* **as reported by the backend**, or *Outcome unknown*. Approvals: a PC job that needs approval waits on the runner (it expires on its own); your tap is sent to the runner. For DroidCommand, the Allow tap happens **inside DroidCommand**; VictorBots only shows the receipt. Logs are redacted and the last 2,000 lines are kept. Artifacts are downloaded only on request, verified against the runner's SHA-256, previewed as text/image only, and **never installed** (APKs: compare the checksum, then install yourself). A text artifact also has **Share text…**, which opens the normal share sheet with its text (cut at 100,000 characters); images and APKs cannot be shared from VictorBots, only saved with **Save a copy…**. *Not yet tried on a device.*

## 8. Skills, files, routines, connectors, packs, backup

* Skills: type `/repo-review` etc. in a message. Needs are informational.
* Files: 📎 in a chat. Text/source ≤ 60,000 characters (larger is refused, not cut), logs are visibly shortened keeping the end (files over 32 MB are not read), images up to 24 MB and only for profiles with image input switched on: a photo is turned upright, shrunk to at most 1,568 pixels on its long side and saved again before it is sent (at most 4 MB), which also removes camera, time and location details. Files are read in the background; Send waits until they are ready. Later questions in the same chat include what you attached earlier: text files again as quoted data, and on a profile with image input the 4 newest earlier images (kept privately on the phone, never in a backup). PDFs, Office files, archives and APKs are refused with a reason.
* Routines: More → Routines. Created off. **Use a template** to pre-fill a phone routine (Morning brief at 08:00, Evening wrap-up at 21:00, Weekly review on Monday at 09:00, in your time zone); you can edit the name and instruction, and it is still created off until you switch it on. Each routine has a **Summary** (counts, last run, and a “This ran on this phone” / “This ran on your PC” label). Optional completion notifications are off until you accept them, the first time you switch a routine on or via the toggle on the Routines screen. On Android 13 or later that is when the app asks for notification permission, not when it starts. A notice shows the outcome and where it ran, not the model's reply. Phone notices are posted when the inexact JobScheduler run finishes. PC notices are posted when the phone next fetches that routine's history (opening its summary); the phone does not poll the PC just for notifications. See §1 for where routines run and what happens when a device is offline. *Not yet tried on a device.*
* Connectors: configure an MCP server in the runner's config (read-only tool allow-list), then More → Connectors → Load → enable for a bot. In chat: 📎 → *Read from a repository connector*. **Letting the bot call tools itself:** when you enable a connector (or later via *Let the bot call these tools*) enter the runner workspace id. Then, in chats you start, a model on a profile with **tool calls switched on** may request the connector's read-only tools (max 8 calls per message); each call is listed under the reply and what it reads is sent to that profile's provider, so prefer a PC profile. Leave the workspace empty to keep reads owner-driven. Writes and commands are never model-callable: they remain Jobs you approve.
* Backup: More → Backup. Restore previews first; default keeps your data on conflict. Keys/tokens are never in a backup, so re-enter them after restoring on a new phone.

**Bot folders.** More → Bot folders → *Choose folder…* opens Android's folder picker; pick or create a folder such as `Documents/VictorBots`. Each bot then saves into its own subfolder (`<bot-name>-<short-uid>`, created on first save): long-press a message → *Save to the bot folder*, a job artifact preview → *Save to the bot folder*, or ⋮ → *Export as Markdown (redacted)…* → *Save .md to the bot folder*. Files are always new; nothing there is read, overwritten or deleted. If you remove VictorBots' access in Android settings, the screen says so and nothing is written until you choose a folder again. *Forget this folder* gives the access back and leaves saved files in place. The location is not part of backups. *Share to…* (message) and ⋮ → *Export as Markdown (redacted)…* → *Share Markdown as text* open the standard share sheet with plain text.

**Export a conversation as Markdown.** In a chat, ⋮ → *Export as Markdown (redacted)…*; in a team chat, ⋮ → *Export as Markdown (redacted)…*. Pick *Copy Markdown*, *Share Markdown as text*, or (bot chats only) *Save .md to the bot folder*, then pick *Redacted (recommended): hide secrets* or *Not redacted: keep the text exactly as written*. The file starts with the bot's symbol and name (or the team members), the chat title, the export time, the number of messages and whether redaction was on. Each finished message follows under *User*, *Bot (name)* or *System*, with its time and, when the reply stored one, a short receipt of route, provider, model and tokens. Replaced, unfinished and failed messages are left out. Redacted exports replace API keys, tokens, passwords and similar values that VictorBots recognises with `[redacted]`; redaction is best effort and cannot catch every secret, so check an export before sharing it. Exports never include API keys from settings or avatar images. If the conversation contains outside content (files, shared-in text, web or browser results), VictorBots asks before copying, sharing or saving, with *Deny* focused. An export is cut at about 90,000 characters. *Not yet tried on a device.* *Not yet tried on a device.*

**Home widget and quick-ask.** Long-press the home screen → Widgets → VictorBots → *Ask a bot*, long-press the VictorBots icon → *Ask a bot*, or add the **Ask a bot** tile from Quick Settings (swipe down twice → edit tiles). The widget shows one bot's name (never a message). Tap the name to pick which bot; tap **Ask…**, the shortcut or the tile to open a chat with it and the keyboard ready. The first time, with more than one bot and none chosen, you pick a bot first. Quick-ask only opens the chat: nothing is sent, and no network request is made, until you press Send; the usual policy check and confirmation dialogs then apply (for example PC-only with the PC unreachable refuses). It reuses the bot's newest conversation if that is empty, otherwise starts a new one. If the chosen bot is deleted or renamed, the chooser opens again. The widget stays on the home screen only. If the phone is locked, the tile asks you to unlock first. *Not yet tried on a device.*

**Share text to a bot / Ask a bot.** In any app, select text and choose **Ask a bot** from the selection menu (it may sit under "⋮ More"), or use Share → **Ask a bot** for plain text. Pick a bot; its chat opens with the text in the message box as a draft. Read it, add your question, and tap Send yourself: nothing is sent for you and nothing is changed in the app you came from. Turn on **Quote the text** to prefix each line with "> " (and add the subject of a share). Text longer than one message (12,000 characters) is cut with a notice at the cut. Only plain text is accepted; images and files are not. With no bots, the picker offers the four starter bots. The text is never logged. If the app is closed by Android before the chat opens, share again.

**Import a character card.** On the Bots screen tap **Import character card…** (also on More → Bot packs and in the More menu). Choose a `.json` or `.png` card file (up to 8 MB; VictorBots reads it once and keeps no access), or paste the card JSON and tap **Review pasted card**. Character Card V2, the older V1 format and simple V3 cards work. The review screen shows the name, the one-line description, the full instructions (system prompt, character, personality, scenario, opening line, final instructions, example dialogue, in that order), creator notes, alternate greetings (shown, not imported) and anything cut or left out. `{{char}}` becomes the bot's name and `{{user}}` becomes "the user". Instructions longer than 8,000 characters are cut with a notice. For a PNG card, switch on **Use this image as the bot's avatar** if you want it (shrunk to 512 pixels; avatars are never exported). Nothing is saved until you tap **Create this bot**; **Cancel** discards it. Cards are text only: nothing in them runs. Errors such as "This PNG has no character card inside" are shown in plain words. *Not yet tried on a device.*

**Bot packs.** More → Bot packs. **Load official store** lists packs in [Victorious93/victorbots-packs](https://github.com/Victorious93/victorbots-packs) at the current `main` commit (the commit SHA is shown). Or enter a public `github.com` repository, a branch, tag or full commit SHA, and a pack id, then **Review this pack…**. The review screen shows the repository, the full commit, the license, file digests and every bot's full instructions. Nothing is installed until you tap **Install**. A pack cannot include API keys or executable code, does not change your policy, and does not grant tools. Installed bots start in Approval mode. A pack routine template is added only if you apply it, and the routine stays off until you switch it on. Uninstall removes unmodified pack bots that have no chats; edited bots and chats are left. VictorBots stores no GitHub token. The format is in `docs/PACK_FORMAT.md`. *Not yet tried on a device.*

**MCP servers on this phone.** More → MCP servers on this phone → **Add an MCP server…**. Give it a short name and the address of its MCP endpoint (often ending in `/mcp`). A server running on this phone, for example in Termux, can use `http://127.0.0.1:PORT/mcp`; anything else needs `https://`, with the certificate pin for a self-signed certificate. Add a bearer token if the server needs one. If the server needs an OAuth sign-in instead, save it without a token and tap **Sign in (OAuth)…**: VictorBots finds the server's sign-in page, opens it in your browser, and when you finish there the browser returns to VictorBots, which stores the tokens (encrypted, for that address and pin only) and refreshes them when they expire. **Sign out** deletes them. VictorBots never sees your password. The sign-in page and the token address are checked by your policy, so a cloud sign-in server is refused on PC only. Then **Choose tools for a bot…**: VictorBots asks the server for its tools and you tick the ones that bot may use; tools the server marks read-only can also be set to run without asking. During a chat you started, on a provider profile with tool calls on, the bot may call those tools. Every other call shows **Run this tool?** with the exact arguments; tap **Run once** or **Don't run**. Keep the chat open: if you leave, do not answer within two minutes, or tap Stop, the call does not run. Your policy decides each server (this phone or your home network counts as your PC). **Remove** deletes the server's token and every bot's permission. *Not yet tried on a device or against a real MCP server.*

**Web search.** More → Web search. Pick an engine first: **Use Tavily (free, no account)** sends searches to api.tavily.com in its keyless mode, which is free and rate-limited; **Add my free Tavily key…** raises the limit to Tavily's free plan (1,000 searches a month, no card; create the key at tavily.com). **Use my SearXNG…** sends them to your own SearXNG instead (turn on the JSON format in its `settings.yml`, `search.formats: [html, json]`; add the certificate pin for a self-signed certificate). Then switch on the bots that may search. A bot searches only in chats you start and only on a provider profile with tool calls on; the send dialog names the engine, and each search is listed under the reply. Only the words the bot searches for leave the phone. Your policy applies to every search: under "PC only" only a SearXNG on your home network is used, under "PC first" a cloud engine needs your confirmation for that message. **Try a search…** checks the engine without a bot. *Not yet tried on a device or against the real engines.*

### Job destination and usage preview (read-only)

Before a request or job starts, VictorBots shows where it would go and what it may cost. You see this in three places:

* the chat send dialog, for PC, cloud and DroidCommand chats, under *Route preview*;
* Jobs → an unfinished job → **Route preview**;
* More → Usage & requests → **Job destination and usage preview (read-only)**. Pick a bot.

The preview shows:

* **Destination**: on this phone (DroidCommand), a named PC, or a named cloud provider. If no provider is configured, it reads *unknown*.
* **Paid cloud usage**: a metered cloud provider is *known paid cloud*. Subscription and self-hosted profiles say so, and self-hosted is never shown as zero cost. For DroidCommand it reads *unknown*, because DroidCommand decides where text goes.
* **Price**: your entered rates per 1M tokens, labelled as an estimate basis, or *unknown* if you entered none.
* **Remaining daily cloud budget**: shown when you set a daily token or cost limit. If no limit is set it says *not set*. Requests with unknown usage are noted, because less may remain.

After a run, a **receipt** shows the actual destination recorded with the reply and the provider-reported tokens. You see it in the chat footer under the last reply, on the Usage card for the bot's latest finished reply, and on a finished job. Local receipts (DroidCommand, PC) and cloud receipts are labelled differently. Usage the provider did not report reads *unknown*, never zero. Providers do not report charges to VictorBots, so **Actual charge** reads *unknown*.

Showing a preview sends nothing, changes no provider and starts no job. Starting a request or job is separate from allowing paid cloud use: the existing send confirmation is still what allows a paid cloud request. If policy or the daily cloud budget blocks the route, or the route changed since it was shown, it never counts as allowed paid cloud use.

### PC session status by bot (read-only)

More → Usage & requests → **PC session status by bot (read-only)**. Pick a bot. The card shows that bot's latest saved PC job: host (from the job's PC profile), model, job state and update time.

* PC job records do not store a model, so **Model** is always *unknown*. It is never guessed.
* A state the PC runner reported is a snapshot from the last time this phone heard from the PC. It is labelled **stale**, because opening the card never asks the PC. States that the PC runner did not report (for example a draft) say so.
* If no PC profile is configured any more, the PC profile for jobs was switched, or the job's own PC profile is gone, the old status is cleared and every field reads *unknown*.
* A bot with no saved PC job reads *unknown*. One bot never sees another bot's record.
* Opening the card or picking a bot sends nothing, changes no provider and starts or retries no job. The bot you pick is remembered only while the screen is open.

### Voice (More → Voice)

Off until you turn it on, each part separately, after a screen that explains the privacy trade-off. **Dictation** shows a 🎤 button beside the paperclip; it opens your phone's own speech recognizer, and the words it returns appear in the message box for you to correct. VictorBots has no microphone permission and never records you. Nothing is sent until you press Send, and then your usual policy and confirmations apply. **Read aloud** adds a button to each finished reply and speaks it when you tap it. If the button reports no recognizer or no voice, install or enable one in Android settings. Team chats have the same two buttons.

## 9. Troubleshooting

| Symptom | Likely cause / action |
|---|---|
| "TLS failed … pinned fingerprint" | The PC's certificate changed. Re-run the installer or paste the new fingerprint. |
| "Host unreachable" | Wrong address, phone not on the same network/VPN, firewall, runner not running (`systemctl status victorbots-runner`). |
| "Authentication rejected" | Wrong token. Tokens are shown once; generate a new config token with `victorbots_runner.py --hash-token`. |
| "Model unavailable" | Pick from **Discover models** or type the exact id. |
| "Nothing was sent" with a policy sentence | Policy refused it. Change the policy or the bot's profile on purpose. |
| Job says "Waiting to dispatch" or "Blocked by scheduler" | The job's resource scheduling check saw low battery, cooling down, missing/stale telemetry, insufficient memory, a missing model, an expired deadline/approval, or an owner-selected device that is unavailable. Open the job's **Resource scheduling** card to see why it is waiting and when it will be reconsidered, or tap **Refresh PC capacity (read-only)**. |
| Job *outcome unknown* | The connection broke after sending. Use **Check status**; if the runner has no record you may start a new job. |
| DroidCommand refuses | It must include `COMPANION_EXEC`, be paired and match the pinned certificate (More → DroidCommand link). |
| Victorious Browser job says "switched off" | Turn on **Victorious Browser** under More → Capability tiers (off by default; `discover` never turns it on). For click/type/submit, approve in Victorious Browser first, then tap **I approved in Victorious Browser — retry with confirmId**. |
| Job says "App & task access: bot … is not allowed to use …" or "the task … is off for this bot" | That bot's own app or task switch is off (all off by default). Open the bot's editor → **App & task access** (or More → Capability tiers → **App & task access for one bot**), turn on **Allow this bot to use <App>**, then the task. The global switch under More → Capability tiers must also be on. |
| DroidCommand chat is refused or never answers | More → **Connect DroidCommand (guided setup)** checks, in order: installed, signing certificate against the pin, pairing in DroidCommand (Settings → Password pairing, then the password and **Allow** on DroidCommand's own screen), and one fixed test ask. Each failed step says how to fix it. Also on the Bots screen (first run), the DroidCommand provider card and the chat's ⇄ picker. |
| Estimated tokens | The server did not report usage; figures are labelled estimates. |
| "Daily cloud budget reached, so this cloud request was not sent." | Today's direct cloud usage reached a daily limit you set. Raise or clear the limit in More → Usage & requests → Daily cloud budget, use a DroidCommand or PC bot, or wait for 00:00 UTC. |

## 10. Communication bots and writing styles (developer preview — one check screen, nothing else yet)

*Victorious Framework. The engine is built and tested on a computer; **VictorBots has no screen for it yet.** This describes what it will do and the limits it already enforces.*

* **Writing style:** built only from messages **you** wrote (VictorSMS filters incoming and bot-sent text out). It records habits, such as short messages, lowercase starts, emoji, slang and sending several texts in a row. It does not train or change any model. Examples it keeps never contain links, email addresses or phone numbers.
* **Profiles:** one general profile and any number for particular people or groups. Each analysis creates a new version; you can compare versions and restore an older one (it is copied forward, nothing is lost). Profiles can be duplicated, reset, exported and imported; an exported profile carries no contacts or ids.
* **Corrections:** approving a bot's draft as-is, rejecting it or asking for another does **not** teach the style. Editing a draft teaches it only if you allowed that for the profile, or you saved the edit as an example. Quick adjustments (shorter, less formal, fewer emoji, keep my spelling, split into several messages, "never say this", "say this more") are listed and can each be removed.
* **Bots:** a new communication bot starts in **Approval** mode. One bot per conversation. You can pause one bot or all of them. These limits only decide whether a bot *asks*; permission to send is a separate grant you give in droidcommand-AI plus a rule in VictorSMS.
* **Check the connection (built, never tried on a phone):** More → DroidCommand → **Check messaging connection**. VictorBots asks DroidCommand which messaging capabilities it can offer right now and shows the answer in plain words, for example "Connected. 3 of 27 messaging capabilities are available" with the reason for each one that is not. It **sends nothing to anyone**. If DroidCommand has not allowed VictorBots yet, it says so and where to fix it (DroidCommand → Connected apps); VictorBots cannot allow itself. Before connecting, VictorBots checks that the installed DroidCommand has the signing certificate you pinned on that same screen; if not, nothing is sent.
* **See what is shared (built, never tried on a phone):** the same screen has **List conversations shared with the assistant**. It asks DroidCommand, which asks VictorSMS, and shows the titles and sizes of the saved conversations you switched on in VictorSMS ("Let my assistant read this conversation"). It reads only; nothing is sent or changed, and no AI model is involved. If DroidCommand has not allowed VictorBots to read messages, it says where to allow that (DroidCommand → Communications → Allow an app).
* **Not available yet:** screens for profiles and bots, any bot that actually uses the connection, voice messages and calls.

