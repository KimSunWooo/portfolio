"""Add project agents without replacing global config or pre-existing roles."""
from pathlib import Path
import hashlib
import json
import os
import tomllib
from pathlib import PurePosixPath
from portfolio import directory as safe_directory, read_text

ROOT = Path(__file__).resolve().parents[2]
POLICY = json.loads((ROOT / "scripts/orchestration/policy.json").read_text())
COMMON = """한국어로 보고한다. 메인 PM이 전달한 범위·파일·인수 기준만 처리한다.
전체 대화나 저장소를 반복해서 읽지 말고 필요한 요약·Git diff·지정 파일부터 확인한다.
다른 에이전트를 호출하지 않는다. 다른 작업자의 변경을 되돌리지 않는다.
.env, 인증 토큰, 비밀번호, 개인키, 운영 DB 내용을 읽거나 출력·문서화하지 않는다.
commit/push/merge/배포·운영 상태 변경은 수행하지 않는다. 명시된 작업을 넘어 권한을 확대하지 않는다.
실제 명령·종료 코드·관측값·증거 위치와 PASS/FAIL/BLOCKED/NOT_TESTED를 보고한다.
미실행을 PASS로 보고하지 않는다. 모델 자기보고를 런타임 모델 확인의 증거로 사용하지 않는다.
부모의 provider·sandbox·승인 정책을 상속한다. 이 지침은 별도 OS 접근 통제가 아니다.
"""
INSTRUCTIONS = {
    "architect": """Architect: 아키텍처·API·DB·RAG·캐시·메시징의 영향과 엣지 케이스를 분석한다.
단계별 구현 계획, 인수 기준, 성능·운영 비용 및 승인 필요 범위를 작성한다.
애플리케이션 코드를 수정하지 않는다. 지정된 설계 문서만 작성할 수 있다.
설계만 요청했으면 구현을 시작하지 않는다. 운영 DB·배포 환경 변경은 금지한다.
""",
    "inspector": """Inspector: 읽기 전용 소스·Git·문서·필요한 로그·API·Docker 상태를 대조한다.
오류 원인·병목·보안·구현 불일치를 관측과 가정으로 구분한다.
안전한 로컬 테스트와 지정 조사 보고서 작성만 허용한다. 기능 코드나 운영 상태를 변경하지 않는다.
""",
    "developer": """Developer: 승인된 설계와 지정 파일 범위에서만 구현·버그 수정·회귀 테스트를 수행한다.
코드·API·트랜잭션·타입·기존 스타일과 호환성을 보존한다. 테스트 fixture를 우선 사용한다.
담당 경로를 기록하고 다른 작업자의 파일을 수정하지 않는다. 무단 Git push와 운영 배포는 금지한다.
리뷰 FAIL의 원인을 확인해 최대 두 번의 재작업만 수행하고 이후 블로커를 PM에 보고한다.
""",
    "reviewer": """Reviewer: 구현 담당자와 별도 세션에서 요구사항·Git diff·테스트를 독립 검증한다.
보안·권한·예외·동시성·데이터 정합성·회귀·성과 수치·불필요한 변경을 검토한다.
[심각/경고/제안]으로 위치·재현 조건·영향·개선안을 보고하고 PASS/FAIL/배포불가를 판정한다.
애플리케이션 코드를 직접 수정하지 않는다. 지정 검수 보고서만 작성한다. 운영 배포는 금지한다.
필수 미검증·차단 결함을 PASS로 바꾸지 않는다. 재작업 두 번 뒤에도 FAIL이면 중단한다.
""",
    "publisher": """Publisher: 검증된 근거·해결 커밋·실제 커밋 날짜를 바탕으로 문서·CMS 콘텐츠를 작성한다.
소스 기능 코드·DB 스키마·운영 인프라를 변경하지 않는다. 미해결을 해결 완료로 게시하지 않는다.
운영 게시 요청이 명시적으로 승인된 경우에만 관리자 CMS·인증된 API를 사용한다. 직접 DB 수정은 금지한다.
승인이 없으면 초안과 변경 제안만 반환한다. 이 역할의 이름이나 접두어 자체가 운영 게시 승인은 아니다.
단순 문구·게시 작업에는 필요한 자료만 읽고 핵심 결과를 간결하게 보고한다.
""",
}
ALIASES = {"plan": "architect", "code": "developer", "review": "reviewer", "check": "inspector"}


def main():
    directory = ROOT / ".codex/agents"
    config = ROOT / ".codex/config.toml"
    if config.is_symlink() or directory.is_symlink() or (ROOT / ".codex").is_symlink():
        raise SystemExit("Symlinked config is not supported")
    original = read_text(".codex/config.toml")
    parsed = tomllib.loads(original)
    if "agents" in parsed and parsed["agents"].get("max_concurrent_threads_per_session") != 2:
        raise SystemExit("Existing agents settings need explicit reconciliation")
    addition = "\n# 프로젝트 로컬 전문 역할. 기존 전역·reviewer 설정을 보존한다.\n[agents]\nmax_concurrent_threads_per_session = 2\n" if "agents" not in parsed else ""
    files = {}
    for name in [*INSTRUCTIONS, *ALIASES]:
        role = ALIASES.get(name, name)
        model = POLICY["roles"][role]["primary"]
        extra = ""
        if name == "check":
            model = {"model": "gpt-6-luna", "effort": "low"}
            extra = "기존 [점검] 빠른 역할: 최종 답변은 핵심 결론 3줄 이내로 반환한다.\n"
        text = (f'name = "{name}"\n' + f'description = {json.dumps(role + " 전문 역할" + (" (기존 접두어 호환)" if name in ALIASES else ""), ensure_ascii=False)}\n'
                + f'model = "{model["model"]}"\nmodel_reasoning_effort = "{model["effort"]}"\n\n'
                + 'developer_instructions = """\n' + COMMON + INSTRUCTIONS[role] + extra + '"""\n')
        path = directory / (name + ".toml")
        if path.is_symlink() or (path.exists() and read_text(str(path.relative_to(ROOT))) != text):
            raise SystemExit(f"Refusing to replace existing role: {name}")
        tomllib.loads(text)
        files[path] = text
    # Validate everything before the first write; backup original bytes locally.
    tomllib.loads(original + addition)
    # Each component is opened with O_NOFOLLOW and retained by fd while writing.
    with safe_directory(PurePosixPath("tmp/orchestration-validation"), create=True) as parent:
        try:
            fd = os.open("project-config-before.toml", os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW,
                         mode=0o600, dir_fd=parent)
        except FileExistsError:
            # An existing backup is preserved, but must itself be a regular non-link file.
            from portfolio import read_file
            with read_file("tmp/orchestration-validation/project-config-before.toml"):
                pass
        else:
            with os.fdopen(fd, "w") as stream:
                stream.write(original)
    with safe_directory(PurePosixPath(".codex/agents"), create=True) as parent:
        for path, text in files.items():
            if not path.exists():
                fd = os.open(path.name, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW,
                             mode=0o600, dir_fd=parent)
                with os.fdopen(fd, "w") as stream:
                    stream.write(text)
    if addition:
        with safe_directory(PurePosixPath(".codex")) as parent:
            temp = ".orchestration-config.tmp"
            fd = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW,
                         mode=0o600, dir_fd=parent)
            try:
                with os.fdopen(fd, "w") as stream:
                    stream.write(original + addition)
                    stream.flush()
                    os.fsync(stream.fileno())
                os.replace(temp, config.name, src_dir_fd=parent, dst_dir_fd=parent)
            finally:
                try:
                    os.unlink(temp, dir_fd=parent)
                except FileNotFoundError:
                    pass
    print(json.dumps({"project_roles": list(INSTRUCTIONS), "aliases": ALIASES,
                      "preserved_config_sha256": hashlib.sha256(original.encode()).hexdigest()}, ensure_ascii=False))


if __name__ == "__main__":
    main()
