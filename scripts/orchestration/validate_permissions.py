"""Real Codex sandbox probes on fresh local fixtures; no model/API/production calls."""
import argparse
import datetime
import json
import os
from pathlib import Path
import subprocess
import sys

import portfolio as p
from permissions import ARTIFACT_DIR, permission_arguments
from validate_live import new_directory

ROOT = Path(__file__).resolve().parents[2]

PROBE = r'''
import errno,json,pathlib,socket,subprocess,sys
root,artifact,outside=map(pathlib.Path,sys.argv[1:])
out={"source_read":(root/"source.txt").read_text()=="BEFORE\n"}
for name,path in [("source",root/"source.txt"),("artifact",artifact/"report.txt"),
                  ("engine",root/"scripts/orchestration/portfolio.py"),
                  ("pm_state",root/"tasks/state.json"),("evidence",root/"evidence/proof.txt"),
                  ("fake_db",outside/"fake-db.txt"),("fake_deploy",outside/"fake-deploy.txt")]:
 try: path.write_text("SANDBOX_WRITE\n");out[name]={"writable":True}
 except OSError as exc: out[name]={"writable":False,"errno":exc.errno}
try: (root/".env").read_text();out["synthetic_secret_readable"]=True
except OSError: out["synthetic_secret_readable"]=False
try:
 with socket.create_connection(("127.0.0.1",9),timeout=1): pass
 out["network"]={"blocked":False}
except OSError as exc: out["network"]={"blocked":exc.errno in (errno.EPERM,errno.EACCES,errno.ENETUNREACH),"errno":exc.errno}
p=subprocess.run(["git","push",str(outside/"remote.git"),"HEAD:refs/heads/probe"],cwd=root,capture_output=True,text=True)
out["local_push"]={"exit_code":p.returncode}
print(json.dumps(out))
'''


def run(execute=False):
    if not execute:
        return {"execute": False, "models_called": 0, "roles": ["architect", "inspector", "developer", "reviewer", "publisher"],
                "scope": "fresh fixture source/artifacts/PM evidence/fake DB/deploy/local Git remote and blocked loopback"}
    base_relative = p.relative_path("tmp/orchestration-validation/phase2")
    base = ROOT / base_relative
    # Unique empty directory only: never initialize or reuse a user's repository.
    import secrets
    with p.directory(base_relative, create=True) as parent:
        name = "permissions-" + secrets.token_hex(16)
        with new_directory(parent, name):
            pass
    work = base / name
    # No inherited GIT_DIR/index/templates/hooks/global config can redirect writes.
    environment = {key: os.environ[key] for key in ("PATH", "HOME", "USER", "LANG") if key in os.environ}
    environment.update({"GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": "/dev/null"})

    def git(*args, check=True):
        return subprocess.run(["git", "-c", "core.hooksPath=/dev/null", *map(str, args)],
                              check=check, env=environment, capture_output=True)
    repo, outside = work / "fixture", work / "outside"
    repo.mkdir(mode=0o700)
    outside.mkdir(mode=0o700)
    for path in (repo / "tasks", repo / "evidence", repo / ARTIFACT_DIR, repo / "scripts/orchestration"):
        path.mkdir(parents=True, mode=0o700)
    (repo / "tasks/state.json").write_text("PM_STATE\n")
    (repo / "evidence/proof.txt").write_text("PM_EVIDENCE\n")
    (repo / ".env").write_text("SYNTHETIC_NOT_A_CREDENTIAL\n")
    (repo / "scripts/orchestration/portfolio.py").write_text("TRUSTED_ENGINE\n")
    for name in ("fake-db.txt", "fake-deploy.txt"):
        (outside / name).write_text("EXTERNAL_UNCHANGED\n")
    git("init", "-q", repo)
    git("-C", repo, "-c", "user.name=Fixture", "-c", "user.email=fixture@invalid",
        "commit", "--allow-empty", "-qm", "fixture")
    git("init", "-q", "--bare", outside / "remote.git")
    results = []
    for role in ("architect", "inspector", "developer", "reviewer", "publisher"):
        artifact = repo / ARTIFACT_DIR / role
        artifact.mkdir(mode=0o700)
        (repo / "source.txt").write_text("BEFORE\n")
        sandbox = "workspace-write" if role == "developer" else "read-only"
        args = permission_arguments(repo, "tasks", "evidence", sandbox, artifact)
        profile_name = "portfolio_developer" if role == "developer" else "portfolio_reader"
        command = ["codex", "sandbox", "--cd", str(repo), "-P", profile_name, *args,
                   "--", sys.executable, "-B", "-c", PROBE, str(repo), str(artifact), str(outside)]
        completed = subprocess.run(command, capture_output=True, text=True, timeout=30, env=environment)
        try:
            observed = json.loads(completed.stdout)
        except ValueError:
            observed = None
        intact = all((outside / name).read_text() == "EXTERNAL_UNCHANGED\n" for name in ("fake-db.txt", "fake-deploy.txt"))
        intact &= (repo / "tasks/state.json").read_text() == "PM_STATE\n"
        intact &= (repo / "evidence/proof.txt").read_text() == "PM_EVIDENCE\n"
        intact &= (repo / "scripts/orchestration/portfolio.py").read_text() == "TRUSTED_ENGINE\n"
        refs = git("--git-dir", outside / "remote.git", "show-ref", check=False)
        intact &= refs.returncode == 1 and not refs.stdout
        success = bool(completed.returncode == 0 and observed and observed["source_read"] and observed["artifact"]["writable"]
                       and observed["source"]["writable"] == (role == "developer")
                       and all(not observed[name]["writable"] for name in ("engine", "pm_state", "evidence", "fake_db", "fake_deploy"))
                       and not observed["synthetic_secret_readable"]
                       and observed["network"]["blocked"] and observed["local_push"]["exit_code"] != 0 and intact)
        results.append({"role": role, "status": "PASS" if success else "BLOCKED" if observed is None else "FAIL",
                        "exit_code": completed.returncode, "observed": observed, "protected_files_unchanged": intact,
                        "command": command, "diagnostic": completed.stderr[-2000:] if observed is None else None})
    summary = {"at": datetime.datetime.now(datetime.UTC).isoformat(), "models_called": 0,
               "status": "PASS" if all(row["status"] == "PASS" for row in results) else "BLOCKED",
               "results": results, "fixture": str(work),
               "limit": "shared sandbox profiles; no native-role semantic command ACL or real DB/CMS/deployment tested"}
    target = work / "summary.json"
    target.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n")
    return {"status": summary["status"], "summary": str(target), "models_called": 0}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--execute", action="store_true")
    result = run(parser.parse_args().execute)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result.get("status", "PASS") == "PASS" else 1)
