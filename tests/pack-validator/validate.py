# Vendored copy of scripts/validate.py from Victorious93/victorbots-packs (MIT, (c) 2026 Victorious Labs), commit a04dd81f31c2d13ad4e37bf9bc4dbd3204f9ea7c.
# Used only by tests/jvm/PackAvatarTest.java to check that exported packs pass the same CI rules. Do not edit; re-copy from that repository.
#!/usr/bin/env python3
"""Validate every pack in this repository against the VictorBots pack format (schemaVersion 1).

Standard library only. The format is docs/PACK_FORMAT.md in Victorious93/VictorBots, with the
schemas docs/pack.schema.json and docs/index.schema.json. These checks mirror the app's own
validator (Packs.java) plus repository-level checks the app cannot do on its own:

* every folder under packs/ has exactly one index entry, and every entry has a folder
* index metadata equals the manifest; SHA-256 digests match the exact file bytes
* at most 8 bots per pack; avatars are real PNGs of at most 256 KB and 512x512 pixels
* license is a known SPDX identifier
* no API keys, tokens, private keys, or URLs to executables or archives anywhere
* only pack.json and listed .png avatars inside a pack folder

Usage:
  python3 scripts/validate.py [REPO_DIR]            validate (exit 1 on any error)
  python3 scripts/validate.py --update-digests      rewrite index.json digests from the files
"""
import hashlib
import json
import os
import re
import struct
import sys

SCHEMA = 1
MAX_PACK_JSON = 64 * 1024
MAX_INDEX_JSON = 256 * 1024
MAX_PACK_BYTES = 1024 * 1024
MAX_AVATAR_BYTES = 256 * 1024
MAX_AVATAR_PX = 512
MAX_BOTS = 8
MAX_TEMPLATES = 10
MAX_STYLES = 5
MAX_STYLE_EXAMPLES = 50
MAX_INDEX_PACKS = 200
MAX_INDEX_FILES = 16

SLUG = re.compile(r"^[a-z][a-z0-9]*(-[a-z0-9]+)*$")
SEMVER = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
SHA256 = re.compile(r"^[0-9a-f]{64}$")
COMMIT = re.compile(r"^[0-9a-f]{40}$")
TIME = re.compile(r"^([01][0-9]|2[0-3]):[0-5][0-9]$")
AVATAR_FILE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*\.png$")
FILE_NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*$")
REPO_PART = re.compile(r"^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?$")

ROOT_KEYS = {"schemaVersion", "id", "name", "description", "version", "author", "license",
             "minAppVersion", "bots", "routineTemplates", "styleProfiles", "parent"}
BOT_KEYS = {"id", "name", "description", "instructions", "symbol", "roleHint", "avatar"}
AVATAR_KEYS = {"file", "sha256"}
TEMPLATE_KEYS = {"id", "title", "blurb", "target", "instruction", "schedule"}
SCHEDULE_KEYS = {"type", "time", "days"}
STYLE_KEYS = {"name", "scope", "examples"}
PARENT_KEYS = {"id", "version", "repository", "commit"}
INDEX_ROOT_KEYS = {"schemaVersion", "packs"}
INDEX_ENTRY_KEYS = {"id", "name", "version", "description", "author", "license", "minAppVersion",
                    "path", "sha256", "files"}
FILE_KEYS = {"path", "sha256"}
# Same list as Packs.FORBIDDEN in the app; named here so the error says why.
FORBIDDEN = {"apiKey", "api_key", "apikey", "token", "password", "secret", "endpoint", "base", "pin",
             "policy", "model", "profile", "profile_name", "reasoning", "project", "tool", "args",
             "uid", "enabled", "tz", "remote.command", "remote_command", "command"}

# Style example hygiene, same patterns as StyleProfiles / StyleAnalyzer.
STYLE_URL = re.compile(r"(?i)(https?://|www\.)\S+")
STYLE_EMAIL = re.compile(r"[\w.+-]+@[\w-]+\.[\w.-]+")
STYLE_DIGITS = re.compile(r"\d[\d\s().-]{5,}\d")
STYLE_CODE = re.compile(r"(?<!\d)\d{4,6}(?!\d)")

# Credentials that must never appear in a pack, in any string.
SECRET_PATTERNS = [
    ("OpenAI-style API key", re.compile(r"\bsk-[A-Za-z0-9_-]{16,}")),
    ("Anthropic API key", re.compile(r"\bsk-ant-[A-Za-z0-9_-]{8,}")),
    ("GitHub token", re.compile(r"\b(ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}")),
    ("GitHub fine-grained token", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}")),
    ("AWS access key id", re.compile(r"\b(AKIA|ASIA)[0-9A-Z]{16}\b")),
    ("Google API key", re.compile(r"\bAIza[0-9A-Za-z_-]{35}")),
    ("Slack token", re.compile(r"\bxox[abposr]-[A-Za-z0-9-]{10,}")),
    ("Hugging Face token", re.compile(r"\bhf_[A-Za-z0-9]{30,}")),
    ("private key block", re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----")),
    ("bearer credential", re.compile(r"(?i)\bbearer\s+[A-Za-z0-9._~+/-]{20,}=*")),
    ("credentials in a URL", re.compile(r"(?i)\b[a-z][a-z0-9+.-]*://[^/\s:@]+:[^/\s@]+@")),
]
EXEC_EXT = (r"apk|aab|xapk|so|dex|jar|class|exe|msi|dll|bat|cmd|com|ps1|psm1|vbs|sh|bash|zsh|py|pyc|"
            r"js|mjs|cjs|rb|pl|php|bin|run|elf|deb|rpm|dmg|pkg|appimage|iso|img|zip|tar|gz|tgz|bz2|"
            r"xz|7z|rar|zst|lz|cab|apkm")
EXEC_URL = re.compile(r"(?i)\b(?:https?|ftp|file)://\S+?\.(?:" + EXEC_EXT + r")(?:[?#][^\s\"']*)?(?=$|[\s\"'<>)\]])")
DATA_URI = re.compile(r"(?i)\bdata:[a-z]+/[a-z0-9.+-]+[;,]")
BIDI = re.compile("[\u202a-\u202e\u2066-\u2069]")

# SPDX license identifiers (open-source licenses from the SPDX License List). Not exhaustive;
# if a pack needs another real SPDX id, add it here in the same pull request.
SPDX_IDS = set("""
0BSD AFL-3.0 AGPL-3.0-only AGPL-3.0-or-later Apache-2.0 APSL-2.0 Artistic-2.0 BlueOak-1.0.0
BSD-1-Clause BSD-2-Clause BSD-2-Clause-Patent BSD-3-Clause BSD-3-Clause-Clear BSD-4-Clause BSL-1.0
CAL-1.0 CC0-1.0 CC-BY-4.0 CC-BY-SA-4.0 CDDL-1.0 CDDL-1.1 CECILL-2.1 CPAL-1.0 ECL-2.0 EFL-2.0
EPL-1.0 EPL-2.0 EUPL-1.1 EUPL-1.2 GPL-2.0-only GPL-2.0-or-later GPL-3.0-only GPL-3.0-or-later
ISC LGPL-2.1-only LGPL-2.1-or-later LGPL-3.0-only LGPL-3.0-or-later LiLiQ-P-1.1 LiLiQ-R-1.1
LiLiQ-Rplus-1.1 LPL-1.02 LPPL-1.3c MirOS MIT MIT-0 MIT-Modern-Variant MPL-1.1 MPL-2.0
MPL-2.0-no-copyleft-exception MS-PL MS-RL MulanPSL-2.0 NCSA Nokia ODbL-1.0 OFL-1.1 OSL-3.0
PostgreSQL PSF-2.0 Python-2.0 QPL-1.0 RPL-1.5 Unicode-3.0 Unicode-DFS-2016 UPL-1.0 Unlicense
UCL-1.0 W3C WTFPL Zlib ZPL-2.1
""".split())

PNG_SIG = b"\x89PNG\r\n\x1a\n"


class Report:
    def __init__(self):
        self.errors = []

    def add(self, where, msg):
        self.errors.append("%s: %s" % (where, msg))

    def ok(self):
        return not self.errors


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def load_json(path, max_bytes, label, rep):
    try:
        with open(path, "rb") as f:
            raw = f.read()
    except OSError as e:
        rep.add(label, "cannot read (%s)" % e.strerror)
        return None, None
    if len(raw) > max_bytes:
        rep.add(label, "is larger than %d KB" % (max_bytes // 1024))
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError:
        rep.add(label, "is not UTF-8")
        return None, raw
    if text.startswith("\ufeff"):
        rep.add(label, "must not start with a byte-order mark")

    def no_dupes(pairs):
        seen = {}
        for k, v in pairs:
            if k in seen:
                rep.add(label, "duplicate key %r" % k)
            seen[k] = v
        return seen

    def no_consts(c):
        raise ValueError("%s is not valid JSON" % c)

    try:
        obj = json.loads(text, object_pairs_hook=no_dupes, parse_constant=no_consts)
    except ValueError as e:
        rep.add(label, "is not valid JSON (%s)" % e)
        return None, raw
    if not isinstance(obj, dict):
        rep.add(label, "must be a JSON object")
        return None, raw
    return obj, raw


# ---------------------------------------------------------------- field helpers

def keys(o, allowed, where, rep):
    for k in o:
        if k in FORBIDDEN:
            rep.add(where, "field %r is not allowed in a pack" % k)
        elif k not in allowed:
            rep.add(where, "unknown field %r" % k)


def text(o, k, max_len, required, where, rep, min_len=None):
    if k not in o or o[k] is None:
        if k in o and o[k] is None:
            rep.add(where, "%s must not be null" % k)
        elif required:
            rep.add(where, "missing %s" % k)
        return ""
    v = o[k]
    if not isinstance(v, str):
        rep.add(where, "%s must be text" % k)
        return ""
    if "\x00" in v:
        rep.add(where, "%s contains a NUL character" % k)
    if BIDI.search(v):
        rep.add(where, "%s contains a bidirectional control character" % k)
    if required and not v.strip():
        rep.add(where, "%s is required" % k)
    if min_len is not None and len(v) < min_len:
        rep.add(where, "%s is shorter than %d characters" % (k, min_len))
    if len(v) > max_len:
        rep.add(where, "%s is longer than %d characters" % (k, max_len))
    return v


def slug(o, k, where, rep):
    s = text(o, k, 64, True, where, rep)
    if s and not (2 <= len(s) <= 64 and SLUG.match(s)):
        rep.add(where, "%s must be a kebab-case id of 2-64 characters" % k)
    return s


def semver(o, k, where, rep):
    s = text(o, k, 32, True, where, rep)
    if s and not SEMVER.match(s):
        rep.add(where, "%s must be a MAJOR.MINOR.PATCH version" % k)
    return s


def spdx(o, where, rep):
    s = text(o, "license", 64, True, where, rep)
    if s and s not in SPDX_IDS:
        rep.add(where, "license %r is not a known SPDX open-source license identifier" % s)
    return s


def integer(o, k, where, rep):
    v = o.get(k)
    if v is None:
        rep.add(where, "missing %s" % k)
        return None
    if isinstance(v, bool) or not isinstance(v, int):
        rep.add(where, "%s must be an integer" % k)
        return None
    return v


def array(o, k, max_items, required, where, rep):
    if k not in o:
        if required:
            rep.add(where, "missing %s" % k)
        return None
    v = o[k]
    if not isinstance(v, list):
        rep.add(where, "%s must be an array" % k)
        return None
    if len(v) > max_items:
        rep.add(where, "%s has %d items; at most %d are allowed" % (k, len(v), max_items))
    return v


def obj_item(v, where, rep):
    if not isinstance(v, dict):
        rep.add(where, "must be an object")
        return None
    return v


def style_ok(t):
    if not (2 <= len(t) <= 300):
        return False
    if STYLE_URL.search(t) or STYLE_EMAIL.search(t) or STYLE_DIGITS.search(t) or STYLE_CODE.search(t):
        return False
    for c in t:
        o = ord(c)
        if (o < 32 and c != "\n") or o == 0x7F or 0x202A <= o <= 0x202E or 0x2066 <= o <= 0x2069:
            return False
    return True


def scan_strings(value, where, rep):
    """Recursively refuse credentials, URLs to executables/archives, and data: URIs."""
    if isinstance(value, dict):
        for k, v in value.items():
            scan_strings(k, where, rep)
            scan_strings(v, "%s.%s" % (where, k), rep)
    elif isinstance(value, list):
        for i, v in enumerate(value):
            scan_strings(v, "%s[%d]" % (where, i), rep)
    elif isinstance(value, str):
        for label, pat in SECRET_PATTERNS:
            if pat.search(value):
                rep.add(where, "looks like it contains a %s" % label)
        m = EXEC_URL.search(value)
        if m:
            rep.add(where, "links to an executable or archive (%s)" % m.group(0))
        if DATA_URI.search(value):
            rep.add(where, "contains a data: URI")


# ---------------------------------------------------------------- manifest

def check_manifest(o, where, rep):
    """Returns a dict with the parsed fields needed for cross-checks, or None."""
    keys(o, ROOT_KEYS, where, rep)
    if integer(o, "schemaVersion", where, rep) not in (None, SCHEMA):
        rep.add(where, "schemaVersion must be %d" % SCHEMA)
    out = {
        "id": slug(o, "id", where, rep),
        "name": text(o, "name", 80, True, where, rep),
        "description": text(o, "description", 240, True, where, rep),
        "version": semver(o, "version", where, rep),
        "author": text(o, "author", 80, True, where, rep),
        "license": spdx(o, where, rep),
        "minAppVersion": semver(o, "minAppVersion", where, rep),
        "avatars": [],
    }
    bots = array(o, "bots", MAX_BOTS, True, where, rep)
    if bots is not None:
        if len(bots) < 1:
            rep.add(where, "bots must contain at least one bot")
        ids, names = set(), set()
        for i, b in enumerate(bots):
            w = "%s.bots[%d]" % (where, i)
            b = obj_item(b, w, rep)
            if b is None:
                continue
            keys(b, BOT_KEYS, w, rep)
            bid = slug(b, "id", w, rep)
            name = text(b, "name", 80, True, w, rep)
            text(b, "description", 240, False, w, rep)
            text(b, "instructions", 8000, True, w, rep)
            text(b, "symbol", 16, False, w, rep)
            text(b, "roleHint", 300, False, w, rep)
            if bid:
                if bid in ids:
                    rep.add(where, "duplicate bot id %r" % bid)
                ids.add(bid)
            if name:
                if name in names:
                    rep.add(where, "duplicate bot name %r" % name)
                names.add(name)
            if "avatar" in b:
                a = obj_item(b["avatar"], w + ".avatar", rep)
                if a is not None:
                    keys(a, AVATAR_KEYS, w + ".avatar", rep)
                    f = text(a, "file", 80, True, w + ".avatar", rep)
                    s = text(a, "sha256", 64, True, w + ".avatar", rep)
                    if f and not AVATAR_FILE.match(f):
                        rep.add(w + ".avatar", "file must be a plain .png file name next to pack.json")
                    if s and not SHA256.match(s):
                        rep.add(w + ".avatar", "sha256 must be 64 lowercase hex digits")
                    if f:
                        out["avatars"].append((f, s, w + ".avatar"))
    if "routineTemplates" in o:
        raw = array(o, "routineTemplates", MAX_TEMPLATES, False, where, rep)
        ids = set()
        for i, t in enumerate(raw or []):
            w = "%s.routineTemplates[%d]" % (where, i)
            t = obj_item(t, w, rep)
            if t is None:
                continue
            keys(t, TEMPLATE_KEYS, w, rep)
            tid = slug(t, "id", w, rep)
            if tid:
                if tid in ids:
                    rep.add(where, "duplicate routine template id %r" % tid)
                ids.add(tid)
            text(t, "title", 80, True, w, rep)
            text(t, "blurb", 240, True, w, rep)
            target = text(t, "target", 8, True, w, rep)
            if target and target not in ("PHONE", "PC"):
                rep.add(w, "target must be PHONE or PC")
            text(t, "instruction", 4000, True, w, rep)
            sch = obj_item(t.get("schedule"), w + ".schedule", rep) if "schedule" in t else None
            if "schedule" not in t:
                rep.add(w, "missing schedule")
            if sch is not None:
                keys(sch, SCHEDULE_KEYS, w + ".schedule", rep)
                typ = text(sch, "type", 8, True, w + ".schedule", rep)
                if typ and typ not in ("daily", "weekly"):
                    rep.add(w + ".schedule", "type must be daily or weekly")
                tm = text(sch, "time", 5, True, w + ".schedule", rep)
                if tm and not TIME.match(tm):
                    rep.add(w + ".schedule", "time must be HH:MM (24-hour)")
                if "days" in sch:
                    days = sch["days"]
                    if (not isinstance(days, list) or not (1 <= len(days) <= 7)
                            or any(isinstance(d, bool) or not isinstance(d, int) or not 0 <= d <= 6 for d in days)
                            or len(set(days)) != len(days)):
                        rep.add(w + ".schedule", "days must be 1-7 unique integers 0-6 (Monday = 0)")
                elif typ == "weekly":
                    rep.add(w + ".schedule", "a weekly schedule needs days")
    if "styleProfiles" in o:
        raw = array(o, "styleProfiles", MAX_STYLES, False, where, rep)
        for i, s in enumerate(raw or []):
            w = "%s.styleProfiles[%d]" % (where, i)
            s = obj_item(s, w, rep)
            if s is None:
                continue
            keys(s, STYLE_KEYS, w, rep)
            text(s, "name", 80, True, w, rep)
            scope = text(s, "scope", 16, True, w, rep)
            if scope and scope != "global":
                rep.add(w, "scope must be global in schemaVersion 1")
            ex = array(s, "examples", MAX_STYLE_EXAMPLES, False, w, rep)
            for j, e in enumerate(ex or []):
                if not isinstance(e, str):
                    rep.add(w, "examples[%d] must be text" % j)
                elif not style_ok(e):
                    rep.add(w, "examples[%d] is not an allowed style example "
                               "(2-300 characters, no links, emails, numbers or codes)" % j)
    if "parent" in o:
        p = obj_item(o["parent"], where + ".parent", rep)
        if p is not None:
            w = where + ".parent"
            keys(p, PARENT_KEYS, w, rep)
            slug(p, "id", w, rep)
            semver(p, "version", w, rep)
            repo = text(p, "repository", 120, True, w, rep)
            if repo:
                parts = repo.split("/")
                if len(parts) != 2 or not all(REPO_PART.match(x) for x in parts):
                    rep.add(w, "repository must be owner/name on github.com")
            c = text(p, "commit", 40, True, w, rep)
            if c and not COMMIT.match(c):
                rep.add(w, "commit must be a 40-character lowercase SHA")
    scan_strings(o, where, rep)
    return out


def png_size(data):
    """Returns (width, height) from a PNG's IHDR, or None if it is not a PNG."""
    if len(data) < 33 or data[:8] != PNG_SIG:
        return None
    length, ctype = struct.unpack(">I4s", data[8:16])
    if length != 13 or ctype != b"IHDR":
        return None
    w, h = struct.unpack(">II", data[16:24])
    if b"IEND" not in data[-12:]:
        return None
    return w, h


# ---------------------------------------------------------------- repository

def entry_for(index_entries, pack_id):
    for e in index_entries:
        if isinstance(e, dict) and e.get("id") == pack_id:
            return e
    return None


def validate_repo(root, rep):
    index, _ = load_json(os.path.join(root, "index.json"), MAX_INDEX_JSON, "index.json", rep)
    entries = []
    if index is not None:
        keys(index, INDEX_ROOT_KEYS, "index.json", rep)
        if integer(index, "schemaVersion", "index.json", rep) not in (None, SCHEMA):
            rep.add("index.json", "schemaVersion must be %d" % SCHEMA)
        raw = array(index, "packs", MAX_INDEX_PACKS, True, "index.json", rep) or []
        seen = set()
        for i, e in enumerate(raw):
            w = "index.json packs[%d]" % i
            e = obj_item(e, w, rep)
            if e is None:
                continue
            keys(e, INDEX_ENTRY_KEYS, w, rep)
            pid = slug(e, "id", w, rep)
            text(e, "name", 80, True, w, rep)
            semver(e, "version", w, rep)
            text(e, "description", 240, True, w, rep)
            text(e, "author", 80, True, w, rep)
            spdx(e, w, rep)
            semver(e, "minAppVersion", w, rep)
            path = text(e, "path", 80, True, w, rep)
            if path and path != "packs/%s/" % pid:
                rep.add(w, "path must be packs/<id>/")
            s = text(e, "sha256", 64, True, w, rep)
            if s and not SHA256.match(s):
                rep.add(w, "sha256 must be 64 lowercase hex digits")
            files = array(e, "files", MAX_INDEX_FILES, True, w, rep) or []
            if not files:
                rep.add(w, "files must list at least pack.json")
            for j, f in enumerate(files):
                fw = "%s.files[%d]" % (w, j)
                f = obj_item(f, fw, rep)
                if f is None:
                    continue
                keys(f, FILE_KEYS, fw, rep)
                fp = text(f, "path", 80, True, fw, rep)
                fs = text(f, "sha256", 64, True, fw, rep)
                if fp and not FILE_NAME.match(fp):
                    rep.add(fw, "path must be a plain file name inside the pack folder")
                if fs and not SHA256.match(fs):
                    rep.add(fw, "sha256 must be 64 lowercase hex digits")
            if pid:
                if pid in seen:
                    rep.add("index.json", "duplicate pack id %r" % pid)
                seen.add(pid)
            entries.append(e)
        scan_strings(index, "index.json", rep)

    packs_dir = os.path.join(root, "packs")
    folders = sorted(d for d in os.listdir(packs_dir)) if os.path.isdir(packs_dir) else []
    for name in folders:
        full = os.path.join(packs_dir, name)
        if not os.path.isdir(full) or os.path.islink(full):
            rep.add("packs/" + name, "only pack folders are allowed under packs/")
            continue
        validate_pack(root, name, entry_for(entries, name), rep)
    for e in entries:
        pid = e.get("id")
        if isinstance(pid, str) and pid not in folders:
            rep.add("index.json", "lists %r but packs/%s/ does not exist" % (pid, pid))
    return rep


def validate_pack(root, folder, entry, rep):
    where = "packs/%s" % folder
    base = os.path.join(root, "packs", folder)
    if not SLUG.match(folder):
        rep.add(where, "folder name must be a kebab-case pack id")
    manifest, raw = load_json(os.path.join(base, "pack.json"), MAX_PACK_JSON, where + "/pack.json", rep)
    if manifest is None:
        return
    info = check_manifest(manifest, where + "/pack.json", rep)
    if info["id"] and info["id"] != folder:
        rep.add(where, "pack id %r must equal the folder name" % info["id"])

    referenced = {}
    for f, s, w in info["avatars"]:
        referenced.setdefault(f, (s, w))

    # Files actually present in the folder.
    present = {}
    total = 0
    for dirpath, dirnames, filenames in os.walk(base):
        rel_dir = os.path.relpath(dirpath, base)
        for d in dirnames:
            rep.add(where, "subfolders are not allowed (%s)" % os.path.join(rel_dir, d).lstrip("./"))
        for fn in filenames:
            p = os.path.join(dirpath, fn)
            rel = os.path.relpath(p, base)
            if os.path.islink(p):
                rep.add(where, "symbolic links are not allowed (%s)" % rel)
                continue
            with open(p, "rb") as fh:
                data = fh.read()
            total += len(data)
            present[rel] = data
    if total > MAX_PACK_BYTES:
        rep.add(where, "the pack folder is larger than 1 MB")
    for rel, data in present.items():
        if rel == "pack.json":
            continue
        if not rel.endswith(".png"):
            rep.add(where, "file %r is not allowed; a pack folder holds pack.json and .png avatars only" % rel)
        elif rel not in referenced:
            rep.add(where, "file %r is not referenced by any bot avatar" % rel)

    for f, (s, w) in referenced.items():
        data = present.get(f)
        if data is None:
            rep.add(w, "avatar file %r is missing" % f)
            continue
        if len(data) > MAX_AVATAR_BYTES:
            rep.add(w, "avatar %r is larger than 256 KB" % f)
        size = png_size(data)
        if size is None:
            rep.add(w, "avatar %r is not a valid PNG" % f)
        elif not (0 < size[0] <= MAX_AVATAR_PX and 0 < size[1] <= MAX_AVATAR_PX):
            rep.add(w, "avatar %r is %dx%d; at most %dx%d pixels" % (f, size[0], size[1], MAX_AVATAR_PX, MAX_AVATAR_PX))
        if s and sha256(data) != s:
            rep.add(w, "avatar sha256 does not match the bytes of %r" % f)

    if entry is None:
        rep.add(where, "has no entry in index.json")
        return
    for k in ("id", "name", "version", "description", "author", "license", "minAppVersion"):
        if entry.get(k) != manifest.get(k):
            rep.add(where, "index.json %s does not match pack.json" % k)
    digest = sha256(raw)
    if entry.get("sha256") != digest:
        rep.add(where, "index.json sha256 does not match the bytes of pack.json (expected %s)" % digest)
    listed = set()
    saw_pack = False
    for f in entry.get("files") or []:
        if not isinstance(f, dict):
            continue
        fp, fs = f.get("path"), f.get("sha256")
        if fp in listed:
            rep.add(where, "index.json lists %r more than once" % fp)
        listed.add(fp)
        if fp == "pack.json":
            saw_pack = True
            if fs != digest:
                rep.add(where, "index.json files sha256 for pack.json does not match the bytes")
        elif fp not in referenced:
            rep.add(where, "index.json lists %r but no bot avatar references it" % fp)
        elif fp not in present:
            rep.add(where, "index.json lists %r but the file is missing" % fp)
        elif sha256(present[fp]) != fs:
            rep.add(where, "index.json sha256 for %r does not match the bytes" % fp)
    if not saw_pack:
        rep.add(where, "index.json files must include pack.json")
    for f in referenced:
        if f not in listed:
            rep.add(where, "avatar %r is not listed in index.json files" % f)


def update_digests(root):
    """Rewrites sha256 values in index.json from the files on disk. Does not add or remove packs."""
    path = os.path.join(root, "index.json")
    with open(path, "r", encoding="utf-8") as f:
        index = json.load(f)
    for e in index.get("packs", []):
        base = os.path.join(root, "packs", e["id"])
        with open(os.path.join(base, "pack.json"), "rb") as f:
            digest = sha256(f.read())
        e["sha256"] = digest
        for fh in e.get("files", []):
            with open(os.path.join(base, fh["path"]), "rb") as f:
                fh["sha256"] = sha256(f.read())
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(index, f, indent=2, ensure_ascii=False)
        f.write("\n")


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    root = os.path.abspath(args[0] if args else os.path.join(os.path.dirname(__file__), ".."))
    if "--update-digests" in argv:
        update_digests(root)
    rep = validate_repo(root, Report())
    if rep.ok():
        packs = sorted(os.listdir(os.path.join(root, "packs")))
        print("OK: %d pack(s) valid: %s" % (len(packs), ", ".join(packs)))
        return 0
    for e in rep.errors:
        print("ERROR " + e)
    print("%d error(s)" % len(rep.errors))
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
