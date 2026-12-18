# Autonomous AX M1 구현 및 검증

2026-12-13, `feat/autonomous-ax-m1`의 사용자 저장 WIP `bde6715`와 그 위 미커밋 재작업을 기준으로 한다. 설계 기준은 `05b2a25`의 [AS-IS](AS_IS.md), [설계 v3](DESIGN.md)다. **고정 매출 보고 M1의 로컬 구현·격리 검증·독립 재검수는 PASS이며 운영 적용은 하지 않았다.** 모델 기반 계획·동적 재귀 실행의 구현 완료를 의미하지 않는다.

계약과 API 명세는 [M1_PLAN](M1_PLAN.md), 최초 FAIL과 재작업의 독립 판정은 [M1_REVIEW](M1_REVIEW.md), 재개 상태는 [작업 기록](../orchestration/tasks/AUTONOMOUS_AX_M1.md)에 관리한다. 원시 실행 근거는 [검증 폴더](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/)에 있다.

## 구현 범위

`SALES_REPORT_V1`은 기간·출처를 명시하여 기존 `PurchaseAnalyticsService.query`의 읽기 전용 REPEATABLE READ 집계를 한 번 수집하고, 저장된 스냅샷과 대조한 보고서를 만든다. 업무 데이터는 변경하지 않으며 작업 원장·스냅샷·보고서·감사만 MySQL에 저장한다. 루트 1개, 글로벌 실행 슬롯 2개, 최대 3시도·2집계 읽기·3내부 호출이다. 기간은 서울 기준 양끝 포함 최대 31일, 절대 기한은 등록 후 1–90초다. 모델·외부 AI 호출은 실행 경로에 없다.

```mermaid
flowchart LR
    UI[관리자 /admin/ax] --> API[AxGoalController / AxGoalService]
    API --> DB[(MySQL 작업 원장)]
    Worker[AxWorker 비동기 polling] --> Runtime[AxRuntime 상태 전이·fence]
    Runtime <--> DB
    Worker --> Sales[AxSalesWorkflow]
    Sales --> Purchase[기존 PurchaseAnalyticsService]
    Purchase --> Snapshot[단일 읽기 스냅샷]
    Snapshot --> DB
    DB --> Verify[저장 스냅샷 대조·보고서 생성]
    Verify --> DB
```

## 변경 파일과 책임

| 경로 | 구현 내용 |
| --- | --- |
| `backend/src/main/java/com/project/backend_api/ax/` | AX 전용 API·인가·커서·503 경계, JDBC 상태 저장, 실행 전이·워커·집계 및 보고서 검증 |
| `backend/src/main/resources/db/migration/V12__ax_sales_m1.sql` | 가산형 9테이블·유일성/귀속/큐 인덱스·2개 공유 슬롯 |
| `backend/src/test/java/com/project/backend_api/ax/` | MySQL·실 HTTP·실 SQL 경합·JVM 종료/복구 및 브라우저 지원 fixture |
| `frontend/src/app/admin/ax/` | 목표 등록·목록·상세·루트 상태·호출·이벤트·보고서/출처·중단/재개/취소 |
| `frontend/src/lib/axApi.ts`, `axMoney.ts`, `axMoney.test.mts` | 기존 인증 API client 재사용, DTO, 큰 원 금액의 BigInt 표시와 검증 |
| `frontend/src/app/admin/layout.tsx`, `frontend/e2e/admin-ax.spec.ts` | 전체 관리자 메뉴와 브라우저 회귀 |

기존 구매 집계·Chat·공통 인증 구현은 직접 변경하지 않았다. M2+의 범용 도구 레지스트리·모델 라우팅·동적 DAG·승인/발주·RAG 기능은 추가하지 않았다.

## 영속 상태·동시성·복구

V12는 `ax_goal`, `ax_task`, `ax_attempt`, `ax_invocation`, `ax_artifact`, `ax_checkpoint`, `ax_audit`, `ax_command`, `ax_worker_slot`을 추가한다. MySQL이 상태의 기준이며 Redis·새 메시지 브로커를 사용하지 않는다. 짧은 트랜잭션의 행 잠금·조건부 변경·fence로 실행권을 할당한다. 글로벌 슬롯 2개는 앱 프로세스 사이에서도 공유한다. DB UTC 시간 기준 임대는 최대 15초이며 절대 기한으로 축소한다.

구매 조회의 물리 JDBC 세션이 invocation 전용 MySQL named lock을 얻고, 별도의 짧은 TX가 현재 권한·제어·기한·fence 및 잠금 소유 세션을 확인한 뒤 읽기 진입을 기록한다. 제어가 먼저 확정되면 구매 SQL을 시작하지 않는다. 조회가 먼저 시작되면 `control=PAUSING/CANCELLING` 동안 실행 슬롯을 유지한다. 실제 세션의 잠금 해제 또는 DB에서 소유권이 소멸한 것이 확인된 뒤에만 `PAUSED/CANCELLED`로 확정한다. **임대 만료를 물리 조회 종료로 간주하지 않는다.** 종료를 확인할 수 없으면 슬롯을 보존하는 방향으로 실패한다.

구매 SQL 제한은 최대 3초이며 양수의 1초 미만 잔여 시간은 JDBC 초 단위 제한에 올림하여 전달한다. 별도로 절대 기한과 fence를 진입·결과 저장 시 검사하므로 기한이 지난 결과는 저장되지 않는다. PAUSING 중 취소 전환은 허용하며 RESUME은 PAUSED에서만 허용한다. `status/taskStatus`와 `control`은 별도 필드다.

스냅샷·읽기 invocation·checkpoint·감사는 한 TX로 저장한다. 보고서·render invocation·검증 checkpoint·성공 상태·감사도 한 TX로 저장한다. 재기동은 저장된 스냅샷을 재사용하며 hash·기간·출처·수치가 어긋난 checkpoint를 실패 처리한다. 이전 워커의 늦은 결과는 fence로 거절한다. 재개는 기존 기한을 연장하지 않는다.

## API·권한·UI 계약

API는 `/api/admin/ax/goals` 아래에 등록·목록·상세·작업·이벤트·결과·artifact·invocation 및 `/commands`를 제공한다. 상세 필드·상태·오류 코드는 [계획의 API v1](M1_PLAN.md#api-v1)에 한 번 정의한다.

- JWT ADMIN에 더해 현재 DB ADMIN과 목표 owner·위임 세대를 확인한다. DEMO 계정은 접근을 거절하며 ADMIN이 LIVE/DEMO 출처를 명시한다.
- 기존 `users.session_epoch`를 보수적인 위임 세대로 재사용한다. 로그아웃 시에도 이전 목표가 무효화된다. 기존 access JWT 자체의 즉시 폐기와는 별개다. 직접 SQL의 역할 회수·재부여 또는 향후 역할 변경 경로는 동일 TX에서 세대를 올려야 중간 권한 변경을 탐지할 수 있다.
- 등록·제어는 `Idempotency-Key`와 정규화된 본문으로 중복을 판정한다. 다른 본문 재사용·버전 충돌은 409다. UI는 응답 유실과 일시적 상세 503 뒤에도 원 action·key·expectedVersion을 보존한다. 실제 401/403/404 및 주체 변경 때는 기존 상세와 보류 명령을 폐기한다.
- 커서는 actor·세대·경로·대상·필터·정렬·페이지 크기·마지막 키·15분 만료에 결속된 HMAC 서명이다. 기존 키에서 용도를 구분하여 파생하며 비밀을 응답·문서에 기록하지 않는다.
- AX 경계의 일시적 DB 연결·잠금·트랜잭션 실패는 SQL/접속정보 없이 `503 AX_TEMPORARILY_UNAVAILABLE`이다. 기존 인가·409·무결성 오류를 이 오류로 덮지 않는다.
- 보고서 KRW 금액은 반올림 없는 십진 문자열이며 UI에서 BigInt로 표시한다. 저장된 집계 artifact의 ID·hash를 근거로 연결한다.

## 실제 검증 결과

검증은 합성 계정·데이터, Testcontainers MySQL 8.4 및 `.env` 없는 Next 복사본을 사용했다. 운영 인증·DB·CMS·AWS에는 접근하지 않았다. 아래 성공 수는 최종 재작업 결과이며 과거 실행 수와 합산하지 않는다.

| 항목 | 결과 | 실행 근거 |
| --- | --- | --- |
| 백엔드 최종 회귀 | PASS 50/50, 실패·오류·스킵 0 | AX MySQL 13 + 실 브라우저 지원 fixture 1 + 기존 구매 SQL 26 + DEMO 인가 4 + Chat 6. [집계 JSON](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1-verification.json) |
| 실행권·제어 경쟁 | PASS | 두 실제 구매 SQL의 물리 세션과 named lock을 processlist로 대조. 임대 만료 뒤에도 2슬롯 유지·세 번째 실행 차단·조회 종료 뒤 제어 확정·늦은 artifact 0 |
| 프로세스 장애 복구 | PASS | 스냅샷 커밋 후 별도 JVM 종료 137 → 새 JVM 종료 0. fixture가 임대/재시도 시각을 앞당긴 뒤 기존 snapshot 재사용. 자연 만료 대기시간의 측정은 아님 |
| 인가·중복·실패 경계 | PASS | 주체/출처/epoch, 동시 중복, 감사 실패 TX 롤백, 실패 상한, cursor 변조/만료, DB 장애 503·복구 재전달, subsecond 기한 |
| 합성 브라우저 | PASS 10/10, 종료 0 | [Playwright 로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-rework1-run1.txt) |
| 실제 HTTP → MySQL → worker → Next | PASS 1/1, 종료 0 | 등록 202, trace/report/snapshot 200, DEMO 주문 1·수량 2·42,500원. [로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-rework1-live.txt) |
| 프런트 정적·단위·빌드 | PASS | typecheck·변경 ESLint·Node 6/6, 기본 `next build` 종료 0 및 `/admin/ax` 생성. [정적 검사](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/rework1-static-checks.txt) · [빌드](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/build-default-escalated.txt) |
| 독립 재검수 | PASS, 열린 지적 0 | 최초 HIGH 1·MEDIUM 4 FAIL → 1차 재작업 → R1–R5 종결. [검수 원본](M1_REVIEW.md) |
| 격리 컨테이너 정리 | PASS | 최종 전용 ID 6개 조회 종료 0·잔존 0. [정리 근거](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1-cleanup.txt) |
| 운영·failover·지속 부하 | NOT_TESTED | 실제 운영 마이그레이션/백업/권한, 네트워크 분할·다중 writer, p50/p95·장기 부하는 별도 검증 |

실제 브라우저 1건은 백엔드 fixture 1건과 같은 흐름의 양측 관측이다. 초기 45건/브라우저 7건 통과가 품질 PASS를 뜻한 것은 아니다. 초기 재작업 48/49에서 자식 JVM 하네스의 classpath 실패를 보존했고 보정 후 타깃 및 전체 회귀를 통과했다. 기본 빌드는 권한이 확보된 격리 복사본에서 확인했으며 과거 sandbox 오류·webpack 대체 빌드 오류도 원시 로그에 보존했다. 도구/실행 종료 0과 업무 품질·독립 검수를 구분한다.

## 재현 및 로컬 사용

기존 Java 21·Docker·Node 의존성이 있는 개발 환경을 사용한다. 테스트용 컨테이너 생성·loopback listen 권한이 필요하다. 일반 회귀는 backend에서 다음을 실행한다. 실 브라우저 지원 fixture는 별도 동시 runner가 필요하므로 이 명령의 49건과 최종 50건을 혼동하지 않는다.

```bash
./gradlew test --no-daemon --rerun-tasks \
  --tests 'com.project.backend_api.ax.AxSalesMySqlTest' \
  --tests 'com.project.backend_api.purchase.PurchaseAnalyticsSqlMySqlTest' \
  --tests 'com.project.backend_api.purchase.DemoPurchaseAnalyticsAccessTest' \
  --tests 'com.project.backend_api.service.AdminAiChatServiceTest'
```

frontend의 `npm run typecheck`, `npm test`, `npm run build`를 사용한다. 합성 브라우저는 로컬 Next에 대해 `npx playwright test e2e/admin-ax.spec.ts`를 실행할 수 있다(기존 config의 `localhost:3000`). 최종 실행에서 사용한 격리 runner/config는 검증 폴더의 `runners/`에 보존한다. 이는 실행 증거의 재현용이며 일반 배포 스크립트가 아니다. live fixture는 새 빈 디렉터리를 `AX_M1_BROWSER_FIXTURE_DIR`로 지정한 backend 테스트와 runner를 함께 실행하고, 종료된 fixture의 marker를 재사용하지 않는다. 운영 계정·`.env`를 복사하지 않는다.

개발 전용 DB에 V12를 적용하고 명시적으로 `app.ax.enabled=true`를 설정하면 API·워커가 활성화된다. 워커만 끄려면 `app.ax.worker-enabled=false`다. 기본 poll 간격은 250ms다. 관리자 로그인 후 `/admin/ax`에서 출처와 31일 이내 기간을 선택하여 등록한다. 운영 활성화 승인으로 해석하지 않는다.

## 마이그레이션·롤백·잔여 위험

V12는 기본 flag가 false여도 Flyway 적용 대상이다. 이번 검증은 V1–V11 위에 최종 V12를 새로 적용한 전용 DB만 대상으로 했다. **WIP V12가 이미 적용된 개발/공유 DB는 이번 수정으로 checksum이 달라질 수 있다.** 먼저 이력과 스키마를 확인하고 그 환경에 맞는 별도 후속 migration을 검토한다. 자동 repair·스키마 삭제·운영 적용은 하지 않았다.

롤백은 신규 접수를 차단하고 진행 중인 물리 조회·슬롯의 drain을 확인한 후 AX 비활성화/이전 앱으로 복귀하는 방향이다. 단순 flag off를 조회 중단 완료의 증거로 삼지 않는다. 가산 테이블·보고서는 보존하고 V12 삭제/down migration은 수행하지 않는다. 실제 운영 롤백 시험은 미실행이다.

named lock은 단일 MySQL 서버 기준이다. 읽기 replica 분리·DB proxy·다중 writer failover를 도입하면 조회와 잠금의 동일 물리 서버/세션 계약부터 재검증해야 한다. 현재 검증이 이 환경까지 보장하지 않는다. 직접 역할 변경의 epoch 누락, 장애 시 실행 슬롯 보존에 따른 가용성 저하, 장기 원장/멱등 영수증 보존 정책도 남은 운영 과제다. 처리량·비용 절감률은 측정하지 않았다.

다음 개발 후보는 M2의 제한 자연어 입력 확인·단일 Tool Calling이다. 별도 승인 후 실제 모델/데이터 전송/예산·품질·지연 기준을 확정하고 M1 고정 흐름과 비교한다. h11 독립 음성 오출처 6/12 품질 FAIL·운영 보류는 유지하며 M1 결과로 RAG 품질을 승격하지 않는다.
