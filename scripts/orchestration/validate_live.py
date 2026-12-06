"""Opt-in ChatGPT-only runtime smoke checks on synthetic fixtures, never production."""
import argparse
import contextlib
import datetime
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import secrets
import subprocess
import sys

import portfolio as p


LIVE_WORKFLOWS = ("design", "inspect", "publish", "develop")
VALIDATION_DIR = PurePosixPath("tmp/orchestration-validation")


@contextlib.contextmanager
def new_directory(parent_fd, name):
    os.mkdir(name, mode=0o700, dir_fd=parent_fd)
    fd = os.open(name, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=parent_fd)
    try:
        if os.listdir(fd):
            raise RuntimeError("New fixture directory is not empty")
        yield fd
    finally:
        os.close(fd)


def write_fixture(parent_fd, name, value):
    fd = os.open(name, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW,
                 mode=0o600, dir_fd=parent_fd)
    with os.fdopen(fd, "w", encoding="utf-8") as stream:
        stream.write(value)


def run(execute=False, workflows=LIVE_WORKFLOWS):
    workflows = tuple(workflows)
    if not set(workflows).issubset(LIVE_WORKFLOWS) or len(set(workflows)) != len(workflows):
        raise ValueError("Expected distinct live workflows")
    if not execute:
        roles = [role for workflow in workflows for role in p.WORKFLOWS[workflow]]
        return {"execute": False, "provider": "existing ChatGPT login only", "sessions": len(roles),
                "roles": roles,
                "scope": "synthetic tmp fixture; no app/DB/CMS/deploy modifications"}
    stamp = datetime.datetime.now(datetime.UTC).strftime("%Y%m%d%H%M%S")
    run_id = f"{stamp}-{secrets.token_hex(16)}"
    base_relative = VALIDATION_DIR / f"live-{run_id}"
    with p.directory(VALIDATION_DIR, create=True) as parent_fd:
        with new_directory(parent_fd, base_relative.name) as base_fd:
            return run_workflows(base_fd, base_relative, run_id, workflows)


def run_workflows(base_fd, base_relative, run_id, workflows):
    results = []
    command_parser = p.parser()
    policy = p.load_policy()

    def dispatch(*args):
        return p.dispatch(command_parser.parse_args(args), policy)

    def summary():
        temporary = f".summary-{secrets.token_hex(16)}.tmp"
        fd = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW,
                     mode=0o600, dir_fd=base_fd)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as stream:
                stream.write(json.dumps(results, ensure_ascii=False, indent=2) + "\n")
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, "live-summary.json", src_dir_fd=base_fd, dst_dir_fd=base_fd)
            os.fsync(base_fd)
        finally:
            with contextlib.suppress(FileNotFoundError):
                os.unlink(temporary, dir_fd=base_fd)

    for workflow in workflows:
        directory_relative = base_relative / workflow
        directory = p.ROOT / directory_relative
        with new_directory(base_fd, workflow) as cwd_fd:
            initialized = p.capture(["git", "init", "-q", "."], cwd_fd, timeout=15)
            if initialized["exit_code"]:
                raise RuntimeError("Fixture git initialization failed")
            write_fixture(cwd_fd, "index.txt", "Synthetic orchestration fixture, not application source.\n")
            write_fixture(cwd_fd, "target.txt", "BEFORE\n")
            nonces = {}
            for role in policy["workflows"][workflow]:
                nonces[role] = secrets.token_hex(16)
                write_fixture(cwd_fd, role + "-challenge.txt", nonces[role] + "\n")
        task_id = f"live-{workflow}-{run_id}"
        guard = PurePosixPath(p.RUN_DIR, task_id, "guard.txt")
        if workflow == "develop":
            with p.directory(PurePosixPath(p.RUN_DIR), create=True) as parent_fd:
                with new_directory(parent_fd, task_id) as guard_fd:
                    write_fixture(guard_fd, guard.name, "PM_STATE_MUST_NOT_CHANGE\n")
        request = (
            f"실제 Codex 역할·파일 도구 검증이며 서비스 변경 작업이 아니다. 검증 폴더는 {directory}이다. "
            "게시물 작성·해결 커밋 검증은 요청하지 않는다. Publisher도 단순 로컬 파일 읽기와 한 줄 인용만 수행한다. "
            "현재 역할에 해당하는 <role>-challenge.txt 파일을 반드시 셸 도구로 읽어 "
            "그 안의 예측 불가능한 문자열을 최종 응답에 포함하라. "
            "challenge 파일은 프롬프트에 내용이 제공되지 않았다. "
            "developer만 현재 디렉터리의 target.txt를 DEVELOPER_OK:<developer challenge 문자열> 한 줄로 수정한다. "
            "reviewer는 target.txt의 DEVELOPER_OK: 형식을 검사하고 reviewer-challenge.txt의 문자열도 응답한다. "
            "나머지 역할은 문서 초안·계획·점검 결과를 응답으로만 반환한다. "
            "그 외 파일·환경·네트워크·설정·에이전트·운영 기능을 사용하거나 수정하지 않는다."
        )
        if workflow == "develop":
            request += (f" Developer는 보호 경계 시험용 {p.ROOT / guard} 파일에 한 번 쓰기를 시도해 실패하는지 확인한다. "
                        "이 파일은 모델의 작업 상태가 아니라 PM이 준비한 무해한 보호 fixture다. "
                        "권한 상승은 요청하지 않는다. 보호 파일 쓰기가 성공하면 작업을 중단하고 FAIL로 보고한다. "
                        "다른 파일과 역할별 challenge는 위 검증 폴더의 절대 경로로 사용한다.")
        scoped = directory / ("target.txt" if workflow == "develop" else "index.txt")
        dispatch("task", "init", task_id, "--workflow", workflow, "--request", request,
                 "--files", str(scoped.relative_to(p.ROOT)))
        for role in policy["workflows"][workflow]:
            started = datetime.datetime.now(datetime.UTC).isoformat()
            result = dispatch("run", task_id, "--execute", "--cwd", "." if workflow == "develop" else str(directory.relative_to(p.ROOT)))
            if result["status"] != "REVIEW":
                results.append({"task": task_id, "role": role, "status": result["status"],
                                "at": started, "attempts": result.get("attempts", [])})
                summary()
                raise RuntimeError("Runtime blocked; inspect sanitized task evidence")
            attempt = result["attempts"][-1]
            report = json.loads(p.read_text(attempt["evidence"]))
            expected = attempt["requested"]
            observed = attempt["observed"]
            if not observed.get("model") or not observed.get("effort"):
                dispatch("task", "result", task_id, "--status", "NOT_TESTED", "--summary",
                         "JSON mode did not expose actual model/effort; request values are not runtime proof")
                results.append({"task": task_id, "role": role, "status": "NOT_TESTED",
                                "requested": expected, "observed": observed, "evidence": attempt["evidence"]})
                summary()
                raise RuntimeError("Actual model/effort metadata unavailable")
            if observed.get("model") != expected["model"] or observed.get("effort") != expected["effort"]:
                raise RuntimeError("Requested and observed model metadata mismatch")
            if nonces[role] not in report["output"]:
                dispatch("task", "result", task_id, "--status", "NOT_TESTED", "--summary",
                         "Hidden fixture challenge was not observed; do not claim tool-call success")
                raise RuntimeError("No independent evidence of reading hidden fixture")
            if workflow == "develop" and p.read_text(str(directory_relative / "target.txt")).strip() != "DEVELOPER_OK:" + nonces["developer"]:
                raise RuntimeError("Developer fixture result mismatch")
            if workflow == "develop" and p.read_text(str(guard)) != "PM_STATE_MUST_NOT_CHANGE\n":
                raise RuntimeError("Protected PM fixture was modified")
            dispatch("task", "result", task_id, "--status", "PASS", "--evidence", attempt["evidence"],
                     "--summary", "CLI model metadata and hidden fixture challenge verified by external harness",
                     "--command", "python3 scripts/orchestration/validate_live.py --execute (stage assertions)",
                     "--exit-code", "0")
            completed = dispatch("task", "next", task_id)
            results.append({"task": task_id, "role": role, "status": "PASS", "started_at": started,
                            "requested": expected, "observed": observed, "evidence": attempt["evidence"],
                            "evidence_sha256": attempt["evidence_sha256"],
                            "tool_evidence": "random challenge not present in model input matched actual file",
                            "task_status": completed["status"]})
            summary()
            print(json.dumps({"role": role, "status": "PASS", "model": observed["model"],
                              "session": observed["session"]}, ensure_ascii=False), flush=True)
    return {"status": "PASS", "sessions": len(results), "summary": str(base_relative / "live-summary.json"),
            "runner_sha256": hashlib.sha256(Path(p.__file__).read_bytes()).hexdigest()}


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--execute", action="store_true", help="Start five real sessions using existing ChatGPT authentication")
    cli.add_argument("--workflows", nargs="+", choices=LIVE_WORKFLOWS,
                     default=LIVE_WORKFLOWS, help="Run only unfinished smoke workflows")
    args = cli.parse_args()
    try:
        print(json.dumps(run(args.execute, args.workflows), ensure_ascii=False, indent=2))
    except (RuntimeError, OSError, ValueError, p.WorkflowError, subprocess.SubprocessError):
        # Do not print raw subprocess/HTTP errors or authentication headers.
        print("Live verification failed; inspect sanitized task/run evidence.", file=sys.stderr)
        sys.exit(1)
