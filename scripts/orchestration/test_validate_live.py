"""Offline regression tests for live fixture directory isolation."""

from concurrent.futures import ThreadPoolExecutor
import datetime
import json
import os
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch

import validate_live as live


class FixtureReady(Exception):
    """Stop the probe after fixture initialization, before dispatch."""


class LiveFixtureTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="validate-live-test-", dir="/tmp")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name) / "repo"
        self.root.mkdir()
        self.outside = Path(temp.name) / "outside"
        self.outside.mkdir()
        self.metadata = self.outside / "HEAD"
        self.original_bytes = b"fixture metadata\n"
        self.metadata.write_bytes(self.original_bytes)
        self.validation_dir = self.root / live.VALIDATION_DIR
        self.run_id = "20261206012345-" + "a" * 32
        self.policy = {"workflows": {"inspect": ["inspector"]}}
        self.enterContext(patch.object(live.p, "ROOT", self.root))
        self.enterContext(patch.object(live.p, "load_policy", return_value=self.policy))
        self.dispatch = self.enterContext(patch.object(live.p, "dispatch", side_effect=FixtureReady))
        self.git_init = self.enterContext(patch.object(live.p, "capture", side_effect=self.record_git_init))
        instant = datetime.datetime(2026, 12, 6, 1, 23, 45, tzinfo=datetime.UTC)
        self.enterContext(patch.object(live.datetime, "datetime", wraps=datetime.datetime)).now.return_value = instant

    def record_git_init(self, command, cwd_fd, *, timeout):
        self.assertEqual(["git", "init", "-q", "."], command)
        self.assertEqual(15, timeout)
        self.assertIsInstance(cwd_fd, int)
        self.assertEqual([], os.listdir(cwd_fd))
        os.mkdir(".git", dir_fd=cwd_fd)
        return {"exit_code": 0}

    def assert_git_not_called(self):
        self.git_init.assert_not_called()
        self.dispatch.assert_not_called()
        self.assertEqual(self.original_bytes, self.metadata.read_bytes())
        self.assertEqual([self.metadata], list(self.outside.iterdir()))

    def test_symlinked_validation_parent_is_rejected(self):
        for parent in (self.root / "tmp", self.validation_dir):
            with self.subTest(parent=parent.name):
                parent.parent.mkdir(parents=True, exist_ok=True)
                parent.symlink_to(self.outside, target_is_directory=True)
                try:
                    with self.assertRaises(OSError):
                        live.run(True, ("inspect",))
                    self.assert_git_not_called()
                finally:
                    parent.unlink()

    def test_existing_base_is_rejected_without_touching_existing_entries(self):
        base = self.validation_dir / f"live-{self.run_id}"
        base.mkdir(parents=True)
        for git_file in (None, b"preserve existing file\n", f"gitdir: {self.outside}\n".encode()):
            with self.subTest(git_file=git_file):
                if git_file is not None:
                    (base / ".git").write_bytes(git_file)
                with patch.object(live.secrets, "token_hex", return_value="a" * 32):
                    with self.assertRaises(FileExistsError):
                        live.run(True, ("inspect",))
                self.assert_git_not_called()
                self.assertEqual([".git"] if git_file is not None else [], os.listdir(base))
                if git_file is not None:
                    self.assertEqual(git_file, (base / ".git").read_bytes())

    def test_existing_workflow_is_rejected_without_git_init(self):
        original_mkdir = os.mkdir
        git_files = (None, b"preserve existing file\n", f"gitdir: {self.outside}\n".encode())
        for index, git_file in enumerate(git_files):
            with self.subTest(git_file=git_file):
                suffix = f"{index:032x}"

                def mkdir(name, mode=0o777, *, dir_fd=None):
                    if name == "inspect":
                        original_mkdir(name, mode, dir_fd=dir_fd)
                        if git_file is not None:
                            existing = Path(f"/proc/self/fd/{dir_fd}") / name / ".git"
                            existing.write_bytes(git_file)
                    original_mkdir(name, mode, dir_fd=dir_fd)

                with (patch.object(live.os, "mkdir", side_effect=mkdir),
                      patch.object(live.secrets, "token_hex", return_value=suffix)):
                    with self.assertRaises(FileExistsError):
                        live.run(True, ("inspect",))
                self.assert_git_not_called()
                workflow = self.validation_dir / f"live-20261206012345-{suffix}" / "inspect"
                self.assertEqual([".git"] if git_file is not None else [], os.listdir(workflow))
                if git_file is not None:
                    self.assertEqual(git_file, (workflow / ".git").read_bytes())

    def test_git_file_appearing_after_mkdir_is_rejected_before_git_init(self):
        original_mkdir = os.mkdir
        git_file = f"gitdir: {self.outside}\n".encode()

        def mkdir(name, mode=0o777, *, dir_fd=None):
            original_mkdir(name, mode, dir_fd=dir_fd)
            if name == "inspect":
                (Path(f"/proc/self/fd/{dir_fd}") / name / ".git").write_bytes(git_file)

        with patch.object(live.os, "mkdir", side_effect=mkdir):
            with self.assertRaisesRegex(RuntimeError, "New fixture directory is not empty"):
                live.run(True, ("inspect",))
        self.assert_git_not_called()
        (git_path,) = self.validation_dir.glob("live-*/inspect/.git")
        self.assertEqual(git_file, git_path.read_bytes())

    def test_new_workflow_initializes_git_and_writes_fixture(self):
        with self.assertRaises(FixtureReady):
            live.run(True, ("inspect",))
        self.git_init.assert_called_once()
        self.dispatch.assert_called_once()
        (workflow,) = self.validation_dir.glob("live-20261206012345-*/inspect")
        self.assertTrue((workflow / ".git").is_dir())
        self.assertEqual("BEFORE\n", (workflow / "target.txt").read_text())

    def test_blocked_summary_uses_retained_base_descriptor(self):
        detached = self.root / "detached"

        def move_fixture_on_run(args, policy):
            if args.command_name == "run":
                (base,) = self.validation_dir.iterdir()
                base.rename(detached)
                base.symlink_to(self.outside, target_is_directory=True)
                return {"status": "BLOCKED"}
            return {}

        self.dispatch.side_effect = move_fixture_on_run
        with self.assertRaisesRegex(RuntimeError, "Runtime blocked"):
            live.run(True, ("inspect",))
        self.assertEqual([self.metadata], list(self.outside.iterdir()))
        self.assertEqual(self.original_bytes, self.metadata.read_bytes())
        (result,) = json.loads((detached / "live-summary.json").read_text())
        self.assertEqual("BLOCKED", result["status"])

    def test_parallel_runs_at_same_time_use_distinct_directories_and_tasks(self):
        barrier = threading.Barrier(2, timeout=5)

        def git_init(command, cwd_fd, *, timeout):
            barrier.wait()
            return self.record_git_init(command, cwd_fd, timeout=timeout)

        self.git_init.side_effect = git_init
        with ThreadPoolExecutor(max_workers=2) as pool:
            first = pool.submit(live.run, True, ("inspect",))
            second = pool.submit(live.run, True, ("inspect",))
            for result in (first, second):
                with self.assertRaises(FixtureReady):
                    result.result(timeout=10)
        self.assertEqual(2, self.git_init.call_count)
        task_ids = {call.args[0].id for call in self.dispatch.call_args_list}
        self.assertEqual(2, len(task_ids))
        workflows = list(self.validation_dir.glob("live-20261206012345-*/inspect"))
        self.assertEqual(2, len(workflows))
        self.assertTrue(all((workflow / ".git").is_dir() for workflow in workflows))

    def test_dry_run_respects_selected_workflow(self):
        plan = live.run(workflows=("inspect",))
        self.assertEqual(1, plan["sessions"])
        self.assertEqual(["inspector"], plan["roles"])
        self.assert_git_not_called()
        self.assertFalse(self.validation_dir.exists())


if __name__ == "__main__":
    unittest.main()
