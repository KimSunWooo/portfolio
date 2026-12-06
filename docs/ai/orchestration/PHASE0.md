# Phase 0 조사 결과

2026-12-05 · 기준 `cf13f85` · main/origin/main 일치, 시작 작업 트리 깨끗함.

이번 요청의 선행 랜딩 작업은 운영 `acfb170`, 기록 `cf13f85`로 완료됐다. 남은 서비스 검색 개선은 애플리케이션 수정 금지 범위에 따라 이번 작업에서 진행하지 않는다.

## App Studio: 읽기 전용 참조

`~/DevSpace/app-studio`의 AGENTS, 역할 TOML 9개, setup-routing.sh, studio.py, START/BUILD/RESUME, first-app 상태와 templates를 조사했다. 참조 저장소는 master이며 커밋이 없어 파일 해시를 로컬 조사 증거로 남겼다. 실제 파일은 수정하지 않았다.

- PM·9역할의 책임과 산출물, 독립 QA·최대 2회 재작업은 주로 프롬프트 지침이다.
- `scripts/studio.py`는 단계 순서·파일 존재와 `--approved`만 검사한다. 실제 agent 호출·모델 지정·QA 내용 검증·재작업 횟수 제한·Git 대조는 구현돼 있지 않다. JSON 상태와 STATE.md가 달라질 수 있다.
- `setup-routing.sh`는 6개 후보를 실제 추론 호출한 뒤 `studio-auto` priority Combo를 생성하는 별도 경로다. 문자열 응답만 검사하며 tool calling·역할별 배정·과금·fallback을 검증하지 않는다. AGENTS의 라우터 변경 금지와 충돌하므로 이번에는 실행하지 않았다.
- 역할별 산출물·근거 템플릿·상태 재개 개념은 재사용하되, 증거·독립 검수 세션·재작업 제한·원자적 저장·경로 검증을 보완한다. 단순 승인 불리언은 실제 사용자 승인이나 운영 권한을 대신하지 않는다.

## Portfolio의 기존 구성

- 프로젝트 `.codex/config.toml`: medium, workspace-write, on-request, user reviewer, network=false. 이 기본값을 보존한다.
- 기존 역할은 backend_reviewer/frontend_reviewer/security_reviewer, 기존 모델 실행기는 `scripts/codex/run.sh`다. startup/resume Git 상태 훅과 안전 규칙도 유지한다.
- 전역 구성에는 plan/code/review/check와 모델 gpt-6.1-sol/high가 있다. 사용자 접두어의 기존 이름을 보존한다. 실제 루트 AGENTS에는 라우팅 블록이 없어 프로젝트 규칙에 명시할 필요가 있다.
- 현재 서비스는 Next.js/Spring Boot, 관리자 CMS `/admin/resume` 및 introductions 메타데이터 편집 방식이다. 운영 콘텐츠·앱 소스·DB·배포 설정은 이번 변경 대상이 아니다.
- 테스트 명령은 frontend npm lint/typecheck/test/build, backend Gradle test/bootJar, 별도 Playwright·Compose다. 이번 구성 변경의 검증에는 독립 fixture를 사용한다.
- `.codex`, AGENTS, docs, scripts/orchestration은 현행 main 자동 배포 경로에 해당하지 않는다. push·merge·배포는 실행하지 않는다.

## 설치 환경과 공식 문서 대조

- Codex CLI **0.174.0**, 현재 기존 provider OpenAI/ChatGPT 로그인. 현재 주 세션은 gpt-6.1-sol이며 프로젝트 기본 medium과 세션 설정은 별개다.
- `codex --help`, `exec --help`, `debug models --help`, `app-server --help`, `features list`를 확인했다. `--strict-config`, `--ephemeral`, `--sandbox`, `--model`, `-c`, `--ignore-user-config`, `exec resume`는 실제 도움말에 있다.
- 공식 매뉴얼을 /tmp 캐시에 받아 custom agents의 name/description/developer_instructions, model/effort 및 `agents.max_concurrent_threads_per_session`을 확인했다. `sandbox_mode`나 `model_provider`를 역할 TOML에 넣어 권한·provider를 바꾼다고 보고하지 않는다. 권한은 부모에서 상속한다.
- 기존 계정 모델 캐시(2026-12-05)에 Sol 6.2/6.1, Astra 6.2, Luna 6/5.6 및 지원 effort가 있다. 캐시 등록은 실제 도구 실행 성공과 구분한다.
- 기존 ChatGPT 인증으로 gpt-6-luna/low의 ephemeral CLI 텍스트 probe가 성공했다. 실제 반환 usage는 input 18,602/output 11 tokens였다. 이 한 번으로 비용 절감률이나 전체 역할의 도구 사용 성공을 주장하지 않는다.
- `--ignore-user-config`는 기존 프로젝트 trust까지 제외하여 project-local configuration disabled 경고를 발생시켰다. 네이티브 역할 경로는 기존 trust를 사용한다. 이후 독립 실행기는 외부 MCP·훅 격리를 위해 이 옵션을 의도적으로 사용하고, 명시 모델·권한·직접 읽은 역할 지침으로 실행하도록 보완했다. `--trust`로 전역 설정을 수정하지 않는다.
- `codex app-server --strict-config --print-startup-config`는 exit 0, version 0.174.0을 반환했다. 전체 역할 실행 검증은 Phase 7에서 별도로 기록한다.

## OmniRoute 경계

설치 버전 **3.8.54**. App Studio가 참조하는 `127.0.0.1:20128`의 `/v1/models`는 샌드박스 밖 재확인에서도 connection refused였다. 기존 SQLite를 mode=ro로 조사한 저장 구성에는 `studio-auto` priority Combo와 cxa/Gemini/OpenRouter 후보 6개가 있다. 이는 **저장된 설정이며 지금 사용 가능한 모델의 증거가 아니다**.

기존 Combo·전역 provider·라우터 프로세스를 변경하거나 시작하지 않는다. 다른 provider로 소스나 비밀정보를 전송할 허가는 이번에 부여되지 않았다. OmniRoute 역할별 실제 모델/tool/fallback 검증은 BLOCKED로 두고, 기존 ChatGPT provider의 프로젝트 로컬 모델 설정과 제한된 실행 래퍼를 구축한다. 별도 범용 서버는 만들지 않는다.

## 구현 계획과 완료 기준

1. 다섯 전문 역할과 기존 네 이름을 프로젝트에 통합하고 CLI strict 설정 검사.
2. 접두어 분류·최소 컨텍스트·역할별 명시 모델·한 번의 안전한 fallback을 로컬 CLI로 구현. 기존 실행기는 보존.
3. PM 단독 상태 갱신, 증거 해시·명령/종료코드·독립 세션·최대 두 번 재작업·중단 재개를 구현.
4. fixture로 상태·실패·경로·동시성·fallback을 검사하고 가능한 실제 Codex 역할 호출/도구 실행을 검증.
5. 실제/fixture/지침 수준을 분리해 PASS/FAIL/BLOCKED/NOT_TESTED와 사용·복구 방법을 기록한다. 글로벌 설정·App Studio·서비스 소스 불변을 마지막에 해시와 Git diff로 확인한다.

공식 근거: [Subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents), [설정 참조](https://learn.chatgpt.com/docs/config-file/config-reference), [CLI 참조](https://developers.openai.com/codex/cli/reference). 문서에서 지원하는 필드도 설치 CLI의 실제 로드 결과와 구분한다. 조사 로그와 시작 파일 해시는 `tmp/orchestration-validation/`에 보관한다.
