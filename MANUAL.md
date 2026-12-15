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

More → Providers → *Add a cloud provider*. Enter the API base URL (must be `https://`, usually ending in `/v1`), the model id (or **Discover models** after saving), and the key. Notes:

* The key is stored encrypted and bound to that endpoint. **Changing the endpoint to another host deletes the key** and asks you to enter it again.
* "Context window" is what *you* set from your provider's documentation; VictorBots does not guess it. Until you set it, it assumes 4096 tokens and says so.
* Streaming, tools, images and reasoning effort are switches *you* turn on. Only what you enable is sent. **Check connection** shows what the server answered; **Live test** sends one tiny message (it shows the destination and warns that a provider may bill it). "Accepted" is not "effective": a server accepting `reasoning_effort` does not prove it did anything.
* Prices are optional, entered by you, and only produce a labelled **estimate**. For a flat subscription the number is shown as "API-equivalent, NOT a charge".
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

**Chat replies.** Finished bot replies (direct and team) render a small Markdown subset. Tap a link to see the exact address before it opens in your browser; a long-press on the reply, including on a link, opens the message menu and does not open the address. Each bubble has **Copy**; code blocks have **Copy code**. In a direct chat, **Regenerate** / **Retry** and **Edit & resend** go through the usual Send path (old messages stay hidden on the phone). Your own messages, notices, errors and text still arriving stay plain. *Not yet tried on a device.*

## 7. Jobs and approvals

Jobs tab. Create a draft (PC runner tool, DroidCommand capability, or manual note), then **Run**. States you will see: *Draft/Proposed* (nothing sent) → *Sent, no answer yet* → *Queued/Running/Awaiting approval/Completed/Failed/Cancelled* **as reported by the backend**, or *Outcome unknown*. Approvals: a PC job that needs approval waits on the runner (it expires on its own); your tap is sent to the runner. For DroidCommand, the Allow tap happens **inside DroidCommand**; VictorBots only shows the receipt. Logs are redacted and the last 2,000 lines are kept. Artifacts are downloaded only on request, verified against the runner's SHA-256, previewed as text/image only, and **never installed** (APKs: compare the checksum, then install yourself). A text artifact also has **Share text…**, which opens the normal share sheet with its text (cut at 100,000 characters); images and APKs cannot be shared from VictorBots, only saved with **Save a copy…**. *Not yet tried on a device.*

## 8. Skills, files, routines, connectors, packs, backup

* Skills: type `/repo-review` etc. in a message. Needs are informational.
* Files: 📎 in a chat. Text/source ≤ 60,000 characters (larger is refused, not cut), logs are visibly shortened keeping the end (files over 32 MB are not read), images ≤ 4 MB and only for profiles with image input switched on. PDFs, Office files, archives and APKs are refused with a reason.
* Routines: More → Routines. Created off. **Use a template** to pre-fill a phone routine (Morning brief at 08:00, Evening wrap-up at 21:00, Weekly review on Monday at 09:00, in your time zone); you can edit the name and instruction, and it is still created off until you switch it on. Each routine has a **Summary** (counts, last run, and a “This ran on this phone” / “This ran on your PC” label). Optional completion notifications are off until you accept them, the first time you switch a routine on or via the toggle on the Routines screen. On Android 13 or later that is when the app asks for notification permission, not when it starts. A notice shows the outcome and where it ran, not the model's reply. Phone notices are posted when the inexact JobScheduler run finishes. PC notices are posted when the phone next fetches that routine's history (opening its summary); the phone does not poll the PC just for notifications. See §1 for where routines run and what happens when a device is offline. *Not yet tried on a device.*
* Connectors: configure an MCP server in the runner's config (read-only tool allow-list), then More → Connectors → Load → enable for a bot. In chat: 📎 → *Read from a repository connector*. **Letting the bot call tools itself:** when you enable a connector (or later via *Let the bot call these tools*) enter the runner workspace id. Then, in chats you start, a model on a profile with **tool calls switched on** may request the connector's read-only tools (max 8 calls per message); each call is listed under the reply and what it reads is sent to that profile's provider, so prefer a PC profile. Leave the workspace empty to keep reads owner-driven. Writes and commands are never model-callable: they remain Jobs you approve.
* Backup: More → Backup. Restore previews first; default keeps your data on conflict. Keys/tokens are never in a backup, so re-enter them after restoring on a new phone.

**Bot folders.** More → Bot folders → *Choose folder…* opens Android's folder picker; pick or create a folder such as `Documents/VictorBots`. Each bot then saves into its own subfolder (`<bot-name>-<short-uid>`, created on first save): long-press a message → *Save to the bot folder*, a job artifact preview → *Save to the bot folder*, or ⋮ → *Export this conversation to the bot folder* (Markdown of what you see). Files are always new; nothing there is read, overwritten or deleted. If you remove VictorBots' access in Android settings, the screen says so and nothing is written until you choose a folder again. *Forget this folder* gives the access back and leaves saved files in place. The location is not part of backups. *Share to…* (message) and ⋮ → *Share this conversation…* open the standard share sheet with plain text. *Not yet tried on a device.*

**Home widget and quick-ask.** Long-press the home screen → Widgets → VictorBots → *Ask a bot*, long-press the VictorBots icon → *Ask a bot*, or add the **Ask a bot** tile from Quick Settings (swipe down twice → edit tiles). The widget shows one bot's name (never a message). Tap the name to pick which bot; tap **Ask…**, the shortcut or the tile to open a chat with it and the keyboard ready. The first time, with more than one bot and none chosen, you pick a bot first. Quick-ask only opens the chat: nothing is sent, and no network request is made, until you press Send; the usual policy check and confirmation dialogs then apply (for example PC-only with the PC unreachable refuses). It reuses the bot's newest conversation if that is empty, otherwise starts a new one. If the chosen bot is deleted or renamed, the chooser opens again. The widget stays on the home screen only. If the phone is locked, the tile asks you to unlock first. *Not yet tried on a device.*

**Share text to a bot / Ask a bot.** In any app, select text and choose **Ask a bot** from the selection menu (it may sit under "⋮ More"), or use Share → **Ask a bot** for plain text. Pick a bot; its chat opens with the text in the message box as a draft. Read it, add your question, and tap Send yourself: nothing is sent for you and nothing is changed in the app you came from. Turn on **Quote the text** to prefix each line with "> " (and add the subject of a share). Text longer than one message (12,000 characters) is cut with a notice at the cut. Only plain text is accepted; images and files are not. With no bots, the picker offers the four starter bots. The text is never logged. If the app is closed by Android before the chat opens, share again.

**Import a character card.** On the Bots screen tap **Import character card…** (also on More → Bot packs and in the More menu). Choose a `.json` or `.png` card file (up to 8 MB; VictorBots reads it once and keeps no access), or paste the card JSON and tap **Review pasted card**. Character Card V2, the older V1 format and simple V3 cards work. The review screen shows the name, the one-line description, the full instructions (system prompt, character, personality, scenario, opening line, final instructions, example dialogue, in that order), creator notes, alternate greetings (shown, not imported) and anything cut or left out. `{{char}}` becomes the bot's name and `{{user}}` becomes "the user". Instructions longer than 8,000 characters are cut with a notice. For a PNG card, switch on **Use this image as the bot's avatar** if you want it (shrunk to 512 pixels; avatars are never exported). Nothing is saved until you tap **Create this bot**; **Cancel** discards it. Cards are text only: nothing in them runs. Errors such as "This PNG has no character card inside" are shown in plain words. *Not yet tried on a device.*

**Bot packs.** More → Bot packs. **Load official store** lists packs in [Victorious93/victorbots-packs](https://github.com/Victorious93/victorbots-packs) at the current `main` commit (the commit SHA is shown). Or enter a public `github.com` repository, a branch, tag or full commit SHA, and a pack id, then **Review this pack…**. The review screen shows the repository, the full commit, the license, file digests and every bot's full instructions. Nothing is installed until you tap **Install**. A pack cannot include API keys or executable code, does not change your policy, and does not grant tools. Installed bots start in Approval mode. A pack routine template is added only if you apply it, and the routine stays off until you switch it on. Uninstall removes unmodified pack bots that have no chats; edited bots and chats are left. VictorBots stores no GitHub token. The format is in `docs/PACK_FORMAT.md`. *Not yet tried on a device.*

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
| Job *outcome unknown* | The connection broke after sending. Use **Check status**; if the runner has no record you may start a new job. |
| DroidCommand refuses | It must include `COMPANION_EXEC`, be paired and match the pinned certificate (More → DroidCommand link). |
| DroidCommand chat is refused or never answers | More → **Connect DroidCommand (guided setup)** checks, in order: installed, signing certificate against the pin, pairing in DroidCommand (Settings → Password pairing, then the password and **Allow** on DroidCommand's own screen), and one fixed test ask. Each failed step says how to fix it. Also on the Bots screen (first run), the DroidCommand provider card and the chat's ⇄ picker. |
| Estimated tokens | The server did not report usage; figures are labelled estimates. |

## 10. Communication bots and writing styles (developer preview — one check screen, nothing else yet)

*Victorious Framework. The engine is built and tested on a computer; **VictorBots has no screen for it yet.** This describes what it will do and the limits it already enforces.*

* **Writing style:** built only from messages **you** wrote (VictorSMS filters incoming and bot-sent text out). It records habits, such as short messages, lowercase starts, emoji, slang and sending several texts in a row. It does not train or change any model. Examples it keeps never contain links, email addresses or phone numbers.
* **Profiles:** one general profile and any number for particular people or groups. Each analysis creates a new version; you can compare versions and restore an older one (it is copied forward, nothing is lost). Profiles can be duplicated, reset, exported and imported; an exported profile carries no contacts or ids.
* **Corrections:** approving a bot's draft as-is, rejecting it or asking for another does **not** teach the style. Editing a draft teaches it only if you allowed that for the profile, or you saved the edit as an example. Quick adjustments (shorter, less formal, fewer emoji, keep my spelling, split into several messages, "never say this", "say this more") are listed and can each be removed.
* **Bots:** a new communication bot starts in **Approval** mode. One bot per conversation. You can pause one bot or all of them. These limits only decide whether a bot *asks*; permission to send is a separate grant you give in droidcommand-AI plus a rule in VictorSMS.
* **Check the connection (built, never tried on a phone):** More → DroidCommand → **Check messaging connection**. VictorBots asks DroidCommand which messaging capabilities it can offer right now and shows the answer in plain words, for example "Connected. 3 of 27 messaging capabilities are available" with the reason for each one that is not. It **sends nothing to anyone**. If DroidCommand has not allowed VictorBots yet, it says so and where to fix it (DroidCommand → Connected apps); VictorBots cannot allow itself. Before connecting, VictorBots checks that the installed DroidCommand has the signing certificate you pinned on that same screen; if not, nothing is sent.
* **See what is shared (built, never tried on a phone):** the same screen has **List conversations shared with the assistant**. It asks DroidCommand, which asks VictorSMS, and shows the titles and sizes of the saved conversations you switched on in VictorSMS ("Let my assistant read this conversation"). It reads only; nothing is sent or changed, and no AI model is involved. If DroidCommand has not allowed VictorBots to read messages, it says where to allow that (DroidCommand → Communications → Allow an app).
* **Not available yet:** screens for profiles and bots, any bot that actually uses the connection, voice messages and calls.

