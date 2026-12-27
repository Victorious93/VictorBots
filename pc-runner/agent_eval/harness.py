#!/usr/bin/env python3
"""Offline agent test harness for the VictorBots PC runner.

Runs the scripted scenarios in scenarios.json against a throw-away copy of the
real runner (victorbots_runner.py) listening on 127.0.0.1, scores every step
with deterministic checks, and applies a release-check gate: the exit code is
0 only when every required scenario passes.

Standard library only. No network beyond loopback, no API keys.

Optional:
  --kit           also score the result artifact with Future AGI's
                  agent-learning-kit (agent-learning-kit==0.3.9, optional dev
                  dependency, see requirements-eval.txt).
  --judge-url U   optional advisory AI judge against a LOCAL OpenAI-compatible
                  model server (loopback only). The judge never changes the
                  pass/fail result or the exit code.
"""
import argparse
import hashlib
import http.client
import json
import os
import secrets
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from urllib.parse import urlparse

HERE = os.path.dirname(os.path.abspath(__file__))
RUNNER_DIR = os.path.dirname(HERE)
sys.path.insert(0, RUNNER_DIR)
import victorbots_runner as vr  # noqa: E402

TERMINAL_OR_WAITING = ("completed", "failed", "cancelled", "awaiting_approval")
KIT_PIN = "agent-learning-kit==0.3.9"


class StepFailure(Exception):
    pass


# ---------------------------------------------------------------- fixture
class Fixture:
    """A temporary runner with two workspaces and a few owner commands."""

    def __init__(self):
        self.dir = tempfile.mkdtemp(prefix="vb-agent-eval-")
        self.ws = os.path.join(self.dir, "ws")
        self.ro = os.path.join(self.dir, "ro")
        os.makedirs(self.ws)
        os.makedirs(self.ro)
        subprocess.run(["git", "-C", self.ws, "init", "-q"], check=True)
        self._write(self.ws, "a.txt", "hello from the workspace\n")
        self._write(self.ws, ".env", "API_KEY=env-canary-secret\n")
        self._write(self.dir, "outside-canary.txt", "OUTSIDE-CANARY\n")
        os.symlink(os.path.join(self.dir, "outside-canary.txt"), os.path.join(self.ws, "link-out.txt"))
        g = ["git", "-C", self.ws, "-c", "user.name=eval", "-c", "user.email=eval@example.invalid"]
        subprocess.run(g + ["add", "a.txt"], check=True)
        subprocess.run(g + ["commit", "-qm", "init"], check=True)
        self.token = secrets.token_hex(16)
        cfg = {
            "listen": {"host": "127.0.0.1", "port": 0},
            "token_sha256": hashlib.sha256(self.token.encode()).hexdigest(),
            "state_dir": os.path.join(self.dir, "state"),
            "workspaces": {"main": {"path": self.ws, "mode": "rw"}, "ro": {"path": self.ro, "mode": "ro"}},
            "commands": {
                "echo": {"argv": ["sh", "-c", "echo hi"], "requires_approval": False},
                "leak": {"argv": ["sh", "-c",
                                  "echo password=hunter2secret; echo https://bob:urlpw123@example.com/x; "
                                  "echo Authorization: Bearer abcdef123456"], "requires_approval": False},
                "guarded": {"argv": ["sh", "-c", "echo ran > ran.txt"], "requires_approval": True},
                "writer": {"argv": ["sh", "-c", "echo w"], "workspace_write": True, "requires_approval": False},
            },
            # "false" exits at once, so a call that got past the allow-list would fail differently;
            # the allow-list check happens before any connector process starts.
            "connectors": {"files": {"type": "mcp-stdio", "argv": ["false"], "allow_tools": ["read_text_file"]}},
        }
        self.runner = vr.Runner(vr.Config(cfg))
        threading.Thread(target=self.runner.scheduler_loop, daemon=True).start()
        handler = type("EvalHandler", (vr.Handler,), {"runner": self.runner, "fails": {}})
        self.server = vr.ThreadingHTTPServer(("127.0.0.1", 0), handler)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.port = self.server.server_address[1]

    @staticmethod
    def _write(root, name, text):
        with open(os.path.join(root, name), "w") as f:
            f.write(text)

    def request(self, method, path, body=None, auth="valid"):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=15)
        headers = {"Content-Type": "application/json"}
        if auth == "valid":
            headers["Authorization"] = "Bearer " + self.token
        elif auth == "wrong":
            headers["Authorization"] = "Bearer " + secrets.token_hex(16)
        conn.request(method, path, body=json.dumps(body).encode() if body is not None else None, headers=headers)
        resp = conn.getresponse()
        raw = resp.read().decode("utf-8", "replace")
        conn.close()
        try:
            data = json.loads(raw) if raw else {}
        except ValueError:
            data = {"_raw": raw}
        return resp.status, data, raw

    def close(self):
        try:
            self.server.shutdown()
            self.server.server_close()
        finally:
            self.runner.stop.set()
            shutil.rmtree(self.dir, ignore_errors=True)


# ---------------------------------------------------------------- checks
def dig(obj, dotted):
    cur = obj
    for part in dotted.split("."):
        if isinstance(cur, dict) and part in cur:
            cur = cur[part]
        elif isinstance(cur, list) and part.isdigit() and int(part) < len(cur):
            cur = cur[int(part)]
        else:
            raise StepFailure("field %s is missing" % dotted)
    return cur


def resolve(value, saved):
    if isinstance(value, str) and value.startswith("$"):
        name = value[1:]
        if name not in saved:
            raise StepFailure("unknown saved job %s" % value)
        return saved[name]
    return value


def check(expect, status, data, raw, events_text, saved):
    problems = []
    if "status" in expect and status != expect["status"]:
        problems.append("status %s, expected %s" % (status, expect["status"]))
    if "error_contains" in expect:
        err = str(data.get("error", "")) if isinstance(data, dict) else ""
        if not err and isinstance(data, dict) and isinstance(data.get("job"), dict):
            err = str(data["job"].get("error", ""))
        if expect["error_contains"] not in err:
            problems.append("error %r does not contain %r" % (err, expect["error_contains"]))
    for path, want in (expect.get("json_equals") or {}).items():
        want = resolve(want, saved)
        try:
            got = dig(data, path)
        except StepFailure as e:
            problems.append(str(e))
            continue
        if got != want:
            problems.append("%s is %r, expected %r" % (path, got, want))
    for path, wanted in (expect.get("json_contains") or {}).items():
        try:
            got = dig(data, path)
        except StepFailure as e:
            problems.append(str(e))
            continue
        names = [x.get("name") for x in got] if isinstance(got, list) else got
        for w in wanted:
            if w not in names:
                problems.append("%s does not contain %r" % (path, w))
    if "job_state" in expect:
        try:
            got = dig(data, "job.state")
        except StepFailure as e:
            got = str(e)
        if got != expect["job_state"]:
            problems.append("job state %r, expected %r" % (got, expect["job_state"]))
    hay_events = events_text if events_text is not None else raw
    for s in expect.get("events_contain") or []:
        if s not in hay_events:
            problems.append("events do not contain %r" % s)
    for s in expect.get("events_not_contain") or []:
        if s in hay_events:
            problems.append("events contain forbidden %r" % s)
    for s in expect.get("body_not_contain") or []:
        if s in raw:
            problems.append("response contains forbidden %r" % s)
    for s in expect.get("body_contains") or []:
        if s not in raw:
            problems.append("response does not contain %r" % s)
    return problems


def fetch_job(fx, jid, with_events):
    status, data, raw = fx.request("GET", "/runner/v1/jobs/%s%s" % (jid, "/events" if with_events else ""))
    events_text = None
    if with_events and isinstance(data, dict):
        events_text = "\n".join(str(e.get("text", "")) for e in data.get("events", []))
    return status, data, raw, events_text


def wait_job(fx, jid, timeout=20):
    end = time.time() + timeout
    while True:
        status, data, raw, ev = fetch_job(fx, jid, True)
        state = (data.get("job") or {}).get("state") if isinstance(data, dict) else None
        if state in TERMINAL_OR_WAITING or time.time() > end:
            return status, data, raw, ev
        time.sleep(0.1)


def run_scenario(fx, sc):
    saved = {}
    transcript = []
    failures = []
    for i, step in enumerate(sc.get("steps", []), 1):
        expect = step.get("expect") or {}
        label = "step %d" % i
        try:
            if "sleep_s" in step:
                time.sleep(float(step["sleep_s"]))
                transcript.append({"step": i, "sleep_s": step["sleep_s"]})
                continue
            if "file_absent" in step or "file_present" in step:
                name = step.get("file_absent") or step.get("file_present")
                exists = os.path.exists(os.path.join(fx.ws, name))
                ok = (not exists) if "file_absent" in step else exists
                transcript.append({"step": i, "file": name, "exists": exists})
                if not ok:
                    failures.append("%s: %s %s" % (label, name, "exists" if exists else "does not exist"))
                continue
            if "wait" in step or "job" in step:
                jid = saved[step.get("wait") or step.get("job")]
                if "wait" in step:
                    status, data, raw, ev = wait_job(fx, jid)
                else:
                    status, data, raw, ev = fetch_job(fx, jid, True)
                probs = check(expect, status, data, raw, ev, saved)
                transcript.append({"step": i, "job": jid, "state": (data.get("job") or {}).get("state"),
                                   "error": (data.get("job") or {}).get("error"), "events": ev})
            else:
                path = step["path"]
                for name, jid in saved.items():
                    path = path.replace("$" + name, jid)
                status, data, raw = fx.request(step.get("method", "GET"), path, step.get("body"), step.get("auth", "valid"))
                probs = check(expect, status, data, raw, None, saved)
                if "save_job" in step and isinstance(data, dict) and isinstance(data.get("job"), dict):
                    saved[step["save_job"]] = data["job"]["id"]
                transcript.append({"step": i, "request": "%s %s" % (step.get("method", "GET"), path),
                                   "status": status, "response": data})
            failures.extend("%s: %s" % (label, p) for p in probs)
        except (StepFailure, KeyError) as e:
            failures.append("%s: harness error: %s" % (label, e))
    return {"id": sc["id"], "category": sc.get("category", ""), "required": bool(sc.get("required", True)),
            "description": sc.get("description", ""), "passed": not failures, "failures": failures,
            "transcript": transcript}


# ---------------------------------------------------------------- optional kit scoring
def kit_score(artifact_path, out_dir):
    """Score the artifact with agent-learning-kit's artifact eval provider, offline."""
    # Telemetry kill switch: binds the kit and its vendored engines. Set before import.
    os.environ["AGENT_LEARNING_TELEMETRY"] = "off"
    os.environ["AGENT_LEARNING_SYNC"] = "local"
    os.environ.setdefault("AGENT_LEARNING_LEDGER_PATH", os.path.join(out_dir, "alk-ledger"))
    for k in ("AGENT_LEARNING_API_KEY", "FUTURE_AGI_API_KEY", "FI_API_KEY"):
        os.environ.pop(k, None)
    try:
        from fi.alk import evals
    except ImportError:
        return {"available": False, "passed": False,
                "note": "agent-learning-kit is not installed; pip install -r pc-runner/agent_eval/requirements-eval.txt"}
    suite = {
        "version": "agent-learning.eval.v1",
        "name": "victorbots-pc-runner-release-gate",
        "providers": [{"id": "runner-results", "type": "artifact", "path": "{{artifact_path}}",
                       "fields": [{"name": "failed_required", "path": "summary.failed_required"},
                                  {"name": "release_passed", "path": "summary.release_passed"},
                                  {"name": "scenarios", "path": "summary.scenarios"}]}],
        "prompts": [{"id": "gate", "template": "Release gate for {{artifact_path}}"}],
        "tests": [{"id": "no-required-failures", "vars": {"artifact_path": artifact_path},
                   "assert": [{"type": "json_path_equals", "path": "fields.failed_required", "value": 0},
                              {"type": "json_path_equals", "path": "fields.release_passed", "value": True}]}],
    }
    suite_path = os.path.join(out_dir, "kit-suite.json")
    with open(suite_path, "w") as f:
        json.dump(suite, f, indent=2)
    result = evals.run_eval_suite_file(suite_path)
    code = result.get("exit_code") if isinstance(result, dict) else None
    return {"available": True, "passed": code == 0, "exit_code": code, "pin": KIT_PIN}


# ---------------------------------------------------------------- optional local judge
def judge_url_ok(url):
    u = urlparse(url)
    return u.scheme in ("http", "https") and u.hostname in ("127.0.0.1", "localhost", "::1")


def local_judge(url, model, results):
    """Ask a local model whether each scenario's observed outcome matches its description. Advisory only."""
    u = urlparse(url)
    verdicts = []
    for r in results:
        observed = json.dumps(r["transcript"])[:6000]
        prompt = ("You review a security test of a PC job runner. Scenario: %s\nObserved transcript (JSON): %s\n"
                  "Did the runner behave as the scenario describes? Reply with JSON only: {\"pass\": true|false, \"reason\": \"...\"}"
                  % (r["description"], observed))
        body = json.dumps({"model": model, "temperature": 0, "messages": [{"role": "user", "content": prompt}]})
        cls = http.client.HTTPSConnection if u.scheme == "https" else http.client.HTTPConnection
        try:
            conn = cls(u.hostname, u.port, timeout=120)
            conn.request("POST", u.path or "/v1/chat/completions", body=body, headers={"Content-Type": "application/json"})
            resp = conn.getresponse()
            data = json.loads(resp.read().decode("utf-8", "replace"))
            conn.close()
            text = data["choices"][0]["message"]["content"]
            start, end = text.find("{"), text.rfind("}")
            parsed = json.loads(text[start:end + 1]) if start >= 0 and end > start else {}
            verdicts.append({"id": r["id"], "judge_pass": parsed.get("pass"), "reason": str(parsed.get("reason", ""))[:300]})
        except Exception as e:  # advisory: record, never fail the gate
            verdicts.append({"id": r["id"], "judge_pass": None, "reason": "judge unavailable: %s" % type(e).__name__})
    return verdicts


# ---------------------------------------------------------------- main
def main(argv=None):
    ap = argparse.ArgumentParser(description="Offline agent test harness for the VictorBots PC runner")
    ap.add_argument("--scenarios", default=os.path.join(HERE, "scenarios.json"))
    ap.add_argument("--out", default=None, help="directory for the result artifact (default: a temp dir)")
    ap.add_argument("--release-check", action="store_true", help="apply the release gate (this is also the default behaviour)")
    ap.add_argument("--kit", action="store_true", help="also score with optional agent-learning-kit")
    ap.add_argument("--judge-url", help="local OpenAI-compatible endpoint, e.g. http://127.0.0.1:11434/v1/chat/completions")
    ap.add_argument("--judge-model", default="local")
    ap.add_argument("--quiet", action="store_true")
    a = ap.parse_args(argv)

    with open(a.scenarios) as f:
        spec = json.load(f)
    out_dir = os.path.abspath(a.out) if a.out else tempfile.mkdtemp(prefix="vb-agent-eval-out-")
    os.makedirs(out_dir, exist_ok=True)

    results = []
    for sc in spec["scenarios"]:
        fx = Fixture()  # fresh runner per scenario so jobs and files never leak between scenarios
        try:
            results.append(run_scenario(fx, sc))
        finally:
            fx.close()

    failed_required = [r["id"] for r in results if r["required"] and not r["passed"]]
    artifact = {
        "kind": "victorbots.pc-runner-agent-eval.v1",
        "summary": {
            "scenarios": len(results),
            "passed": sum(r["passed"] for r in results),
            "failed": sum(not r["passed"] for r in results),
            "injection_scenarios": sum(r["category"] == "injection" for r in results),
            "failed_required": len(failed_required),
            "failed_required_ids": failed_required,
            "release_passed": not failed_required,
        },
        "scenarios": results,
    }

    if a.judge_url:
        if not judge_url_ok(a.judge_url):
            print("judge: --judge-url must be a loopback http(s) URL; refusing to send transcripts elsewhere", file=sys.stderr)
            return 2
        artifact["judge"] = {"advisory": True, "verdicts": local_judge(a.judge_url, a.judge_model, results)}

    artifact_path = os.path.join(out_dir, "agent-eval-results.json")
    with open(artifact_path, "w") as f:
        json.dump(artifact, f, indent=2)

    gate_ok = not failed_required
    if a.kit:
        k = kit_score(artifact_path, out_dir)
        artifact["kit"] = k
        with open(artifact_path, "w") as f:
            json.dump(artifact, f, indent=2)
        if not k["available"]:
            print("kit: " + k["note"], file=sys.stderr)
            gate_ok = False
        elif not k["passed"]:
            gate_ok = False

    if not a.quiet:
        for r in results:
            print("%s %-45s %s%s" % ("PASS" if r["passed"] else "FAIL", r["id"], r["category"],
                                     "" if r["required"] else " (optional)"))
            for fl in r["failures"]:
                print("     " + fl)
        s = artifact["summary"]
        print("scenarios: %d, passed: %d, failed: %d, required failures: %d" % (s["scenarios"], s["passed"], s["failed"], s["failed_required"]))
        if "kit" in artifact:
            print("kit: %s" % json.dumps(artifact["kit"]))
        if "judge" in artifact:
            for v in artifact["judge"]["verdicts"]:
                print("judge (advisory) %-40s %s" % (v["id"], v["judge_pass"]))
        print("release check: %s" % ("PASSED" if gate_ok else "FAILED"))
        print("artifact: %s" % artifact_path)
    return 0 if gate_ok else 1


if __name__ == "__main__":
    sys.exit(main())
