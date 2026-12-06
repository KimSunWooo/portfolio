"""Permission generation regressions; real sandbox assertions use validate_permissions."""
from pathlib import Path
import tempfile
import tomllib
import unittest

from permissions import ARTIFACT_DIR, permission_arguments, profile


class PermissionTests(unittest.TestCase):
    def test_role_source_artifact_and_evidence_boundaries(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            output = root / ARTIFACT_DIR / "task" / "run"
            output.mkdir(parents=True)
            for mode, parent in (("read-only", ":read-only"), ("workspace-write", ":workspace")):
                args = permission_arguments(root, "tasks", "runs", mode, output)
                self.assertNotIn("--sandbox", args)
                parsed = tomllib.loads(args[-1])["permissions"]
                config = next(iter(parsed.values()))
                self.assertEqual(parent, config["extends"])
                self.assertEqual("write", config["filesystem"][str(output)])
                self.assertEqual("read", config["filesystem"][str(root / "tasks")])
                self.assertEqual("read", config["filesystem"][str(root / "runs")])
                self.assertEqual("read", config["filesystem"][":slash_tmp"])
                self.assertFalse(config["network"]["enabled"])

    def test_artifact_paths_cannot_escape_or_follow_links(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            base = root / ARTIFACT_DIR
            base.mkdir(parents=True)
            (base / "linked").symlink_to(root, target_is_directory=True)
            for output in (root, base, base / "absent", base / "linked", base / "linked" / "tmp"):
                with self.assertRaises(ValueError):
                    profile(root, "tasks", "runs", "read-only", output)

    def test_existing_secret_deny_and_absent_aws_mount_conflict(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            env = root / ".env"
            env.write_text("SYNTHETIC\n")
            rules = profile(root, "tasks", "runs", "workspace-write")["filesystem"]
            self.assertEqual("deny", rules[str(env)])
            self.assertNotIn(str(root / ".aws"), rules)
            (root / ".aws").mkdir()
            self.assertEqual("deny", profile(root, "tasks", "runs", "workspace-write")["filesystem"][str(root / ".aws")])


if __name__ == "__main__":
    unittest.main()
