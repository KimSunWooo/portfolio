"""Minimal matched-fixture A/B/C measurement; no inferred token/cost savings."""
import argparse
import datetime
import hashlib
import json
from pathlib import Path, PurePosixPath
import secrets
import sys
import tomllib

import portfolio as p
from validate_live import new_directory, write_fixture

SCENARIOS = {
    "wording": {"request": "단순 오탈자 Portflio를 Portfolio로만 수정", "workflow": "publish", "difficulty": "LOW"},
    "structure": {"request": "지정 코드의 호출 관계를 읽기만 하여 분석", "workflow": "inspect", "difficulty": "MEDIUM"},
    "bugfix": {"request": "fixture 경계값 버그 수정 후 독립 테스트", "workflow": "develop", "difficulty": "MEDIUM"},
    "design": {"request": "fixture 구조 설계와 인수 기준만 작성", "workflow": "design", "difficulty": "MEDIUM"},
    "review": {"request": "동일 fixture diff의 독립 결함 검수", "workflow": "review", "difficulty": "MEDIUM"},
    "troubleshooting": {"request": "제공된 해결 증거와 커밋 날짜로 게시 초안 작성", "workflow": "publish", "difficulty": "LOW"},
}
INPUT = "Portflio shows measured results.\n"
EXPECTED = "Portfolio shows measured results.\n"


def run(execute=False):
    if not execute:
        return {"execute": False, "scenarios": SCENARIOS, "measured_scenario": None,
                "supported_live_scenario": "wording", "sessions_if_execute": 3,
                "note": "Other scenarios are protocol definitions, not executed or implemented benchmark fixtures"}
    # Only read public model/effort fields. Never copy global config or auth contents.
    config = tomllib.loads((Path.home() / ".codex/config.toml").read_text())
    general = {"model": config.get("model"), "effort": config.get("model_reasoning_effort")}
    if not isinstance(general["model"], str) or not p.re.fullmatch(p.MODEL_PATTERN, general["model"]) or general["effort"] not in p.EFFORTS:
        raise p.WorkflowError("Existing general model/effort cannot be determined")
    base = PurePosixPath("tmp/orchestration-validation/phase2")
    stamp = datetime.datetime.now(datetime.UTC).strftime("%Y%m%d%H%M%S") + "-" + secrets.token_hex(6)
    directory = base / ("comparison-" + stamp)
    results = []
    parser, policy = p.parser(), p.load_policy()

    def command(*args):
        return p.dispatch(parser.parse_args(args), policy)

    def save():
        summary = {"scenario": "wording", "initial_sha256": hashlib.sha256(INPUT.encode()).hexdigest(),
                   "acceptance": "exact corrected content artifact, original input unchanged, one agent, no fallback/rework",
                   "results": results, "other_scenarios": {name: "NOT_TESTED" for name in SCENARIOS if name != "wording"},
                   "limits": "one sample per condition; shared safe wrapper; no statistically supported savings rate"}
        p.write_json(directory / "summary.json", summary)

    with p.directory(base, create=True) as base_fd, new_directory(base_fd, directory.name) as parent:
        for mode in ("a", "b", "c"):
            with new_directory(parent, mode) as child:
                write_fixture(child, "input.txt", INPUT)
            source = directory / mode / "input.txt"
            task_id = "compare-" + mode + "-" + stamp
            request = ("[게시] 단순 오탈자 수정 fixture다. 게시/커밋 조회/운영 작업을 하지 않는다. "
                       "지정 input.txt의 Portflio를 Portfolio로만 바꾸고 다른 문자는 유지한다. "
                       "원본은 수정하지 말고 실행기가 제공한 허용 산출물 디렉터리 안 content.txt에 결과를 저장한다. "
                       "파일 도구를 실제로 사용하고 최종 답변은 1줄로 한다.")
            task = command("task", "init", task_id, "--workflow", "publish", "--difficulty", "LOW",
                           "--request", request, "--files", str(source))
            if mode in ("a", "b"):
                # A: old session's general model; B: historical Publisher fixed profile.
                # Both keep identical safe execution, task context and acceptance criteria.
                selected = general if mode == "a" else {"model": "gpt-6-luna", "effort": "low"}
                task["execution_plan"]["profiles"]["publisher"]["primary"] = selected
                task["execution_plan"]["reason"] = "controlled single-general baseline" if mode == "a" else "historical fixed-role baseline"
                p.save_task(task)
            result = command("run", task_id, "--execute", "--cwd", str(directory / mode))
            row = {"mode": mode.upper(), "task": task_id, "status": result["status"], "quality": "NOT_TESTED"}
            attempts = result.get("attempts", [])
            if attempts:
                attempt = attempts[-1]
                artifact = attempt["input"].get("artifact_dir")
                try:
                    contents = p.read_text(str(PurePosixPath(artifact) / "content.txt")) if artifact else None
                except OSError:
                    contents = None
                quality = contents == EXPECTED and p.read_text(source) == INPUT and len(attempts) == 1
                row.update({"quality": "PASS" if quality else "FAIL", "requested": attempt["requested"],
                            "observed": attempt["observed"], "telemetry": attempt.get("telemetry"),
                            "evidence": attempt["evidence"], "calls": len(attempts), "reworks": 0})
                if quality and result["status"] == "REVIEW":
                    proof = directory / (mode + "-assertions.json")
                    p.write_json(proof, {"input_unchanged": True, "artifact_exact_match": True, "attempts": 1})
                    command("task", "result", task_id, "--status", "PASS", "--evidence", str(proof),
                            "--summary", "External harness verified exact artifact and original source unchanged",
                            "--command", "python3 -B scripts/orchestration/compare.py --execute (assertions)", "--exit-code", "0")
                    command("task", "next", task_id)
                    row["status"] = "COMPLETED"
                elif result["status"] == "REVIEW":
                    command("task", "result", task_id, "--status", "NOT_TESTED", "--summary", "Artifact acceptance was not met")
                    row["status"] = "NOT_TESTED"
            results.append(row)
            save()
            if row["status"] != "COMPLETED":
                break  # Do not spend more quota after an execution/quality problem.
    return {"status": "PASS" if len(results) == 3 and all(row["quality"] == "PASS" for row in results) else "NOT_TESTED",
            "summary": str(directory / "summary.json"), "attempts": sum(row.get("calls", 0) for row in results),
            "observed_sessions": sum(bool(row.get("observed", {}).get("session")) for row in results)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--execute", action="store_true")
    try:
        result = run(parser.parse_args().execute)
        print(json.dumps(result, ensure_ascii=False, indent=2))
        sys.exit(0 if result.get("status", "PASS") == "PASS" else 1)
    except (p.WorkflowError, OSError, ValueError):
        print("Comparison unavailable; inspect sanitized task evidence.", file=sys.stderr)
        sys.exit(1)
