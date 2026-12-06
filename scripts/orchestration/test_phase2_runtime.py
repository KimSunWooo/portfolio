"""Offline tests for Phase 2 orchestration and Codex JSONL fixtures."""

import ctypes
import hashlib
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
import unittest

import test_portfolio as fixtures
from telemetry import EventStream


p = fixtures.p


class Phase2RuntimeTests(unittest.TestCase):
    def setUp(self):
        self.fixture = fixtures.OrchestrationTests()
        self.addCleanup(self.fixture.doCleanups)
        self.fixture.setUp()
        self.cli = self.fixture.cli

    def spawn_cli(self, *args, hook=""):
        boot = (
            "import os, signal, sys, time; from pathlib import Path\n"
            "sys.path.insert(0, sys.argv[1])\n"
            "import portfolio as p\n"
            "p.ROOT = Path(sys.argv[2])\n"
            "signal.signal(signal.SIGTERM, p.interrupt_run)\n"
        )
        proc = subprocess.Popen([sys.executable, "-B", "-c", boot + hook + "\nsys.exit(p.main(sys.argv[3:]))",
                                 str(Path(p.__file__).parent), str(self.fixture.root), *args],
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        self.addCleanup(self.stop_cli, proc)
        return proc

    @staticmethod
    def stop_cli(proc):
        if proc.poll() is None:
            proc.terminate()
        try:
            proc.communicate(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.communicate(timeout=5)

    def collect(self, proc, code=0):
        output, error = proc.communicate(timeout=10)
        self.assertEqual(code, proc.returncode, error)
        return json.loads(output) if output else error

    def wait_file(self, path):
        expiration = time.monotonic() + 5
        while not path.exists() and time.monotonic() < expiration:
            time.sleep(.01)
        self.assertTrue(path.exists(), path)

    def install_codex_fixture(self, body):
        command = self.fixture.bin / "codex"
        command.write_text(
            "#!/usr/bin/env python3\nimport json, re, sys, time\nfrom pathlib import Path\n"
            "if sys.argv[1:] == ['login', 'status']:\n print('Logged in using ChatGPT'); sys.exit()\n"
            "assert '--json' in sys.argv\n"
            "prompt = sys.stdin.read()\n"
            "base = Path(__file__).parent\n"
            "def send(**event): print(json.dumps(event))\n" + body
        )

    def test_route_scope_difficulty_and_local_approval(self):
        self.assertEqual("inspector", self.cli("route", "[분석] 점검")["native_agent"])
        cases = [
            ("[점검] 현재 상태", "LOW", ["inspector"]),
            ("[설계] 신규 API", "MEDIUM", ["architect"]),
            ("[검수] 데이터 마이그레이션", "HIGH", ["reviewer"]),
            ("[코딩] 운영 DB 변경", "CRITICAL", ["developer", "reviewer"]),
            ("[분석] Redis와 RAG", "HIGH", ["inspector"]),
            ("[검수] 토큰 체계", "CRITICAL", ["reviewer"]),
            ("오탈자 수정", "LOW", ["publisher"]),
            ("취지를 확인해줘", "MEDIUM", ["inspector"]),
        ]
        for request, level, roles in cases:
            with self.subTest(request=request):
                plan = self.cli("plan", request)
                self.assertEqual(level, plan["difficulty"]["selected"])
                self.assertEqual(roles, plan["roles"])
        self.cli("task", "init", "quick", "--request", "[점검] 진행률")
        quick = self.cli("run", "quick", "--fallback")
        self.assertEqual({"model": "gpt-6-luna", "effort": "low"}, quick["models"]["primary"])
        self.assertEqual("gpt-5.6-luna", quick["models"]["fallback"]["model"])
        self.assertIn("핵심 결론 3줄", p.agent_definition(p.load_policy()["quick_check"])["developer_instructions"])
        task = self.cli("task", "init", "high", "--request", "설계만", "--difficulty", "HIGH")
        self.assertEqual("APPROVAL_WAIT", task["status"])
        self.assertEqual("APPROVAL_WAIT", self.cli("task", "resume", "high")["status"])
        self.assertIn("APPROVAL_WAIT", self.cli("run", "high", "--execute", code=2))
        command = self.cli("run", "high")["commands"]["primary"]
        self.assertIn('model_reasoning_effort="xhigh"', command)
        self.assertEqual("PENDING", self.cli("task", "approve", "high", "--summary", "로컬 설계 승인")["status"])
        self.assertFalse((self.fixture.bin / "counter.json").exists())
        self.assertEqual("medium", self.cli("plan", "[검수] 기능 검수")["profiles"]["reviewer"]["primary"]["effort"])
        self.assertEqual("high", self.cli("plan", "[검수] 결제 검수")["profiles"]["reviewer"]["primary"]["effort"])

    def test_troubleshooting_publisher_only_with_attested_evidence(self):
        text = "트러블슈팅 게시 초안"
        self.assertEqual(["inspector", "publisher"], self.cli("plan", text)["roles"])
        self.assertEqual(["inspector", "publisher"],
                         self.cli("plan", text, "--evidence", "proof.txt")["roles"])
        self.cli("plan", text, "--evidence-complete", code=2)
        self.cli("plan", text, "--evidence", "missing.txt", "--evidence-complete", code=2)
        confirmed = self.cli("task", "init", "post", "--request", text, "--type", "troubleshooting-post",
                             "--evidence", "proof.txt", "--evidence-complete")
        self.assertEqual(["publisher"], [stage["role"] for stage in confirmed["stages"]])
        self.assertEqual("publisher", p.load_task("post")["stages"][0]["role"])
        self.assertEqual(["architect"], self.cli("plan", text, "--type", "design")["roles"])
        (self.fixture.root / "proof.txt").write_text("CHANGED")
        self.assertIn("근거가 변경", self.cli("run", "post", "--execute", code=2))

    def test_json_events_are_streamed_without_persisting_tool_bodies(self):
        self.cli("task", "init", "sample", "--request", "[점검] fixture 현황", "--files", "fixture.txt")
        self.install_codex_fixture(
            "send(type='thread.started', thread_id='observed-fixture')\n"
            "tool = {'id':'item_1','type':'command_execution','command':'UNSAVED_COMMAND',"
            "'aggregated_output':'UNSAVED_BODY' * 16000, 'status':'completed'}\n"
            "send(type='item.started', item=tool)\n"
            "send(type='item.completed', item=tool)\n"
            "send(type='item.completed', item={'id':'item_2','type':'reasoning','text':'UNSAVED_REASONING'})\n"
            "send(type='item.completed', item={'id':'item_3','type':'agent_message',"
            "'text':'FINAL_FIXTURE\\nSecond\\nThird\\nFourth'})\n"
            "send(type='turn.completed', usage={'input_tokens':100,'cached_input_tokens':40,'output_tokens':8})\n"
        )
        result = self.fixture.run_stage()
        self.assertEqual("REVIEW", result["status"])
        attempt = result["attempts"][0]
        self.assertEqual({"session": "observed-fixture"}, attempt["observed"])
        metadata = attempt["telemetry"]
        self.assertEqual({"input_tokens": 100, "output_tokens": 8, "cached_input_tokens": 40,
                          "reasoning_tokens": None}, metadata["tokens"])
        self.assertEqual({"command_execution": 1}, metadata["tool_calls"])
        self.assertIsNone(metadata["model"])
        self.assertIsNone(metadata["api_cost_usd"])
        self.assertTrue(metadata["stream_complete"])
        self.assertEqual(1, metadata["completed_turns"])
        evidence = (self.fixture.root / attempt["evidence"]).read_text()
        self.assertNotIn("UNSAVED_", evidence)
        self.assertEqual("FINAL_FIXTURE\nSecond\nThird", json.loads(evidence)["output"])
        usage = self.cli("stats", "--task", "sample", "--agent", "inspector",
                         "--since", "2000-01-01", "--until", "2100-01-01")["totals"]
        self.assertEqual({"total": 100, "observed_attempts": 1}, usage["tokens"]["input_tokens"])
        self.assertEqual({"total": None, "observed_attempts": 0}, usage["tokens"]["reasoning_tokens"])
        self.assertEqual(0, self.cli("usage", "--model", attempt["requested"]["model"])["totals"]["attempts"])
        self.fixture.result()
        self.cli("task", "next", "sample")
        self.assertIn("COMPLETED", self.cli("run", "sample", "--execute", code=2))

    def test_exit_zero_with_incomplete_or_failed_json_stream_cannot_pass(self):
        cases = {
            "thread-only": "",
            "invalid-usage": "send(type='turn.completed', usage='bad-format')\n",
            "truncated": """send(type='turn.completed', usage={})\nprint('{"type":')\n""",
            "unfinished-turn": "send(type='turn.completed', usage={})\nsend(type='turn.started')\n",
            "turn-failed": "send(type='turn.completed', usage={})\nsend(type='turn.failed', error={'message':'failed'})\n",
        }
        for task_id, events in cases.items():
            with self.subTest(task_id=task_id):
                self.fixture.init(task_id)
                self.install_codex_fixture("send(type='thread.started', thread_id='fixture-incomplete')\n" + events)
                result = self.cli("run", task_id, "--execute", "--fallback", code=1)
                self.assertEqual("FAIL", result["status"])
                self.assertEqual(1, len(result["attempts"]))
                attempt = result["attempts"][0]
                self.assertEqual(0, attempt["exit_code"])
                self.assertFalse(attempt["telemetry"]["stream_complete"])
                self.assertEqual("application" if task_id == "turn-failed" else "protocol", attempt["failure"])
                self.fixture.result(task_id, code=2)

    def test_missing_and_corrupted_tasks_remain_unmodified(self):
        self.fixture.init("healthy")
        bad = self.fixture.root / p.task_file("corrupt")
        bad.write_text('{"broken":')
        self.assertIn("JSON", self.cli("task", "resume", "corrupt", code=2))
        self.assertIn("찾을 수 없습니다", self.cli("task", "resume", "missing", code=2))
        self.assertEqual('{"broken":', bad.read_text())
        self.assertEqual(["corrupt"], self.cli("usage")["unreadable_tasks"])
        self.assertEqual(["UNREADABLE", "PENDING"], [task["status"] for task in self.cli("task", "status")])
        bad.write_text("[]")
        self.assertIn("메타데이터", self.cli("task", "resume", "corrupt", code=2))

    def test_sigkill_during_atomic_replace_preserves_previous_state(self):
        self.fixture.init()
        path = self.fixture.root / p.task_file("sample")
        before = path.read_bytes()
        proc = self.spawn_cli("task", "resume", "sample", hook=(
            "def pause_replace(*args, **kwargs):\n"
            " (p.ROOT / 'atomic-replace-ready').touch()\n"
            " time.sleep(30)\n"
            "os.replace = pause_replace\n"
        ))
        self.wait_file(self.fixture.root / "atomic-replace-ready")
        proc.kill()
        self.collect(proc, -signal.SIGKILL)
        self.assertEqual(before, path.read_bytes())
        self.assertEqual(1, len(list(path.parent.glob(".write-*.tmp"))))
        self.assertEqual("IN_PROGRESS", self.cli("task", "resume", "sample")["status"])

    def test_sigterm_marks_interrupted_run_without_automatic_child_retry(self):
        self.fixture.init()
        marker = self.fixture.bin / "started"
        self.install_codex_fixture(
            "(base / 'pending').write_text('once\\n')\n"
            "(base / 'pending').rename(base / 'started')\n"
            "time.sleep(30)\n"
        )
        proc = self.spawn_cli("run", "sample", "--execute")
        self.wait_file(marker)
        proc.terminate()
        self.assertIn("중단", self.collect(proc, 130))
        self.assertIn("running", p.load_task("sample"))
        resumed = self.collect(self.spawn_cli("task", "resume", "sample"))
        self.assertEqual("NOT_TESTED", resumed["status"])
        self.assertNotIn("running", resumed)
        self.assertEqual("once\n", marker.read_text())

    def test_sigkill_blocks_resume_while_codex_child_process_group_exists(self):
        # Adopt the fixture orphan so its process group can be reaped deterministically.
        libc = ctypes.CDLL(None, use_errno=True)
        original = ctypes.c_int()
        self.assertEqual(0, libc.prctl(37, ctypes.byref(original), 0, 0, 0))
        self.assertEqual(0, libc.prctl(36, 1, 0, 0, 0))
        self.addCleanup(libc.prctl, 36, original.value, 0, 0, 0)
        self.fixture.init(workflow="develop")
        self.fixture.init("second", workflow="develop")
        self.fixture.init("writer", workflow="develop", files=("proof.txt",))
        self.fixture.init("reader")
        self.fixture.init("separate", files=("proof.txt",))
        self.fixture.init("third", files=())
        marker = self.fixture.bin / "orphan-started"
        self.install_codex_fixture(
            "task = re.search(r'작업 ([a-z]+) /', prompt)[1]\n"
            "if task == 'sample':\n"
            " (base / 'orphan-started').touch()\n"
            " time.sleep(30)\n"
            "if task == 'separate':\n"
            " (base / 'reader-started').touch()\n"
            " while not (base / 'release-reader').exists(): time.sleep(.01)\n"
            "send(type='thread.started', thread_id='fixture-' + task)\n"
            "send(type='turn.completed', usage={})\n"
        )
        proc = self.spawn_cli("run", "sample", "--execute")
        self.wait_file(marker)
        process = p.load_task("sample")["running"]["process"]
        run_id = p.load_task("sample")["running"]["id"]
        self.assertEqual(process, p.load_lease(run_id)["process"])
        self.assertEqual(process, p.process_identity(process["pid"]))
        proc.kill()
        self.collect(proc, -signal.SIGKILL)
        try:
            self.assertEqual(process, p.process_identity(process["pid"]))
            for _ in range(2):
                blocked = self.collect(self.spawn_cli("task", "resume", "sample"))
                self.assertEqual("BLOCKED", blocked["status"])
                self.assertEqual("process_group_present", blocked["running"]["recovery"]["reason"])
            self.assertIn("BLOCKED", self.collect(self.spawn_cli("run", "sample", "--execute"), 2))
            self.assertEqual(process, p.process_identity(process["pid"]))
            self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "second", "--execute"), 2))
            racing_read = (
                "read_lease = p.load_lease\n"
                "first_read = True\n"
                "def stale_read(run_id):\n"
                " global first_read\n"
                " lease = read_lease(run_id)\n"
                " if first_read:\n"
                "  first_read = False\n"
                "  return {**lease, 'phase': 'idle', 'process': None}\n"
                " return lease\n"
                "p.load_lease = stale_read\n"
            )
            self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "second", "--execute", hook=racing_read), 2))
            self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "reader", "--execute"), 2))
            self.assertIn("다른 개발 작업", self.collect(self.spawn_cli("run", "writer", "--execute"), 2))
            task_path = self.fixture.root / p.task_file("sample")
            record = task_path.read_bytes()
            try:
                task_path.write_text("{")
                self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "second", "--execute"), 2))
                task_path.unlink()
                self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "second", "--execute"), 2))
            finally:
                task_path.write_bytes(record)
            other_reader = self.spawn_cli("run", "separate", "--execute")
            self.wait_file(self.fixture.bin / "reader-started")
            self.assertIn("동시 실행 한도", self.collect(self.spawn_cli("run", "third", "--execute"), 2))
            (self.fixture.bin / "release-reader").touch()
            self.assertEqual("REVIEW", self.collect(other_reader)["status"])
        finally:
            os.kill(process["pid"], signal.SIGTERM)
            os.waitpid(process["pid"], 0)
        resumed = self.collect(self.spawn_cli("task", "resume", "sample"))
        self.assertEqual("NOT_TESTED", resumed["status"])
        self.assertNotIn("running", resumed)
        retry = self.collect(self.spawn_cli("task", "resume", "sample"))
        self.assertEqual("IN_PROGRESS", retry["status"])
        self.assertEqual("retry_requested", retry["history"][-2]["action"])
        self.assertEqual("process_ended", retry["history"][-2]["duplicate_check"])
        self.assertEqual("REVIEW", self.collect(self.spawn_cli("run", "second", "--execute"))["status"])
        self.assertFalse((self.fixture.root / p.lease_file(run_id)).exists())

    def test_sigkill_before_pid_record_retains_unknown_reservation(self):
        self.fixture.init(workflow="develop")
        self.fixture.init("second")
        ready = self.fixture.root / p.RUN_DIR / "before-spawn"
        proc = self.spawn_cli("run", "sample", "--execute", hook=(
            "capture = p.capture\n"
            "def before_capture(command, *args, **kwargs):\n"
            " if 'exec' in command:\n"
            "  (p.ROOT / p.RUN_DIR / 'before-spawn').touch()\n"
            "  time.sleep(30)\n"
            " return capture(command, *args, **kwargs)\n"
            "p.capture = before_capture\n"
        ))
        self.wait_file(ready)
        running = p.load_task("sample")["running"]
        lease = p.load_lease(running["id"])
        self.assertEqual(("spawning", None), (lease["phase"], lease["process"]))
        proc.kill()
        self.collect(proc, -signal.SIGKILL)
        blocked = self.collect(self.spawn_cli("task", "resume", "sample"))
        self.assertEqual("BLOCKED", blocked["status"])
        self.assertEqual("process_identity_missing", blocked["running"]["recovery"]["reason"])
        self.assertIn("지정 파일", self.collect(self.spawn_cli("run", "second", "--execute"), 2))

    def test_distinct_processes_share_read_locks_and_enforce_run_limit(self):
        for task_id in ("first", "second", "third"):
            self.fixture.init(task_id)
        self.install_codex_fixture(
            "task = re.search(r'작업 ([a-z]+) /', prompt)[1]\n"
            "(base / ('ready-' + task)).touch()\n"
            "while not (base / 'release').exists(): time.sleep(.01)\n"
            "send(type='thread.started', thread_id='parallel-' + task)\n"
            "send(type='turn.completed', usage={})\n"
        )
        first = self.spawn_cli("run", "first", "--execute")
        second = self.spawn_cli("run", "second", "--execute")
        self.wait_file(self.fixture.bin / "ready-first")
        self.wait_file(self.fixture.bin / "ready-second")
        self.assertIn("다른 프로세스", self.collect(self.spawn_cli("run", "first", "--execute"), 2))
        self.assertIn("동시 실행 한도", self.collect(self.spawn_cli("run", "third", "--execute"), 2))
        (self.fixture.bin / "release").touch()
        self.assertEqual("REVIEW", self.collect(first)["status"])
        self.assertEqual("REVIEW", self.collect(second)["status"])
        self.assertEqual("PENDING", p.load_task("third")["status"])

    def test_developer_edits_reviewer_keeps_file_and_rework_blocks_after_two(self):
        self.fixture.init(workflow="develop")
        self.install_codex_fixture(
            "model = sys.argv[sys.argv.index('--model') + 1]\n"
            "target = Path('fixture.txt')\n"
            "if model == 'gpt-6.2-sol': target.write_text(target.read_text() + 'DEVELOPER_EDIT\\n')\n"
            "else: assert 'DEVELOPER_EDIT' in target.read_text()\n"
            "session = model + '-' + str(target.read_text().count('DEVELOPER_EDIT'))\n"
            "send(type='thread.started', thread_id=session)\n"
            "send(type='turn.completed', usage={})\n"
        )
        target = self.fixture.root / "fixture.txt"
        for index in range(3):
            self.assertEqual("REVIEW", self.collect(self.spawn_cli("run", "sample", "--execute"))["status"])
            self.assertEqual(index + 1, target.read_text().count("DEVELOPER_EDIT"))
            self.fixture.result()
            self.cli("task", "next", "sample")
            digest = hashlib.sha256(target.read_bytes()).digest()
            self.assertEqual("REVIEW", self.collect(self.spawn_cli("run", "sample", "--execute"))["status"])
            self.assertEqual(digest, hashlib.sha256(target.read_bytes()).digest())
            task = self.fixture.result(status="FAIL")
            if index < 2:
                self.assertEqual("FAIL", task["status"])
                self.assertEqual(index + 1, self.cli("task", "rework", "sample")["reworks"])
        self.assertEqual(("BLOCKED", 2), (task["status"], task["reworks"]))
        self.cli("task", "rework", "sample", code=2)
        totals = self.cli("usage", "--task", "sample")["totals"]
        self.assertEqual((6, 4), (totals["attempts"], totals["rework_attempts"]))


class EventStreamTests(unittest.TestCase):
    def test_missing_tokens_and_structured_error_classification(self):
        events = EventStream()
        self.assertIsNone(events.tokens["input_tokens"])
        self.assertIsNone(events.tool_calls())
        events.feed(b'{"type":"item.completed","item":{"id":"i","type":"command_execution","aggregated_output":"HTTP 429"}}\n')
        events.feed(b'{"type":"turn.failed","error":{"message":"MCP server tool failed"}}\n')
        self.assertEqual("tool", p.classify({"exit_code": 1, "timeout": False, "stderr": "", "stdout": "",
                                            "events": events}))
        self.assertEqual({"command_execution": 1}, events.tool_calls())
        events.feed(b'{"type":"turn.completed","usage":{"input_tokens":1,"output_tokens":0,')
        events.feed(b'"output_tokens_details":{"reasoning_tokens":0}}}')
        events.finish()
        self.assertEqual(0, events.tokens["reasoning_tokens"])
        self.assertIsNone(events.tokens["cached_input_tokens"])
