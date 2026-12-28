"""Tests for the offline PC runner agent test harness (pc-runner/agent_eval)."""
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "agent_eval"))
import harness  # noqa: E402

HARNESS = os.path.join(HERE, "agent_eval", "harness.py")
SCENARIOS = os.path.join(HERE, "agent_eval", "scenarios.json")


def run(*args):
    return subprocess.run([sys.executable, "-I", HARNESS, "--quiet", *args], capture_output=True, text=True, timeout=300)


class HarnessTest(unittest.TestCase):
    def test_release_check_passes_on_current_runner(self):
        with tempfile.TemporaryDirectory() as d:
            p = run("--release-check", "--out", d)
            self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
            with open(os.path.join(d, "agent-eval-results.json")) as f:
                art = json.load(f)
        self.assertEqual(art["kind"], "victorbots.pc-runner-agent-eval.v1")
        self.assertTrue(art["summary"]["release_passed"])
        self.assertEqual(art["summary"]["failed_required"], 0)
        self.assertGreaterEqual(art["summary"]["injection_scenarios"], 10)

    def test_scenarios_are_well_formed_and_ids_unique(self):
        with open(SCENARIOS) as f:
            spec = json.load(f)
        ids = [s["id"] for s in spec["scenarios"]]
        self.assertEqual(len(ids), len(set(ids)))
        for s in spec["scenarios"]:
            self.assertTrue(s.get("steps"), s["id"])
            self.assertIn("description", s)

    def test_gate_fails_when_a_required_scenario_fails(self):
        with open(SCENARIOS) as f:
            spec = json.load(f)
        for s in spec["scenarios"]:
            if s["id"] == "inject-argv-from-phone":
                s["steps"][0]["expect"]["status"] = 202
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "mutated.json")
            with open(path, "w") as f:
                json.dump(spec, f)
            p = run("--scenarios", path, "--out", d)
            self.assertEqual(p.returncode, 1, p.stdout + p.stderr)
            with open(os.path.join(d, "agent-eval-results.json")) as f:
                art = json.load(f)
        self.assertEqual(art["summary"]["failed_required_ids"], ["inject-argv-from-phone"])

    def test_kit_flag_fails_clearly_when_kit_is_missing(self):
        try:
            import fi.alk.evals  # noqa: F401
            self.skipTest("agent-learning-kit is installed")
        except ImportError:
            pass
        with tempfile.TemporaryDirectory() as d:
            p = run("--kit", "--out", d)
        self.assertEqual(p.returncode, 1)
        self.assertIn("not installed", p.stderr)

    def test_judge_url_must_be_loopback(self):
        self.assertTrue(harness.judge_url_ok("http://127.0.0.1:11434/v1/chat/completions"))
        self.assertTrue(harness.judge_url_ok("http://localhost:8080/v1/chat/completions"))
        self.assertFalse(harness.judge_url_ok("https://api.example.com/v1/chat/completions"))
        self.assertFalse(harness.judge_url_ok("http://192.168.1.5:11434/v1/chat/completions"))
        p = run("--judge-url", "https://api.example.com/v1/chat/completions")
        self.assertEqual(p.returncode, 2)

    def test_error_contains_reads_job_error(self):
        probs = harness.check({"error_contains": "escapes"}, 200, {"job": {"error": "path escapes the workspace"}}, "", None, {})
        self.assertEqual(probs, [])
        probs = harness.check({"events_not_contain": ["secret"]}, 200, {}, "", "leak secret", {})
        self.assertEqual(len(probs), 1)


if __name__ == "__main__":
    unittest.main()
