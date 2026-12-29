# First phone-run verification checklist

This is a step-by-step checklist for the **first run of VictorBots 0.2.0 on a real Android phone** (and, optionally, a tablet). It is a checklist only. **It has not been run on a physical phone or tablet.** Everything in this repository so far was checked by JVM unit tests, the SDK build, and the CI emulator smoke test. See [VERIFICATION.md](../VERIFICATION.md).

Tick **pass** or **fail** for each step and write what you actually saw in **notes**. A step that you skip is not a pass.

Menu names below are the labels in the 0.2.0 source on `main`. If a label on your build is different, write the label you saw in **notes** and mark the step **fail**.

## 1. Prerequisites

| # | Action | Expected result | Result |
|---|---|---|---|
| 1.1 | Confirm the phone's Android version (Settings → About phone). | Android 9 (API 28) or newer. VictorBots does not need root. | [ ] pass / [ ] fail / notes: |
| 1.2 | Note whether **DroidCommand AI** (package `ai.droidcommand.app`) is installed. Both are valid starting points. | Installed, or not installed. If it is not installed, the DroidCommand steps in section 6 should say so plainly and the rest of the app should still work. | [ ] pass / [ ] fail / notes: |
| 1.3 | Optional: have an API key for one OpenAI-compatible HTTPS provider ready, entered only on the phone. Do not paste it into notes, chat, or screenshots. | A key is available, or you skip the HTTPS provider section. | [ ] pass / [ ] fail / notes: |
| 1.4 | Optional: `adb` on a computer, for installing the APK and reading the signer. | `adb devices` lists the phone, or you install the APK from the phone itself. | [ ] pass / [ ] fail / notes: |
| 1.5 | Get `VictorBots-0.2.0-debug.apk`: the `VictorBots-debug-apk` artifact from the [Android CI workflow](https://github.com/Victorious93/VictorBots/actions/workflows/android.yml), or build it with `bash scripts/build-sdk.sh`. There is no GitHub Release yet. | The file is named `VictorBots-0.2.0-debug.apk`. | [ ] pass / [ ] fail / notes: |

## 2. Install and verify the signer

| # | Action | Expected result | Result |
|---|---|---|---|
| 2.1 | Before installing, run `apksigner verify --print-certs VictorBots-0.2.0-debug.apk` (or install with `adb install VictorBots-0.2.0-debug.apk`). | Verification succeeds. The signer SHA-256 is the VictorBots debug signer: `23:CE:FC:35:FA:9B:8C:E1:F5:D3:CC:E7:B1:89:AA:34:0F:F6:50:51:83:4C:C8:99:6E:AD:A0:8D:6A:0F:5B:82`. This is the public development key, not a production release key. | [ ] pass / [ ] fail / notes: |
| 2.2 | If the fingerprint differs, stop and do not install. | A different fingerprint is a **fail**. Record the fingerprint you saw (a fingerprint is not a secret) and do not continue with that APK. | [ ] pass / [ ] fail / notes: |
| 2.3 | Install the APK on the phone and open **VictorBots**. | The app installs and opens without a crash. | [ ] pass / [ ] fail / notes: |

## 3. First launch, theme, and starter bots

| # | Action | Expected result | Result |
|---|---|---|---|
| 3.1 | Look at the first screen, the **Bots** tab. | Dark neon theme: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. No white backgrounds on the main screens. | [ ] pass / [ ] fail / notes: |
| 3.2 | Read the bot list. | The four starter bots are there: **Chief of Staff**, **Android Engineer**, **QA Auditor**, **Knowledge Keeper**. | [ ] pass / [ ] fail / notes: |
| 3.3 | Check the language of labels, buttons, and messages you open. | English only. | [ ] pass / [ ] fail / notes: |
| 3.4 | If DroidCommand is not set up, look for the first-run **Connect DroidCommand** card on the Bots screen. | The card offers the guided setup, or it is absent because DroidCommand is already connected. It does not block using the app. | [ ] pass / [ ] fail / notes: |

## 4. Create and edit a bot

| # | Action | Expected result | Result |
|---|---|---|---|
| 4.1 | On the Bots tab, tap **＋  Create a bot**. Fill in a name, description, instructions, and a symbol. Save. | The editor title is **Create a specialist**. After **Save**, the new bot appears in the Bots list. | [ ] pass / [ ] fail / notes: |
| 4.2 | Open that bot and edit it (chat menu **Bot & conversations** → **Edit bot (provider, model, policy)**, or the bot editor). Change the description and save. | The editor title is **Edit bot**. The change is kept after you leave and reopen the bot. | [ ] pass / [ ] fail / notes: |
| 4.3 | Optional: attach an avatar image. | The avatar shows on the bot. It is not required. | [ ] pass / [ ] fail / notes: |

## 5. Persistent chats and chat search

| # | Action | Expected result | Result |
|---|---|---|---|
| 5.1 | Open a bot's chat, type a draft, and leave without sending. Reopen the same chat. | The unsent draft is still there. | [ ] pass / [ ] fail / notes: |
| 5.2 | Send a short message, leave the app, and reopen the chat. | The sent message is still in that conversation. Other bots' chats stay separate. | [ ] pass / [ ] fail / notes: |
| 5.3 | Start a second conversation with the same bot (chat menu **Bot & conversations** → **New conversation**). | A separate conversation opens. The first conversation is still in **Conversation history**. | [ ] pass / [ ] fail / notes: |
| 5.4 | Search: Bots screen → **Search chats…**, or **More → Search chats**. Also try chat menu → **Search this conversation**. | Results show the bot, a highlighted snippet, and the time. Tapping a result opens that chat at the message. | [ ] pass / [ ] fail / notes: |

## 6. DroidCommand COMPANION_ASSIST path

Same phone only. VictorBots asks DroidCommand AI for **text replies**. It does not run device tools.

| # | Action | Expected result | Result |
|---|---|---|---|
| 6.1 | Open **More → Connect DroidCommand (guided setup)**. The same wizard is also on the Bots screen first-run card, the DroidCommand provider card, and the chat's ⇄ picker. | Four checks, in order: **DroidCommand AI installed**, **Signing certificate matches the pin**, **DroidCommand lets VictorBots in (paired, Allow tapped)**, **Test reply**. | [ ] pass / [ ] fail / notes: |
| 6.2 | If DroidCommand is **not** installed, read step 1 of the wizard. | It says DroidCommand is not installed and offers **Get DroidCommand AI**. Nothing is sent. | [ ] pass / [ ] fail / notes: |
| 6.3 | If DroidCommand **is** installed, read the signer step. The default pin is `88:00:51:A6:D9:5D:38:DD:8D:81:E1:93:1E:17:05:48:03:87:D5:93:C3:09:43:53:99:68:E6:EF:11:A0:C8:4D`. | The step passes only when the installed DroidCommand is signed by that pin. | [ ] pass / [ ] fail / notes: |
| 6.4 | **Negative check, mismatched signer.** Only if you can do it safely: compare the fingerprint shown for the installed DroidCommand with the pin, using **Compare fingerprints**. Do not replace the pin just to make the check pass. If you cannot install a differently signed DroidCommand, mark this step skipped and say so. | A mismatch reads like: "The installed DroidCommand is signed by …, not by the trusted …. VictorBots sends nothing to it." The step is **Needs a fix**. No request is sent. A match is the opposite: the step passes. | [ ] pass / [ ] fail / notes: |
| 6.5 | Complete pairing in DroidCommand itself (Settings → Password pairing, then the password and **Allow** on DroidCommand's own screen), then return to the wizard. | The pairing step passes only after DroidCommand has allowed VictorBots. VictorBots cannot allow itself. | [ ] pass / [ ] fail / notes: |
| 6.6 | Tap **Send test ask**. | One fixed test ask is sent. The reply is text. | [ ] pass / [ ] fail / notes: |
| 6.7 | While a DroidCommand request is still waiting, try to send another one. | The second request is refused with a message like "A DroidCommand request is already waiting. Finish it first." One outstanding request at a time. | [ ] pass / [ ] fail / notes: |
| 6.8 | In a normal bot chat that uses DroidCommand, send a short message. | The reply is text only. VictorBots does not execute tools or phone actions. | [ ] pass / [ ] fail / notes: |

## 7. Optional HTTPS OpenAI-compatible provider

Skip this section if you have no provider key. Skipping is not a pass.

| # | Action | Expected result | Result |
|---|---|---|---|
| 7.1 | Open **More → Providers, policy & connection tests** → **Add a cloud provider**. Open the **Preset** picker. | Presets include OpenAI, OpenRouter, Groq, Mistral, Together AI, DeepSeek, xAI, Anthropic (Claude), Google Gemini, Cerebras, and Custom. A preset fills the base URL only. It never fills the API key. | [ ] pass / [ ] fail / notes: |
| 7.2 | Enter the HTTPS base URL, model id, and key. Save. Do not write the key in notes. | The base URL must be `https://`. The key is stored with the Android Keystore and is bound to that endpoint. The key is not shown back in full. | [ ] pass / [ ] fail / notes: |
| 7.3 | Use **Check connection**, then send one short chat message on that provider. | A text reply comes back, or a plain error. A redirect is refused ("Redirect refused") and the key is not reused on the redirected host. | [ ] pass / [ ] fail / notes: |
| 7.4 | Optional: **More → Usage & requests → Daily cloud budget**. Set a small daily token or USD limit, then clear it afterwards. | The limit is off while the fields are blank. At 100% a further direct cloud request is not sent, and the notice says how to raise or clear the limit. DroidCommand and PC requests are not counted. | [ ] pass / [ ] fail / notes: |

## 8. Outside content, share-in, character cards, and Markdown export

| # | Action | Expected result | Result |
|---|---|---|---|
| 8.1 | In another app, select plain text and choose **Ask a bot**, or share plain text to VictorBots. Pick a bot. | The text opens as an unsent draft in that bot's chat. Nothing is sent until you press Send. | [ ] pass / [ ] fail / notes: |
| 8.2 | In a chat that has taken in outside content (shared-in text, an attachment, or a character card), try to send, copy, or share. | VictorBots asks first, names the source and where the data would go, and **Deny** is the default. Dismissing the dialog denies. A chat that never took in outside content is not asked extra. | [ ] pass / [ ] fail / notes: |
| 8.3 | Bots screen → **Import character card…** (also **More → Bot packs**). Choose a small Character Card V1, V2, or simple V3 `.json` or `.png`, or paste JSON and tap **Review pasted card**. | A review screen shows the fields. Nothing is saved until **Create this bot**. **Cancel** discards it. | [ ] pass / [ ] fail / notes: |
| 8.4 | In a chat menu **Bot & conversations** → **Export as Markdown (redacted)…**. | Markdown export with redaction on by default. If the chat holds outside content, the export asks first. The export is text only. | [ ] pass / [ ] fail / notes: |

## 9. Compare mode, capability browser, app access, and allowed accounts

| # | Action | Expected result | Result |
|---|---|---|---|
| 9.1 | **More → Compare bots**, or chat menu → **Compare with another bot…**. Send one prompt to 2 bots. | Reply cards appear side by side (stacked on a phone-width screen). Each bot keeps its own receipt. | [ ] pass / [ ] fail / notes: |
| 9.2 | **More → Capability browser**. Use **Show access for a bot…**. | A read-only list. Nothing is switched, sent, or contacted. The per-bot view shows that bot's effective access. | [ ] pass / [ ] fail / notes: |
| 9.3 | Open a bot's editor → **App & task access** (also **More → Capability tiers → App & task access for one bot**). | Every app and task is off for every bot until you allow it. Turning a switch on changes only that bot. | [ ] pass / [ ] fail / notes: |
| 9.4 | On the same screen, open **Allowed accounts…** for one app. Save a list, then **Clear**. | An empty list adds no extra restriction. A non-empty list blocks a request that does not name an allowed account, profile, or SIM slot, with a plain "Blocked: …" reason. Clearing returns to "any account". Do not put real phone numbers or email addresses in your notes. | [ ] pass / [ ] fail / notes: |

## 10. Jobs, resource-aware scheduling, and the optional PC runner

| # | Action | Expected result | Result |
|---|---|---|---|
| 10.1 | Open the **Jobs** tab. Tap **＋  New job** and save a manual draft. | The job is a draft. Nothing is sent until **Run**. A job is completed only when its backend reports completion. | [ ] pass / [ ] fail / notes: |
| 10.2 | Open the job and find the **RESOURCE SCHEDULING (read-only)** card. Optional: **Edit schedule requirements…**. | The card says why a job is waiting, or that nothing blocks it. Missing measurements do not authorize a send. | [ ] pass / [ ] fail / notes: |
| 10.3 | Optional PC runner: only if you already run `pc-runner/` on your PC. | The phone can reach the runner over HTTPS, or the job fails with a plain unreachable error. Skip if you have no PC runner. | [ ] pass / [ ] fail / notes: |

## 11. Bot packs

| # | Action | Expected result | Result |
|---|---|---|---|
| 11.1 | **More → Bot packs** → **Load official store**. | The official `Victorious93/victorbots-packs` store lists **14** packs at the shown `main` commit. | [ ] pass / [ ] fail / notes: |
| 11.2 | Open **Review this pack…** for one pack. Do not tap **Install** unless you want those bots. | The review shows the repository, the full commit, the license, file digests, and every bot's instructions. Nothing is installed until **Install**. | [ ] pass / [ ] fail / notes: |

## 12. TalkBack and tablet or wide-screen layout

| # | Action | Expected result | Result |
|---|---|---|---|
| 12.1 | Turn on TalkBack and move through the Bots list, a chat, Jobs, and More. | Headings are announced as headings. Buttons and chips are large enough to tap (at least 48 dp). A list row is read as one summary. Status and error lines are announced without moving focus. | [ ] pass / [ ] fail / notes: |
| 12.2 | Turn TalkBack off afterwards. | Normal touch use is unchanged. | [ ] pass / [ ] fail / notes: |
| 12.3 | Optional tablet or wide screen, or a phone in landscape if it is at least 600 dp wide. | Medium width (600–839 dp) centres a readable column. Expanded width (840 dp and up) can show the Bots or Teams list beside the open chat. Compare reply cards use 2 columns on Medium and up to 3 on Expanded. On a phone under 600 dp, the single column is unchanged. | [ ] pass / [ ] fail / notes: |

## 13. Workspace JSON export

| # | Action | Expected result | Result |
|---|---|---|---|
| 13.1 | **More → Backup & restore** → **Export workspace (version …)**. Save the JSON somewhere private. | The file is created. | [ ] pass / [ ] fail / notes: |
| 13.2 | Open the JSON and look for API keys and avatar image bytes. Do not paste the file into a report. | No API keys or tokens, and no avatar image bytes. Delete the file afterwards if you do not need it. | [ ] pass / [ ] fail / notes: |

## 14. Self-check

| # | Action | Expected result | Result |
|---|---|---|---|
| 14.1 | Open **More → Self-check**. | A read-only list of rows. Each row has a label, a status (OK, Warning, Not set up, or Failed), and a one-line explanation. Nothing is sent, DroidCommand is not started, and no setting changes. | [ ] pass / [ ] fail / notes: |
| 14.2 | Read the DroidCommand rows. | If DroidCommand AI is not installed, those rows say **Not set up**. If it is installed and the signer does not match the pin, the signer row says **Failed**. | [ ] pass / [ ] fail / notes: |
| 14.3 | Tap **Copy report** and paste the report into your results. | The clipboard has a plain-text report. It has no API keys, account ids, chat content, or bot instructions. Do not paste a provider key. | [ ] pass / [ ] fail / notes: |

## How to report results back

Send a short report. Include:

- Phone model, Android version, and whether it was a phone or a tablet.
- VictorBots version (`0.2.0`) and the APK signer SHA-256 you read with `apksigner`.
- Whether DroidCommand AI was installed, and the DroidCommand signer fingerprint you saw, if you checked it.
- For each step number: pass, fail, or skipped, plus what you saw.
- Any label that did not match this checklist.

Do not include:

- API keys, tokens, pairing passwords, or provider secrets.
- Screenshots that show a key, a token, or a password field.
- Real phone numbers, email addresses, or account ids. Use a made-up label instead.

This checklist being written is not a device result. A step counts only after it was tried on the phone.

## Reply practice

- [ ] In a direct chat open the menu and practice as the bot. Skip a reply and verify it is absent from memory and history.
- [ ] Approve one fictional reply. Check the switch resets, only this bot can retrieve it and deleting it removes it. Check that the original draft is unchanged.
