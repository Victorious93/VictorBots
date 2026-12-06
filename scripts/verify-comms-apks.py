#!/usr/bin/env python3
"""Read-only APK identity/artifact evidence for the isolated no-send Fleet test."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

PACKAGES = {
    "victorbots": "com.victorious.bots",
    "droidcommand": "ai.droidcommand.app",
    "victorsms": "com.victorious.sms",
}
HEX40 = re.compile(r"[a-fA-F0-9]{40}")
HEX64 = re.compile(r"[a-fA-F0-9]{64}")
BADGING = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'", re.M)
CERT = re.compile(r"^(?:V[1-4](?:\.[0-9]+)? )?Signer(?: #\d+)? certificate SHA-256 digest: ([a-fA-F0-9]{64})[ \t]*$", re.M)


def tool_output(argv):
    return subprocess.run(argv, capture_output=True, check=True, text=True, timeout=45).stdout


def apk_evidence(role, commit, apk, build_tools, read_tool=tool_output):
    """Commit is an operator-supplied label; a binary cannot prove which commit built it."""
    if not HEX40.fullmatch(commit):
        raise ValueError(f"{role}: provide the complete 40-character source commit")
    path = Path(apk).resolve(strict=True)
    if not path.is_file() or path.suffix.lower() != ".apk":
        raise ValueError(f"{role}: expected an APK file")
    fields = BADGING.search(read_tool([str(build_tools / "aapt"), "dump", "badging", str(path)]))
    if not fields or fields[1] != PACKAGES[role]:
        raise ValueError(f"{role}: expected package {PACKAGES[role]}")
    signers = {s.lower() for s in CERT.findall(read_tool([str(build_tools / "apksigner"), "verify", "--print-certs", str(path)]))}
    if len(signers) != 1:
        raise ValueError(f"{role}: expected exactly one verified signer")
    checksum = hashlib.sha256()
    with path.open("rb") as data:
        for chunk in iter(lambda: data.read(1024 * 1024), b""):
            checksum.update(chunk)
    return {
        "declared_source_commit": commit.lower(),
        "package": fields[1],
        "version_code": int(fields[2]),
        "version_name": fields[3],
        "apk_file": path.name,
        "apk_sha256": checksum.hexdigest(),
        "signer_sha256": signers.pop(),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-tools", type=Path, required=True, help="Android SDK build-tools directory containing aapt and apksigner")
    parser.add_argument("--droidcommand-pin", required=True, help="DroidCommand signer already expected by VictorBots, SHA-256 hex")
    for role in PACKAGES:
        parser.add_argument(f"--{role}", required=True, nargs=2, metavar=("COMMIT", "APK"))
    args = parser.parse_args()
    pin = args.droidcommand_pin.replace(":", "")
    if not HEX64.fullmatch(pin):
        parser.error("DroidCommand pin must be a SHA-256 certificate digest")
    try:
        apps = {role: apk_evidence(role, *getattr(args, role), args.build_tools.resolve()) for role in PACKAGES}
        if apps["droidcommand"]["signer_sha256"] != pin.lower():
            raise ValueError("DroidCommand signer differs from the trusted VictorBots pin; do not pair with this APK")
    except (OSError, ValueError, subprocess.SubprocessError) as err:
        print(f"APK preflight failed: {err}", file=sys.stderr)
        return 1
    print(json.dumps({"phase": "apk_identity_preflight_only", "three_app_handoff_run": False, "apps": apps}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
