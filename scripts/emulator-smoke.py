#!/usr/bin/env python3
"""adb-driven UI smoke test for VictorBots on an emulator (CI only).

Installs nothing itself: run it after `adb install` of the debug APK. It launches MainActivity,
walks the main screens by tapping on-screen text found through `uiautomator dump`, saves one
screenshot per screen and the full logcat to OUT_DIR, and fails on a FATAL EXCEPTION, an ANR,
the app's own "This screen could not be drawn" fallback, or an expected text that never appears.

It sends nothing. The practice dialog uses a fictional answer on an isolated emulator.
Two extra walks run on the Bot packs screen:

* Publish form (hard): clone a built-in bot, open Publish as PR, choose two bots, tick every extra
  box the form offers, type an author and reach the export review screen. It never taps an Open
  GitHub button, so no browser starts and nothing is written to the network.
* Avatar install (soft on network trouble): load the official store (a GET), review a pack that
  has an avatar and install it. If GitHub cannot be reached the step logs why and skips; a
  failure after the store did load (no avatar shown, install error) still fails the run.

Uses only the stock app database on a fresh emulator. Standard library only.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.victorious.bots"
ACT = PKG + "/.MainActivity"
OUT = os.environ.get("OUT_DIR", "emu-smoke")
ADB = os.environ.get("ADB", "adb")
failures = []
captured = []


def adb(*args, check=True, binary=False, timeout=60):
    r = subprocess.run([ADB, *args], stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
    if check and r.returncode != 0:
        raise RuntimeError("adb %s failed: %s" % (" ".join(args), r.stderr.decode(errors="replace")))
    return r.stdout if binary else r.stdout.decode(errors="replace")


def sh(cmd, **kw):
    return adb("shell", cmd, **kw)


notes = []
LAST = {}
skipped = []


def dump():
    """Nodes on screen, after dismissing ANR dialogs from OTHER packages (emulator noise)."""
    for _ in range(4):
        nodes = raw_dump()
        anr = [n for n in nodes if "isn't responding" in n[0]]
        if not anr or "VictorBots" in anr[0][0] or PKG in anr[0][0]:
            return nodes
        notes.append("dismissed unrelated system dialog: " + anr[0][0])
        print("note: dismissing unrelated system dialog:", anr[0][0], flush=True)
        wait = [n for n in nodes if n[0] == "Wait"]
        if wait:
            tap(wait[0])
        else:
            sh("input keyevent 4", check=False)
        time.sleep(2)
    return raw_dump()


def raw_dump():
    """Return a list of (text, desc, (x1,y1,x2,y2), package) for every node on screen."""
    for _ in range(4):
        sh("rm -f /sdcard/vb-ui.xml", check=False)
        out = sh("uiautomator dump /sdcard/vb-ui.xml", check=False, timeout=45)
        if "dumped" in out:
            xml = sh("cat /sdcard/vb-ui.xml", check=False)
            try:
                root = ET.fromstring(xml[xml.index("<"):])
            except (ValueError, ET.ParseError):
                time.sleep(1)
                continue
            LAST["root"] = root
            nodes = []
            for n in root.iter("node"):
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
                if m:
                    nodes.append((n.get("text", ""), n.get("content-desc", ""), tuple(int(v) for v in m.groups()), n.get("package", "")))
            return nodes
        time.sleep(1)
    return []


def texts(nodes):
    return [t for t, d, b, p in nodes if t] + [d for t, d, b, p in nodes if d]


def find(nodes, pred):
    for n in nodes:
        if pred(n[0]) or (n[1] and pred(n[1])):
            return n
    return None


def tap(node):
    x1, y1, x2, y2 = node[2]
    sh("input tap %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
    time.sleep(1.5)


def scroll_down():
    size = sh("wm size")
    m = re.search(r"(\d+)x(\d+)", size)
    w, h = (int(m.group(1)), int(m.group(2))) if m else (1080, 1920)
    sh("input swipe %d %d %d %d 400" % (w // 2, int(h * 0.70), w // 2, int(h * 0.30)))
    time.sleep(1.2)


def scroll_up():
    size = sh("wm size")
    m = re.search(r"(\d+)x(\d+)", size)
    w, h = (int(m.group(1)), int(m.group(2))) if m else (1080, 1920)
    sh("input swipe %d %d %d %d 400" % (w // 2, int(h * 0.30), w // 2, int(h * 0.70)))
    time.sleep(1.0)


def wait_for(substr, timeout=25, scroll=0):
    """Wait until a node whose text contains substr is on screen (optionally scrolling)."""
    end = time.time() + timeout
    scrolled = 0
    while time.time() < end:
        nodes = dump()
        n = find(nodes, lambda t: substr in t)
        if n:
            return n, nodes
        if scrolled < scroll:
            scroll_down()
            scrolled += 1
        else:
            time.sleep(1)
    return None, dump()


def app_alive():
    return sh("pidof " + PKG, check=False).strip() != ""


def check_screen(name, nodes):
    if not app_alive():
        failures.append("%s: app process is not running (crash?)" % name)
    if any("could not be drawn" in t for t in texts(nodes)):
        failures.append("%s: app showed 'This screen could not be drawn'" % name)
    if any(("isn't responding" in t or "has stopped" in t or "keeps stopping" in t) and "VictorBots" in t for t in texts(nodes)):
        failures.append("%s: system crash/ANR dialog on screen" % name)
    # The uiautomator dump only lists windows on screen: our package must own some of them.
    pkgs = sorted(set(n[3] for n in nodes if n[3]))
    if PKG not in pkgs:
        failures.append("%s: app is not in the foreground (on screen: %s)" % (name, ", ".join(pkgs) or "nothing"))


def shot(idx, name):
    path = os.path.join(OUT, "%02d-%s.png" % (idx, name))
    png = adb("exec-out", "screencap", "-p", binary=True)
    with open(path, "wb") as f:
        f.write(png)
    captured.append(os.path.basename(path))
    print("screenshot", path, len(png), "bytes", flush=True)


def step(idx, name, expect, scroll=0):
    n, nodes = wait_for(expect, scroll=scroll)
    if n is None:
        failures.append("%s: expected text %r never appeared" % (name, expect))
        print("FAIL", name, "missing", repr(expect), "on screen:", texts(nodes)[:25], flush=True)
    else:
        print("OK  ", name, "shows", repr(expect), flush=True)
    check_screen(name, nodes)
    shot(idx, name)
    return nodes


def open_more_card(heading, max_scroll=14):
    """On More, scroll to the card with this heading and tap the Open button below it."""
    for _ in range(max_scroll + 1):
        nodes = dump()
        h = find(nodes, lambda t: t == heading)
        if h:
            below = [n for n in nodes if n[0] == "Open" and n[2][1] >= h[2][3]]
            if below:
                tap(min(below, key=lambda n: n[2][1]))
                return True
        scroll_down()
    failures.append("More: could not find the Open button for %r" % heading)
    return False


def tap_text(substr, timeout=20, scroll=0, exact=False):
    if exact:
        end = time.time() + timeout
        n = None
        while n is None and time.time() < end:
            n = find(dump(), lambda t: t == substr)
    else:
        n, _ = wait_for(substr, timeout=timeout, scroll=scroll)
    if n is None:
        failures.append("could not find %r to tap" % substr)
        return False
    tap(n)
    return True


def lower_find(nodes, substr):
    sub = substr.lower()
    return find(nodes, lambda t: sub in t.lower())


def tap_ci(substr, timeout=20, scroll=0, exact=False):
    """Tap the first node whose text equals/contains substr, ignoring case (dialog buttons are upper case)."""
    sub = substr.lower()
    end = time.time() + timeout
    scrolled = 0
    while time.time() < end:
        nodes = dump()
        n = find(nodes, (lambda t: t.lower() == sub) if exact else (lambda t: sub in t.lower()))
        if n:
            tap(n)
            return True
        if scrolled < scroll:
            scroll_down()
            scrolled += 1
        else:
            time.sleep(1)
    failures.append("could not find %r to tap" % substr)
    return False


def is_checked(substr):
    """True/False for the CheckBox whose text contains substr in the last dump, None if absent."""
    root = LAST.get("root")
    if root is None:
        return None
    for n in root.iter("node"):
        if substr in n.get("text", "") and n.get("checkable") == "true":
            return n.get("checked") == "true"
    return None


def ime_shown():
    return "mInputShown=true" in sh("dumpsys input_method", check=False, timeout=30)


def publish_walk(i):
    """Publish as PR for the cloned bot: choose two bots, tick every extra box, export, review. Returns next index."""
    if not tap_ci("Publish as PR\u2026", exact=True, scroll=6):
        return i
    i += 1
    nodes = step(i, "publish-choose-bots", "Choose bots to publish")
    if is_checked("QA Auditor (copy)") is not True:
        failures.append("publish-choose-bots: the bot we came from is not ticked by default")
    # tick a second bot so the pack has two
    if tap_ci("Chief of Staff", exact=True, scroll=3):
        dump()
        if is_checked("Chief of Staff") is not True:
            failures.append("publish-choose-bots: tapping Chief of Staff did not tick it")
    i += 1
    shot(i, "publish-two-bots-ticked")
    if not tap_ci("Continue", exact=True):
        return i
    i += 1
    nodes = step(i, "publish-form", "Pack id (kebab-case")
    # tick every extra the form offers (avatar image, routine templates, writing styles)
    ticked = []
    prefixes = ("Avatar image (PNG", "Routine template:", "Writing style:")
    seen_inc = set()
    for _ in range(14):
        nodes = dump()
        seen_inc |= set(t for t in texts(nodes) if t.startswith("ALSO INCLUDE FOR"))
        new = [n for n in nodes if n[0].startswith(prefixes) and n[0] not in ticked]
        if new:
            tap(new[0])
            ticked.append(new[0][0])
            dump()
            if is_checked(new[0][0]) is not True:
                failures.append("publish-form: tapping %r did not tick it" % new[0][0])
            continue
        before = texts(nodes)
        scroll_down()
        if texts(dump()) == before:
            break
    print("publish form: ticked %d extra box(es): %s" % (len(ticked), ticked), flush=True)
    notes.append("publish form ticked extras: %d" % len(ticked))
    print("publish form sections:", sorted(seen_inc), flush=True)
    if len(seen_inc) < 2:
        failures.append("publish-form: expected an 'ALSO INCLUDE FOR' section for each of the two bots, saw %s" % sorted(seen_inc))
    i += 1
    shot(i, "publish-form-extras")
    # author is required; its field shows the hint when empty. Done last: the keyboard shrinks the dialog.
    for _ in range(8):
        scroll_up()
    if tap_ci("Your name or GitHub user name", exact=True, scroll=6):
        sh("input text SmokeTester")
        time.sleep(1)
        # Never press BACK here: with no keyboard open it would dismiss the dialog. Only if the Export
        # button is hidden by the keyboard do we send ESCAPE, which hides the IME and keeps the dialog.
        if not find(dump(), lambda t: t.lower() == "export"):
            sh("input keyevent 111", check=False)
            time.sleep(1)
    i += 1
    shot(i, "publish-form-filled")
    if not tap_ci("Export", exact=True, scroll=4):
        return i
    i += 1
    nodes = step(i, "publish-review", "Propose this pack on GitHub")
    texts_now = texts(nodes)
    if not any("checked with the app's pack validator" in t for t in texts_now):
        n2, nodes = wait_for("checked with the app's pack validator", timeout=8, scroll=2)
        if n2 is None:
            failures.append("publish-review: the validator line is missing from the review screen")
    # nothing may have launched a browser
    top = sh("dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity'", check=False, timeout=30)
    if PKG not in top:
        failures.append("publish-review: the app is no longer the resumed activity (browser opened?): " + top.strip())
    return i


def avatar_install(i):
    """Official store -> review a pack with an avatar -> install it. Soft-skips only on network trouble."""
    restart()
    tap_text("More", exact=True)
    wait_for("Everything else")
    if not open_more_card("Bot packs"):
        return i
    wait_for("Install bots from a repository")
    if not tap_ci("Load official store", exact=True, scroll=2):
        return i
    end = time.time() + 60
    loaded = False
    why = ""
    while time.time() < end:
        nodes = dump()
        if find(nodes, lambda t: "at commit " in t and t.startswith("Lists packs in")):
            loaded = True
            break
        # a failed load shows its reason in the Official store card next to the Reload button
        card = [t for t in texts(nodes) if t.startswith("Lists packs in")]
        status = [n[0] for n in nodes if n[0] and n[0] != "Loading\u2026" and any(k in n[0].lower() for k in ("could not", "unable", "timed out", "timeout", "failed", "unknown host", "network", "resolve", "refused", "http"))]
        if card and status and not find(nodes, lambda t: t == "Loading\u2026"):
            why = status[0]
            break
        time.sleep(2)
    i += 1
    if not loaded:
        reason = why or "the official store did not load within 60 s"
        print("SKIP avatar-install: " + reason, flush=True)
        skipped.append("avatar-install: " + reason)
        shot(i, "avatar-install-skipped")
        return i
    shot(i, "official-store-loaded")
    # review DroidCommand Coach (it has an avatar since victorbots-packs PR #2)
    nodes = dump()
    head = find(nodes, lambda t: t == "DroidCommand Coach")
    for _ in range(8):
        if head:
            break
        scroll_down()
        nodes = dump()
        head = find(nodes, lambda t: t == "DroidCommand Coach")
    if not head:
        failures.append("avatar-install: DroidCommand Coach is not listed in the official store")
        return i
    below = []
    for _ in range(4):
        below = [n for n in nodes if n[0] == "Review\u2026" and head and n[2][1] >= head[2][3]]
        if below:
            break
        scroll_down()
        nodes = dump()
        head = find(nodes, lambda t: t == "DroidCommand Coach")
    if not below:
        failures.append("avatar-install: no Review button under DroidCommand Coach")
        return i
    tap(min(below, key=lambda n: n[2][1]))
    i += 1
    n, nodes = wait_for("AVATARS (checked", timeout=40, scroll=3)
    if n is None:
        failures.append("avatar-install: the review screen shows no avatar section (pack has no avatar, or fetch failed)")
        print("FAIL avatar review on screen:", texts(nodes)[:25], flush=True)
    check_screen("pack-review-avatar", nodes)
    shot(i, "pack-review-avatar")
    if n is None:
        return i
    if tap_ci("Install", exact=True, scroll=10):
        i += 1
        step(i, "pack-installed-avatar", "Pack installed")
        n2, nodes = wait_for("avatar image was installed", timeout=5)
        if n2 is None:
            failures.append("avatar-install: the install message does not say an avatar image was installed")
        tap_ci("OK", exact=True, timeout=5)
    return i


def restart():
    sh("am force-stop " + PKG)
    sh("am start -W -n " + ACT)
    time.sleep(3)


def main():
    os.makedirs(OUT, exist_ok=True)
    adb("logcat", "-c", check=False)
    sh("settings put global window_animation_scale 0", check=False)
    sh("settings put global transition_animation_scale 0", check=False)
    sh("settings put global animator_duration_scale 0", check=False)
    sh("input keyevent 82", check=False)  # unlock / wake
    for _ in range(60):
        if sh("getprop sys.boot_completed", check=False).strip() == "1":
            break
        time.sleep(2)
    time.sleep(10)  # let first-boot system apps settle
    dump()  # dismisses any unrelated "isn't responding" dialog
    restart()

    i = 1
    nodes = step(i, "bots-list", "A bot for every")
    starters = ["Chief of Staff", "Android Engineer", "QA Auditor", "Knowledge Keeper"]
    seen = set(t for t in texts(nodes) if t in starters)
    for _ in range(3):
        if len(seen) == len(starters):
            break
        scroll_down()
        seen |= set(t for t in texts(dump()) if t in starters)
    for s in starters:
        if s not in seen:
            failures.append("bots-list: starter bot %r not listed" % s)
    print("starter bots seen:", sorted(seen), flush=True)

    restart()
    i += 1
    if tap_text("Open conversation"):
        step(i, "chat-chief-of-staff", "Chief of Staff")
        # A rehearsal should work with no provider and should not store a skipped turn.
        if tap_text("⋮", exact=True) and tap_ci("Practice as this bot", scroll=5):
            step(i, "reply-practice", "What are you up to today?")
            remember = "Remember this reply for this bot"
            if is_checked(remember) is not False:
                failures.append("reply-practice: learning must start off")
            if tap_ci("Next", exact=True):
                skipped_nodes = step(i, "reply-practice-skipped", "I missed your call.")
                if "Skipped. Nothing saved." not in texts(skipped_nodes):
                    failures.append("reply-practice: missing skip receipt")
                if tap_text(remember) and tap_text("Type how you would text back"):
                    sh("input text All%sgood")
                    time.sleep(1)
                    # ESC can cancel an Android dialog. The resized form keeps its
                    # save button above the keyboard and hides the IME on success.
                    shot(i, "reply-practice-ready")
                    if tap_ci("Save & next", exact=True):
                        saved_nodes = step(i, "reply-practice-saved", "Example in bot memory.", scroll=2)
                        if is_checked(remember) is not False or not lower_find(saved_nodes, "Type how you would text back"):
                            failures.append("reply-practice: the switch and field must reset")
                        if not lower_find(saved_nodes, "That interview was rough"):
                            failures.append("reply-practice: missing next prompt")
            tap_ci("Close", exact=True)
        # Bot editor: the per-bot DroidCommand model picker (nothing is loaded; DroidCommand is not installed in CI).
        i += 1
        if tap_text("⋮", exact=True) and tap_text("Edit bot (provider, model, policy)"):
            step(i, "bot-editor-dca-model", "DroidCommand model", scroll=6)
            sh("input keyevent 4")  # dismiss the editor without saving
            time.sleep(1)
    sh("input keyevent 4")  # back to the list (MainActivity.onBackPressed)
    time.sleep(1.5)
    i += 1
    step(i, "back-to-bots", "A bot for every")

    for tab, expect in (("Teams", "Specialists, together"), ("Jobs", "Real work, real status")):
        i += 1
        if tap_text(tab, exact=True):
            step(i, tab.lower(), expect)

    i += 1
    tap_text("More", exact=True)
    step(i, "more", "Everything else")

    for heading, name, expect in (
        ("Bot packs", "bot-packs", "Install bots from a repository"),
        ("Routines", "routines", "Scheduled work"),
        ("Providers, policy & connection tests", "settings-providers", "Where text may go"),
        ("Memory", "memory", "What bots remember"),
        ("Skills", "skills", "Reusable instructions"),
        ("Backup & restore", "backup", "Export and restore"),
        ("DroidCommand link", "droidcommand-link", "Same-device link"),
        ("Capability tiers", "capability-tiers", "What can run, and who runs it"),
        ("Web search", "web-search", "Search while you chat"),
        ("MCP servers on this phone", "mcp-servers", "Tools on this phone"),
    ):
        restart()
        tap_text("More", exact=True)
        wait_for("Everything else")
        i += 1
        if open_more_card(heading):
            step(i, name, expect)
            if name == "bot-packs":
                # Clone screen for a built-in bot (no network, no pack install needed).
                i += 1
                if tap_text("Choose a bot", scroll=6) and tap_text("QA Auditor", exact=True):
                    step(i, "pack-bot", "PACK BOT")
                    i += 1
                    if tap_text("Clone", exact=True):
                        step(i, "pack-bot-cloned", "QA Auditor (copy)")
                        i = publish_walk(i)
            if name == "routines":
                i += 1
                if tap_text("Use a template", scroll=4):
                    step(i, "routine-templates", "Use a template")
                    sh("input keyevent 4")  # dismiss the chooser without applying anything
                    time.sleep(1)

    i = avatar_install(i)

    time.sleep(2)
    log = adb("logcat", "-d", "-v", "threadtime", check=False, timeout=120)
    with open(os.path.join(OUT, "logcat.txt"), "w") as f:
        f.write(log)
    fatal = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and PKG in l) or ("ANR in " + PKG) in l]
    if fatal:
        lines = log.splitlines()
        k = lines.index(fatal[0])
        excerpt = "\n".join(lines[max(0, k - 2):k + 40])
        failures.append("logcat shows a crash/ANR:\n" + excerpt)
    with open(os.path.join(OUT, "summary.txt"), "w") as f:
        f.write("screens captured (%d):\n" % len(captured) + "\n".join(captured) + "\n\n")
        f.write("failures (%d):\n" % len(failures) + "\n".join(failures) + "\n\n")
        f.write("notes (%d):\n" % len(notes) + "\n".join(notes) + "\n\n")
        f.write("skipped (%d):\n" % len(skipped) + "\n".join(skipped) + "\n")
    for sk in skipped:
        print("::warning::skipped " + sk)
    print("\n=== %d screenshots; %d failures; %d skipped ===" % (len(captured), len(failures), len(skipped)))
    for fl in failures:
        print("::error::" + fl.splitlines()[0])
        print(fl)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
