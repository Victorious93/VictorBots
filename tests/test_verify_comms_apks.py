import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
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
                return f"V2 Signer: certificate SHA-256 digest: {self.pin}\nV3 Signer #1 certificate SHA-256 digest: {self.pin}\n"
            return self.metadata("ai.droidcommand.app")(argv)

        evidence = APP.apk_evidence("droidcommand", self.commit, self.apk, self.tools, read)
        self.assertEqual(self.pin, evidence["signer_sha256"])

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
