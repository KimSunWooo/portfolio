# Autonomous AX M2 로컬 구현 및 검증

2026-12-13, `feat/autonomous-ax-m1`의 사용자 WIP `bde6715`와 보존한 M1 미커밋 작업을 기준으로 한다. 사용자 `진행`·`재개` 승인 범위에서 프로젝트 로컬 구현과 합성 환경 검증을 수행했다. **승인된 로컬 범위의 최종 독립 재검수는 PASS다.** 실제 단일 모델 업무 품질과 운영 적용을 완료한 것으로 해석하지 않는다.

후속 실제 어댑터와 평가 결과는 [M2 실평가 원본](M2_LIVE_IMPLEMENTATION.md)을 따른다. 이 문서의 mock-only 경계는 `a9b9dc7`로 저장한 이전 단계의 기록이다.

계약은 [M2_PLAN](M2_PLAN.md), 최초 FAIL 및 재작업별 판정은 [M2_REVIEW](M2_REVIEW.md), 재개 상태는 [작업 기록](../orchestration/tasks/AUTONOMOUS_AX_M2.md)에 관리한다. [M1 구현 원본](M1_IMPLEMENTATION.md)과 동결된 [설계 v3](DESIGN.md)는 이전 단계의 근거다.

## 제공하는 경로와 경계

| 구분 | 이번 구현 | 실제로 확인할 수 없는 범위 |
| --- | --- | --- |
| 자연어 접수 | 허용 문법으로 매출·기간·출처 해석, 누락 필드 보완, 사람이 확인한 후보로 M1 목표 생성 | 자유로운 범용 자연어 이해·동적 계획·재귀 작업 |
| 모델 실험 | 합성 입력과 Responses 형식 mock, 프로필 선택, 단일 읽기 도구 제안 검증, MySQL 비용/호출 원장 | 실제 provider 전송, 실제 모델의 Tool Calling·품질·가격·지연 |
| 기존 매출 업무 | 현재 TX의 생성 helper를 공유하며 기존 M1 worker·snapshot·보고서 경로 재사용 | 모델 실험과 M1 실DB oracle의 직접 연결 |
| UI | `/admin/ax`에 별도 자연어 접수 섹션 추가, 기존 날짜 선택식 등록 유지 | 운영 활성화·CMS 게시·메인 랜딩 변경 |

자연어 접수와 실제 M1 업무는 모델 호출 0회다. 모델 실험 클래스는 합성 fixture에서 구성하는 별도 경로이며 Spring 업무 API/worker에 자동 연결하지 않는다. 운영 VERIFIED 프로필은 빈 목록이고 외부 provider 전송 구현은 없다. mock 응답의 사용량·가격·지연은 합성 값이며 실제 측정값이 아니다.

## 접수·확인 계약

모든 경로는 `/api/admin/ax/goal-intakes` 아래다. POST에는 `Idempotency-Key`를 사용한다.

| 요청 | 성공 응답 |
| --- | --- |
| POST `{text}` | 201 · CLARIFY 또는 CONFIRMABLE 후보, 최초 서울 기준일·만료 시각 |
| GET `/{intakeId}` | 200 · 현재 접근 가능한 접수 상태 |
| POST `/{intakeId}/clarifications` `{version,fields:{from?,to?,source?}}` | 200 · 누락 필드만 보완한 새 version |
| POST `/{intakeId}/confirm` `{version,candidateHash}` | 202 · 기존 M1 `{goalId,rootTaskId,status,version}` |

공통 후보는 `intakeId,state,version,missing,typedCandidate,candidateHash,expiresAt,serverAnchorDate,clarificationCount,goalId,errorCode`다. 후보의 날짜·출처는 확인 화면에서 명시한다. 복수 출처 권한에 출처가 누락되면 임의로 선택하지 않는다. 예시 `지난주 매출을 보고해 줘`는 최초 기준일의 직전 월~일과 출처 보완 후보를 만든다. 명확한 요청도 확인 전에는 목표·구매 집계·모델 호출이 없다.

- 전체 문자열이 허용 업무·날짜·출처·요청 표현 문법을 통과해야 한다. SQL·명령 실행·외부 발송 등의 복합 지시에서 허용 부분만 추출해 실행하지 않는다.
- 엄격한 UTF-8·JSON 필드/중복 검사, NFC·공백 정규화, 1–500 코드포인트·2KiB 제한과 개인정보/비밀 패턴 차단을 적용한다. 요청 원문은 접수 처리에만 사용하며 HMAC·정형 필드·안정 오류만 저장한다.
- 사용자당 최근 60초 10건, 보완 최대 3회, 최초 접수부터 절대 15분 TTL이다. 재전달은 추가 접수 quota를 소비하지 않고 보완·재전달·자정 경과로 기준일이나 만료가 연장되지 않는다. 기간·미래 날짜 제한은 M1의 최대 31일 계약을 따른다.
- 현재 DB ADMIN·소유자·최초 epoch/정책/출처를 확인한다. 권한/정책 변경은 후보 폐기와 `POLICY_CHANGED`이며 비소유 대상은 404다. 기존 session_epoch의 보수적 위임·직접 역할 변경 계약은 M1과 동일하다.
- 성공 및 유효 업무 거부의 멱등 지문·결과를 보존한다. 같은 키·같은 본문은 원 결과, 다른 본문은 409다. 인가·TTL은 재생보다 우선하며 일시 DB 실패는 트랜잭션 롤백 뒤 같은 키로 재시도할 수 있다.
- confirm은 기존 독립 TX 생성 진입점을 중첩 호출하지 않는다. 현재 TX helper에서 goal/root/감사 생성과 접수 CONFIRMED·goal 연결·영수증을 함께 커밋한다. 경쟁하는 확인 키도 한 목표만 만든다.

프런트는 각 단계의 미확정 POST 본문·키·version을 메모리에 보존하여 응답 유실/503에 같은 요청을 재전달한다. 후보 충돌은 최신 후보를 읽은 후 다시 명시 확인을 받는다. 주체 변경·권한 소실·만료 때 후보와 요청을 폐기하며 원문을 브라우저 영속 저장소에 기록하지 않는다.

## 영속화와 정리

V13 `ax_intake_quota`, `ax_intake`, `ax_intake_receipt`는 접수 quota·후보·명령 영수증을 추가한다. V14 `ax_model_account`, `ax_model_dispatch`, `ax_model_no_profile`는 합성 모델 실험의 사용자/root 계정·예약/정산·무적격/고정 결정 이력을 추가한다. 기존 V12는 M2 시작 시점의 원문을 보존했다.

접수 정리는 기본 60초 주기로 제한된 batch를 처리한다. API는 정리 주기를 기다리지 않고 기한을 검사한다. 단기 후보·응답을 정리하고 만료+24시간에 후보 중간 자료를 제거하며, 별도 명령 지문·참조는 30일 후 정리한다. 정리 backlog와 예정 시각을 로그로 관찰한다. 기한이 지난 키를 새 접수로 재생성하지 않는다.

모든 새 migration은 가산형이다. 기능이 꺼져 있어도 Flyway migration 자체는 적용 대상이다. WIP V12 또는 중간 V13/V14를 이미 적용한 DB는 실제 checksum·스키마·데이터 이력을 확인해야 한다. 자동 repair·운영 SQL·테이블 삭제는 수행하지 않았다. 운영 rollback은 새 접수 차단·진행 중 M1 물리 조회 drain 확인·기능 비활성화/이전 호환 앱 복귀를 검토하며, 가산 원장은 보존한다.

## 합성 모델 실험의 안전 경계

`ax/model/`은 ModelPort·ResponsesMock·ModelProfiles·ModelLedger·ModelExperiment·ModelBudget을 포함한다. 서버가 만든 typed 목표·출처·도구 schema·예산·기한만 받는다. 단일 function_call, call_id, 추가 필드 금지·enum/날짜·기간/출처 귀속을 확인한 뒤 허용된 읽기 projection만 처리한다. 잘림·거절·지원하지 않는 도구·오류는 정형 사유로 남기며 모델이 목표 상태·권한·최종 PASS를 결정하지 않는다.

프로필은 역할/난이도/위험, 검증·가격·정책 버전과 만료, schema/tool, 데이터/리전, 문맥·출력·동시성의 관측 구간, 큐+p95+기한 및 로컬 메모리 여유로 적격성을 판단한다. UNKNOWN은 제외한다. COST/LATENCY의 정렬과 tie-break는 결정적이며 LOCAL_ONLY의 원격 우회는 허용하지 않는다. 이 판단에 쓴 프로필 값은 이번에는 합성 fixture다.

원장은 사용자→root 순서로 잠그고 호출·입출력 토큰·금액의 spent/held/debt·슬롯과 현재 권한 세대·기한을 검사한다. 요청의 실험 예산과 계정 상한을 함께 적용하고 전송 직전에 재검사한다. NULL usage와 원격 종료 불명의 timeout을 0으로 정산하지 않는다. 미전송 증빙과 일시 장애 분류를 분리하며, 허용된 fallback도 최대 1회다. 늦은 비용 영수증은 업무 재실행 권한을 부여하지 않는다.

최초 검수는 R1–R7 FAIL이었다. 1차 재검수에서 R1의 후보 목록 변경 후 결과 재생과 R5의 crash 이후 명시적 종료 사유가 남아 2차 재작업을 진행했다. 정확한 수용 조건·동결 소스·검증 결과와 최종 판정은 [검수 원본](M2_REVIEW.md)에 관리한다. 초기 통합 80/80 실행 성공을 독립 품질 PASS로 승격하지 않았다.

## 실행 증거

원본 폴더는 [M2 검증 자료](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-implementation/)다. 초기 실행 실패와 각 재작업 결과는 합산하지 않는다.

| 항목 | 현재 관측 |
| --- | --- |
| 프런트 정적·단위 | typecheck·변경 ESLint·Node 6/6 PASS |
| 기본 Next 프로덕션 빌드 | `.env` 없는 물리 의존성 복사본, 종료 0·`/admin/ax` 생성 |
| 합성 브라우저 | 첫 실행 21/22의 label 선택자 1건 보정 후 22/22, 종료 0. 제품 소스 해시 동일 |
| 실제 HTTP → MySQL → worker → Next | 새 합성 fixture 각각 1/1. intake201·clarify200·confirm202·trace/report/snapshot200, 확인 전 업무 없음, 직접 typed POST 0. DEMO 주문1·수량2·42,500원 |
| 최초 통합 | 80/80 실행 PASS, 독립 검수는 R1–R7 FAIL |
| 최종 변경 영역 시험 | 36/36 PASS, 실패·오류·스킵0. 모델unit6·MySQL16, 접수migration1·HTTP13 |
| 소스 동일 회귀 재사용 | 1차 통합88/88 중 문법5·M1 13·구매26·DEMO4·Chat6의54건. 최종타깃과합산중복없음 |
| 최종 독립 검수 | PASS · 최초7건 FAIL→1차2건 잔여FAIL→2차PASS, 열린 필수 지적0 |
| 실제 provider·모델 paired 품질/비용/지연 | BLOCKED · 실제 비용/전송 승인과 검증된 프로필 부재 |
| 모델 실험과 M1 실DB oracle 직접 연결 | NOT_TESTED · 합성 실험의 정형 기대값 비교와 구분 |
| 운영 migration/rollback·DB failover·지속부하·실사용 절감률 | NOT_TESTED |

실제 브라우저 1건과 backend browser 지원 fixture 1건은 같은 실행의 양측 관측이다. 반복 실행 두 번을 독립 품질 표본 2개로 세지 않는다. 기존 전체 저장소 테스트를 모두 실행했다는 의미가 아니다.

## 변경 경로와 로컬 사용

- backend `ax/AxIntake*`, `ax/intake/`, `ax/model/`, 현재 TX의 목표 생성 helper, 인가 helper·접수 전용 401·AX 503 경계, V13/V14 및 관련 테스트.
- frontend `AxIntakeForm.tsx`, `axIntakeApi.ts`, `admin/ax/page.tsx`의 연결, 별도 `admin-ax-intake.spec.ts`.
- M2 계획/검수/구현·PM 상태·중앙 문서·통합 TXT. 기존 사용자 미커밋 변경은 보존한다.

개발 전용 DB에서 migration을 확인하고 `app.ax.enabled=true`와 `app.ax.intake-enabled=true`를 함께 설정한다. 관리자 `/admin/ax`에서 자연어 후보를 검토한다. `app.ax.intake-enabled=false`가 기본값이다. 모델 실험에는 운영 활성화 옵션이나 실제 provider 진입점을 제공하지 않는다.

backend의 전체 회귀 명령은 다음과 같다. 마지막 수정은 모델/V14에 한정되어 이 중 모델·접수migration·접수MySQL의36건만 재실행하고 나머지 소스 동일54건은 1차 통합 근거를 재사용했다. Docker·loopback 및 기존 Java 21 의존성이 필요하다. 브라우저 지원 fixture는 별도의 새 빈 `AX_M2_BROWSER_FIXTURE_DIR`와 동시 runner가 필요한 실행이므로 이 명령의 분모와 구분한다.

```bash
./gradlew test --no-daemon --rerun-tasks \
  --tests '*AxModel*Test' --tests '*AxIntakeSyntaxTest' \
  --tests '*AxIntakeMigrationTest' --tests '*AxIntakeMySqlTest' \
  --tests '*AxSalesMySqlTest' --tests '*PurchaseAnalyticsSqlMySqlTest' \
  --tests '*DemoPurchaseAnalyticsAccessTest' --tests '*AdminAiChatServiceTest'
```

frontend는 `npm run typecheck`, `npm test`, `npm run build`, 로컬 Next 대상 `npx playwright test e2e/admin-ax.spec.ts e2e/admin-ax-intake.spec.ts`를 사용한다. `.env` 없는 격리 실행에 사용한 runner 원본과 당시 절대 경로는 검증 폴더에 보존한다. 재현 시 새 fixture 경로를 사용하고 완료 marker·실제 계정·운영 환경변수를 복사하지 않는다.

## 남은 단계

실제 단일 모델 비교에는 provider/합성 송신 범위·리전·비용 상한 승인, 실제 어댑터 계약 검증과 동결된 역할별 품질·가격·p95 프로필이 필요하다. M1 고정 흐름과 동일 oracle·합성 데이터·질문·인수 기준을 사용한 paired 평가를 먼저 실시한다. 이번 mock 결과로 실제 모델이나 비용 절감률을 확정하지 않는다.

M3 재귀, 승인/발주, RAG·하이브리드 적용은 착수하지 않았다. h11 음성 오출처6/12 품질 FAIL·운영 보류는 유지한다. Git commit/push/merge와 운영 배포는 이번 작업에서 수행하지 않는다.
