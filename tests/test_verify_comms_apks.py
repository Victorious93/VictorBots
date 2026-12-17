import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile
from unittest.mock import patch


SPEC = importlib.util.spec_from_file_location(
    "verify_comms_apks", Path(__file__).resolve().parents[1] / "scripts/verify-comms-apks.py"
)
APP = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(APP)


class FleetApkPreflightTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tools = Path(temp.name)
        self.apk = self.tools / "fake-debug.apk"
        self.apk.write_bytes(b"test APK stub")
        self.commit = "a" * 40
        self.pin = "b" * 64

    def metadata(self, package, signers=None):
        if signers is None:
            signers = [self.pin]

        def read(argv):
            if argv[0].endswith("/aapt"):
                self.assertEqual(["dump", "badging", str(self.apk)], argv[1:])
                return f"package: name='{package}' versionCode='2' versionName='0.2.0'\n"
            self.assertEqual(["verify", "--print-certs", str(self.apk)], argv[1:])
            return "".join(f"Signer #{i} certificate SHA-256 digest: {pin}\n" for i, pin in enumerate(signers, 1))
        return read

    def test_records_bytes_package_version_and_verified_signer(self):
        evidence = APP.apk_evidence("victorbots", self.commit, self.apk, self.tools, self.metadata("com.victorious.bots"))
        self.assertEqual(self.commit, evidence["declared_source_commit"])
        self.assertEqual(2, evidence["version_code"])
        self.assertEqual(hashlib.sha256(b"test APK stub").hexdigest(), evidence["apk_sha256"])
        self.assertEqual(self.pin, evidence["signer_sha256"])
        self.assertEqual("fake-debug.apk", evidence["apk_file"])

    def test_new_apksigner_labels_the_signing_scheme(self):
        def read(argv):
            if argv[0].endswith("/apksigner"):
                return f"V2 Signer: certificate SHA-256 digest: {self.pin}\n"
            return self.metadata("ai.droidcommand.app")(argv)

        evidence = APP.apk_evidence("droidcommand", self.commit, self.apk, self.tools, read)
        self.assertEqual(self.pin, evidence["signer_sha256"])

    def test_conflicting_signed_scheme_digests_are_rejected(self):
        def read(argv):
            if argv[0].endswith("/apksigner"):
                return f"V2 Signer: certificate SHA-256 digest: {self.pin}\n" + f"V3 Signer #1 certificate SHA-256 digest: {'c' * 64}\n"
            return self.metadata("ai.droidcommand.app")(argv)

        with self.assertRaisesRegex(ValueError, "exactly one verified signer"):
            APP.apk_evidence("droidcommand", self.commit, self.apk, self.tools, read)

    def test_rejects_wrong_package_and_ambiguous_signatures(self):
        bad = [
            self.metadata("com.victorious.sms.voip"),
            self.metadata("com.victorious.sms", [self.pin, "c" * 64]),
            self.metadata("com.victorious.sms", []),
        ]
        for output in bad:
            with self.subTest(output=output), self.assertRaises(ValueError):
                APP.apk_evidence("victorsms", self.commit, self.apk, self.tools, output)

    def test_signature_tool_failure_and_short_commit_are_not_accepted(self):
        def fail(argv):
            if argv[0].endswith("/apksigner"):
                raise subprocess.CalledProcessError(1, argv)
            return self.metadata("com.victorious.bots")(argv)

        with self.assertRaises(subprocess.CalledProcessError):
            APP.apk_evidence("victorbots", self.commit, self.apk, self.tools, fail)
        with self.assertRaises(ValueError):
            APP.apk_evidence("victorbots", self.commit[:7], self.apk, self.tools, fail)

    def hosted_zip(self, *entries):
        with zipfile.ZipFile(self.apk, "w") as apk:
            for path in entries:
                apk.writestr(path, b"stub")

    def test_target_api_verifies_signature_without_weakening_the_broad_check(self):
        baseline = self.metadata("com.victorious.bots")
        verify_at_target = ["verify", "--print-certs", "--min-sdk-version", "28",
                            "--max-sdk-version", "28", str(self.apk)]
        for target_pin in (self.pin, "c" * 64):
            with self.subTest(target_pin=target_pin):
                calls = []

                def read(argv):
                    calls.append(argv[1:])
                    if argv[1:] == verify_at_target:
                        return f"Signer #1 certificate SHA-256 digest: {target_pin}\n"
                    output = baseline(argv)
                    return output + "sdkVersion:'28'\n" if argv[0].endswith("/aapt") else output

                args = ("victorbots", self.commit, self.apk, self.tools, read)
                if target_pin == self.pin:
                    self.assertEqual(APP.apk_evidence(*args, device_api=28)["signer_sha256"], self.pin)
                else:
                    with self.assertRaisesRegex(ValueError, "signer differs at target Android API 28"):
                        APP.apk_evidence(*args, device_api=28)
                self.assertEqual(calls[1:], [["verify", "--print-certs", str(self.apk)], verify_at_target])

    def test_hosted_variant_accepts_exact_x86_64_without_nested_payload(self):
        self.hosted_zip("lib/x86_64/libexample.so", "assets/notice.txt")
        APP.verify_hosted_droidcommand(self.apk, "1.0-fleet-hosted-test")

    def test_hosted_variant_rejects_regular_wrong_abi_and_nested_payloads(self):
        for entries, version, reason in [
            (("lib/x86_64/libexample.so",), "1.0", "dedicated"),
            (("lib/arm64-v8a/libexample.so",), "1.0-fleet-hosted-test", "x86_64"),
            (("lib/x86_64/libexample.so", "lib/arm64-v8a/libexample.so"), "1.0-fleet-hosted-test", "x86_64"),
            (("assets/notice.txt",), "1.0-fleet-hosted-test", "x86_64"),
            (("assets/Helper.APK",), "1.0-fleet-hosted-test", "nested"),
            (("assets/shizuku/NOTICE",), "1.0-fleet-hosted-test", "nested"),
            (("lib/x86_64/libshizuku.so",), "1.0-fleet-hosted-test", "nested"),
        ]:
            with self.subTest(entries=entries, version=version), self.assertRaisesRegex(ValueError, reason):
                self.hosted_zip(*entries)
                APP.verify_hosted_droidcommand(self.apk, version)
        with self.assertRaisesRegex(ValueError, "300 MB"):
            with patch.object(APP.Path, "stat", return_value=type("Stat", (), {"st_size": 300_000_001})()):
                APP.verify_hosted_droidcommand(self.apk, "1.0-fleet-hosted-test")

    def test_hosted_flag_checks_before_emitting_results(self):
        argv = ["verify-comms-apks", "--build-tools", str(self.tools), "--droidcommand-pin", self.pin,
                "--hosted-droidcommand"]
        for role in APP.PACKAGES:
            argv.extend((f"--{role}", self.commit, str(self.apk)))
        meta = {"signer_sha256": self.pin, "version_name": "1.0-fleet-hosted-test"}
        with patch("sys.argv", argv), patch.object(APP, "apk_evidence", return_value=meta), (
            contextlib.redirect_stderr(io.StringIO())
        ) as error:
            self.assertEqual(1, APP.main())
            self.assertIn("not a zip file", error.getvalue().lower())
        self.hosted_zip("lib/x86_64/libexample.so")
        with patch("sys.argv", argv), patch.object(APP, "apk_evidence", return_value=meta), (
            contextlib.redirect_stdout(io.StringIO())
        ) as output:
            self.assertEqual(0, APP.main())
            evidence = json.loads(output.getvalue())
            self.assertTrue(evidence["hosted_droidcommand_verified"])
            self.assertFalse(evidence["three_app_handoff_run"])

    def test_cli_fails_closed_when_droidcommand_pin_changes(self):
        argv = ["verify-comms-apks", "--build-tools", str(self.tools), "--droidcommand-pin", self.pin]
        for role in APP.PACKAGES:
            argv.extend((f"--{role}", self.commit, str(self.apk)))
        with patch("sys.argv", argv), patch.object(APP, "apk_evidence", return_value={"signer_sha256": "0" * 64}), (
            contextlib.redirect_stdout(io.StringIO())
        ) as output, contextlib.redirect_stderr(io.StringIO()) as error:
            self.assertEqual(1, APP.main())
            self.assertEqual("", output.getvalue())
            self.assertIn("do not pair", error.getvalue())

        with patch("sys.argv", argv), patch.object(APP, "apk_evidence", return_value={"signer_sha256": self.pin}), (
            contextlib.redirect_stdout(io.StringIO())
        ) as output:
            self.assertEqual(0, APP.main())
            evidence = json.loads(output.getvalue())
            self.assertFalse(evidence["three_app_handoff_run"])
            self.assertEqual(set(APP.PACKAGES), set(evidence["apps"]))

@unittest.skipUnless(sys.platform != "win32", "fake SDK executables use POSIX shebangs")
class FleetApkCommandTest(unittest.TestCase):
    COMMIT = "a" * 40
    PIN = "b" * 64

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="fleet-apk-cli-")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.tools = self.root / "build-tools"
        self.tools.mkdir()
        self.source = Path(__file__).resolve().parents[1] / "scripts/verify-comms-apks.py"
        self.paths = {role: self.root / f"{role}.apk" for role in APP.PACKAGES}
        self.fake_tool("aapt", f"""
packages = {dict(APP.PACKAGES)!r}
role = apk.stem
version = "0.2.0"
if role == "droidcommand":
    import zipfile
    with zipfile.ZipFile(apk) as zipped:
        version = ("1.0-fleet-hosted-test" if any(n.startswith("lib/") for n in zipped.namelist())
                   else "0.0.0-fleet-draft-fixture")
assert sys.argv[1:3] == ["dump", "badging"]
print(f"package: name='{{packages[role]}}' versionCode='2' versionName='{{version}}'")
print("sdkVersion:'33'" if role == "victorsms" else "sdkVersion:'28'")
""")
        self.fake_tool("apksigner", f"""
assert sys.argv[1:3] == ["verify", "--print-certs"]
print("V2 Signer: certificate SHA-256 digest: {self.PIN}")
""")
        for role in self.paths:
            self.fake_zip(role, "assets/synthetic.txt")
        self.fake_zip("droidcommand", "lib/x86_64/libfixture.so")

    def fake_tool(self, name, body):
        path = self.tools / name
        path.write_text(
            "#!/usr/bin/env python3\nfrom pathlib import Path\nimport sys\napk = Path(sys.argv[-1])\n" + body,
            encoding="utf-8",
        )
        path.chmod(0o755)

    def fake_zip(self, role, *names):
        with zipfile.ZipFile(self.paths[role], "w") as archive:
            for name in names:
                archive.writestr(name, b"synthetic fixture, not an installable APK")

    def invoke(self, *, hosted=True, pin=None, extra=(), peer_pins=None):
        args = [
            sys.executable, str(self.source),
            "--build-tools", str(self.tools),
            "--droidcommand-pin", pin if pin is not None else self.PIN,
        ]
        if hosted:
            args.append("--hosted-droidcommand")
        for role, path in self.paths.items():
            args.extend((f"--{role}", self.COMMIT, str(path)))
        if peer_pins is None:
            peer_pins = {role: self.PIN for role in ("victorbots", "victorsms")}
        if "--acceptance-preflight" in extra:
            for role, digest in peer_pins.items():
                args.extend((f"--{role}-pin", digest))
        return subprocess.run(args + list(extra), text=True, capture_output=True, timeout=30)

    def test_cli_refuses_preflight_if_a_peer_signer_differs_at_target_api(self):
        self.fake_tool("apksigner", f"""
target = ["--min-sdk-version", "34", "--max-sdk-version", "34"]
pin = {"c" * 64!r} if apk.stem == "victorsms" and sys.argv[3:-1] == target else {self.PIN!r}
print(f"V2 Signer: certificate SHA-256 digest: {{pin}}")
""")
        result = self.invoke(hosted=False, extra=["--device-api", "34"])
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("victorsms: signer differs at target Android API 34", result.stderr)
        self.assertEqual(result.stdout, "")

    def test_hosted_command_verifies_identity_without_claiming_a_handoff(self):
        result = self.invoke()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("", result.stderr)
        evidence = json.loads(result.stdout)
        self.assertEqual("apk_identity_preflight_only", evidence["phase"])
        self.assertTrue(evidence["hosted_droidcommand_verified"])
        self.assertFalse(evidence["three_app_handoff_run"])
        for role, path in self.paths.items():
            self.assertEqual(APP.PACKAGES[role], evidence["apps"][role]["package"])
            self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), evidence["apps"][role]["apk_sha256"])

    def test_hosted_command_does_not_emit_evidence_for_a_wrong_pin_or_native_variant(self):
        wrong_pin = self.invoke(pin="c" * 64)
        self.assertEqual(1, wrong_pin.returncode)
        self.assertEqual("", wrong_pin.stdout)
        self.assertIn("do not pair", wrong_pin.stderr)

        self.fake_zip("droidcommand", "lib/x86_64/libfixture.so", "lib/arm64-v8a/libfixture.so")
        wrong_variant = self.invoke()
        self.assertEqual(1, wrong_variant.returncode)
        self.assertEqual("", wrong_variant.stdout)
        self.assertIn("only x86_64", wrong_variant.stderr)

        local = self.invoke(hosted=False)
        self.assertEqual(0, local.returncode, local.stderr)
        evidence = json.loads(local.stdout)
        self.assertFalse(evidence["hosted_droidcommand_verified"])
        self.assertFalse(evidence["three_app_handoff_run"])

    def archive_pins(self, *, duplicate=None):
        pins = []
        for role, apk in self.paths.items():
            archive = self.root / f"{role}-download.zip"
            with zipfile.ZipFile(archive, "w") as out:
                out.write(apk, f"apk/{apk.name}")
                if role == duplicate:
                    out.write(apk, f"other/{apk.name}")
            digest = hashlib.sha256(archive.read_bytes()).hexdigest()
            pins.extend(("--archive-pin", role, digest, str(archive)))
        return pins

    def report_args(self, api, **overrides):
        report = {
            "package": "ai.droidcommand.app",
            "version_name": "0.0.0-fleet-draft-fixture",
            "min_sdk": 28,
            "native_libraries": False,
            "ci_payload_match": True,
            "signer_verified": True,
            "device_tested": False,
            "ci_commit": self.COMMIT,
            "ci_archive_sha256": "d" * 64,
            "sha256": hashlib.sha256(self.paths["droidcommand"].read_bytes()).hexdigest(),
            "signer_sha256": self.PIN,
            "signature_device_api": api,
        }
        path = self.root / "verified.json"
        path.write_text(json.dumps({**report, **overrides}), encoding="utf-8")
        return ["--isolated-droidcommand-report", str(path),
                "--isolated-droidcommand-evidence-pin", "d" * 64]

    def test_acceptance_requires_and_verifies_both_independent_peer_signers(self):
        self.fake_zip("droidcommand", "classes.dex")
        self.fake_zip("victorsms", "lib/arm64-v8a/libsms.so")
        pins = {"victorbots": "e" * 64, "victorsms": "f" * 64}
        fake_pins = {**pins, "droidcommand": self.PIN}
        self.fake_tool("apksigner", f"""
pins = {fake_pins!r}
print("V2 Signer: certificate SHA-256 digest: " + pins[apk.stem])
""")
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", "--device-api", "34",
                 *self.archive_pins(), *self.report_args(34)]
        ready = self.invoke(hosted=False, extra=flags, peer_pins=pins)
        self.assertEqual(0, ready.returncode, ready.stderr)
        self.assertTrue(json.loads(ready.stdout)["both_peer_signer_pins_verified"])
        for role in pins:
            for values in ({k: v for k, v in pins.items() if k != role},
                           {**pins, role: pins[next(k for k in pins if k != role)]},
                           {**pins, role: "not-a-pin"}):
                with self.subTest(role=role, values=values):
                    result = self.invoke(hosted=False, extra=flags, peer_pins=values)
                    self.assertEqual(1, result.returncode)
                    self.assertEqual("", result.stdout)
                    self.assertIn(role, result.stderr)

    def test_arm_acceptance_refuses_missing_or_cross_bound_fixture_evidence(self):
        self.fake_zip("droidcommand", "classes.dex")
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", "--device-api", "34",
                 *self.archive_pins()]
        for extra in ([], self.report_args(34, sha256="f" * 64)):
            result = self.invoke(hosted=False, extra=flags + extra)
            self.assertEqual(1, result.returncode, result.stderr)
            self.assertEqual("", result.stdout)
            self.assertIn("fixture", result.stderr)
        for key, value in (("signature_device_api", 35), ("ci_payload_match", 1),
                           ("signer_sha256", "f" * 64), ("ci_commit", "f" * 40),
                           ("native_libraries", True), ("device_tested", True),
                           ("ci_archive_sha256", "not-a-digest")):
            with self.subTest(key=key):
                result = self.invoke(hosted=False, extra=flags + self.report_args(34, **{key: value}))
                self.assertEqual(1, result.returncode, result.stderr)
                self.assertEqual("", result.stdout)

    def test_arm_acceptance_refuses_ambiguous_report_fields(self):
        self.fake_zip("droidcommand", "classes.dex")
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", "--device-api", "34",
                 *self.archive_pins()]
        for name, prefix, overrides in (
            ("duplicate field", '{"device_tested": true, ', {}),
            ("noninteger minimum API", "", {"min_sdk": 28.0}),
        ):
            with self.subTest(name=name):
                args = self.report_args(34, **overrides)
                path = Path(args[1])
                if prefix:
                    path.write_text(prefix + path.read_text(encoding="utf-8")[1:], encoding="utf-8")
                result = self.invoke(hosted=False, extra=flags + args)
                self.assertEqual(1, result.returncode, result.stderr)
                self.assertEqual("", result.stdout)
                self.assertIn("fixture report", result.stderr)

    def test_arm_acceptance_requires_independent_evidence_archive_pin(self):
        self.fake_zip("droidcommand", "classes.dex")
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", "--device-api", "34",
                 *self.archive_pins()]
        extra = self.report_args(34)[:2]
        no_pin = self.invoke(hosted=False, extra=flags + extra)
        self.assertEqual(1, no_pin.returncode, no_pin.stderr)
        self.assertEqual("", no_pin.stdout)
        self.assertIn("evidence ZIP pin", no_pin.stderr)

    def test_arm_acceptance_requires_report_digest_to_match_evidence_archive_pin(self):
        self.fake_zip("droidcommand", "classes.dex")
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", "--device-api", "34",
                 *self.archive_pins()]
        for evidence_digest in ("e" * 64, "not-a-digest"):
            with self.subTest(evidence_digest=evidence_digest):
                result = self.invoke(hosted=False, extra=flags + self.report_args(
                    34, ci_archive_sha256=evidence_digest,
                ))
                self.assertEqual(1, result.returncode, result.stderr)
                self.assertEqual("", result.stdout)
        exact = self.invoke(hosted=False, extra=flags + self.report_args(34, ci_archive_sha256="D" * 64))
        self.assertEqual(0, exact.returncode, exact.stderr)
        self.assertEqual("d" * 64, json.loads(exact.stdout)["apps"]["droidcommand"]["ci_evidence_archive_sha256"])

    def test_legacy_hosted_identity_check_cannot_be_acceptance_preflight(self):
        result = self.invoke(extra=["--acceptance-preflight", "--device-api", "34",
                                    *self.archive_pins()])
        self.assertNotEqual(0, result.returncode)
        self.assertIn("requires the isolated ARM64 fixture", result.stderr)
        self.assertEqual("", result.stdout)

    def test_acceptance_requires_all_archive_pins_and_explicit_variant(self):
        self.fake_zip("droidcommand", "classes.dex")
        pins = self.archive_pins()
        strict = ["--acceptance-preflight"]
        arm = ["--device-abi", "arm64-v8a"]
        for options, reason in (
            (strict + arm, "all three archive pins"),
            (strict + pins, "target device ABI"),
            (strict + ["--device-abi", "x86_64"] + pins, "isolated ARM64 fixture"),
        ):
            with self.subTest(reason=reason):
                result = self.invoke(hosted=False, extra=options)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(reason, result.stderr)
                self.assertEqual("", result.stdout)

        result = self.invoke(hosted=False, extra=strict + arm + pins + ["--device-api", "34"] + self.report_args(34))
        self.assertEqual(0, result.returncode, result.stderr)
        evidence = json.loads(result.stdout)
        self.assertTrue(evidence["all_artifact_archives_verified"])
        self.assertEqual("arm64-v8a", evidence["selected_device_abi"])
        self.assertTrue(evidence["isolated_droidcommand_report_matched"])
        self.assertFalse(evidence["three_app_handoff_run"])

    def test_acceptance_rejects_a_package_newer_than_the_phone(self):
        self.fake_zip("droidcommand", "classes.dex")
        pins = self.archive_pins()
        flags = ["--acceptance-preflight", "--device-abi", "arm64-v8a", *pins]
        missing = self.invoke(hosted=False, extra=flags)
        self.assertNotEqual(0, missing.returncode)
        self.assertIn("target Android API", missing.stderr)
        self.assertEqual("", missing.stdout)

        too_old = self.invoke(hosted=False, extra=[*flags, "--device-api", "32", *self.report_args(32)])
        self.assertNotEqual(0, too_old.returncode)
        self.assertIn("victorsms: requires Android API 33", too_old.stderr)
        self.assertEqual("", too_old.stdout)

        exact = self.invoke(hosted=False, extra=[*flags, "--device-api", "33", *self.report_args(33)])
        self.assertEqual(0, exact.returncode, exact.stderr)
        evidence = json.loads(exact.stdout)
        self.assertEqual(33, evidence["selected_device_api"])
        self.assertEqual(33, evidence["apps"]["victorsms"]["min_sdk"])
        self.assertFalse(evidence["three_app_handoff_run"])

    def test_target_api_refuses_missing_preview_and_ambiguous_minimum(self):
        for sdk_lines in ([], ["sdkVersion:'Preview'"], ["sdkVersion:'28'", "sdkVersion:'33'"]):
            with self.subTest(sdk_lines=sdk_lines):
                self.fake_tool("aapt", f"""
packages = {dict(APP.PACKAGES)!r}
print("package: name='" + packages[apk.stem] + "' versionCode='2' versionName='1.0'")
for line in {sdk_lines!r}:
    print(line)
""")
                result = self.invoke(hosted=False, extra=["--device-api", "34"])
                self.assertNotEqual(0, result.returncode)
                self.assertIn("missing or invalid minimum Android API", result.stderr)
                self.assertEqual("", result.stdout)

    def test_all_three_archives_bind_downloaded_bytes_to_selected_apks(self):
        pins = self.archive_pins()
        result = self.invoke(extra=pins)
        self.assertEqual(0, result.returncode, result.stderr)
        d = json.loads(result.stdout)
        self.assertFalse(d["three_app_handoff_run"])
        self.assertTrue(d["all_artifact_archives_verified"])
        for i, role in enumerate(self.paths):
            self.assertEqual(pins[i * 4 + 2], d["apps"][role]["artifact_archive_sha256"])

    def test_wrong_digest_missing_pins_and_duplicate_member_are_refused(self):
        pins = self.archive_pins()
        wrong = pins[:]
        wrong[2] = "0" * 64
        for invalid, reason in ((wrong, "SHA-256"), (pins[:-4], "all three"),
                                (pins + pins[:4], "duplicate"),
                                (self.archive_pins(duplicate="victorbots"), "ambiguous")):
            with self.subTest(reason=reason):
                result = self.invoke(extra=invalid)
                self.assertNotEqual(0, result.returncode)
                self.assertIn(reason, result.stderr)
                self.assertEqual("", result.stdout)

    def test_right_archive_and_different_local_apk_cannot_be_mixed(self):
        pins = self.archive_pins()
        self.fake_zip("victorbots", "assets/different.txt")
        result = self.invoke(extra=pins)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("not the archive APK", result.stderr)
        self.assertEqual("", result.stdout)

    def test_hosted_preflight_rejects_wrong_victorsms_abi_before_any_evidence(self):
        self.fake_zip("victorsms", "lib/arm64-v8a/libsms.so")
        result = self.invoke()
        self.assertEqual(1, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("victorsms", result.stderr)
        self.assertIn("x86_64", result.stderr)

    def test_arm64_acceptance_checks_every_apk_and_treats_no_libs_as_neutral(self):
        self.fake_zip("droidcommand", "lib/x86_64/libcore.so", "lib/arm64-v8a/libcore.so")
        self.fake_zip("victorsms", "lib/arm64-v8a/libsms.so")
        result = self.invoke(hosted=False, extra=("--device-abi", "arm64-v8a"))
        self.assertEqual(0, result.returncode, result.stderr)
        evidence = json.loads(result.stdout)
        self.assertEqual("arm64-v8a", evidence.get("selected_device_abi"))
        self.assertEqual([], evidence["apps"]["victorbots"]["native_abis"])
        self.assertEqual(["arm64-v8a", "x86_64"], evidence["apps"]["droidcommand"]["native_abis"])
        self.assertFalse(evidence["three_app_handoff_run"])
        self.fake_zip("victorbots", "lib/armeabi-v7a/libbots.so")
        result = self.invoke(hosted=False, extra=("--device-abi", "arm64-v8a"))
        self.assertEqual(1, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("victorbots", result.stderr)
