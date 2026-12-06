# 실행·라우팅·재개 사용법

기존 Codex 설치와 ChatGPT 로그인을 사용한다. 새 API 키나 전역 설정 설치는 필요하지 않다. 모델을 호출하지 않는 첫 점검:

```bash
python3 scripts/orchestration/portfolio.py doctor
python3 scripts/orchestration/portfolio.py route '[설계] 상품 검색 구조 분석'
python3 scripts/orchestration/validate_live.py
```

일상적인 네이티브 위임은 기존처럼 프로젝트에서 Codex를 시작한다.

```bash
codex --cd /home/sw/DevSpace/portfolio
```

| 입력 | 네이티브 호출 | 책임 |
| --- | --- | --- |
| `[설계] ...` | plan | Architect |
| `[점검] ...` | check | 빠른 Inspector, 3줄 요약 |
| `[분석] ...` | inspector | 상세 코드·시스템 분석 |
| `[코딩] ...`, `[구현] ...`, `[개발] ...` | code | Developer |
| `[검수] ...`, `[검증] ...` | review | 독립 Reviewer |
| `[게시] ...` | publisher | 문서 초안/승인된 콘텐츠 |
| `[자동] ...` | 메인 PM | 필요한 workflow 선택 |
| `[상태] ...`, `[재개] ...` | 메인 PM | Git·작업 기록 조회/재개 |

접두어는 첫 글자부터 정확히 검사한다. 앞에 공백이 있으면 일반 요청이다. 접두어가 없는 요청은 PM이 필요한 역할부터 선택한다. `route`는 분류 결과만 반환하며 그 자체가 모델·서브에이전트를 호출하지 않는다. 채팅에서 실제 호출하는 것은 AGENTS 지침을 따르는 메인 에이전트다. IDE별 모든 접두어의 종단간 자동 동작은 [검증 표](VALIDATION.md)를 확인한다.

## 명시적 상태·실행 예시

2차 결과와 현행 권한은 [PHASE2](PHASE2.md)를 따른다. 난이도와 단계는 모델 호출 없이 확인한다.

```bash
python3 scripts/orchestration/portfolio.py plan '[분석] 지정 코드 구조만 분석' --difficulty MEDIUM
python3 scripts/orchestration/portfolio.py plan '[설계] Redis 정합성 설계' --difficulty HIGH
python3 scripts/orchestration/portfolio.py plan '트러블슈팅 게시 초안' --type troubleshooting-post \
  --evidence '<실제 해결 근거 파일>' --evidence-complete
```

근거 충분성은 PM이 실제로 판단한다. `task init`에도 `--difficulty AUTO|LOW|MEDIUM|HIGH|CRITICAL`, `--evidence`, `--evidence-complete`를 사용할 수 있다. `--workflow` 생략 시 `plan`과 같은 분류를 사용한다. HIGH/CRITICAL은 로컬 실행 전 APPROVAL_WAIT다. 이미 사용자에게 허용된 범위를 PM이 확인하고 `task approve <id> --summary '<실제 승인 범위/근거>'`로 기록한다. 승인 문구 자체가 권한을 부여하지 않는다. 네이티브 TOML의 고정 기본과 Wrapper의 동적 프로필은 별개다.

다음 예시는 기존 안전한 자료를 읽는 작업이다. 실제 작업에 맞는 파일·인수 기준으로 바꾼다.

```bash
python3 scripts/orchestration/portfolio.py task init local-check --workflow inspect \
  --request '지정 문서의 현재 상태와 미확인 항목을 분석한다' \
  --files docs/ai/CURRENT_STATE.md
python3 scripts/orchestration/portfolio.py run local-check
python3 scripts/orchestration/portfolio.py run local-check --execute
python3 scripts/orchestration/portfolio.py task status local-check
```

`run`은 기본 dry-run이다. `--execute`는 실제 모델 작업으로 계정 사용량을 소비한다. 로컬 wrapper는 부모와 분리된 ephemeral CLI 세션이며, 실행기 상태에 세션 ID와 실제 CLI 헤더의 model/provider/effort를 저장한다. 현재 채팅의 모델은 바꾸지 않는다.

PM이 실제 결과와 테스트를 확인한 뒤 다음처럼 기록한다. `<실제...>` 자리에 꾸며낸 값을 넣지 않는다.

```bash
python3 scripts/orchestration/portfolio.py task result local-check --status PASS \
  --evidence '<실제 실행/검증 근거의 저장소 상대 경로>' \
  --summary '<PM이 확인한 관측과 한계>' \
  --command '<실제로 실행한 검증 명령>' --exit-code 0
python3 scripts/orchestration/portfolio.py task next local-check
```

CLI가 종료 0이어도 도구가 실패하거나 결과가 기준을 충족하지 않으면 PASS가 아니다. 실제 성공 실행이 없는 PENDING에서 수동 command/exit/session만 넣어 PASS할 수 없다. PM의 검증 명령 입력 자체는 실제 테스트 실행의 자동 증명이 아니다.

```bash
python3 scripts/orchestration/portfolio.py task status
python3 scripts/orchestration/portfolio.py task resume local-check
```

`resume`은 모델·운영 작업을 자동 재실행하지 않는다. 중단 실행의 프로세스 식별자·그룹·namespace를 조회하며 살아 있거나 종료를 확인할 수 없으면 BLOCKED를 유지한다. 종료 확인 후 NOT_TESTED가 되고 별도의 `resume` 요청이 재시작 의사를 기록한다. 외부 작업은 성공 상태를 먼저 조회한다. 프로세스 정보 없는 레거시 중단 작업은 외부 종료 근거를 확보하고 새 ID를 사용한다. 완료 증거·입력·HEAD가 달라진 경우 종전 PASS를 새 버전에 적용하지 않는다. 새 CLI 작업은 필요한 요약·파일·근거만 전달받는다. 기존 대화의 `codex resume` 기능과는 별개다.

## 사용량·권한·비교 조회

```bash
python3 scripts/orchestration/portfolio.py usage --task local-check
python3 scripts/orchestration/portfolio.py stats --agent reviewer --since 2026-12-01 --until 2027-01-01
python3 scripts/orchestration/portfolio.py usage --model gpt-6-luna
python3 scripts/orchestration/validate_permissions.py
python3 scripts/orchestration/compare.py
```

마지막 두 명령은 기본 미리보기다. `validate_permissions.py --execute`는 모델 없이 실제 sandbox fixture를 시험한다. `compare.py --execute`는 기존 ChatGPT 인증으로 최대 3조건 실측을 시도하므로 계정 사용량을 소비하며 첫 장애 시 멈춘다. `usage`의 실제 model이 미관측이면 null이고 요청값과 구분한다. `--since` 포함, `--until` 미포함, 날짜는 UTC다. 실제 비용·한도 소비량·절감률을 추정하지 않는다.

## 모델 오류와 재작업

`run <id> --execute --fallback`은 명시적으로 fallback을 허용한다. 인증/권한·알 수 없는 오류·일반 설정 오류에서는 전환하지 않는다. 일시 오류 또는 미지원 모델로 분류됐고 안전 조건이 유지될 때만 한 번 전환한다. Developer가 이미 파일을 바꿨으면 자동 전환하지 않는다. 모델이 답변에서 FAIL을 보고했다는 이유로 fallback하지 않는다.

품질 검수 FAIL은 `task rework <id>`로 개발 단계에 돌리고 별도 Reviewer로 재검수한다. 최대 2회 뒤에도 FAIL이면 BLOCKED다. 사용자 승인이나 추가 지시 없이 자동 루프를 이어가지 않는다. 직접 `review` workflow는 앞선 Developer가 없으므로 이전 개발로 재작업할 수 없다.

## 복구

전역 설정·기존 `scripts/codex/run.sh`·OmniRoute Combo·App Studio는 바꾸지 않았으므로 해당 설정의 복원 작업은 필요하지 않다. 이번 추가를 되돌리려면 사용자 변경을 먼저 대조한 뒤 다음 부분만 선택적으로 되돌린다.

- `.codex/config.toml`의 이번 `[agents]` 동시성 블록. 변경 전 원문은 `tmp/orchestration-validation/project-config-before.toml`이다. 다른 새 설정이 있으면 원본 전체를 덮어쓰지 않는다.
- 이번에 추가한 다섯 역할과 plan/code/review/check 호환 TOML. 기존 reviewer 세 파일은 유지한다.
- AGENTS의 새 오케스트레이션 블록, 신규 scripts/prompts/docs 경로. 기존 사용자 접두어를 지우지 않는다.

복구·미추적 정리 명령은 자동 실행하지 않는다. `git reset --hard`, 강제 push, 자동 merge는 사용하지 않는다.
