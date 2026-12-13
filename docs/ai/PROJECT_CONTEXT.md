# 프로젝트 컨텍스트

저장소는 포트폴리오·이력, 커뮤니티, 상품과 장바구니, 데모 주문·테스트 결제, 관리자 CMS·구매 분석·AI Chat을 제공한다. 새 세션은 루트 [AGENTS.md](../../AGENTS.md)의 작업별 표에서 시작하고 프런트 작업은 [frontend/AGENTS.md](../../frontend/AGENTS.md)도 적용한다. 아래 문서는 필요한 절만 참조한다. 후속 점검 기준은 2026-12-02의 `main`, HEAD `b5c626e`이며 TECH 조사 검색 수정과 이번 문서 갱신은 그 위 미커밋 작업 트리다.

| 필요한 정보 | 문서 |
| --- | --- |
| 구현과 검증의 현재 경계, 미확인 정보 | [CURRENT_STATE](CURRENT_STATE.md) |
| 실행 경로와 데이터 경계 | [ARCHITECTURE](ARCHITECTURE.md) |
| 커밋 순서와 기능 변화 | [DEVELOPMENT_HISTORY](DEVELOPMENT_HISTORY.md) |
| 근거가 남은 기술 선택 | [DECISIONS](DECISIONS.md) |
| 장애 원인, 수정과 회귀 검증 | [TROUBLESHOOTING](TROUBLESHOOTING.md) |
| 배포 준비와 복구, 운영 확인 범위 | [DEPLOYMENT](DEPLOYMENT.md) |
| 명령, 최신 점검 결과와 과거 실행 기록 | [VERIFICATION](VERIFICATION.md) |
| 남은 확인과 개선 후보 | [ROADMAP](ROADMAP.md) |
| Autonomous AX Platform | [설계](autonomous-ax/DESIGN.md), [M1 구현](autonomous-ax/M1_IMPLEMENTATION.md), [M2 로컬](autonomous-ax/M2_IMPLEMENTATION.md), [M2 실제 평가](autonomous-ax/M2_LIVE_IMPLEMENTATION.md), [실평가 검수](autonomous-ax/M2_LIVE_REVIEW.md), [호환성 후속](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md), [예산연속·실제스모크](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md), [metadata복구·최종BLOCKED](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md), [복구검수](autonomous-ax/M2_METADATA_RECOVERY_REVIEW.md), [클래스패스후속PASS](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md), [입력검수](autonomous-ax/M2_CLASSPATH_INPUT_REVIEW.md) — 로컬 수정과 실제 연동FAIL/BLOCKED 구분·운영미적용 |
| 개발·운영 Codex 역할·모델·작업 상태 | [오케스트레이션](orchestration/ARCHITECTURE.md), [사용법](orchestration/ROUTING.md), [최초 검증](orchestration/VALIDATION.md), [2차 실사용 검증](orchestration/PHASE2.md) |

서비스 설명과 로컬 실행은 [README](../../README.md), API는 [백엔드 API 문서](../../backend/README_API.md)에서 시작한다. 구현 판단은 현재 소스와 마이그레이션을 우선한다. [구현·설명 대조](../implementation-scope.md)와 [콘텐츠 후속 설계](../follow-up-content-workflow.md)는 작성 시점의 기록이다. 특히 결제 JVM 잠금은 DB 클레임으로 바뀌었고 V10에서 프로젝트 설명 이력·복원이 추가됐다. 상세 운영 기록과 측정 원본은 관련 문서에서 연결한다.

## Codex 설정 점검

| 설정 | 확인 및 조치 |
| --- | --- |
| AGENTS.md | 루트 공통 정책과 프런트 하위 지침을 확인했다. 작업별 문서 경로와 갱신 시점을 루트에 추가했다. |
| [.codex/config.toml](../../.codex/config.toml) | 프로젝트 기본값은 medium, workspace-write, on-request, 사용자 승인, 샌드박스 네트워크 비활성이다. 관리형 실행 환경의 실제 허용 범위는 세션 정책을 따르며 저장소 신뢰 상태에 따라 프로젝트 설정 로딩이 달라질 수 있다. |
| [Rules](../../.codex/rules/safety.rules) | 대표적인 강제 push 옵션 순서와 Docker 볼륨 삭제는 차단하고, git clean과 대표 배포 스크립트 실행은 승인 대상으로 둔다. 적용 범위는 아래 명령 승인 절을 참고한다. |
| [Hooks](../../.codex/hooks.json) | SessionStart의 startup·resume에서 `git status --short --branch`를 호출한다. 로컬 CLI에서 활성·신뢰 상태와 startup 실행을 확인했다. 문서 선택은 AGENTS.md가 담당한다. |
| [Skills](../../.agents/skills) | deploy, develop, document, inspect, review, troubleshoot, verify 7개가 현재 세션 목록과 로컬 CLI에 있다. 기능·오류·검증·배포 문서 갱신을 해당 흐름에 연결했다. |
| [Subagents](../../.codex/agents) | backend_reviewer, frontend_reviewer, security_reviewer 설정을 둔다. 로컬 일반 읽기 전용 세션에서 frontend_reviewer를 실제 호출했다. 적용 범위는 VERIFICATION을 참고한다. |

공식 동작 기준은 [AGENTS.md](https://learn.chatgpt.com/docs/agent-configuration/agents-md), [Skills](https://learn.chatgpt.com/docs/build-skills), [Subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents), [Hooks](https://learn.chatgpt.com/docs/hooks), [Rules](https://learn.chatgpt.com/docs/agent-configuration/rules), [설정 참조](https://learn.chatgpt.com/docs/config-file/config-reference)에 있다.

## Codex 모델과 추론 수준

| 수준 | 기본 업무 | 업무별 CLI 모델 |
| --- | --- | --- |
| Low (`low`) | Git 상태, 단순 점검, 파일·설정 확인, 기존 테스트 실행·결과 정리, 단순 UI 수정, 기술 문서 갱신, 배포 준비 상태 확인 | GPT-6 Luna |
| Medium (`medium`) | 진행률 분석, 일반 API·CRUD, 기존 기능 개선, 단순 오류 수정, 소규모 리팩토링, 테스트 작성, 일반 코드 리뷰 | GPT-6.2 Sol |
| High (`high`) | 신규 기능 설계, 복잡한 리팩토링, 근본 원인 분석, 스키마·트랜잭션, 동시성·정합성, 인증·인가, Redis 캐시 일관성, RAG·Tool Calling 설계, 운영 배포·롤백 판단 | GPT-6.2 Astra |
| Extra High (`xhigh`) | 시스템 재설계, 복수 서비스 장애, High에서 원인이나 해결안을 도출하기 어려운 문제 | GPT-6.2 Astra, 필요할 때 명시 선택 |

일반 `codex`의 저장소 기본 추론은 Medium이다. 자연어 요청에 맞춰 스킬과 문서를 선택하며, 세션 모델과 추론은 명시적 옵션 또는 사용자 선택으로 설정한다. 업무별 실행은 [scripts/codex/run.sh](../../scripts/codex/run.sh)에 업무 또는 수준을 넘긴다. 스크립트는 저장소 루트에서 `--model`과 `--config`의 `model_reasoning_effort`를 적용한다. `--show`를 붙이면 실행 전에 선택을 확인할 수 있다.

```bash
scripts/codex/run.sh --show root-cause
scripts/codex/run.sh inspect "현재 브랜치와 작업 트리를 확인해 줘"
scripts/codex/run.sh develop
scripts/codex/run.sh design
scripts/codex/run.sh deploy-preflight
```

| 적용 경로 | 동작 |
| --- | --- |
| AGENTS.md와 SKILL.md | 작업 난이도와 확인 범위를 판단하는 지침이다. 주 에이전트의 런타임 설정은 실행 옵션이나 사용자 모델 선택에서 정한다. |
| 실행 스크립트 | 첫 인수로 지정한 업무에 따라 시작 옵션을 선택한다. 같은 업무의 난이도가 달라지면 수준을 직접 지정한다. 예를 들어 진행률 분석은 `medium`, 근본 원인 분석은 `root-cause`를 선택한다. |
| CLI 프로필 | CLI 0.173.0의 `--profile`은 사용자 Codex 홈의 `<name>.config.toml`을 로드한다. 저장소 실행 구성은 스크립트에 둔다. |
| 하위 에이전트 | 독립 검토가 필요할 때 관련 역할을 선택한다. 백엔드·프런트 리뷰어는 Sol/Medium, 보안 리뷰어는 Astra/High를 각 TOML에서 적용한다. 권한과 샌드박스는 부모 세션을 따른다. |

반복 오류, 초기 분석에서 근본 원인을 찾지 못한 경우, 여러 계층 변경, 데이터 손실·보안 위험, 복합 검증 실패가 발생하면 상향 근거를 사용자에게 알린다. 대화형 CLI에서는 다음 요청 전에 `/model --reasoning=high`로 추론 수준을 변경하거나 `/model gpt-6.2-astra --reasoning=xhigh`로 모델과 수준을 선택하고 `/status`로 확인할 수 있다. 데스크톱에서는 모델 선택기를 사용한다. 변경 조작이 없는 실행 환경에서는 상향 근거를 기록하고 해당 수준으로 세션을 시작한다.

로컬 CLI 0.173.0에서 로그인 계정이 Plus이며 Luna·Sol·Astra와 지정 수준이 모델 목록에 표시됨을 확인했다. 모델 변경 후에는 계정·워크스페이스의 선택기를 다시 확인한다. 사용량은 모델, 추론, 컨텍스트와 도구 호출에 따라 달라진다. 단순 업무는 단일 에이전트로 처리하고 Git diff·관련 자료·기존 검증을 우선 사용한다. 독립 리뷰는 관련 계층과 질문을 좁혀 위임한다. 실제 절감량은 작업별로 측정하기 전까지 기재하지 않는다. [모델 선택](https://learn.chatgpt.com/docs/model-selection), [플랜별 사용량](https://learn.chatgpt.com/docs/pricing), [CLI 모델 명령](https://learn.chatgpt.com/docs/developer-commands)

## 명령 승인과 리뷰 권한

- Codex Rules는 샌드박스 밖 실행 판단에 쓰이며 명령 토큰의 고정 접두사를 비교한다. 대표 형태에서 강제 push와 볼륨 삭제는 `forbidden`, 일반 push·git clean·배포 실행은 `prompt`를 반환한다. 충돌하면 더 엄격한 판정을 사용한다.
- 옵션 결합, `--force-with-lease=<ref>`, 임의 원격 이름이나 배포 스크립트 파일 경로, Git·Compose 전역 옵션, 별칭 및 래퍼 내부 실행은 별도 형태다. 직접 `git push`로 시작하는 미등록 형태에는 일반 push 승인 규칙이 적용된다. 자동 판정 밖에서도 AGENTS.md의 강제 push·볼륨 삭제 금지와 운영 변경 승인이 적용된다. GitHub UI, API, Actions의 권한은 해당 서비스 정책을 따른다. [Codex Rules](https://learn.chatgpt.com/docs/agent-configuration/rules)
- 전문 리뷰어는 코드 변경 없이 리뷰하도록 지시한다. 역할 TOML의 지시는 파일 시스템 권한을 바꾸지 않는다. 공식 문서의 사용자 정의 역할은 부모 세션의 승인·샌드박스를 상속한다. 강제 읽기 전용이 필요하면 부모를 `codex --sandbox read-only`로 시작하고 해당 리뷰를 요청한다. [Subagent 샌드박스](https://learn.chatgpt.com/docs/agent-configuration/subagents#approvals-and-sandbox-controls)

## 인수인계 기록 방식

기능 변경은 실제 실행 경로와 변경 근거를, 장애 수정은 확인된 원인·수정·회귀 결과를 남긴다. 기술 결정은 변경 이유와 적용 범위를 원본에 한 번 기록한다. 검증은 환경·커밋·명령과 PASS, FAIL, NOT RUN을 기재한다. 배포는 대상 SHA, 헬스체크, 롤백 여부를 기록한다. 미커밋 변경과 과거 커밋, 구현 확인과 실행 검증, 운영 현황과 격리 환경 결과를 각각 구분한다.

관리자 세션이 필요한 검증에는 로컬 `.env`의 `ADMIN_USER_ID`와 `ADMIN_USER_PASSWORD`를 사용한다. 자격 증명과 세션 토큰은 출력하거나 파일로 남기지 않고, 검증 후 로그아웃한다.

운영 서버 내부 검증의 EC2 주소는 로컬 `.env`의 `AWS_EC2_PUBLIC_IP`를 사용한다. SSH 사용자는 `ubuntu`, 로컬 키 경로는 `/home/sw/pemKey/portfolio-EC2.pem`을 사용한다. 기존 호스트 키를 검증한 뒤 실행 이미지, Nginx 활성 슬롯, Redis 영속화 설정과 Flyway 이력을 읽기 전용으로 확인한다.

## 산출물·검증 자료 생성 규칙

불필요한 결과 보고서·비교 자료·로그 파일은 생성하지 않는다. 자료 생성은 성능 측정·아키텍처 개선의 전후 비교 수치 기록 또는 실제 코드 오류의 원인·해결 과정·개선 사항 문서화에 필요한 경우에만 허용한다. 단순 CSS·스타일 수정, UI 레이아웃 미세 조정, 오타 수정, 포트폴리오·이력서 텍스트 및 게시글 데이터 업로드에는 검증·비교 파일을 생성하지 않는다. 필요한 검증은 실행하되 결과는 대화로 보고한다.

허용된 자료는 기존 지정 경로인 Git 제외 `tmp/work-comparisons/`에 필요한 최소한만 보관한다. 새 자료 폴더는 `YYYY-MM-DD-<topic>-<content>` 형식으로 이름을 짓는다. 날짜 뒤에는 영어 소문자와 하이픈을 사용하고, 폴더 이름만으로 대상 기능과 수록 자료의 성격을 알 수 있게 쓴다. 예를 들어 벡터·키워드 결합 검색 설계는 `2026-12-02-hybrid-vector-search-design`으로 표기한다. 파일 이름에도 수록 내용을 명확히 표시한다. 비밀값과 운영 데이터 원문은 보관하지 않는다.
