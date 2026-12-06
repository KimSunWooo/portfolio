# 프로젝트 로컬 개발·운영 오케스트레이션

기준 `cf13f85` 위 작업 트리. 서비스 내부 AI Assistant/RAG 및 Next.js/Spring Boot 기능은 변경하지 않는다. 초기 조사와 구현 구분은 [Phase 0](PHASE0.md), 최초 판정은 [VALIDATION](VALIDATION.md), 2026-12-07의 변경·현행 권한/복구/사용량은 [PHASE2](PHASE2.md)를 따른다.

## 두 실행 경로

1. **Codex 네이티브 위임**: 루트 AGENTS → 메인 PM → `.codex/agents/*.toml` 역할 → 결과 회수. 역할별 모델·추론은 실제 custom agent 설정이다. provider·sandbox·승인·MCP는 부모를 상속한다. 역할의 수정 금지 지침을 OS 권한 차단으로 해석하지 않는다.
2. **독립 CLI 실행기**: `portfolio.py` → 작업 JSON/입력·역할 정책 → 별도 `codex exec` 프로세스 → 메타데이터·근거 → PM 검증 → 다음 단계. 실제 모델 선택은 CLI `--model`과 `-c model_reasoning_effort`로 수행한다. `--execute`가 없으면 모델 호출 없이 계획만 출력한다.

기존 `scripts/codex/run.sh`는 부모 세션을 업무별 모델로 시작하는 기존 경로로 유지한다. 새 실행기는 역할 실행·증거·재개·제한된 fallback을 담당한다. 둘을 동일한 자동 라우터로 설명하지 않는다.

```mermaid
flowchart LR
 U[사용자 요청] --> PM[메인 PM]
 PM --> N[네이티브 전문 역할]
 PM --> T[작업 상태 JSON]
 T --> C[독립 CLI 실행기]
 C --> E[실행 근거와 입력 해시]
 E --> V[PM의 실제 검증]
 V --> T
```

## 권한과 소유권

| 역할 | 네이티브 지침상 범위 | 독립 실행기 범위 |
| --- | --- | --- |
| Architect | 소스 분석, 지정 설계 문서, 앱 수정 금지 | 소스 read-only, run artifact 계획 작성 |
| Inspector | 읽기 분석·안전한 조회/로컬 테스트·조사 보고서 | 소스 read-only, run artifact 보고서/출력 |
| Developer | 승인된 설계·담당 파일 구현·테스트 | process-local 쓰기 프로필, 지정 파일 변경 후 검사 |
| Reviewer | 별도 세션 검증·지정 보고서, 앱 수정 금지 | 소스 read-only, run artifact 테스트/보고서 |
| Publisher | 지정 문서·승인된 CMS, 기능/DB/인프라 변경 금지 | 소스 read-only, run artifact 초안; 운영 게시 없음 |

실제 CMS 작성이 승인된 경우 네이티브 Publisher가 기존 관리자 UI/인증 API를 사용한다. 이번 검증에서는 운영 게시·로그인·DB 변경을 실행하지 않았다.

독립 실행기는 기존 ChatGPT 로그인만 허용한다. API 키 환경변수를 전달하지 않고, 사용자 구성을 `--ignore-user-config`로 제외한다. 이 때문에 기존 프로젝트 trust를 읽지 않아 project-local configuration disabled 경고가 날 수 있다. 역할 지침은 실행기가 명시적으로 읽어 전달하고 모델·권한은 명령으로 지정하므로 네이티브 config 자동 로드에 의존하지 않는다. apps/plugins/hooks/memories/추가 agents는 이 프로세스에서 비활성화한다. 기존 파일과 전역 설정을 수정하거나 기존 안전 rules를 제거하지 않는다.

2차부터 읽기 역할은 `portfolio_reader`(`:read-only`), Developer는 `portfolio_developer`(`:workspace`) 프로필을 프로세스에 주입한다. legacy `--sandbox`와 혼용하지 않는다. PM 작업 JSON·실행 근거·실행기 소스는 read로 보호하고 run별 artifact에는 보고서·테스트 산출물 쓰기를 허용한다. 명령 네트워크는 비활성화하며 기본 PATH와 전용 TMPDIR만 설정한다. 알려진 사용자 자격·대화 디렉터리도 도구 읽기를 deny한다. 부모/다른 세션의 권한은 바꾸지 않는다. 공식 [Permissions](https://learn.chatgpt.com/docs/permissions)와 CLI 실검증을 대조했다.

Developer의 지정 파일은 OS 수준의 개별 파일 allowlist가 아니다. OS 프로필의 workspace 경계 안에서, 실행 후 지정 범위 밖 변경을 탐지하면 BLOCKED로 처리하고 변경을 보존한다. 자동 롤백·자동 병합은 하지 않는다. 상태·근거 보호는 별도 OS read 예외다. 스코프 탐지를 위해 Developer 실행은 한 번에 한 writer만 허용한다. 전체 세션 슬롯은 최대 2개이며 읽기 역할끼리는 독립 작업을 병렬 실행할 수 있다. 동일 파일의 writer/reader와 writer/writer 충돌은 파일 잠금으로 거절한다.

## 상태·증거

`docs/ai/CURRENT_STATE.md`는 서비스 상태 원본이다. 개별 작업의 단계·승인 기록·모델·세션·근거는 `tasks/<id>.json`에만 기록한다. PM만 상태 명령을 실행한다. 모델 응답은 스스로 작업 JSON을 고치지 않는다.

경로·상태 쓰기는 no-follow 디렉터리 fd와 배타적 임시 파일 교체로 처리한다. 실행 cwd도 fd를 유지한다. 실제 실행 근거는 `tmp/orchestration-runs/<id>/<uuid>/`에 보관하고 원시 인증 stderr는 저장하지 않는다. 민감 경로, 입력의 비밀값 패턴, 64 KiB를 넘는 전달 컨텍스트를 거절한다. 마스킹은 모든 비밀정보를 탐지하는 보장이 아니므로 비밀자료를 입력하지 않는 규칙이 우선이다.

CLI 종료 0은 REVIEW다. PASS에는 실제 성공 실행·세션·입력/근거 해시와 PM이 독립적으로 확인한 명령·종료 코드·근거가 필요하다. **PM 입력 명령을 실행기가 자동 재실행하거나 테스트 성공을 증명하지는 않는다.** 개발과 검수 세션이 같으면 검수 PASS를 거절한다. 품질 FAIL은 직접 PASS로 덮어쓸 수 없고 정해진 재작업만 가능하다.

## 외부 연동과 공통화

OmniRoute 3.8.54는 설치됐으나 조사 당시 로컬 서버가 미기동이었다. 기존 `studio-auto`는 읽기 전용 확인만 했으며 모델 문자열을 현재 사용 가능하다고 가정하지 않는다. 역할별 OmniRoute Combo 생성·연결은 BLOCKED다. 외부 모델의 소스 전송 범위, 과금, 도구 지원을 확인하고 별도 승인한 후에만 진행한다.

App Studio와 공통화할 수 있는 인터페이스는 role/primary/fallback/workflow 정책, 단계 상태·실행 증거·독립 검수·재작업 카운터다. 현재 `studio.py`/STATE.md는 변경하지 않았고 범용 오케스트레이션 서버도 추가하지 않았다.
