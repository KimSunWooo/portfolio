# Autonomous AX M1 구현 계획

기준은 main `05b2a25`와 독립 검수 PASS를 받은 [설계 v3](DESIGN.md)다. 기존 관리자 구매 집계의 읽기 전용 REPEATABLE READ 스냅샷을 한 번 읽어 구조화한 보고서를 만든다. 목표당 루트 1개, 동시 실행 1개, 시도 최대 3회, 집계 읽기 최대 2회, 전체 내부 호출 최대 3회, 모델·외부 호출 0회다. 기본 절대 기한 90초는 등록 시 1–90초로만 축소할 수 있다. `app.ax.enabled`는 기본 false다.

## API v1

모든 경로는 `/api/admin/ax` 아래다. 기존 HTTP JWT ADMIN 권한과 현재 DB ADMIN 역할을 모두 요구한다. ADMIN은 기존 구매 분석과 같은 LIVE·DEMO 출처 권한을 가지며 등록할 때 둘 중 하나를 명시한다. DEMO 계정은 AX 전체 접근을 거절한다. 목표는 생성한 사용자 ID와 등록 당시 기존 `session_epoch` 값을 위임 세대로 저장한다. 세션 세대가 증가하면 이전 목표는 목록에서 제외하고 기존 목표의 실행·재개·상세·보고서·근거 조회를 차단한다. 기존 앱에 역할 변경 경로가 없으므로 향후 외부 SQL이나 신규 역할 변경 경로는 같은 트랜잭션에서 `session_epoch`를 증가시켜야 회수 후 재부여에서도 기존 목표가 차단된다.

| 경로 | 요청과 응답 |
| --- | --- |
| POST /goals | `Idempotency-Key` 필수. `{template:"SALES_REPORT_V1",parameters:{from:"YYYY-MM-DD",to:"YYYY-MM-DD",source:"LIVE" 또는 "DEMO"},limits?:{deadlineSeconds?:1–90,maxModelCalls?:0}}`. 서울 날짜 양끝 포함, 최대 31일, 종료일은 오늘까지. 202 `{goalId,rootTaskId,status,version}`. |
| GET /goals | `status,template,from,to,cursor,limit` 선택. `from,to`는 서울 생성일 기준 양끝 포함 필터. 생성일시·ID 내림차순, `{items,nextCursor}`. 목록 항목과 상세는 아래 공통 DTO 사용. |
| GET /goals/{goalId} | `{goalId,rootTaskId,template,parameters,status,taskStatus,control,version,graphVersion,activeRevision,createdAt,deadline,epoch,totals,errorCode}`. `totals:{spent,held,debt,unknown}`은 0. |
| GET /goals/{goalId}/tasks | `parentId,graphVersion,cursor,limit` 선택. `{graphVersion,items,nextCursor}`; 각 루트는 `{taskId,parentId,type,status,depth,activeRevision,attemptCount,errorCode}`. root 그래프 버전은 1. |
| GET /goals/{goalId}/events | `after`(seq), `limit` 선택. `{items,nextAfter}`, 각 행은 `{seq,type,fromStatus,toStatus,reason,at}`. |
| GET /goals/{goalId}/results, GET /goals/{goalId}/artifacts/{artifactId} | 목록 `{items,nextCursor}`. 개별 및 목록 항목은 `{artifactId,taskId,type,schemaVersion,hash,createdAt,payload}`. 보고서는 성공 후 표시. |
| GET /goals/{goalId}/tasks/{taskId}/invocations | `{items,nextCursor}`, 행은 `{invocationId,attemptNo,kind,toolVersion,status,argsHash,startedAt,endedAt}`이다. |
| POST /goals/{goalId}/commands | `Idempotency-Key`, `{action:"PAUSE" 또는 "RESUME" 또는 "CANCEL",expectedVersion}`. 202 `{commandId,control}`. |

보고서 `payload`는 `{from,to,rangeEndExclusive,source,timezone,asOf,currency,minorUnit,empty,summary,evidence}`다. `currency="KRW"`, `minorUnit=0`. summary의 주문·수량·금액 필드는 구매 분석의 기존 이름을 사용한다. 금액은 반올림 없는 정수 원 금액이며 JS 정밀도 보존을 위해 JSON 십진 문자열로 전달한다. evidence는 `{artifactId,hash,sourceType}`로 같은 집계 스냅샷을 연결한다. 비소유 목표는 404, 비인가 역할/epoch는 403, 틀린 버전·멱등 본문·재개 불가 상태는 409다. 변경 명령의 멱등 응답은 최소 30일 보장하며 정리 작업은 보존 정책 확정 후 별도 승인한다. 새 목표·호출 목록 페이지 커서는 주체, 세대, 경로, 목표·작업, 필터, 페이지 크기, 정렬과 마지막 키에 결속된 HMAC 서명으로 보호하며 15분 유효하다. 이벤트는 기존 소유권 확인 뒤 `after` 순번을 사용한다. 일시적 DB 연결·잠금·트랜잭션 실패는 안전한 `503 AX_TEMPORARILY_UNAVAILABLE`을 반환한다.

제어가 구매 조회 진입보다 먼저 확정되면 `PAUSED` 또는 `CANCELLED`로 즉시 바뀐다. 이미 진입한 조회가 있으면 `PAUSING` 또는 `CANCELLING`을 반환하고 task는 `RUNNING`이다. 실제 종료를 확인한 뒤 `PAUSED` 또는 `CANCELLED`로 전이한다. `PAUSING` 중에는 취소로 전환할 수 있고, `RESUME`은 `PAUSED`에서만 가능하다. 이미 접수한 멱등 키는 원본 응답을 반환한다.

## 파일과 MySQL 경계

- `backend/src/main/java/com/project/backend_api/ax/` 아래에 `AxGoalController`와 DTO, `AxGoalService`, `AxStore`, `AxRuntime`, `AxWorker`, `AxSalesWorkflow`, `AxAccess`를 추가한다. 활성화 설정과 스케줄링은 AX 패키지 안에 둔다. 구매 분석·Chat·공통 Security 구현은 직접 수정하지 않는다.
- 다음 Flyway는 `backend/src/main/resources/db/migration/V12__ax_sales_m1.sql`이다. V1–V11 위에 `ax_goal`, `ax_task`, `ax_attempt`, `ax_invocation`, `ax_artifact`, `ax_checkpoint`, `ax_audit`, `ax_command`, `ax_worker_slot`을 추가한다. 루트 일대일/귀속 FK, 큐·임대·소유자 인덱스, 복합 멱등 UNIQUE, checkpoint 단계 및 artifact 유형 유일성을 둔다. root당 슬롯 1개와 fence는 task·attempt에 결속한다. MySQL 슬롯 2행을 공유해 여러 앱 프로세스 사이에서도 유효 실행권을 최대 2개로 제한한다. 집계 DB 연결이 보유한 invocation별 MySQL named lock을 종료 증거로 사용한다. 잠금 소유자와 실제 구매 SQL의 물리 DB 세션은 일치한다. 구매 SQL 종료 뒤 같은 세션이 잠금을 해제하거나 DB에서 기존 소유권이 소멸할 때까지 임대 만료만으로 슬롯을 반환하지 않는다. 구매 쿼리 제한은 최대 3초이며 양수의 남은 시간이 1초 미만일 때 JDBC 제한은 초 단위 올림으로 전달한다. 절대 기한과 fence는 읽기 진입과 결과 저장에서 별도로 적용한다.
- DB UTC 시간을 사용한다. 후보 조회는 제한된 준비/만료 인덱스를 읽고 잠금을 넘기지 않는다. 전이는 짧은 TX에서 현재 `users` 역할/epoch → 필요 시 명령 멱등 키 → goal → task를 먼저 잠근다. claim은 빈 글로벌 슬롯만 SKIP LOCKED로 잠근 뒤 새 attempt를 같은 TX에 결속한다. 반납은 같은 goal/task 잠금 뒤 기존 attempt/invocation을 갱신하고 소유 fence로 슬롯을 반환한다. 서로 다른 root의 활성 attempt를 건너뛰거나 잠그지 않는다. 결과 TX는 artifact/checkpoint/audit도 원자적으로 기록한다. 같은 root에서 두 워커가 경합하면 task 상태·fence CAS를 통과한 하나만 실행권을 얻는다. 조회 TX에서 named lock 획득 후 별도 짧은 TX가 권한·기한·fence·제어·잠금 소유 세션을 검증하여 진입을 기록한다. 결과 TX는 현재 제어·권한·임대·fence와 물리 읽기의 종료를 다시 확인한다. 집계 자체는 기존 스냅샷에서 수행한다.
- 스냅샷과 읽기 완료 invocation·checkpoint·감사는 한 TX다. 보고서와 render invocation·검증 checkpoint·성공 상태·감사도 한 TX다. 보고서 단계는 집계 artifact의 hash·기간·출처·조회시각·수치를 대조한다. 재시작은 커밋된 집계를 재사용한다. 실행 오류는 읽기/보고서 경계 안에서만 제한 재시도한다. 임대 만료·정지·취소는 이전 fence를 무효화한다. 재개는 동일 deadline과 checkpoint를 사용한다.
- 동적 task, 승인, 발주, RAG, 자연어, 모델 및 운영 배포는 후속 단계 범위다. 롤백은 flag off와 이전 앱 호환을 우선하며 가산된 테이블을 보존한다. 실제 운영 MySQL 버전·배포는 미확인이다. 스케줄러 opt-in 검증은 `app.ax.enabled=true`를 사용한다. 복구 테스트에서는 `app.ax.worker-enabled=false`를 사용한다. 전용 DB에서 스냅샷을 커밋한 JVM을 실제 강제 종료한 뒤 새 JVM으로 같은 checkpoint에서 보고서 생성을 재개한다.

## 인수 검증

`backend/src/test/java/com/project/backend_api/ax/` 아래 격리 MySQL 8.4 Testcontainers와 HTTP 통합 테스트를 추가한다. 전용 테스트 DB에서 V12 migration 및 시작부터 보고서 회수까지 실행한다. 정상·빈 기간·직전/직후 경계·취소/환불·큰 금액, 두 출처 격리, DEMO/현재 DB 역할 변경·타 관리자, 동일/다른 본문과 동시 중복, 두 워커 경쟁과 2–5 동시 요청, 절대 deadline, backoff/최대 3차 시도, 스냅샷 커밋 후 재기동·보고서 ACK 유실, 늦은 fence, pause/resume/cancel 및 terminal 재실행 금지를 확인한다. 기존 구매 분석과 AI Chat 회귀를 별도 실행한다. `ops/tests/` runner는 격리 실행과 증거 수집에 필요한 범위에서만 추가한다. 로그/종료 코드/집계는 `tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/`에 둔다.
