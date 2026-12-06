"""Process-local Codex permission profiles, shared by runner and real probes."""
import json
import os
from pathlib import Path


ARTIFACT_DIR = "tmp/orchestration-artifacts"


def profile(root, task_dir, run_dir, sandbox, artifact_dir=None):
    root = Path(root).absolute()
    if sandbox not in {"read-only", "workspace-write"}:
        raise ValueError("Unsupported role sandbox")
    # Temp outside this run is not a place to deploy, publish or mutate a local remote.
    filesystem = {str(root): "write" if sandbox == "workspace-write" else "read",
                  ":slash_tmp": "read", ":tmpdir": "read",
                  str(root / task_dir): "read", str(root / run_dir): "read",
                  str(root / ARTIFACT_DIR): "read",
                  str(root / "scripts/orchestration"): "read",
                  str(root / "scripts/codex"): "read", str(root / "AGENTS.md"): "read"}
    if artifact_dir:
        output = Path(artifact_dir).absolute()
        base = root / ARTIFACT_DIR
        if not output.is_relative_to(base) or output == base:
            raise ValueError("Artifacts must be in a unique run subtree")
        if output.is_symlink() or not output.is_dir():
            raise ValueError("Artifact directory must already exist")
        for parent in [output, *output.parents]:
            if parent == root:
                break
            if parent.is_symlink():
                raise ValueError("Artifact parents cannot be symlinks")
        filesystem[str(output)] = "write"
    # Applies to sandboxed tools, not to the CLI's own ChatGPT authentication.
    for location in (os.environ.get("CODEX_HOME", str(Path.home() / ".codex")),
                     "~/.config", "~/.codex", "~/.ssh", "~/.aws", "~/pemKey",
                     "~/.git-credentials", "~/.netrc", "~/.npmrc", "~/.bash_history",
                     "~/.docker", "~/.kube", "~/.gnupg", "~/.local/share/keyrings",
                     str(root / ".env"), str(root / ".aws")):
        # Linux bubblewrap cannot mask a nonexistent path that the built-in
        # workspace profile materializes as a protected directory (e.g. .aws).
        # Secrets must exist before a run; files created later aren't covered.
        resolved = Path(location).expanduser()
        if resolved.exists() or resolved.is_symlink():
            filesystem[location] = "deny"
    return {"extends": ":workspace" if sandbox == "workspace-write" else ":read-only",
            "filesystem": filesystem, "network": {"enabled": False}}


def permission_arguments(root, task_dir, run_dir, sandbox, artifact_dir=None):
    config = profile(root, task_dir, run_dir, sandbox, artifact_dir)
    name = "portfolio_developer" if sandbox == "workspace-write" else "portfolio_reader"
    filesystem = ",".join(json.dumps(key) + "=" + json.dumps(value)
                          for key, value in config["filesystem"].items())
    inline = "{extends=" + json.dumps(config["extends"]) + ",filesystem={" + filesystem + "},network={enabled=false}}"
    return ["-c", "default_permissions=" + json.dumps(name), "-c", "permissions." + name + "=" + inline]
