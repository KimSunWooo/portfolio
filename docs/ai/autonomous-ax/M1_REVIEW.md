# Autonomous AX M1 독립 구현 검수

**최종 판정은 PASS다.** `bde6715`에서 확인한 HIGH 1건과 MEDIUM 4건은 1차 재작업 후 모두 수용 기준을 충족했다. 아래에 최초 FAIL 근거를 보존하고, 마지막 절에 동결된 작업 트리에서 확인한 수정과 실행 결과를 기록했다.

검수 대상은 `feat/autonomous-ax-m1`의 `bde6715`이며 구현 전 기준은 `05b2a25`다. 2026-12-13 구현 당시의 실행 기록을 재사용했고 다섯 지적의 코드 경로를 WIP 커밋에서 다시 확인했다. 인수 범위는 고정 매출 보고서, 목표당 루트 1개, 글로벌 슬롯 2개, 모델 호출 0회다. [M1 구현 계획](M1_PLAN.md) · [승인된 설계](DESIGN.md)

## 최초 검수에서 확인한 항목 · FAIL

### R1 · HIGH · 집계가 종료되기 전에 일시정지·취소 상태와 빈 슬롯을 공개한다

**근거.** `AxRuntime.applyControl`은 RUNNING인 작업의 attempt 및 invocation을 ABANDONED로 바꾸고 슬롯을 반납한다. `AxWorker`의 `begin`과 `capture`는 별도 호출이다. 집계 TX는 소유자의 현재 역할·세대를 검사하지만 그 시점의 claim fence, control, deadline은 검사하지 않는다. 결과 저장에서 fence를 검사하기 때문에 늦은 보고서 커밋은 차단된다. [AxRuntime.java 195행](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L195) · [슬롯 반납 311행](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L311) · [AxWorker.java 65행](../../../backend/src/main/java/com/project/backend_api/ax/AxWorker.java#L65) · [AxSalesWorkflow.java 56행](../../../backend/src/main/java/com/project/backend_api/ax/AxSalesWorkflow.java#L56)

**발생 조건과 영향.** `begin` 커밋 후 워커가 대기하는 동안 제어가 확정되면, 이전 워커가 다시 실행될 때 구매 조회를 시작할 수 있다. 이미 조회가 진행 중인 경우에도 제어 응답은 PAUSED/CANCELLED이고 DB 슬롯은 비게 된다. 다른 프로세스가 빈 슬롯을 점유하면 실제로 수행 중인 집계 수와 DB가 보장하는 실행권 수가 달라진다. 기존 테스트는 `capture`가 반환한 뒤 PAUSE를 적용한다. [현재 제어 테스트](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L252) · [설계의 중단·재개 계약](DESIGN.md#L402)

**수용 기준.** 전송 대기 상태에서 제어가 먼저 확정되면 기존 워커의 구매 SQL 시작은 0회여야 한다. 조회가 먼저 시작된 경우 API와 UI는 제어 접수와 실제 중단 완료를 구별해야 한다. 조회 종료·취소 또는 DB가 보장하는 동등한 종료 증거까지 슬롯과 재개 차단을 유지한다. 독립 DB 연결과 동기화 지점을 사용해 두 순서, 반복 명령의 동일 응답, 두 슬롯 사용 중 추가 작업 차단, 늦은 결과 폐기, 슬롯의 한 번 반납을 확인한다. 워커 프로세스 종료 후 복구는 실제 격리 프로세스 종료 및 재시작으로 검증하고 실행 결과를 기록한다.

### R2 · MEDIUM · 페이지 커서에 발급 주체·조회 조건·만료가 결속되지 않는다

**근거와 영향.** 목표 목록 커서는 마지막 생성 시각과 ID를 Base64로 인코딩한다. invocation 목록은 정수 offset을 받는다. 다른 관리자나 다른 필터·목표의 커서를 전달해도 형식이 맞으면 자신의 현재 조회 범위에서 임의의 위치로 이동해 항목을 건너뛸 수 있다. 각 조회의 소유자·epoch·task 조건은 적용되며 코드상 타인의 결과가 반환되는 경로는 확인되지 않았다. [목표 목록과 필터](../../../backend/src/main/java/com/project/backend_api/ax/AxGoalService.java#L136) · [호출 목록](../../../backend/src/main/java/com/project/backend_api/ax/AxGoalService.java#L226) · [목록 커서 코덱](../../../backend/src/main/java/com/project/backend_api/ax/AxGoalService.java#L316) · [커서 계약](DESIGN.md#L356)

**수용 기준.** 발급한 커서를 현재 actor·epoch·경로·조회 대상·필터·정렬·마지막 키·만료에 결속하고 무결성을 검증한다. 정상 후속 페이지에 중복·누락이 없고 타 주체, 변경된 필터, 타 task, 변조·만료 커서는 거부되는지 확인한다. 이벤트 폴링의 명시적 `after` 순번은 목표 소유권 확인 뒤 적용하는 기존 API 계약을 따른다.

### R3 · MEDIUM · AX HTTP에서 일시적 DB 장애의 503 계약이 누락됐다

**근거와 영향.** AX 조회와 변경 API는 트랜잭션을 바로 실행한다. 연결 획득 실패와 일시적인 DB 잠금·접속 실패를 AX용 503으로 변환하는 경계가 없다. 공통 예외 처리도 해당 예외형을 처리하지 않아 기본 서버 오류 경로에 이른다. 클라이언트는 장애 안내와 재시도 가능 여부를 응답 계약대로 판단할 수 없다. [AxStore.java 36행](../../../backend/src/main/java/com/project/backend_api/ax/AxStore.java#L36) · [HTTP 진입점](../../../backend/src/main/java/com/project/backend_api/ax/AxGoalController.java#L29) · [공통 예외 처리](../../../backend/src/main/java/com/project/backend_api/config/GlobalExceptionHandler.java#L17) · [HTTP 오류 계약](DESIGN.md#L356)

**수용 기준.** AX 경계에서 일시적 인프라 실패를 안전한 오류 코드와 503으로 반환한다. 정상적인 인가 실패, 멱등 충돌, 무결성 오류는 해당 응답을 유지한다. 격리된 장애 주입으로 조회·변경 응답 코드, SQL·접속정보 비노출, 복구 뒤 같은 키로 접수 결과가 한 번만 생성되는지 확인한다.

### R4 · MEDIUM · 상세 조회의 일시적 503이 미확정 제어 명령의 재전달 정보를 삭제한다

**근거와 영향.** 제어 응답이 유실되면 화면은 action·key·expectedVersion을 보존한다. 직후 상세 GET이 503을 반환하면 권한 상실 처리에서 이 값을 지우고 다음 poll도 중단한다. 장애가 복구되어도 사용자는 원래 명령의 영수증을 같은 키로 확인할 수 없다. [오류 분류](../../../frontend/src/app/admin/ax/presentation.ts#L31) · [상세 조회 예외 처리](../../../frontend/src/app/admin/ax/AxGoalDetail.tsx#L188) · [제어 명령 재전송](../../../frontend/src/app/admin/ax/AxGoalDetail.tsx#L217)

**수용 기준.** 제어 응답 유실 → 상세 503 → 서비스 복구 순서에서 동일한 목표·action·key·expectedVersion으로 재시도하고 서버가 원본 영수증을 반환하는지 검증한다. 권한 소실·대상 접근 불가 시에는 기존 상세와 보류 명령을 폐기하고, 다른 사용자나 다른 목표로 재전달하지 않는다.

### R5 · MEDIUM · 절대 기한 1초의 유효한 요청은 시도조차 시작할 수 없다

**근거와 영향.** 등록 시 허용 범위는 1~90초다. `begin`은 남은 시간을 정수 초로 버림한 뒤 1 미만이면 반환한다. 등록 후 1µs만 경과해도 1초짜리 요청의 남은 시간은 0초로 계산된다. 사용하지 않은 시간이 남아 있어도 구매 집계 invocation은 생성되지 않고 이후 만료로 끝난다. 기존 1초 테스트는 이미 기한이 지난 뒤의 거절만 검증한다. [기한 입력 검증](../../../backend/src/main/java/com/project/backend_api/ax/AxGoalService.java#L49) · [남은 시간 산출](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L96) · [기존 만료 테스트](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L273)

**수용 기준.** 남은 시간 0초 초과, 1초 미만에서 실행권과 현재 기한을 확인한 뒤 단계 시작이 가능해야 한다. 이미 기한을 넘은 경우는 집계를 시작하지 않고, 진행 중 기한을 넘으면 결과 저장을 차단한다. 테스트에서 시간을 통제해 두 경계를 각각 확인한다.

## 검토한 보호 장치와 실행 증거

- HTTP 관리자 권한과 DB의 현재 ROLE_ADMIN을 검사한다. 목록에는 owner·epoch를, 결과·근거·호출에는 소유 goal 및 task 귀속을 적용한다. `session_epoch`는 위임 시점의 세대다. 기존 access JWT에는 이 세대가 들어가지 않으며, 기존 토큰 자체의 즉시 회수와 목표의 무효화는 별개다. DB 역할을 직접 변경하고 복구할 때 세대를 올리지 않으면 중간 변경을 판별할 수 없다. [AxAccess.java](../../../backend/src/main/java/com/project/backend_api/ax/AxAccess.java#L20) · [JWT 발급](../../../backend/src/main/java/com/project/backend_api/security/JwtTokenProvider.java#L41)
- 허용된 LIVE/DEMO 출처를 고정 매개변수로 구매 집계에 전달한다. 보고서는 저장된 스냅샷과 검증하며 금액을 십진 문자열로 전달한다. 집계·보고서 저장은 각각 invocation, checkpoint, 감사 이벤트와 같은 TX이고 보고서 저장 TX에 성공 전이가 포함된다. AX에서 외부 모델이나 Chat 도구로 연결되는 실행 경로는 확인되지 않았다. [보고서 검증](../../../backend/src/main/java/com/project/backend_api/ax/AxSalesWorkflow.java#L108) · [결과 저장](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L123) · [금액 표시](../../../frontend/src/lib/axMoney.ts)
- 서버 인가 검토는 사용자별·리소스별로 매 요청에서 권한을 확인하는 기준을 적용했다. [OWASP Authorization Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)

| 기존 격리 실행 | 결과 | 검증 범위 |
| --- | --- | --- |
| 백엔드 최종 회귀 | PASS 45/45, 실패·오류·건너뜀 0 | AX MySQL 8개, 브라우저 지원 fixture 1개, 구매 SQL 26개, DEMO 인가 4개, Chat 6개. 감사 저장 실패 시 보고서 저장 롤백 포함 |
| 합성 Playwright | PASS 7/7 | 사용자 조작·오류 표시·재시도. 최초 3개 locator 충돌을 수정한 두 번째 실행 |
| 실제 HTTP·MySQL·worker·Next Playwright | PASS 1/1 | 등록 202, 보고서·스냅샷 조회 200. DEMO 주문 1건, 수량 2개, 금액 42,500원 |
| R1 실 SQL 중단·실 JVM 종료 복구 및 R2~R5 신규 경계 | NOT RUN | 위 기존 실행의 통과 수에 포함되지 않는다. 기존 재기동 테스트는 임대 만료 주입과 새 runtime 객체를 사용했다 |

기존 로컬 증거는 [백엔드 집계](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-verification.json), [Gradle 로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-test-run2.txt), [합성 브라우저 로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-mock-run2.txt), [실제 브라우저 로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-live-run1.txt)에 있다. 실제 브라우저 1건과 백엔드 fixture 1건은 같은 연동 흐름을 양쪽에서 관찰한 수치다.

위 기록은 재작업 전의 검수 결과다.

## 1차 재작업 독립 재검수 · PASS

대상은 `feat/autonomous-ax-m1`의 `bde6715` 위 미커밋 재작업분이다. 백엔드·테스트·계획 12개 파일은 기록된 SHA-256과 전부 일치했다. 아래 판정은 현재 M1 고정 매출 보고서와 격리 MySQL 8.4에서 확인한 동작에 적용한다. [동결 파일 목록](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1.sha256)

| 항목 | 판정 | 독립적으로 확인한 근거 |
| --- | --- | --- |
| R1 실행 중 제어 | PASS | 구매 집계와 같은 물리 JDBC 세션이 호출별 named lock을 잡고, 별도 짧은 TX가 권한·제어·fence·기한과 잠금 소유자를 확인한 후 세션 ID를 기록한다. 제어가 진입보다 앞선 경우 구매 서비스 호출 0회였다. 반대 순서에서는 MySQL processlist가 확인한 두 구매 SQL이 각각 자신의 잠금을 보유했다. 임대를 만료시켜도 슬롯 2개가 유지되고 세 번째 작업과 RESUME은 차단됐다. SQL 종료 후 PAUSED·CANCELLED가 각 1회 기록되고 늦은 artifact는 0개였다. [실행 진입](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L128) · [물리 연결 및 잠금 해제](../../../backend/src/main/java/com/project/backend_api/ax/AxSalesWorkflow.java#L62) · [실 SQL 경합 테스트](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L376) |
| R1 프로세스 복구 | PASS | 스냅샷 커밋 후 별도 워커 JVM을 강제 종료해 종료 코드 137을 관측했다. fixture가 임대 만료·재시도 가능 시각을 앞당겼고, 다른 JVM에서 저장된 스냅샷으로 보고서 재개 후 종료 코드 0을 확인했다. invocation·checkpoint는 각각 2개, 잔여 슬롯은 0개였다. [JVM 검증](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L434) |
| R2 커서 결속 | PASS | 도메인을 구분한 HMAC 키로 마지막 정렬 키·만료·scope 해시를 서명한다. scope에는 actor·epoch·route·대상·필터·정렬·limit이 들어간다. 정상 후속 목록과 invocation 페이지를 확인했고 주체·세대·필터·대상 불일치, 변조 및 만료 커서는 400으로 거절됐다. [서명·검증](../../../backend/src/main/java/com/project/backend_api/ax/AxCursor.java#L25) · [HTTP 경계 검증](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L125) |
| R3 DB 일시 장애 | PASS | AX 전용 advice가 일시적 연결·잠금·트랜잭션 실패를 503과 고정된 외부 오류 코드로 매핑한다. 실제 MySQL 잠금 경합에서 GET과 POST가 503을 반환했다. DB 복구 후 같은 키의 재전달로 목표 1개만 생성됐고 다른 본문의 재사용은 409였다. [오류 처리](../../../backend/src/main/java/com/project/backend_api/ax/AxHttpFailureAdvice.java#L17) · [HTTP·DB 장애 테스트](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L506) |
| R4 제어 영수증 유실 | PASS | 상세 503·네트워크 오류는 재조회하며 보류 명령을 보존한다. 합성 브라우저에서 응답 유실 후 상세 503과 복구를 거쳐 원 action·version·키의 재전달을 확인했다. 403·404와 관리자 변경 때에는 기존 상세와 명령을 폐기한다. [상세 조회·명령 처리](../../../frontend/src/app/admin/ax/AxGoalDetail.tsx#L170) · [브라우저 경계 검증](../../../frontend/e2e/admin-ax.spec.ts#L236) |
| R5 1초 기한 | PASS | 유효한 잔여 시간을 초 단위로 올림하고 실제 기한은 진입과 결과 저장에서 다시 검사한다. 750ms 남은 임대에서 읽기를 수행했으며, 기한 경과 후 저장은 거부되고 artifact가 생기지 않았다. 별도 만료 사례에서는 구매 서비스 호출이 0회였다. [시간 계산](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L103) · [결과 저장 조건](../../../backend/src/main/java/com/project/backend_api/ax/AxRuntime.java#L192) · [경계 검증](../../../backend/src/test/java/com/project/backend_api/ax/AxSalesMySqlTest.java#L470) |

**최종 실행 증거**

- Gradle 성공과 JUnit XML 5개를 대조했다. AX MySQL 13개, 브라우저 연동 fixture 1개, 구매 SQL 26개, DEMO 인가 4개, Chat 6개로 총 **50/50 PASS**이며 실패·오류·건너뜀은 모두 0개다. 초기 재작업 실행에서 자식 JVM 하네스가 실패한 기록도 보존됐다. 하네스 보정 후 대상 재실행과 전체 회귀가 모두 통과했다. [초기 실행](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1-run1.txt) · [JVM 대상 실행](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1-jvm-debug.txt) · [최종 Gradle 실행](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/backend-rework1-final.txt)
- 합성 브라우저 **10/10 PASS**, 실제 브라우저 **1/1 PASS**다. 실제 연동은 등록 202, 실행 기록·보고서·스냅샷 조회 200, DEMO 주문 1건·수량 2개·42,500원을 확인했다. 이 실제 브라우저 실행과 백엔드 fixture는 같은 연동 실행이다. [합성 Playwright](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-rework1-run1.txt) · [HTTP·MySQL·Next Playwright](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/browser-rework1-live.txt)
- 프런트 타입 검사·변경 경로 ESLint·Node 테스트 6개와 기본 Next 프로덕션 빌드가 통과했다. 빌드 출력에 `/admin/ax` 경로가 포함됐다. [정적 검사·Node 테스트](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/rework1-static-checks.txt) · [기본 Next 빌드](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/frontend/build-default-escalated.txt)

**검증 범위.** named lock은 단일 MySQL 서버에 귀속된다. 이번 관측은 구매 SELECT와 잠금 확인이 그 서버에 도달하는 격리 구성이다. 네트워크 분할·다중 writer 장애 전환·운영 데이터 복구는 검증 범위 밖이다. 운영 MySQL 배포 이력은 조회하지 않았고 V12는 격리 DB에 새로 적용했다. 기존 WIP 버전의 V12를 이미 적용한 환경은 Flyway checksum 이력을 별도로 확인해야 한다. [MySQL 8.4 잠금 함수](https://dev.mysql.com/doc/refman/8.4/en/locking-functions.html)

검수자가 수정한 파일은 이 보고서 한 건이다. 이번 재검수에서 열린 R1~R5 항목은 0건이다. 커밋·푸시·배포는 수행하지 않았다.
