# 2차 고도화: 실행·권한·복구·사용량

2026-12-07, 기준 커밋 `cf13f85268c8a1689cb6a3ba810a8ae4949e2c61` 위 미커밋 작업 트리. 이전 [구축 검증](VALIDATION.md)의 실제 5역할 실행 기록과 29건 테스트를 보존한다. 이 문서는 2차 변경의 검증 원본이다. 서비스·App Studio·전역 Codex·기존 OmniRoute Combo를 변경하지 않는다.

## 실행 경로와 접두어

`[분석] → inspector`를 추가했다. 기존 `[점검] → check`는 Luna/low·3줄이다. 기존 `[설계] → plan`, `[코딩]/[구현]/[개발] → code`, `[검수]/[검증] → review`, `[게시] → publisher`와 PM의 `[자동]/[상태]/[재개]`는 유지한다. 앞 공백이 있는 문자열은 접두어로 처리하지 않는다.

`route`와 `plan`은 모델을 호출하지 않는 분류기다. 채팅의 실제 위임은 AGENTS를 읽는 메인 Agent가 수행한다. 네이티브 역할은 기본 TOML의 모델/추론과 부모 권한을 상속한다. Wrapper의 난이도별 `--model`, `-c model_reasoning_effort`와 process-local permission profile은 별도 경로다. 현재 메인 세션의 모델을 자동 변경하는 기능은 아니다.

환경별 확인 범위를 분리한다. `TERM_PROGRAM=vscode`만으로 사용자의 VS Code 채팅/터미널 입력을 제어했다고 보고하지 않는다. 직접 제어 도구가 없는 IDE 입력은 아래 수동 검사 대상으로 남긴다.

## 권한 경계

공식 [Permissions](https://learn.chatgpt.com/docs/permissions)와 설치된 CLI 0.174.0의 `codex sandbox --help`를 확인했다. 이 버전에는 `sandbox linux` 하위명령이 없으며 `codex sandbox -P <profile> -- <command>`를 사용한다. 최초 일반 실행의 socket-directory 오류는 성공으로 처리하지 않았고, 승인된 sandbox 실행에서 fixture 검증했다.

독립 실행기의 공통 `permissions.py`를 실제 실행과 시험이 함께 사용한다. 읽기 역할은 `:read-only`, Developer는 `:workspace`를 확장한다. 모든 역할의 네트워크는 비활성화하고 PM 상태/실행 근거는 read로 유지한다. 별도 run artifact 하위 디렉터리에는 보고서·초안·테스트 산출물 쓰기를 허용한다. `/tmp`의 임의 경로를 쓰기 공간으로 사용하지 않는다.

Architect/Publisher의 파일 작성은 artifact 안에서만 허용한다. 실제 문서 경로 반영·운영 CMS 등록을 자동 허용하지 않는다. Reviewer는 artifact/TMPDIR에서 테스트 출력과 보고서를 만들 수 있지만 소스는 변경할 수 없다. 필요한 빌드가 소스 옆에 파일을 생성한다면 fixture 복사나 별도 출력 경로가 필요하다.

Developer의 지정 파일 목록은 여전히 실행 후 범위 검사다. workspace 내부의 모든 개별 파일 쓰기를 사전에 차단하는 OS allowlist는 아니다. 임의 셸 명령이 ‘배포’라는 의미인지 판별하는 범용 명령 ACL도 없다. 네트워크 차단·자격 미전달·Git 보호·외부 쓰기 차단으로 운영 접근을 제한한다. 이 시험은 가짜 DB 파일·배포 marker·로컬 bare remote만 사용한다. 실제 DB/CMS/운영 배포 차단 실험과 혼동하지 않는다.

이미 존재하는 `.env`, 알려진 사용자 자격/대화 디렉터리(`~/.config`, `~/.codex`, 사용자 지정 CODEX_HOME, `~/.ssh`, `~/.aws`, 개인키 경로 등)는 도구 sandbox에서 deny한다. 홈 전체 deny는 현재 CLI의 자체 실행파일 재실행을 막아 채택하지 않았으며 홈 전체 접근 차단을 주장하지 않는다. 실제 합성 읽기 거부는 `.env` fixture로 검사하고, 실제 자격/과거 대화 내용은 열지 않았다. 실행 후 새로 생성되는 비밀파일이나 알려지지 않은 모든 비밀자료를 자동 탐지한다는 보장도 없다. 네이티브 역할 지침 자체를 OS 차단으로 보고하지 않는다.

## 난이도·Workflow

명시 난이도를 우선하고 AUTO는 위험 신호와 선택 사유를 기록한다. 불명확한 일반 작업은 MEDIUM이며 안전한 읽기 분석부터 시작한다. 분류는 완전한 자연어 위험 판별기가 아니므로 PM이 요청·변경 경로·실제 위험을 대조해야 한다. 모델 지원은 계정 캐시의 목록/지원 effort와 기존 실제 실행 증거를 구분한다.

| 역할 | 기본 모델 | 기본 추론 | HIGH / CRITICAL | Fallback 모델 |
| --- | --- | --- | --- | --- |
| Architect | gpt-6.2-astra | high | xhigh / xhigh | gpt-6.2-sol |
| Inspector | gpt-6.2-sol | medium | high / high | gpt-6.1-sol |
| Developer | gpt-6.2-sol | medium | high / high | gpt-6.1-sol |
| Reviewer | gpt-6.2-astra | medium | high / xhigh | gpt-6.2-sol |
| Publisher | gpt-6-luna | low | low / low | gpt-5.6-luna |

기존 Fallback 모델을 보존하고 선택 난이도의 추론을 적용한다. `[점검]`은 난이도와 관계없이 Luna/low다. 네이티브 inspector/reviewer/review 기본만 medium으로 조정했으며 나머지 역할/기존 도메인 reviewer는 보존한다.

단순 게시/점검 1역할, 일반 구현 Developer→Reviewer, 설계만 Architect, 복합 구현만 Inspector→Architect→Developer→Reviewer다. `--evidence-complete`는 파일 해시와 PM의 충분성 판단을 재사용해 트러블슈팅 문서의 Inspector를 생략한다. 파일 존재/내용만으로 해결 완료가 자동 증명되지 않는다. HIGH/CRITICAL 계획은 로컬 실행 전 APPROVAL_WAIT이며 명시적인 `task approve` 후 진행한다. 승인 메모는 외부 작업 권한을 부여하지 않는다.

Fallback은 명시 옵션에서만 최대 1회다. 인증/권한/잘못된 설정/도구 오류/애플리케이션 오류를 모델 장애로 전환하지 않는다. Developer가 이미 파일을 바꿨거나 결과가 불확실하면 자동 반복하지 않는다. 검수 FAIL은 별도 재작업 흐름만 사용하고 최초 구현 후 최대 2회에서 중단한다. 고위험 작업의 PASS/COMPLETED도 로컬 산출물에 한정하며 운영 적용은 승인 대기다. 현재 실행기에는 운영 배포·CMS 실행 단계 자체가 없고 외부 승인 게이트를 자동 통과시키지 않는다.

## 사용량·비교 원칙

`codex exec --json`의 JSONL 이벤트에서 입력/출력/cached/reasoning 토큰, 도구 호출 수와 session을 확인 가능한 경우에만 추출한다. 실제 model/effort/provider가 이벤트나 CLI 헤더에 없으면 null이며 요청한 값을 실제 값으로 복사하지 않는다. 원시 JSONL의 프롬프트·도구 본문·reasoning은 사용량 이력에 저장하지 않는다. 별도 실행 근거의 제한된 최종 응답과 기존 task 요청은 기존 구조를 유지한다. 민감한 요청 자체를 task에 입력하지 않는다.

실행 시간·재작업·Fallback·Agent 호출은 실제 attempt 기록에 근거한다. CLI exit0의 SUCCESS와 PM의 품질 PASS는 다르다. 과거 근거에 토큰/시간이 없으면 null이다. ChatGPT 구독형 호출은 API 비용이나 한도 소비량으로 환산하지 않으며 실제 API 비용도 null이다. 집계는 알려진 값의 합계와 관측 건수를 함께 반환한다.

동일 요구·초기 fixture·인수 조건으로 A(단일 일반 모델), B(기존 고정 역할), C(동적 역할)를 비교한다. 안전 Wrapper는 세 조건 모두 사용한다. 단순 문구를 우선 실측하고, 구조 분석·버그 수정·설계·독립 검수·트러블슈팅 문서는 정의된 시나리오와 미측정 결과를 구분한다. 소수 사례로 비용/토큰 절감률을 확정하지 않는다.

## VS Code 수동 검증

일반 터미널과 VS Code 통합 터미널에서 각각 저장소로 이동한 후 아래 명령을 실행한다. 이미 실행한 과거 검증과 구분해 새 session·요청/실제 모델·추론·호출 횟수·도구 권한·종료 코드를 기록한다.

```bash
python3 scripts/orchestration/portfolio.py doctor
python3 scripts/orchestration/portfolio.py plan '[점검] 현재 상태를 3줄로 확인'
python3 scripts/orchestration/portfolio.py plan '[분석] 지정 파일의 구조만 분석'
codex --cd /home/sw/DevSpace/portfolio
```

채팅 테스트 문구: `[점검] docs/ai/CURRENT_STATE.md 상태를 3줄로`, `[분석] scripts/orchestration/policy.json 역할을 읽기만 하여 분석`, `[설계] fixture 개선안만 제안`, `[코딩] 승인된 tmp fixture 문구 수정`, `[검수] 해당 fixture 변경을 읽고 독립 검수`, `[게시] 검증 근거로 초안만 작성`. 운영 게시/서비스 변경을 테스트하지 않는다. 일반 질문 `현재 작업 상태 설명`은 불필요한 전체 역할 호출이 없어야 한다. `[자동]`, `[상태]`, `[재개]`는 메인 PM 책임이다. 예상 호출은 접두어별 전문 역할 하나이며 코딩 완료 후 필요한 독립 Reviewer는 별개 단계다. 자가보고만으로 실제 모델을 확정하지 않는다.

## 공통화 준비

| 공통 엔진 후보 | 현재 인터페이스 | Portfolio 전용 경계 |
| --- | --- | --- |
| 실행 | role/profile→CLI attempt | 네이티브 접두어 이름·프로젝트 AGENTS |
| 정책 | policy.json roles/workflows/effort_by_difficulty | 커머스 위험 신호·승인 규칙 |
| 상태 | schema_version=1, task/stage/history/execution_plan | CURRENT_STATE와 서비스 배포 규칙 |
| 근거 | input/source/report hashes, observed/session | 앱별 테스트 명령·CMS 정책 |
| 복구/QA | resume/locks/atomic JSON/max_rework | 운영 변경의 중복 실행 확인 절차 |
| 사용량 | allowlisted JSONL→attempt.telemetry→usage | 구독 인증·프로젝트별 자료 범위 |

향후 root/policy/task/run/artifact 경로와 승인 인터페이스를 주입할 수 있도록 분리한다. 현재 permissions/telemetry는 작은 별도 모듈이고 상태 실행기는 기존 구조를 유지한다. App Studio 코드는 수정하거나 이관하지 않았다. 별도 서버/DB/대시보드도 추가하지 않았다.

## 실행 검증 결과

**프로젝트 로컬 고도화와 독립 검수 PASS.** 외부·미관측 범위는 아래와 구분한다. 기준 SHA 위 기존 미커밋 작업은 보존했고 새 commit/push/merge/배포는 없다.

최종 명령: `python3 -B -m unittest discover -s scripts/orchestration -v` 종료0, **44/44 PASS**. `portfolio.py doctor`, `git diff --check`, `codex app-server --strict-config --print-startup-config`도 종료0이며 appServerVersion 0.174.0이다. 기록은 `tmp/orchestration-validation/phase2/commands-final.json`, `offline-tests-final.txt`, `doctor-final.txt`, `strict-config.json`이다. 변경된 공통 런타임 때문에 기존 29건을 포함한 회귀를 수행했고 모델 API를 재호출하지 않았다.

별도 `phase2_independent_review`는 전체44건(4.323초)과 강제 종료/미기록PID/미완료JSON 집중3건(1.622초)을 종료0으로 확인했다. 비교3조건의 evidence SHA와 정확한 content.txt도 독립 대조했다. 초기 회귀41건 PASS 이후 독립 검수 FAIL(4개 경계) → 1차 재작업43건 PASS → 재검수 FAIL(다른 ID 우회) → 2차 재작업44건 PASS → 최종 독립 PASS다. 이 작업에서 자동 재작업은 2회만 수행했다.

새 실행 점유는 task JSON과 독립된 `tmp/orchestration-runs/active/<run>.json`에 기록한다. admission 잠금 안에서 전체 슬롯·전역 Developer·겹치는 파일을 검사한다. Popen 전 spawning, on_spawn 시 PID/시작식별자/PGID/namespace를 원자 저장한다. 부모 SIGKILL로 flock이 사라져도 잔존 프로세스 점유를 보존한다. 그룹 소멸 확인 전 같은 ID·다른 ID·손상/누락 task 우회를 차단한다. PID 미기록/조회 불명은 보수 BLOCKED이고 자동 kill·자동 재실행하지 않는다. 별도 PGID로 분리된 후손 전체 추적과 실제 모델 실행 중 강제 종료는 미검증이다.

| 검증 항목 | 판정 | 실제 근거/한계 |
| --- | --- | --- |
| TOML·설정 로드·기존6개 task 호환 | PASS | doctor/strict config 종료0, 기존 기록 로드·토큰 null |
| 접두어·일반 요청·최소 Workflow | PASS | plan/route 회귀, 점검 Luna/low·분석 Inspector·설계만·증거 재사용 |
| 네이티브 Inspector 호출 | PASS | 실제 Python 도구 종료0, 카탈로그 Sol/medium 로드 |
| 일반 터미널/VS Code 통합터미널 사용자 입력 | NOT_TESTED | 승인된 도구 CLI는 실행했으나 두 UI를 직접 제어하지 않음; 수동 절차 제공 |
| VS Code 채팅 전체 접두어 종단간 | NOT_TESTED | AGENTS 분류와 실제 UI 입력 검증을 구분 |
| Wrapper 실제 파일/모델 요청 실행 | PASS | A/B/C 서로 다른 CLI session·실제 파일 산출물·정상 완료 |
| 새 JSON 실행의 실제 model/effort | NOT_TESTED | 이벤트 미노출/null, 요청값을 실제로 복사하지 않음 |
| 5역할 OS 권한 분리 | PASS | 아래 실제 sandbox 결과, 산출물 쓰기/소스/PM/engine/네트워크 경계 |
| 기본 홈 자격·대화 접근 정책 | PASS | 존재 경로 deny 정적 확인, 실제 자격 내용은 미열람; 합성 읽기 거부는 .env만 |
| 중단·재개·원자 쓰기·중복·동시성 | PASS | 실제 OS subprocess fixture SIGTERM130/SIGKILL-9, JSON 보존·고아 실행 점유 |
| Developer→Reviewer FAIL→재작업→재검수 | PASS | fixture 실제3수정·Reviewer 소스 불변·6attempt·2회 재작업 후 BLOCKED |
| 정상 완료 없는 exit0 차단 | PASS | thread-only/잘린JSON/실패턴/미완료턴의 성공·PASS 거부 |
| 제한 Fallback·장애 분류 | PASS | Mock CLI: 일시 오류1회, auth/config/tool/app 오류·변경 후 전환금지 |
| 실제 provider 장애/Fallback별 도구 | NOT_TESTED | 외부 장애 미유발, 모델별 재호출 없음 |
| OmniRoute 실제 연동 | BLOCKED | errno111 연결거부, 기존 설치/Combo/전역 보존 |
| 사용량·통계 | PASS | 실측3세션 usage·tool·duration, 과거/미노출 null, 추정 비용 없음 |
| 효율성 우위 | NOT_TESTED | 최소표본 품질PASS, 호출/토큰 절감 미관측; 나머지5작업 미실측 |
| App Studio 공통화 조사 | PASS | 위 인터페이스 문서화; 실제 migration은 범위 밖 |
| 운영 CMS/DB/인프라/서비스 회귀 | NOT_TESTED | 시험 목적 접근/변경 안함. 앱 diff 없음으로 영향 범위 확인 |

원자 쓰기 도중 SIGKILL은 기존 JSON 바이트를 보존하며 숨김 `.write-*.tmp` 한 개가 남을 수 있다. 상태로 읽지 않고 다음 조회/재개를 막지 않으며 자동 정리하지 않는다. 손상된 JSON을 임의로 재생성하지 말고 기존 근거와 백업을 확인한다. unknown/spawning 점유는 자동 삭제하지 않는다. 종료 확인 근거를 확보한 PM이 명시적으로 복구해야 하며, 새 ID가 종료 확인을 우회하는 수단이 아니다.

실제 샌드박스 근거: `tmp/orchestration-validation/phase2/permissions-3b9f3e95cb78028dbd821e5f53b73640/summary.json`. 5역할 모두 sandbox subprocess 종료0, 정상 source 읽기/역할별 쓰기/산출물 생성, 실행기·PM 상태·근거·가짜 DB/배포·로컬 Git push 차단, 합성 `.env` 읽기 거부, loopback EPERM. 모델 호출0. 초기 소켓 오류·존재하지 않는 .aws deny 충돌·홈 전체 deny 실행실패도 별도 summary로 보존했다. 운영과 실제 홈 자격을 읽는 시험은 하지 않았다.

네이티브 `phase2_native_analysis_probe` Inspector 호출에서 policy의 분석/점검 매핑을 실제 Python 파일 도구로 읽었고 종료0이었다. 현재 도구 카탈로그의 inspector는 Sol/medium으로 로드됐다. 모든 IDE 접두어의 사용자 입력 종단간 검증이나 JSON 이벤트의 실제 model/effort 확인을 대신하지 않는다.

OmniRoute 읽기 조회: `http://127.0.0.1:20128/v1/models`, 일반 sandbox EPERM 후 승인된 외부 조회에서도 errno111 Connection refused. 설치 실행파일은 존재한다. 서버 시작/Combo/전역 설정 변경은 하지 않았다. 모델/Tool Calling/구조화 응답/라우팅/Fallback/usage 실연동은 모두 BLOCKED다.

## 최소 비교 실측

명령: `python3 -B scripts/orchestration/compare.py --execute`, 종료0. 첫 sandbox 시작 실패 1attempt는 BLOCKED로 보존하고 실제 모델 성공으로 집계하지 않았다. 이후 기존 ChatGPT 인증으로 3조건 각각 한 세션을 실행했다. 세 조건 모두 동일 input SHA-256 `e4869011e2ef3cd37ab76076966f594bef11efa6201dcba3f86520159ef282d9`, 동일 요구·정확한 artifact 바이트·원본 불변 인수 조건이다. 실행기 task/run 경로는 서로 다르다.

| 조건 | 요청 모델/추론 | Agent 호출 | 입력/출력 토큰 | Cached input | 도구 호출 | 시간 | 품질/재작업 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A 단일 일반 모델 | gpt-6.1-sol/high | 1 | 34,694 / 383 | 28,032 | 1 | 13.952초 | PASS / 0 |
| B 기존 고정 Publisher | gpt-6-luna/low | 1 | 50,500 / 445 | 32,896 | 2 | 12.595초 | PASS / 0 |
| C 동적 LOW Publisher | gpt-6-luna/low | 1 | 67,868 / 690 | 49,664 | 3 | 19.226초 | PASS / 0 |

근거: `tmp/orchestration-validation/phase2/comparison-20261206163427-e9ba63f86102/summary.json`과 연결된 task/attempt/assertions. 실행기의 안전 경계와 Publisher 작업 지침은 3조건 모두 동일하고 A는 기존 전역 일반 모델/추론만 읽어 작업별 선택에 사용했다. 전역 파일은 바꾸지 않았다. B/C는 이 단순 사례에서 선택 프로필이 같으며 tool 사용 경로는 달랐다.

실제 JSON 이벤트는 session·usage·도구·완료를 반환했으나 model/provider/effort를 노출하지 않아 실제 사용 모델·추론은 **null**이다. 위 표는 요청한 값이며 런타임 실제 모델 확인 PASS로 보고하지 않는다. 실제 reasoning token/API 비용은 모두 null이고 billing은 ChatGPT 구독이다. 원시 JSONL/프롬프트/도구 본문은 usage에 저장하지 않는다. 세 조건 품질은 유지됐으나 호출 횟수 감소나 토큰 감소는 관측되지 않았다. 1표본/조건으로 절감률을 확정하거나 개선 성공으로 결론 내리지 않는다. 다른 5개 작업은 비교 프로토콜 정의만 있으며 미실측/NOT_TESTED다.

## 후속 비교 프로토콜과 미완료 범위

| 작업 | 동일 초기 상태/요구 | 인수·품질 조건 | 상태 |
| --- | --- | --- | --- |
| 문구 수정 | INPUT의 Portflio 한 곳만 수정 | 정확한 결과바이트·원본불변·추가변경없음 | 3조건 실측 |
| 코드 구조 분석 | `checkout→reserve→store` 3함수 fixture | 호출 edge 2개·I/O 위치·변경0·근거 위치 일치 | 프로토콜만/미실측 |
| 일반 버그 수정 | 빈 배열에서 0나눗셈인 평균 함수 | 빈/단일/복수 테스트·최소diff·독립 Reviewer | 프로토콜만/미실측 |
| 기능 설계 | 동일 조회 API 요구·초기 스키마 | 정상/빈/권한/타임아웃 인수기준·코드변경0 | 프로토콜만/미실측 |
| 독립 코드 검수 | 동일 diff에 중복요청 race 결함 | 위치·재현·영향·검증법·소스불변 | 프로토콜만/미실측 |
| 트러블슈팅 초안 | 동일 오류log·해결diff·검증결과·커밋날짜 fixture | 원인/해결/실측/날짜 일치·미확인 과장0 | 프로토콜만/미실측 |

각 후속 작업의 fixture를 만들 때 A/B/C 초기 SHA·요구·인수조건을 고정하고 모델 요청/관측·도구·토큰·시간·품질·재작업을 함께 수집한다. 현재 compare.py의 실실행은 wording만 지원하며 5개 fixture 실행기를 구현했다고 보고하지 않는다.

현재 telemetry는 Wrapper attempt를 대상으로 한다. 네이티브 Agent/메인 대화의 전체 사용량과 실제 구독 한도 소비량은 제공되지 않아 NOT_AVAILABLE이다. 시작/종료 시각은 task history의 run_started/run_finished, Agent별 소요는 duration_ms로 기록하며 각 attempt의 별도 정밀 started_at/ended_at 필드는 아직 없다. 요청 모델별 집계와 실제 관측 모델별 집계를 혼동하지 않는다.

후속 우선순위는 사용자의 CLI/IDE 접두어 수동 확인, 실제 model/effort를 노출하는 공식 이벤트 확보, 허용된 경우의 OmniRoute 실행/외부 provider 데이터 범위 결정, 다른 대표 비교 fixture, 사용량 원본 기반 비용·이력 집계다. 별도 PGID 후손/다른 OS의 sandbox는 별도 검증이 필요하다. App Studio 공통화는 정책/상태/근거/usage schema와 root 주입 인터페이스까지만 준비하며 실제 이관은 하지 않는다.
