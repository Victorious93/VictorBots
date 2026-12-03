#!/usr/bin/env python3
"""adb-driven UI smoke test for VictorBots on an emulator (CI only).

Installs nothing itself: run it after `adb install` of the debug APK. It launches MainActivity,
walks the main screens by tapping on-screen text found through `uiautomator dump`, saves one
screenshot per screen and the full logcat to OUT_DIR, and fails on a FATAL EXCEPTION, an ANR,
the app's own "This screen could not be drawn" fallback, or an expected text that never appears.

It sends nothing: no chat message is typed and no pack is installed. Uses only the stock app
database on a fresh emulator. Standard library only.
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


def open_more_card(heading, max_scroll=8):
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
            if name == "routines":
                i += 1
                if tap_text("Use a template", scroll=4):
                    step(i, "routine-templates", "Use a template")
                    sh("input keyevent 4")  # dismiss the chooser without applying anything
                    time.sleep(1)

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
        f.write("notes (%d):\n" % len(notes) + "\n".join(notes) + "\n")
    print("\n=== %d screenshots; %d failures ===" % (len(captured), len(failures)))
    for fl in failures:
        print("::error::" + fl.splitlines()[0])
        print(fl)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
