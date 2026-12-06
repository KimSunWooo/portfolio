"""Offline regression suite: fixture repositories and a fake Codex, never inference."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import tomllib
import unittest
from unittest.mock import patch

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
spec = importlib.util.spec_from_file_location("portfolio", HERE / "portfolio.py")
p = importlib.util.module_from_spec(spec)
sys.modules["portfolio"] = p
spec.loader.exec_module(p)

FAKE = r'''#!/usr/bin/env python3
import json,os,sys
from pathlib import Path
base=Path(__file__).parent
if sys.argv[1:]==['login','status']:
 print('Logged in using ChatGPT',file=sys.stderr);sys.exit(0)
sys.stdin.buffer.read()
scenario=json.loads((base/'scenario.json').read_text())
model=sys.argv[sys.argv.index('--model')+1]
counter=base/'counter.json'; counts=json.loads(counter.read_text()) if counter.exists() else {}
counts[model]=counts.get(model,0)+1;counter.write_text(json.dumps(counts))
if 'OPENAI_API_KEY' in os.environ: sys.exit(91)
failure=scenario.get(model)
if failure:
 print(failure,file=sys.stderr);sys.exit(1)
effort=next(a.split('="')[1][:-1] for a in sys.argv if a.startswith('model_reasoning_effort='))
session='fixture-'+model+'-'+str(counts[model])
print('OpenAI Codex v0.174.0\n--------\nmodel: '+model+'\nprovider: openai\nreasoning effort: '+effort+'\nsession id: '+session+'\n--------',file=sys.stderr)
assert '--json' in sys.argv
print(json.dumps({'type':'thread.started','thread_id':session}))
print(json.dumps({'type':'item.completed','item':{'type':'agent_message','text':'FIXTURE_TOOL_OK'}}))
print(json.dumps({'type':'turn.completed','usage':{}}))
'''


class OrchestrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="portfolio-orchestration-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "repo"
        self.root.mkdir()
        for relative in ["scripts/orchestration/policy.json", ".codex/config.toml",
                         "prompts/orchestration/START.md"]:
            target = self.root / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(REPO / relative, target)
        shutil.copytree(REPO / ".codex/agents", self.root / ".codex/agents")
        (self.root / "fixture.txt").write_text("SOURCE_V1\n")
        (self.root / "proof.txt").write_text("OFFLINE_FIXTURE_EVIDENCE\n")
        subprocess.run(["git", "init", "-q", str(self.root)], check=True)
        subprocess.run(["git", "-C", str(self.root), "-c", "user.name=Fixture", "-c",
                        "user.email=fixture@invalid", "commit", "--allow-empty", "-qm", "fixture"], check=True)
        self.bin = Path(self.temp.name) / "bin"
        self.bin.mkdir()
        (self.bin / "codex").write_text(FAKE)
        (self.bin / "codex").chmod(0o700)
        (self.bin / "scenario.json").write_text("{}")
        self.patch = patch.object(p, "ROOT", self.root)
        self.patch.start()
        self.addCleanup(self.patch.stop)
        self.env = patch.dict(os.environ, {"PATH": str(self.bin) + os.pathsep + os.environ["PATH"],
                                           "OPENAI_API_KEY": "fixture-must-not-be-inherited"})
        self.env.start()
        self.addCleanup(self.env.stop)

    def cli(self, *args, code=0):
        output, error = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(error):
            actual = p.main(list(args))
        self.assertEqual(code, actual, error.getvalue())
        return json.loads(output.getvalue()) if output.getvalue() else error.getvalue()

    def init(self, task="sample", workflow="inspect", files=("fixture.txt",)):
        args = ["task", "init", task, "--workflow", workflow, "--request", "오프라인 fixture 검증"]
        for file in files:
            args += ["--files", file]
        return self.cli(*args)

    def run_stage(self, task="sample", fallback=False):
        return self.cli("run", task, "--execute", *(["--fallback"] if fallback else []))

    def result(self, task="sample", status="PASS", code=0):
        return self.cli("task", "result", task, "--status", status, "--summary", "fixture 관측",
                        "--evidence", "proof.txt", "--command", "fixture-check", "--exit-code",
                        "0" if status == "PASS" else "1", code=code)

    def test_routing_preserves_aliases_and_does_not_strip_leading_spaces(self):
        expected = {"[설계]": "plan", "[점검]": "check", "[코딩]": "code", "[검수]": "review",
                    "[게시]": "publisher", "[구현]": "code", "[개발]": "code", "[검증]": "review"}
        for prefix, native in expected.items():
            result = self.cli("route", prefix + " 작업")
            self.assertEqual(native, result["native_agent"])
            self.assertEqual("작업", result["request"])
        self.assertEqual("orchestrator", self.cli("route", " [설계] 요청")["role"])

    def test_doctor_and_dry_run_make_no_model_request(self):
        self.assertEqual("PASS", self.cli("doctor")["status"])
        self.init()
        self.assertFalse(self.cli("run", "sample")["execute"])
        self.assertFalse((self.bin / "counter.json").exists())

    def test_pending_cannot_be_marked_pass_without_actual_run(self):
        self.init()
        self.result(code=2)
        self.assertEqual("PENDING", p.load_task("sample")["status"])

    def test_run_requires_review_and_binds_actual_session(self):
        self.init()
        self.assertEqual("REVIEW", self.run_stage()["status"])
        self.assertEqual("PASS", self.result()["status"])
        self.assertEqual("COMPLETED", self.cli("task", "next", "sample")["status"])

    def test_evidence_or_source_changes_invalidate_pass(self):
        self.init()
        self.run_stage()
        self.result()
        (self.root / "fixture.txt").write_text("SOURCE_V2\n")
        self.cli("task", "next", "sample", code=2)

    def test_change_between_run_and_result_is_rejected(self):
        self.init()
        self.run_stage()
        (self.root / "fixture.txt").write_text("changed after execution")
        self.result(code=2)

    def test_missing_file_can_be_scoped_but_symlink_and_secret_cannot(self):
        self.init(files=("new.txt",))
        (self.root / "link.txt").symlink_to(self.root / "fixture.txt")
        self.cli("task", "init", "bad", "--workflow", "inspect", "--request", "x",
                 "--files", "link.txt", code=2)
        for name in [".env", "../outside", "/tmp/file", ".aws/config", "key.pem"]:
            self.cli("task", "init", "secret", "--workflow", "inspect", "--request", "x",
                     "--files", name, code=2)

    def test_reviewer_fail_cannot_be_overwritten_and_rework_is_bounded(self):
        self.init(workflow="develop")
        for attempt in range(3):
            self.run_stage()
            self.result()
            self.cli("task", "next", "sample")
            self.run_stage()
            failure = self.result(status="FAIL")
            self.result(code=2)
            if attempt < 2:
                self.assertEqual("IN_PROGRESS", self.cli("task", "rework", "sample")["status"])
            else:
                self.assertEqual("BLOCKED", failure["status"])
                self.cli("task", "rework", "sample", code=2)

    def test_developer_and_reviewer_sessions_are_distinct(self):
        self.init(workflow="develop")
        self.run_stage()
        self.result()
        self.cli("task", "next", "sample")
        self.run_stage()
        task = p.load_task("sample")
        task["stages"][1]["session"] = task["stages"][0]["result"]["session"]
        p.save_task(task)
        self.result(code=2)

    def test_rate_limit_fallback_once_auth_or_unknown_never(self):
        self.init()
        primary = p.load_policy()["roles"]["inspector"]["primary"]["model"]
        (self.bin / "scenario.json").write_text(json.dumps({primary: "HTTP 429 rate limit"}))
        result = self.run_stage(fallback=True)
        self.assertEqual(2, len(result["attempts"]))
        self.assertEqual("REVIEW", result["status"])
        for task_id, message in [("auth", "HTTP 401 unauthorized"), ("unknown", "unexpected opaque problem")]:
            self.init(task_id)
            (self.bin / "scenario.json").write_text(json.dumps({primary: message}))
            result = self.cli("run", task_id, "--execute", "--fallback", code=1)
            self.assertLessEqual(len(result.get("attempts", [])), 1)

    def test_auth_diagnostic_beats_timeout(self):
        for text in ["HTTP 401 unauthorized", "HTTP 403 forbidden", "approval rejected"]:
            self.assertIn(p.classify({"timeout": True, "exit_code": 124, "stderr": text, "stdout": ""}),
                          {"auth", "permission"})

    def test_header_secrets_are_removed(self):
        samples = ["Authorization: Bearer dummy-opaque-credential", "authorization: Basic ZHVtbXk6c2VjcmV0",
                   "Cookie: session=dummy-session; refreshToken=dummy-refresh", "Set-Cookie: id=dummy-cookie"]
        for value in samples:
            cleaned = p.clean_text(value, 4096)
            for secret in ["dummy-opaque-credential", "ZHVtbXk6c2VjcmV0", "dummy-session", "dummy-refresh", "dummy-cookie"]:
                self.assertNotIn(secret, cleaned)

    def test_runtime_disables_external_tools_and_strips_api_env(self):
        command = p.codex_command(p.load_policy()["roles"]["publisher"], "primary")
        for option in ["--ignore-user-config", "features.apps=false", "features.plugins=false", "features.hooks=false", "agents.enabled=false"]:
            self.assertIn(option, command)
        self.assertNotIn("OPENAI_API_KEY", p.child_env())

    def test_task_and_global_concurrency_locks(self):
        with p.task_lock("sample"):
            with self.assertRaises(p.WorkflowError):
                with p.task_lock("sample"):
                    pass
        with p.execution_slot(2):
            with p.execution_slot(2):
                with self.assertRaises(p.WorkflowError):
                    with p.execution_slot(2):
                        pass

    def test_capture_closes_stdin_and_times_out(self):
        out = p.capture([sys.executable, "-c", "import sys;print(len(sys.stdin.buffer.read()))"], self.root,
                        b"x" * 65536, timeout=2)
        self.assertEqual(0, out["exit_code"])
        self.assertEqual("65536", out["stdout"].strip())
        out = p.capture([sys.executable, "-c", "import time;time.sleep(10)"], self.root, timeout=.05)
        self.assertEqual(124, out["exit_code"])

    def test_developer_profile_protects_pm_paths_without_legacy_sandbox(self):
        command = p.codex_command(p.load_policy()["roles"]["developer"], "primary")
        self.assertNotIn("--sandbox", command)
        self.assertFalse(any(item.startswith("sandbox_workspace_write") for item in command))
        override = next(item for item in command if item.startswith("permissions.portfolio_developer="))
        profile = tomllib.loads(override)["permissions"]["portfolio_developer"]
        self.assertEqual(":workspace", profile["extends"])
        self.assertEqual("read", profile["filesystem"][str(self.root / p.TASK_DIR)])
        self.assertEqual("read", profile["filesystem"][str(self.root / p.RUN_DIR)])
        self.assertFalse(profile["network"]["enabled"])

    def test_file_ownership_locks_block_overlapping_jobs(self):
        with p.file_locks(["fixture.txt"], writing=False):
            with p.file_locks(["fixture.txt"], writing=False):
                with self.assertRaises(p.WorkflowError):
                    with p.file_locks(["fixture.txt"], writing=True):
                        pass
        with p.file_locks(["fixture.txt"], writing=True):
            with self.assertRaises(p.WorkflowError):
                with p.file_locks(["./fixture.txt"], writing=False):
                    pass

    def test_capture_uses_pinned_cwd_after_path_replacement(self):
        original = self.root / "cwd"
        original.mkdir()
        (original / "marker").write_text("ORIGINAL")
        substitute = self.root / "substitute"
        substitute.mkdir()
        (substitute / "marker").write_text("SUBSTITUTE")
        with p.directory(p.relative_path("cwd")) as fd:
            original.rename(self.root / "pinned")
            original.symlink_to(substitute, target_is_directory=True)
            result = p.capture([sys.executable, "-c", "print(open('marker').read())"], fd, timeout=2)
        self.assertEqual(0, result["exit_code"])
        self.assertEqual("ORIGINAL", result["stdout"].strip())

    def installer(self):
        spec = importlib.util.spec_from_file_location("configure_test", HERE / "configure_agents.py")
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        module.ROOT = self.root
        return module

    def test_installer_rejects_symlinked_backup_parent(self):
        outside = Path(self.temp.name) / "outside"
        outside.mkdir()
        (self.root / "tmp").symlink_to(outside, target_is_directory=True)
        with self.assertRaises(OSError):
            self.installer().main()
        self.assertEqual([], list(outside.iterdir()))

    def test_installer_rejects_dangling_backup_symlink(self):
        backup = self.root / "tmp/orchestration-validation"
        backup.mkdir(parents=True)
        outside = Path(self.temp.name) / "outside.toml"
        (backup / "project-config-before.toml").symlink_to(outside)
        with self.assertRaises(OSError):
            self.installer().main()
        self.assertFalse(outside.exists())

    def test_interrupted_run_is_not_automatically_reexecuted(self):
        self.init()
        task = p.load_task("sample")
        p.set_status(task, "IN_PROGRESS")
        task["running"] = {"id": "interrupted"}
        p.save_task(task)
        for _ in range(2):
            resumed = self.cli("task", "resume", "sample")
            self.assertEqual("BLOCKED", resumed["status"])
            self.assertEqual("process_identity_missing", resumed["running"]["recovery"]["reason"])
        self.cli("run", "sample", "--execute", code=2)
        self.assertFalse((self.bin / "counter.json").exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
