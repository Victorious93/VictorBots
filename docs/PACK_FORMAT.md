# VictorBots bot pack format (schemaVersion 1)

**Status:** draft specification, written against `main` at `f124067` (VictorBots 0.2.0, database schema v5). This document, `docs/pack.schema.json` and `docs/examples/pack-example/` are the format. The app does not install packs yet; that is roadmap PR-order items 4 and 5.

Labels used for claims about the current app:

* **[Certain]** read in code or docs on this revision.
* **[Likely]** follows from what was read, not exercised end to end.
* **[Guessing]** an assumption still open for Victorious.

## 1. Purpose

A *bot pack* is a small, signed-off bundle of plain data that installs one or more bots into VictorBots, and may also offer routine templates and writing-style profiles. Packs live in Git repositories and are installed over HTTPS, pinned to a commit.

Packs are not programs. They cannot grant tools, change the owner's inference policy, ship credentials, or run anything on the phone or a PC. DroidCommand remains the only place that can run privileged actions; VictorBots only proposes them. **[Certain]** `AGENTS.md`: "Do not add accessibility/root/shell code here."

Inspiration, in idea only: [RLBot/RLBotPack](https://github.com/RLBot/RLBotPack) (MIT) is a curated, pull-request-based collection. Nothing is copied from it. Packs here are data, never executable code.

The intended first-party collection is the public, MIT-licensed repository `Victorious93/victorbots-packs`. This document also describes installing a pack from a GitHub repository in general; whether that stays limited to Victorious93 repositories is an open question below.

## 2. Repository layout

A pack repository (including `victorbots-packs`) is a Git repo with:

```
index.json                 # catalogue of packs in this repository
packs/<pack-id>/pack.json  # one manifest per pack; folder name equals pack id
packs/<pack-id>/*          # optional avatar files named from the manifest
```

Rules:

* UTF-8 text. `index.json` and `pack.json` must be JSON objects (not arrays).
* `<pack-id>` is the pack's `id` and the folder name. They must match.
* Paths in the manifest are relative to that pack folder, with no `..`, no leading `/`, no backslashes, and no empty segments.
* No other executable or archive file types are allowed in a pack folder (see §9).
* A pack may later be published from a fork by pull request. VictorBots stores no GitHub token for that. **[Certain]** that rule is already in `docs/ROADMAP.md`.

## 3. Index file (`index.json`)

The index is the store's catalogue. The feature work will fetch it from a commit-pinned raw URL, for example:

`https://raw.githubusercontent.com/<owner>/<repo>/<commit-sha>/index.json`

Shape:

```json
{
  "schemaVersion": 1,
  "packs": [
    {
      "id": "qa-auditor-starter",
      "name": "QA Auditor (starter)",
      "version": "1.0.0",
      "description": "The built-in QA Auditor starter bot, as a pack.",
      "author": "Victorious93",
      "license": "MIT",
      "minAppVersion": "0.2.0",
      "path": "packs/qa-auditor-starter/",
      "sha256": "<64 lowercase hex digits of packs/qa-auditor-starter/pack.json>",
      "files": [
        { "path": "pack.json", "sha256": "<same digest as sha256 above>" }
      ]
    }
  ]
}
```

* `schemaVersion` is the integer `1`. A newer index version this app does not know is refused.
* `packs` lists every installable pack in this commit. Duplicate `id` values are refused.
* `path` ends with `/` and equals `packs/<id>/`.
* `sha256` is the SHA-256 of the **exact bytes** of that pack's `pack.json` (not a canonicalised rewrite).
* `files` lists every file the pack may read, each with its own SHA-256 of exact bytes. `pack.json` must appear. An avatar may appear only if the manifest references it. A file on disk that is not in `files` is ignored; a listed file that is missing or has the wrong digest is a hard error.
* `version`, `license`, `minAppVersion`, `name`, `author` and `description` in the index must match the manifest.

## 4. Pack manifest (`pack.json`)

`schemaVersion` 1 fields:

| Field | Required | Meaning |
|---|---|---|
| `schemaVersion` | yes | Integer `1`. |
| `id` | yes | Pack id; kebab-case, 2–64 characters, `^[a-z][a-z0-9]*(-[a-z0-9]+)*$`. |
| `name` | yes | Display name, 1–80 characters. |
| `description` | yes | Short summary, 1–240 characters. |
| `version` | yes | Semver `MAJOR.MINOR.PATCH` (no pre-release or build suffix in v1). |
| `author` | yes | Person or organisation, 1–80 characters. |
| `license` | yes | SPDX license identifier, 1–64 characters (first-party packs use `MIT`). |
| `minAppVersion` | yes | Minimum VictorBots `versionName`, same semver shape. Compared as semver; `0.2.0` is the current app. **[Certain]** |
| `bots` | yes | Array of 1 to 8 bot entries (§5). |
| `routineTemplates` | no | Array of at most 10 templates (§6). Omitted or `[]` if none. |
| `styleProfiles` | no | Array of at most 5 writing-style profiles (§7). Omitted or `[]` if none. |
| `parent` | no | Optional lineage: `{ "id", "version", "repository", "commit" }` for a pack this one was built on. Displayed, not fetched automatically. |

Unknown fields are **rejected**, not ignored. JSON `null` is not accepted in place of a required field. Strings must not contain NUL (`U+0000`).

Limits: `pack.json` is at most 64 KB. The whole pack folder (manifest plus listed files) is at most 1 MB.

## 5. Bot entries

Each element of `bots` maps onto the existing bot columns that a workspace backup already imports, and only those that are safe for a pack. **[Certain]** `Backup` import already validates `name` (≤80, required), `description` (≤240), `instructions` (≤ `Rules.MAX_INSTRUCTIONS` = 8000, required), `avatar` (≤16; this is the symbol character), and `role_hint` (≤300). A backup never includes API keys or avatar image bytes.

| Pack field | Maps to | Limits |
|---|---|---|
| `id` | pack-local bot id, used for updates; not the database `uid` (a new `uid` is generated on install) | kebab-case, 2–64 characters, unique inside the pack |
| `name` | `bots.name` | 1–80, required |
| `description` | `bots.description` | 0–240 |
| `instructions` | `bots.instructions` | 1–8000, required |
| `symbol` | `bots.avatar` (the short symbol; default `✦` if omitted, same as backup import) | 0–16 |
| `roleHint` | `bots.role_hint` | 0–300 |
| `avatar` | optional image file next to `pack.json`, stored as the bot's image after install | see §8 |

Bot ids inside one pack must be unique. Names should be distinct enough to read on the confirm screen; two identical names in one pack are refused.

A pack **must not** set, and the schema does not include: `uid`, `profile`, `profile_name`, `model`, `policy`, `reasoning`, `project`, provider endpoints, keys, or certificate pins. Installed bots inherit the workspace default provider and the owner's inference policy. **[Certain]** a bot may only tighten that policy, never loosen it (`Policy`).

## 6. Optional routine templates

If present, each `routineTemplates[]` entry is ready-made schedule data in the same shape as the built-in templates. **[Certain]** `RoutineTemplates` only calls `Routines.create`, the new routine is switched **off**, and templates never set a provider, a model, a policy or a tool.

| Field | Required | Meaning |
|---|---|---|
| `id` | yes | Kebab-case, unique in the pack, 2–64 characters. |
| `title` | yes | 1–80 characters (same as routine `name` in a backup). |
| `blurb` | yes | Short explanation, 1–240 characters. |
| `target` | yes | `PHONE` or `PC` only. |
| `instruction` | yes | 1–4000 characters (the backup limit for a routine instruction). |
| `schedule` | yes | Object with `type` of `daily` or `weekly`, `time` as `HH:MM` (24-hour), and for weekly a `days` array of integers 0–6 (Monday = 0, same as the built-in weekly template). **[Certain]** |

There is no `tz` in the pack; the owner's time zone is applied when they add the template. There is no `enabled` field; a routine created from a pack template always starts off. There is no `tool` or `args` field; those are rejected if present.

## 7. Optional writing-style profiles

If present, each `styleProfiles[]` entry is a shareable style profile with **no contacts and no bot id**, matching what `StyleProfiles.export` already shares. **[Certain]**

| Field | Required | Meaning |
|---|---|---|
| `name` | yes | 1–80 characters. |
| `scope` | yes | One of the app's existing scopes; v1 allows only `global`. |
| `examples` | no | At most 50 short example strings. Each is 2–300 characters and must pass the same `StyleProfiles` checks used on import (no URLs, email addresses, or digit sequences, including 4–6 digit codes). **[Certain]** |

Statistics, learned preferences and contact lists are not part of a pack.

## 8. Optional avatars

A bot may name one image file in its `avatar` object:

```json
"avatar": { "file": "qa-auditor.png", "sha256": "<64 lowercase hex digits>" }
```

Draft rules (whether avatars are allowed at all is an open question):

* PNG only (`image/png`), recognised by a decoded PNG signature, not by the file name alone.
* At most 256 KB, and at most 512×512 pixels after decode. A decode failure is a hard error.
* `file` is a path relative to the pack folder, matching §2. The digest must match `files[]` in the index and the `avatar.sha256` field.
* SVG, JPEG, WebP, GIF, raw bytes in the JSON, and `data:` URIs are refused.

Workspace backups still do not export avatar image bytes. **[Certain]** A pack is a separate installation path, not a backup.

**Install behaviour (app 0.2.0, schema v7).** The app fetches each avatar from the same pinned commit and hosts as `pack.json`, with no redirect off those hosts and a 256 KB cap, then checks the size, the PNG signature and header, the 512 px limit, and the SHA-256 from the manifest. The confirm screen shows the verified image before Install. If any of that fails the bot keeps its symbol and the owner sees a note; an avatar problem never fails the install. Uninstall deletes the image of a bot it deletes, and keeps the image of an edited bot.

**Publish behaviour.** *Publish as PR* can include the bot's avatar (shrunk to the limits and re-encoded, with its digest), routine templates and writing styles, each chosen by a checkbox that starts unticked. Routines become templates only (`PHONE`, daily or weekly, no tool, no schedule state, time zone or arguments); styles keep only the name, `global` scope and acceptable examples. The browser cannot prefill a PNG, so the app saves the PNG for the owner to upload to the same branch; the index entry lists every file with its digest.

## 9. Explicit exclusions

A pack, its index entry, and any file in the pack folder must not contain:

* API keys, tokens, passwords, or certificate private material
* Provider endpoints, pins, profile records, or model ids
* The owner's inference policy, or any field that would change it
* Executable code (including `.apk`, `.so`, `.dex`, `.jar`, `.class`, `.exe`, `.sh`, `.js`, `.py`, native libraries, and scripts)
* Archives that could hide the above (`.zip`, `.tar`, `.gz`, and similar)
* Auto-run device or PC actions
* `remote.command` or any other tool-invocation payload
* Job arguments, connector credentials, memory entries, or chat history
* Skills (deferred; packs are not a skill-install path in v1)
* Communication-bot settings (a pack must not put a bot in Auto or Autonomous; see §12)

Unknown properties, unknown file types listed in `files`, and extra JSON types for known fields are refused.

Tool proposals stay proposals. Installing a pack does not grant tools, does not complete a job, and does not call `Gateway`. The fetch itself carries no model text and must still be owner-initiated. **[Likely]** it follows the same host, redirect and size discipline as other non-`Gateway` HTTPS probes already in the app.

## 10. Validation rules (summary)

A pack is installable only when all of the following hold:

1. The Git ref was resolved to a full 40-character commit SHA, and every file is read from that commit.
2. `index.json` (when installing from a store or a repo index) and `pack.json` parse as JSON, use `schemaVersion` 1, and pass `docs/pack.schema.json`.
3. Size limits in §§3–8 are respected.
4. Every SHA-256 matches the exact file bytes.
5. `id` equals the folder name; index metadata equals the manifest.
6. `minAppVersion` is less than or equal to the running app's `versionName`.
7. No excluded field, file type, or unknown property is present.
8. Bot, template and style-profile strings pass the same length and hygiene checks as `Backup` / `StyleProfiles` / `RoutineTemplates`.

A single failure refuses the whole pack. Nothing is written to the database until the owner confirms on the review screen.

## 11. Integrity

* **Pin to a commit.** The installed provenance records the repository (`owner/name` on `github.com`) and the full commit SHA. A tag, if the owner typed one, is resolved to a SHA and stored only as a label; the pin is the commit.
* **HTTPS only**, to `github.com` and `raw.githubusercontent.com`, with no credentials in the URL, no query, no fragment, and no redirect off those hosts. Bounded response size.
* **SHA-256 of files**, as in §§3–4. This proves the bytes match the index at that commit. It does not, by itself, prove authorship. Authorship rests on HTTPS to GitHub and on review of what is merged into the source repository. Signing packs is a possible later step. **[Guessing]** it is not required for a first-party store.
* This draft does **not** use the earlier roadmap idea of a self-hash inside canonicalised JSON. Exact file bytes plus a pinned commit are simpler and enough for v1.

## 12. Trust UX

Before anything is installed, the app shows a confirm screen that includes:

* Source repository (`owner/name`) and the full commit SHA (plus the tag label, if any)
* Pack name, id, version, author, SPDX license, and `minAppVersion`
* The digest of `pack.json` and of each other file
* Every bot's name, symbol, description, and **full instructions text**
* Any routine templates (title, target, schedule, full instruction) and style profiles (name and examples)
* Whether an avatar image is included, with its size
* This statement, in substance: "This installs text instructions (and optional images) only. It gives the bot no tools and no permissions. Your policy still applies. Nothing is sent and no routine is switched on until you choose that later."

Install happens only after an explicit Install confirmation.

After install:

* Each bot is a new local bot with a new `uid`. Provenance (`pack id`, `pack version`, repository, commit, file digest, per-bot pack id, unmodified) is stored on the bot.
* Bots inherit the workspace default provider and the owner's policy. They start with no tools enabled beyond whatever the owner already has to propose.
* If a pack bot is later used as a communications bot, it starts in **Approval** mode, never Auto or Autonomous. **[Certain]** a newly created communications bot already defaults to Approval (`CommsBots`), and a restored backup already brings unattended modes back as Approval.
* Routine templates appear as templates the owner can apply; applying one creates a routine that is **off**.
* Style profiles are imported through the same path as a profile file, without contacts.

## 13. Update and uninstall

**Update.** A later version of the same pack `id`, from a pinned commit, is an update. The confirm screen shows the new version, commit, digests, and a diff of instructions (and templates/profiles) against the installed copy.

* Unmodified pack bots may be updated in place (same local `uid`, new text and optional avatar).
* Bots the owner has edited are marked modified. They are **not** overwritten unless the owner explicitly chooses to replace each one. The original digest is kept for comparison.
* New bots in the pack are offered as additions. Bots removed from the pack are not deleted automatically; uninstall or a separate confirm is required.
* Routine templates and style profiles follow the same rule: unmodified copies may be refreshed; edited copies are left alone unless replaced on confirm.

**Uninstall.** After confirm:

* Unmodified bots installed from this pack may be deleted.
* Modified bots, and **all chats, memories and jobs**, are left in place unless the owner also chooses to delete them. Chats are never removed silently.
* Routines created from the pack's templates and never switched on or edited may be removed; others stay unless the owner chooses to delete them.
* Imported style profiles stay, unless the owner chooses to delete unused ones. They are not uniquely owned by the pack after import.

This uninstall policy is a proposal (see open questions).

## 14. Versioning and migration

* `schemaVersion` 1 is this document. The app refuses a pack or index with a higher schema version it does not implement, and refuses a lower version only if support is later dropped (v1 will not be dropped without a migration note).
* Additive changes that older apps can safely ignore still require a schema version bump, because v1 rejects unknown fields. A pack that needs a newer app sets `minAppVersion` accordingly.
* Installing packs will need an **additive database migration (v6)**: provenance columns on `bots` (pack id, version, repository, commit, digest, pack-local bot id, modified flag) and the same idea for routines created from pack templates. Existing bots, chats and tasks stay as they are. Backups should export and re-import that provenance in a later backup format version, while still reading current backup v2 unchanged. **[Certain]** the database is currently v5 (`Migrations.VERSION`).
* Workspace JSON export remains a different format (`"Victorious Framework VictorBots"`). A pack is not a backup, and a backup is not silently treated as a pack.

## 15. Relationship to the earlier roadmap sketch

`docs/ROADMAP.md` section 6 sketched a single-bot `pack.json` with a self-hash, and said a pack could not include routines. This draft keeps the safety rules (no credentials, no policy, no executable code, confirm before install, HTTPS, pinned source) and changes the shape so that:

* a pack is a bundle with a `bots[]` array, so related bots can ship together
* optional routine templates and style profiles are allowed, always inert until the owner applies or enables them
* integrity is exact-byte SHA-256 plus a pinned commit, not a canonical-JSON self-hash

The formal schemas are `docs/pack.schema.json` (manifest) and `docs/index.schema.json` (repository index). An example that must stay valid against the pack schema is `docs/examples/pack-example/`.

## 16. Decisions (Victorious, 2026-12-01)

Victorious chose the recommended answer to every question below: avatars allowed as small PNGs (256 KB, 512×512); at most 8 bots per pack; install from any public GitHub repository, with a warning on the review screen when it is not the official store; routine templates and writing styles allowed, inert until applied; any SPDX open-source license, shown at install; uninstall removes unchanged bots and keeps edited bots and all chats. `Victorious93/victorbots-packs` enforces these in CI (`scripts/validate.py`).

## 17. Lineage, Clone and Publish (app side)

Not part of the file format. The app records lineage for a cloned, built-on or kept-after-uninstall bot in `bots.lineage` (schema v7): pack id, version, SHA-256 of the exact `pack.json` bytes, repository, commit and pack-local bot id. Publish as PR writes that pack as the manifest's `parent` (id, version, repository, commit). Exported manifests use only the fields in §§4–5, and the app re-validates them before showing them.

## 18. Original open questions

1. Allow avatars in packs? This draft allows an optional PNG (max 256 KB, max 512×512) per bot; say if you want packs to be text-only instead.
2. What is the maximum number of bots per pack? This draft proposes 8.
3. May VictorBots install a pack from any public GitHub repository, or only from Victorious93 repositories (with `Victorious93/victorbots-packs` as the store index)?
4. Should v1 packs include optional routine templates and writing-style profiles, or stay bots-only as the earlier roadmap sketch suggested?
5. For third-party packs, is any SPDX license acceptable, or should the store accept MIT only?
6. When a pack is uninstalled, should unmodified pack bots be removed automatically after confirm, while modified bots and their chats are left unless you choose to delete them? (This draft proposes that.)
