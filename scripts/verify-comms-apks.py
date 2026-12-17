#!/usr/bin/env python3
"""Read-only APK identity/artifact evidence for the isolated no-send Fleet test."""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import subprocess
import sys
import zipfile

PACKAGES = {
    "victorbots": "com.victorious.bots",
    "droidcommand": "ai.droidcommand.app",
    "victorsms": "com.victorious.sms",
}
HEX40 = re.compile(r"[a-fA-F0-9]{40}")
HEX64 = re.compile(r"[a-fA-F0-9]{64}")
BADGING = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'", re.M)
MIN_SDK = re.compile(r"^sdkVersion:'([1-9][0-9]{0,3})'[ \t]*$")
CERT = re.compile(r"^(?:V[1-4](?:\.[0-9]+)? )?Signer(?: #\d+)?:? certificate SHA-256 digest: ([a-fA-F0-9]{64})[ \t]*$", re.M)


def tool_output(argv):
    return subprocess.run(argv, capture_output=True, check=True, text=True, timeout=45).stdout


def stream_sha256(file):
    checksum = hashlib.sha256()
    for chunk in iter(lambda: file.read(1024 * 1024), b""):
        checksum.update(chunk)
    return checksum.hexdigest()


def verify_archive(role, apk, archive, expected_digest):
    """Read a pinned ZIP in place; never unpack untrusted paths onto disk."""
    archive = Path(archive).resolve(strict=True)
    apk = Path(apk).resolve(strict=True)
    if not HEX64.fullmatch(expected_digest):
        raise ValueError(f"{role}: archive pin must be a SHA-256 digest")
    if (not archive.is_file() or archive.stat().st_size > 512_000_000
            or not apk.is_file() or not 0 < apk.stat().st_size <= 300_000_000):
        raise ValueError(f"{role}: expected bounded ZIP and APK files")
    with archive.open("rb") as source:
        archive_digest = stream_sha256(source)
        if archive_digest != expected_digest.lower():
            raise ValueError(f"{role}: artifact archive SHA-256 does not match its pin")
        source.seek(0)
        with zipfile.ZipFile(source) as zipped:
            members = [member for member in zipped.infolist() if not member.is_dir()
                       and PurePosixPath(member.filename).name == apk.name]
            if len(members) != 1:
                raise ValueError(f"{role}: missing or ambiguous archive APK filename")
            member = members[0]
            if member.flag_bits & 1 or stat.S_ISLNK(member.external_attr >> 16):
                raise ValueError(f"{role}: archive APK must be an ordinary, readable member")
            if member.file_size != apk.stat().st_size:
                raise ValueError(f"{role}: selected file is not the archive APK")
            with zipped.open(member) as inner:
                archive_apk_digest = stream_sha256(inner)
    with apk.open("rb") as local:
        if stream_sha256(local) != archive_apk_digest:
            raise ValueError(f"{role}: selected file is not the archive APK")
    return archive_digest, archive_apk_digest


def apk_evidence(role, commit, apk, build_tools, read_tool=tool_output, *, device_api=None):
    """Commit is an operator-supplied label; a binary cannot prove which commit built it."""
    if not HEX40.fullmatch(commit):
        raise ValueError(f"{role}: provide the complete 40-character source commit")
    path = Path(apk).resolve(strict=True)
    if not path.is_file() or path.suffix.lower() != ".apk":
        raise ValueError(f"{role}: expected an APK file")
    badging = read_tool([str(build_tools / "aapt"), "dump", "badging", str(path)])
    fields = BADGING.search(badging)
    if not fields or fields[1] != PACKAGES[role]:
        raise ValueError(f"{role}: expected package {PACKAGES[role]}")
    sdk_lines = [line for line in badging.splitlines() if line.startswith("sdkVersion:")]
    sdk_match = MIN_SDK.fullmatch(sdk_lines[0]) if len(sdk_lines) == 1 else None
    minimum = int(sdk_match[1]) if sdk_match else None
    if device_api is not None:
        if minimum is None:
            raise ValueError(f"{role}: missing or invalid minimum Android API in APK metadata")
        if minimum > device_api:
            raise ValueError(f"{role}: requires Android API {minimum}, target is {device_api}")
    verify = [str(build_tools / "apksigner"), "verify", "--print-certs"]
    signers = {s.lower() for s in CERT.findall(read_tool([*verify, str(path)]))}
    if len(signers) != 1:
        raise ValueError(f"{role}: expected exactly one verified signer")
    if device_api is not None:
        target_verify = [*verify, "--min-sdk-version", str(device_api),
                         "--max-sdk-version", str(device_api), str(path)]
        target_signers = {s.lower() for s in CERT.findall(read_tool(target_verify))}
        if target_signers != signers:
            raise ValueError(f"{role}: signer differs at target Android API {device_api}")
    with path.open("rb") as data:
        checksum = stream_sha256(data)
    return {
        "declared_source_commit": commit.lower(),
        "package": fields[1],
        "version_code": int(fields[2]),
        "version_name": fields[3],
        "min_sdk": minimum,
        "apk_file": path.name,
        "apk_sha256": checksum,
        "signer_sha256": signers.pop(),
    }


def native_abis(entries):
    return {name.split("/")[1] for name in entries if re.fullmatch(r"lib/[^/]+/[^/]+[.]so", name)}


def verify_device_abi(role, apk, target):
    with zipfile.ZipFile(apk) as archive:
        abis = native_abis(archive.namelist())
    if abis and target not in abis:
        raise ValueError(f"{role}: no {target} native libraries (found {', '.join(sorted(abis))})")
    return sorted(abis)


def verify_hosted_droidcommand(apk, version):
    """Reject an ordinary DroidCommand APK before handing it to a hosted installer."""
    if not version.endswith("-fleet-hosted-test"):
        raise ValueError("droidcommand: expected the dedicated hosted Fleet debug version")
    if Path(apk).stat().st_size > 300_000_000:
        raise ValueError("droidcommand: hosted APK exceeds 300 MB")
    with zipfile.ZipFile(apk) as archive:
        entries = archive.namelist()
    if any(
        entry.endswith((".apk", "/libshizuku.so")) or entry.startswith("assets/shizuku/")
        for entry in map(str.lower, entries)
    ):
        raise ValueError("droidcommand: unexpected nested APK or embedded Shizuku payload")
    if native_abis(entries) != {"x86_64"}:
        raise ValueError("droidcommand: hosted APK must contain only x86_64 native libraries")


def unique_report_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate fixture report field")
        result[key] = value
    return result


def match_isolated_droidcommand_report(path, app, device_api):
    """Cross-check a locally generated verifier report; do not attest the report itself."""
    limit = 256 * 1024
    flags = os.O_RDONLY | getattr(os, "O_NONBLOCK", 0) | getattr(os, "O_BINARY", 0)
    with os.fdopen(os.open(path, flags), "rb") as stream:
        if not stat.S_ISREG(os.fstat(stream.fileno()).st_mode):
            raise ValueError("droidcommand: fixture report must be a regular file")
        raw = stream.read(limit + 1)
    if len(raw) > limit:
        raise ValueError("droidcommand: fixture report exceeds size limit")
    try:
        report = json.loads(raw, object_pairs_hook=unique_report_object)
    except (ValueError, RecursionError):
        raise ValueError("droidcommand: invalid fixture report") from None
    if (not isinstance(report, dict)
            or app["version_name"] != "0.0.0-fleet-draft-fixture"
            or app["min_sdk"] != 28 or app["native_abis"]
            or report.get("package") != app["package"]
            or report.get("version_name") != app["version_name"]
            or type(report.get("min_sdk")) is not int
            or report["min_sdk"] != app["min_sdk"]
            or report.get("native_libraries") is not False
            or report.get("device_tested") is not False
            or report.get("ci_payload_match") is not True
            or report.get("signer_verified") is not True
            or report.get("sha256") != app["apk_sha256"]
            or report.get("signer_sha256") != app["signer_sha256"]
            or report.get("ci_commit") != app["declared_source_commit"]
            or type(report.get("signature_device_api")) is not int
            or report["signature_device_api"] != device_api
            or not isinstance(report.get("ci_archive_sha256"), str)
            or not HEX64.fullmatch(report["ci_archive_sha256"])):
        raise ValueError("droidcommand: isolated fixture report does not match this APK, API or source")
    return report["ci_archive_sha256"].lower()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-tools", type=Path, required=True, help="Android SDK build-tools directory containing aapt and apksigner")
    parser.add_argument("--droidcommand-pin", required=True, help="DroidCommand signer already expected by VictorBots, SHA-256 hex")
    parser.add_argument("--victorbots-pin", help="independently trusted VictorBots signer, SHA-256 hex")
    parser.add_argument("--victorsms-pin", help="independently trusted VictorSMS signer, SHA-256 hex")
    parser.add_argument("--hosted-droidcommand", action="store_true",
                        help="check historical x86_64 APK identity only; not valid for acceptance")
    parser.add_argument("--device-abi", choices=("arm64-v8a", "x86_64"),
                        help="check the same device ABI across all APKs (hosted mode implies x86_64)")
    parser.add_argument("--device-api", type=int,
                        help="Android API level of the intended device (not the OS version name)")
    parser.add_argument("--acceptance-preflight", action="store_true",
                        help="require ARM64, a target API, all three archive pins and a matched isolated fixture report")
    parser.add_argument("--isolated-droidcommand-report", type=Path,
                        help="local signed-fixture verifier report, required for ARM64 acceptance")
    parser.add_argument("--archive-pin", action="append", nargs=3, default=[],
                        metavar=("ROLE", "SHA256", "ZIP"),
                        help="verify the downloaded ZIP digest and selected APK; specify for all three roles")
    for role in PACKAGES:
        parser.add_argument(f"--{role}", required=True, nargs=2, metavar=("COMMIT", "APK"))
    parser.add_argument("--isolated-droidcommand-evidence-pin",
                        help="independently published SHA-256 of the unsigned fixture's CI evidence ZIP")
    args = parser.parse_args()
    if args.hosted_droidcommand and args.device_abi not in (None, "x86_64"):
        parser.error("the dedicated hosted DroidCommand APK requires x86_64")
    if args.device_api is not None and not 1 <= args.device_api <= 9999:
        parser.error("device API must be a positive Android API level")
    device_abi = "x86_64" if args.hosted_droidcommand else args.device_abi
    if args.acceptance_preflight and device_abi not in (None, "arm64-v8a"):
        parser.error("acceptance preflight requires the isolated ARM64 fixture; legacy x86_64 is identity-only")
    pin = args.droidcommand_pin.replace(":", "")
    if not HEX64.fullmatch(pin):
        parser.error("DroidCommand pin must be a SHA-256 certificate digest")
    try:
        pins = {}
        for role, digest, archive in args.archive_pin:
            if role not in PACKAGES or role in pins:
                raise ValueError("unknown or duplicate archive role")
            pins[role] = (digest, archive)
        arm_acceptance = args.acceptance_preflight and device_abi == "arm64-v8a"
        evidence_pin = args.isolated_droidcommand_evidence_pin
        if (args.isolated_droidcommand_report is not None or evidence_pin is not None) and not arm_acceptance:
            raise ValueError("isolated fixture evidence applies only to ARM64 acceptance preflight")
        if args.acceptance_preflight:
            if pins.keys() != PACKAGES.keys():
                raise ValueError("acceptance preflight requires all three archive pins")
            if device_abi is None:
                raise ValueError("acceptance preflight requires a target device ABI")
            if args.device_api is None:
                raise ValueError("acceptance preflight requires the target Android API level")
            if arm_acceptance and args.isolated_droidcommand_report is None:
                raise ValueError("ARM64 acceptance requires the isolated DroidCommand fixture report")
            if arm_acceptance and (evidence_pin is None or not HEX64.fullmatch(evidence_pin)):
                raise ValueError("ARM64 acceptance requires a valid DroidCommand CI evidence ZIP pin")
        if pins and pins.keys() != PACKAGES.keys():
            raise ValueError("archive pins are required for all three roles")
        peer_pins = {}
        for role in ("victorbots", "victorsms"):
            value = getattr(args, f"{role}_pin")
            if value is None:
                if args.acceptance_preflight:
                    raise ValueError(f"{role}: acceptance preflight requires an independently trusted signer pin")
                continue
            peer_pin = value.replace(":", "")
            if not HEX64.fullmatch(peer_pin):
                raise ValueError(f"{role}: signer pin must be a SHA-256 certificate digest")
            peer_pins[role] = peer_pin.lower()
        verified = {}
        for role, (digest, archive) in pins.items():
            verified[role] = verify_archive(role, getattr(args, role)[1], archive, digest)
        apps = {role: apk_evidence(role, *getattr(args, role), args.build_tools.resolve(),
                                   device_api=args.device_api) for role in PACKAGES}
        if apps["droidcommand"]["signer_sha256"] != pin.lower():
            raise ValueError("DroidCommand signer differs from the trusted VictorBots pin; do not pair with this APK")
        for role, trusted_pin in peer_pins.items():
            if apps[role]["signer_sha256"] != trusted_pin:
                raise ValueError(f"{role}: signer differs from the trusted peer pin; do not pair with this APK")
        if args.hosted_droidcommand:
            verify_hosted_droidcommand(args.droidcommand[1], apps["droidcommand"]["version_name"])
        if device_abi is not None:
            for role in PACKAGES:
                apps[role]["native_abis"] = verify_device_abi(role, getattr(args, role)[1], device_abi)
        for role, (archive_digest, apk_digest) in verified.items():
            if apk_digest != apps[role]["apk_sha256"]:
                raise ValueError(f"{role}: APK changed during preflight")
            apps[role]["artifact_archive_sha256"] = archive_digest
        if arm_acceptance:
            report_digest = match_isolated_droidcommand_report(
                args.isolated_droidcommand_report, apps["droidcommand"], args.device_api,
            )
            if report_digest != evidence_pin.lower():
                raise ValueError("droidcommand: fixture report does not match the CI evidence ZIP pin")
            apps["droidcommand"]["ci_evidence_archive_sha256"] = report_digest
    except (OSError, ValueError, NotImplementedError, subprocess.SubprocessError, zipfile.BadZipFile) as err:
        print(f"APK preflight failed: {err}", file=sys.stderr)
        return 1
    print(json.dumps({"phase": "apk_identity_preflight_only", "three_app_handoff_run": False,
                      "all_artifact_archives_verified": bool(verified),
                      "both_peer_signer_pins_verified": len(peer_pins) == 2,
                      "selected_device_abi": device_abi,
                      "selected_device_api": args.device_api,
                      "isolated_droidcommand_report_matched": arm_acceptance,
                      "hosted_droidcommand_verified": args.hosted_droidcommand, "apps": apps}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
