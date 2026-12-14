<div align="center">

<img src="docs/assets/banner.jpg" alt="VictorBots — Your AI crew. In your pocket. Part of the Victorious Framework fleet" width="1280" />

# VictorBots

**Your AI crew. In your pocket.** An independent Android workspace for specialised AI bots.

Works on its own; fleet integration (droidcommand-AI) is optional

<p>
  <img src="https://img.shields.io/badge/Version-0.2.0_debug-00E5FF?style=flat-square&labelColor=0B0F1A" alt="Version 0.2.0 development build" />
  <a href="https://github.com/Victorious93/VictorBots/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Victorious93/VictorBots/android.yml?branch=main&style=flat-square&label=CI&labelColor=0B0F1A&color=00E5FF" alt="Android CI status" /></a>
  <img src="https://img.shields.io/badge/Android-9%2B_(API_28)-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="Android 9 and newer (API 28)" />
  <a href="https://victorious-framework.pages.dev"><img src="https://img.shields.io/badge/Fleet-Victorious_Framework-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="Victorious Framework fleet" /></a>
</p>

</div>

Version **0.2.0** is a **development build** for Android 9 (API 28)+. No root. Native Java, SQLite, Android Keystore, HTTPS. No third-party runtime libraries.

VictorBots owns bot profiles, conversations, team coordination, memory controls and result presentation. [DroidCommand AI](https://github.com/Victorious93/droidcommand-AI) owns Android device execution and its permission boundary. A PC (the optional **PC runner** in `pc-runner/`) can own heavy inference and development work.

> Read **[MANUAL.md](MANUAL.md)** for setup, security, backup and troubleshooting. Read **[VERIFICATION.md](VERIFICATION.md)** for exactly what was and was not tested. Anything not listed there as verified is not claimed.

## Features

| Area | Behaviour |
|---|---|
| **Look** | Fleet neon theme: dark surfaces only, background `#0B0F1A`, cyan `#00E5FF` for primary actions and links, magenta `#FF2BD6` for secondary accents, English-only UI. Colours live in `Ui.java` and `res/values/colors.xml`; `tests/jvm/ThemeTest.java` fails on light backgrounds, the old lime/olive colours or low text contrast. Checked on an Android 9 (API 28) emulator only, not a physical device. |
| **Chat** | Replies render a small Markdown subset (bold, italic, inline code, code blocks, lists, headings, `http`/`https` links; no HTML), including mixed emphasis such as `**bold *it***`. Links open only when tapped, after a dialog that shows the exact address; a long-press on a link opens the message menu instead. Each bubble has a **Copy** button (code blocks have **Copy code**). The last reply can be **Regenerated** (or **Retried** after a failure) and the last message **Edited and resent**: the replaced messages stay on the phone, hidden, and leave every later prompt. Both go through the same policy gateway and confirmations as a normal send. The same Markdown and Copy apply in team chats, and the last owner message of a finished team round can be **Run again** or **Edited and resent** the same way (the replaced round stays hidden on the phone). *Unit-tested only for the follow-ups, never run on a device.* |
| **Providers** | Several named profiles: cloud (OpenAI-compatible HTTPS) and PC (authenticated HTTPS). Each bot inherits the default or picks its own profile **and** model. Model discovery when the server supports it; manual id otherwise. Keys are encrypted with Android Keystore and cryptographically bound to *profile + endpoint origin*: editing an endpoint can never send the old key to a new host. |
| **Policy** | Owner policy (`Cloud allowed` / `PC first, cloud only if I confirm` / `PC only`; `This device only` is shown but unavailable). Enforced in **one place** (`Gateway`) for every kind of request: chat, routing, memory suggestions, summaries, routines, team turns, diagnostics, fallback. A bot can only make policy *stricter*. Background work never falls back to cloud. |
| **Diagnostics** | Five separate states: configuration saved · host reachable · credentials accepted · model available · **real reply received**. Owner-initiated live test names the destination and possible cost. Categorised errors (timeout, TLS, auth, model unavailable, malformed, unsupported). Requested vs server-reported model, tokens in/out (`unknown` when not reported), latency, first-token time. Capabilities shown as *configured / advertised / tested*. |
| **Context** | Token-aware budget per profile (your configured window; chars-per-token learned from the server's own reported usage). Reply space reserved; omitted turns counted and shown. Instructions and your message are never silently clipped: if they cannot fit, nothing is sent. |
| **Memory** | Per bot, editable, searchable (SQLite FTS4), deletable, with provenance. Optional project-shared memory (off by default). Suggestions are inert until you accept them and are produced only through the policy gateway. |
| **Teams** | Group chats with @mentions, mute, reply modes (mentions only / Chief of Staff routing / all / developer→QA review). Finished bot replies use the same Markdown subset and **Copy** as a direct chat; a long-press offers Copy text or Share to…. Every round is capped by turns, tokens, time and hand-off depth, has a Stop button, suppresses duplicate answers, survives rotation and process death. Bot messages are untrusted text: they cannot change policy, grant anything or start work. |
| **Jobs** | Persistent records with correlation ids, states reported by the backend (queued / running / awaiting approval / completed / failed / cancelled), redacted bounded logs, artifacts with SHA-256 verification, safe previews. **Completion only ever comes from a backend report.** Uncertain sends become *outcome unknown* and are never repeated automatically. |
| **VictorLinux preset (optional)** | *More → Providers → Add VictorLinux PC*: host + port (default 8080), `https://<host>:<port>/v1`, model `victor-local`, token **and** certificate pin required, optional capability detection and an optional separate runner URL. Opt-in; see `docs/VICTORLINUX.md`. **Not verified against a live VictorLinux gateway or on a device** (see `VERIFICATION.md`). |
| **PC runner** | Small authenticated HTTPS service (`pc-runner/`, Python stdlib): explicit workspaces, owner-defined commands only, approvals with expiry, cancellation, per-workspace write lock (or git-worktree isolation), routines, inference pass-through, optional read-only MCP bridge. |
| **DroidCommand** | Text chat via `COMPANION_ASSIST` (unchanged). Execution via the **new separate `COMPANION_EXEC` contract** implemented in the droidcommand-AI repo (branch `feature/companion-exec-contract`). VictorBots has no approve button of its own. |
| **Skills & files** | Four bundled workflows (repo review, APK crash diagnosis, release prep, project plan) plus your own, with versions and declared needs; a skill is only text and grants nothing. Attach text/source/logs/images through the document picker with size/type limits; unsupported formats (PDF, Office, archives) are refused with a reason. File content is quoted as untrusted data. |
| **Bot packs** | More → Bot packs: install from the official `Victorious93/victorbots-packs` store or a public GitHub repository, pinned to a commit, after a review screen that shows the source, digest, license and full instructions. Packs are text (and optional images) only: no keys, no tools, no policy change. Installed bots start in Approval mode; routine templates stay off until you apply them. *Unit-tested only, never run on a device.* |
| **Bot folders & sharing** | More → Bot folders: pick one folder with the system picker; each bot writes new files only into its own `<bot-name>-<short-uid>` subfolder (*Save to the bot folder* for a message or job artifact, *Export this conversation*). Nothing is written without a folder; a removed grant is detected; no storage permission; never read, overwritten or deleted. *Share to…* uses the standard Android share sheet (text). *Unit-tested only, never run on a device.* |
| **Home widget & quick-ask** | Add the VictorBots widget (pinned bot name + **Ask…**), long-press the app icon → *Ask a bot*, or add the **Ask a bot** Quick Settings tile (swipe down twice → edit tiles). All three only open the chat for that bot with the keyboard up; the widget shows no messages and makes no network request, and nothing is sent until you press Send (policy and confirmations as usual). Tap the widget's bot name to choose another bot. *Unit-tested only, never run on a device.* |
| **Voice** | More → Voice: two separate opt-ins, both off by default. **Dictation** opens your phone's own speech recognizer and puts the text in the message box to edit; VictorBots never records you and holds no microphone permission, and nothing is sent until you press Send. **Read aloud** speaks a reply you tap. The recognizer and speech engine belong to other apps and may use servers; VictorBots cannot check. *Unit-tested only, never run on a device.* |
| **Backup** | Versioned export (v2); restore with preview, conflict handling (keep mine / add copies), validation, one transaction, integrity check. Never exports keys, avatars, logs or policy. Reads 0.1.0 (v1) backups. |
| **Routines** | Opt-in, created switched off. Ready-made templates (Morning brief, Evening wrap-up, Weekly review) pre-fill a phone routine that stays off until you switch it on. PC routines run on the PC runner's clock (continue when the phone is offline). Phone routines use Android's inexact JobScheduler (≈15 min at best) and the same policy. A run is *succeeded* only after its work finished. Optional completion notifications (off until you accept them) name the outcome and whether the run was on this phone or your PC; they do not include the model's reply. Each routine has a summary beyond the run history. On Android 13+ the app asks for `POST_NOTIFICATIONS` only when you opt in, never at launch. *Unit-tested only, never run on a device.* |
| **Connectors** | Read-only access through MCP servers *your PC runner is configured to expose*, enabled per bot, revocable. Owner-driven attach, or (opt-in per bot, workspace chosen by you) the bot's model can call the allow-listed read-only tools itself, bounded and listed under each reply. No write/exec tools. VictorBots installs nothing. *Model-driven calls: unit-tested only, not run on a device or with a real model.* |
| **Communication agents (preview)** | Writing-style profiles from your own messages (versions, rollback, corrections that never learn from unapproved AI text), per-conversation bot assignment, Approval-mode default, and the `COMPANION_COMMS` client (More → DroidCommand AI: connection check, conversation list, review-only draft picker, shared-folder browser). **JVM-tested only; the screens were never run on a device or against a live droidcommand-AI.** The backup (v2) carries style profiles and communication-bot settings (unattended modes restore as Approval); contacts, assignments and activity are not exported. See `ARCHITECTURE.md`, `MANUAL.md` §10, `VERIFICATION.md`. |

## Screenshots

<p align="center">
  <img src="docs/screenshots/0.2.0-bots-list.png" alt="Bots list: home screen with the Chief of Staff and Android Engineer starter bots" width="240" />
  <img src="docs/screenshots/0.2.0-chat.png" alt="Chat screen for the Chief of Staff bot, empty conversation with the message box and Send button" width="240" />
  <img src="docs/screenshots/0.2.0-chat-menu-dialog.png" alt="Bot and conversations menu dialog opened from a chat" width="240" />
  <img src="docs/screenshots/0.2.0-jobs.png" alt="Jobs screen with no jobs yet and a New job button" width="240" />
  <img src="docs/screenshots/0.2.0-more.png" alt="More screen listing Providers, Usage and Memory" width="240" />
  <img src="docs/screenshots/0.2.0-providers-policy.png" alt="Providers and policy screen showing the inference policy and default profile" width="240" />
</p>

Real captures of the 0.2.0 debug build (built with `scripts/build-sdk.sh`, fresh install) on an Android 9 (API 28) emulator, not a physical device. They show the empty first-run state: the default starter bots, no conversations or jobs, and no provider configured, so no model replies appear.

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

`./gradlew :app:assembleDebug` also exists. It could not be resolved in the original build environments; CI now runs it as a non-blocking job (it passed on `main` at commit `ceeb08c`). The SDK script is the supported path.

⚠ Run the instrumentation tests only on an **isolated emulator**: they create and delete their own fixtures in the app database.

## Manual

How-to: [MANUAL.md](MANUAL.md) (setup, security, backup and troubleshooting). What was and was not tested: [VERIFICATION.md](VERIFICATION.md).

## Roadmap

The full proposal, with what is built, the open questions and the suggested pull-request order, is in **[docs/ROADMAP.md](docs/ROADMAP.md)**. "Built" below means implemented and JVM-tested (some also emulator smoke-tested in CI); **nothing here has been run on a physical device**, see [VERIFICATION.md](VERIFICATION.md).

**Planned, not built:**

- DroidCommand phone actions with two OKs (VictorBots confirmation, then DroidCommand's Allow screen). `ActionGate` exists but refuses every privileged action; this needs new named capabilities in droidcommand-AI first.
- A real TalkBack review (only a static label audit exists), and sharing binary artifact files (only text artifacts can be shared, through the share sheet; images and APKs use *Save a copy…*, because sharing a file would need a content provider VictorBots does not have).

**Built, not released, never run on a device:** voice (dictation through the system recognizer and per-reply read-aloud, both off by default, in direct and team chats), static screen-reader labels on icon-only buttons, bot packs (official store, GitHub install, clone/publish as PR, avatars), per-bot folders and Share to…, per-chat provider switch, per-bot DroidCommand model picker (written against droidcommand-AI PR #397, merged 3 December 2026; never tried against a real DroidCommand), capability tiers display, `ActionGate` and the audit log, widget / launcher shortcut / Quick Settings tile, routine templates and notifications.

## Victorious fleet

VictorBots is part of the [Victorious Framework](https://victorious-framework.pages.dev), a family of Android and PC tools by Don Victor. **It works standalone; fleet integrations are optional.** Related: [droidcommand-AI](https://github.com/Victorious93/droidcommand-AI) (fleet controller, optional DroidCommand bots), [VictorLinux](https://github.com/Victorious93/VictorLinux) (optional PC provider preset), [victorsms](https://github.com/Victorious93/victorsms) (optional shared-conversation bridge). The full roster is in [victorious-fleet](https://github.com/Victorious93/victorious-fleet); live status is in [fleet-manifest](https://github.com/Victorious93/fleet-manifest).

## Contributing

Issues and pull requests are welcome. Read [AGENTS.md](AGENTS.md) first, keep changes focused, never commit secrets or release keys, and keep fleet integrations optional. Open a PR against `main` and wait for CI to pass.

## License

No licence file is present and no redistribution licence has been chosen for the app source created for Victorious Framework. The Gradle wrapper retains its upstream notices.

## Credits

Design ideas were studied from MIT-licensed OnlyTerp/opengrok and Z4YT0N/OpenGrokBot; no code was copied or installed (see [NOTICE.md](NOTICE.md)). Upstream names remain their owners'.
