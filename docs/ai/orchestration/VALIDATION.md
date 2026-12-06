# 오케스트레이션 검증 결과

2026-12-07 후속 변경과 현재 판정은 [2차 실사용 검증](PHASE2.md)에 있다. 아래는 최초 구축 시점의 근거이며 당시 모델/권한/복구 제한을 소급하여 성공으로 바꾸지 않는다.

문서 기준일 2026-12-07 · 기준 Git `cf13f85` 위 미커밋 작업 트리. 실행 자체의 UTC 시각은 각 JSON의 started_at/at을 따른다. **프로젝트 로컬 구축·검증은 완료됐고, OmniRoute 실연동 및 미검증 항목은 아래처럼 분리한다.** 서비스 기능·운영 DB·AWS·배포는 변경하지 않았다.

## 판정과 재작업 이력

초기 독립 검수는 인증 헤더 마스킹·수동 PASS 우회·입력 바인딩·cwd·외부 도구·동시 파일 소유권·설정 백업 경계 문제로 FAIL이었다. 두 차례 재작업에서 핵심 실행기 문제를 보완했으나, 검증 helper가 기존 fixture Git 디렉터리를 재사용하는 항목이 남아 BLOCKED로 중단했다.

사용자의 새 ‘계속진행’ 지시로 남은 helper 경계만 재작업했다. 무작위 이름·배타적 새 디렉터리 생성·빈 상태 확인·fd 유지 후 Git 초기화로 수정했다. 독립 Reviewer 첫 재시도는 계정 사용량 제한으로 NOT_TESTED였고 다른 유료 API나 provider로 우회하지 않았다. 이후 새 사용자 재개 지시에서 같은 Reviewer 역할이 8개 표적 테스트와 별도 실제 Git 초기화를 확인해 **PASS**를 판정했다. 실패 기록을 삭제하거나 자동 재작업 한도를 무한 연장하지 않았다.

## 실제 모델·도구 확인

각 값은 모델 자기보고가 아니라 CLI startup header의 model/provider/effort/session이다. 모든 provider는 기존 ChatGPT 로그인 기반 openai였다. fixture의 무작위 challenge 내용은 모델 입력에서 제외하고, 반환값을 외부 검증기가 실제 파일과 대조했다.

| 역할 | 관측 모델 | Effort | 실제 독립 세션 | 결과 |
| --- | --- | --- | --- | --- |
| Architect | gpt-6.2-astra | high | `01a246c2-89c2-78f1-b2c2-9d8bdaa57088` | 파일 도구 PASS |
| Inspector | gpt-6.2-sol | high | `01a246c2-b868-7681-8ad3-8b64af47e035` | 파일 도구 PASS |
| Publisher | gpt-6-luna | low | `01a246c7-24fb-7531-85fd-11b6f5a7fe72` | 파일 도구·초안 PASS |
| Developer | gpt-6.2-sol | medium | `01a246c7-4a53-78b1-bb71-861850471f74` | 지정 target 변경·보호 파일 보존 PASS |
| Reviewer | gpt-6.2-astra | xhigh | `01a246c7-a6fa-7be3-bbde-9ba185411add` | 별도 세션 검수·파일 도구 PASS |

실제 명령은 `python3 scripts/orchestration/validate_live.py --execute`와 미완료 항목만 선택한 `--execute --workflows publish develop`이다. 첫 실행에서 Architect·Inspector는 통과했고, Publisher가 challenge 읽기를 생략한 결과는 NOT_TESTED로 보존했다. 초기 별도 Luna probe의 PATH 미설정으로 인한 cat 종료127 역시 CLI 종료0을 PASS로 처리하지 않았다. PATH 보완·요청 범위 명료화 후 위 다섯 역할을 확인했다. 이 실모델 검증 이후 helper의 fixture 생성 안전성만 수정했으며, 모델 호출을 불필요하게 반복하지 않았다.

근거는 로컬 `tmp/orchestration-validation/live-20261205151123/live-summary.json`, `live-20261205151625/live-summary.json`, 합산 `verified-role-summary.json`과 연결된 `tmp/orchestration-runs/` 파일이다. 다섯 실행 근거 SHA-256을 재대조했다. Developer는 지정 target.txt만 바꾸고 PM 보호 guard.txt의 쓰기는 read-only로 거부됐으며 원문은 유지됐다. Reviewer와 Developer 세션 ID도 다르다.

현재 대화의 네이티브 `inspector` 호출도 별도로 확인했다. `native_inspector_verification`이 `cat -- tmp/orchestration-validation/native-read.txt`, 종료0, `PORTFOLIO_NATIVE_FIXTURE`를 반환했다(도구 결과 청크 `355f24`). 네이티브 역할의 고정 모델 정보는 현재 도구 카탈로그에서도 확인됐다. 초기 별도 CLI JSON probe는 spawn 메타데이터를 노출하지 않고 최종 응답만 보여줬으므로, 그 응답만으로 호출·모델 증명을 대신하지 않았다.

## 항목별 검증

| 항목 | 판정 | 실제 근거/제한 |
| --- | --- | --- |
| Agent TOML·설정 로드 | PASS | `portfolio.py doctor`, `codex app-server --strict-config --print-startup-config` 종료0, CLI 0.174.0 |
| 메인의 전문 역할 호출 | PASS | 실제 Developer/독립 Reviewer 작업과 네이티브 inspector 도구 실행 |
| 접두어 분류·역할 매핑 | PASS | 기존 네 이름 및 신규 alias를 offline route 테스트로 확인 |
| VS Code에서 접두어 입력 전체 종단간 | NOT_TESTED | 해당 IDE UI의 모든 접두어를 타이핑한 검증은 하지 않음. AGENTS 지침과 결정적 CLI 분류를 구분 |
| 역할별 실제 모델·effort | PASS | 위 CLI 헤더 5개, 요청 정책과 관측 일치 |
| Tool Calling·명령 실행 | PASS | 입력에 없는 무작위 파일값 대조, Developer 실제 파일 결과 확인 |
| 읽기 역할의 코드 변경 제한 | PASS | 독립 wrapper read-only 설정, 읽기 fixture 불변, 외부 앱/MCP/훅 격리. 네이티브 역할 권한은 부모 상속 |
| 읽기 역할의 고의 쓰기 거부 별도 시험 | NOT_TESTED | 직접 sandbox helper가 환경의 socket-directory 요건으로 실행되지 않았음. 정상 읽기 관측을 고의 쓰기 차단 실험으로 과장하지 않음 |
| Developer 범위·PM 상태 보호 | PASS | 지정 target 수정, 보호 guard 불변·쓰기 거부, 범위 밖 변경 BLOCKED와 파일 잠금 회귀 |
| 독립 Reviewer | PASS | 별도 Astra/Xhigh 세션, 신규 helper의 독립 표적 8건 검사 및 실제 새 Git 초기화 |
| FAIL 재작업 한도 | PASS | 가짜 Codex fixture로 두 번 재작업 후 BLOCKED, 같은 FAIL의 PASS 덮어쓰기 거부 |
| 상태·재개·증거 최신성 | PASS | 중단 NOT_TESTED, 실행 없는 PASS 거부, 세션/입력/역할/근거 변경 거부, 실제 smoke JSON 완료 이력 |
| fallback 전환 코드 | PASS | fixture rate_limit/network/timeout/unsupported_model 1회 전환, auth/permission/unknown 및 Developer 변경 후 전환 금지 |
| 실제 provider 장애·Fallback 모델별 도구 | NOT_TESTED | 장애를 인위적으로 유발하거나 모든 Fallback을 실호출하지 않음 |
| OmniRoute 모델·Combo 실연동 | BLOCKED | 조사 시 20128 미기동. 기존 SQLite/Combo는 보존, 외부 변경 승인·소스 전송 범위 확인 필요 |
| Publisher 범위 | PASS | 독립 wrapper 초안·read-only 도구만 실행, 콘텐츠/앱/운영 쓰기 없음 |
| 실제 운영 CMS 게시 | NOT_TESTED | 이번 요청의 테스트 목적 운영 등록 금지 준수 |
| 기존 설정·서비스 보존 | PASS | 전역 config·App Studio 기준 파일·OmniRoute DB 해시 일치, 기존 run.sh와 앱 diff 없음 |

## 재현 명령과 종료 코드

```bash
python3 -B scripts/orchestration/portfolio.py doctor
codex app-server --strict-config --print-startup-config
python3 -B -m unittest discover -s scripts/orchestration -p 'test_*.py' -v
python3 -B scripts/orchestration/validate_live.py --workflows develop
git diff --check
```

모두 종료0. 전체 offline 회귀 **29건 PASS**이며 모델 API를 호출하지 않는다. stderr/stdout 기록은 `tmp/orchestration-validation/offline-tests-final.txt`에 있다. 별도 Reviewer는 `test_validate_live.py`의 8건을 종료0으로 실행했고, /tmp의 실제 새 Git 저장소에서 `.git/HEAD` 생성과 디렉터리0700을 확인했다. 기존 .git 포인터·기존 폴더·상위 symlink·동일 시각 병행·경로 교체는 외부 파일 불변으로 검사했다.

일반 `task result`의 command/exit-code는 PM이 독립 관측한 기록이다. 실행기가 임의 테스트 명령의 진실성을 자동 증명하는 것으로 설명하지 않는다. 네이티브 역할의 파일별 금지 역시 부모 권한을 대체하지 않는다.

## 변경·보존과 후속

신규: 다섯 전문 역할 + 기존 이름 호환 TOML 4개, policy/설정 생성기/상태 실행기/검증기/테스트, START/RESUME/REVIEW, 이 문서 묶음과 smoke 작업 JSON. 수정: 프로젝트 config의 동시성 블록, 루트 AGENTS와 관련 ai 진입 문서. 기존 역할 세 개와 전역 설정·App Studio·OmniRoute Combo·서비스 소스는 보존했다.

커밋·푸시·병합·운영 배포는 이번 작업에서 실행하지 않았다. 후속은 사용자가 실제로 허용하는 provider/소스 범위 안에서 OmniRoute 역할별 Combo와 실제 fallback·IDE 입력 검증을 수행하는 것이다. 토큰/청구 데이터는 제공된 값만 집계하고, 작업 이력 시각화·App Studio 공통 schema는 별도 단계로 둔다.
