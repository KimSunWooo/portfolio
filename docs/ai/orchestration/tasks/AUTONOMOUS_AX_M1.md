# Autonomous AX M1 구현

- ID: autonomous-ax-m1
- 상태: COMPLETED (M1 로컬 구현·격리 검증·독립 재검수 PASS, 재작업1/2회)
- 시작 기준: main `05b2a25230da2449968e5c68261182541900caee`; 기존 설계/중앙 문서 미커밋 변경은 보존한다.
- 사용자 승인: 설계 v3 PASS를 바탕으로 범위·마이그레이션·회귀/복구 계획 검토 후 중대한 충돌이 없으면 M1 구현·격리 검증 진행. 운영 DB·배포·commit/push·M2 이후 기능은 범위 밖이다.
- 설계: DESIGN SHA256 `8b0fd093cd5bdc991f86b1f0998fc569dd5ea7057fd1a894b640bd523e6bec00`, 독립 R1–R6 종결. 설계를 반복하지 않는다.
- 담당/소유: Developer backend·V12·MySQL/HTTP 검증 runner·M1_PLAN; 별도 Developer frontend AX 화면/API client/프런트 검증; PM 상태/기존 문서; 별도 Reviewer 최종 검수. 동시 최대2개 독립 역할, 재귀 위임 없음.
- 범위 검토: [M1_PLAN](../../autonomous-ax/M1_PLAN.md). root1·고정 매출 보고·모델0·attempt3·절대기한90초 이내·31일 이내 기간. 기존 구매 집계 단일 스냅샷과 정형 oracle. 기본 `app.ax.enabled=false`.
- 마이그레이션: 다음 번호 V12 확인. AX 상태/시도/호출/보고서/checkpoint/audit/멱등 명령의8개 테이블과 프로세스 공통2행 실행 슬롯의1개 테이블을 가산한다. M2 intake/모델·M3 재귀·M4 승인/발주 테이블은 선행 생성하지 않는다. 롤백은 비활성·이전 앱 호환·테이블 보존이다.
- 인가: JWT+현재 DB ADMIN·owner·등록 위임 generation 검사, DEMO principal 거부. 기존 session_epoch는 권한 전용 epoch가 아님을 명시하고 로그아웃/직접 SQL 역할 변경의 처리/한계를 기록한다.
- 검증 계획: 전용 합성 MySQL·실제 HTTP·UI, 출처/기간/금액/빈 결과, 역할 회수·교차 사용자, 멱등 요청·동시 claim·2~5 요청, snapshot 재사용·재시작·늦은 fence·실패 한도, pause/resume/cancel·terminal 재실행 금지와 기존 구매/Chat 회귀. 실제 실행 전 PASS 처리하지 않는다.
- 근거 경로: `tmp/work-comparisons/2026-12-13-autonomous-ax-m1-implementation/`, 명령/종료코드·분모·원시 결과·미검증 사유를 최소 기록한다. 실제 토큰/비용은 제공되는 값만 기록한다.
- 독립 검수: 구현 완료 후 Developer와 별도 Reviewer가 확인한다. FAIL 재작업·재검수는 최대2회, 이후 필수 FAIL은 BLOCKED로 중단한다.
- 기존 h11: 음성 오출처6/12 품질 FAIL·운영 보류 유지. M1은 RAG/모델과 독립이며 검색 설정/근거 원본을 변경하지 않는다.
- 재개 기준: 사용자가 WIP를 `feat/autonomous-ax-m1`의 `bde6715`에 저장·원격 반영한 상태에서 재개했다. 재개 시 작업 트리 clean이며 이 에이전트가 commit/push를 실행한 것은 아니다. 기존 설계 기준05b2a25와 구현 WIP 기준을 구분한다.
- 기존 실행 근거: 백엔드 최종45/45(AX MySQL8+실 브라우저 fixture1+구매/Chat36), 프런트 Node6/6·합성 Playwright7/7·실 HTTP→MySQL→worker→Next1/1을 이전 실행에서 확인했다. 실패/스킵0. 실제 JVM 강제종료는 미실행이며 DB lease 만료·독립 JDBC 런타임 교체를 검증했다.
- 1차 검수 진행: 테스트 PASS와 별개로 정지/취소 drain·커서 결속·일시 DB 장애503·프런트 ACK 보존·1초 deadline의 추가 반례를 발견했다. 독립 보고서 작성 후 첫 재작업으로 묶어 처리한다(현재 정식 재작업0/2).
- 빌드 재개: 기존 webpack 대체 빌드는 main의 homeData.mts 로더 오류, 기본 Turbopack 격리 시도는 node_modules 외부 symlink 오류였다. 제품의 무관 코드를 바꾸지 않고 .env 없는 물리 의존성 복사본으로 기본 next build를 확인 중이다. 아직 빌드 PASS로 기록하지 않는다.
- 1차 검수 확정: [M1_REVIEW](../../autonomous-ax/M1_REVIEW.md)는 R1 drain/조회 진입, R2 서명 커서, R3 일시 DB 장애503, R4 UI 원 명령 보존, R5 subsecond 기한의5건을 FAIL로 판정했다. 동일 인수 기준으로 backend·frontend에1차 재작업을 요청했다.
- 재작업 구현: MySQL 조회 물리 세션의 invocation 전용 named lock을 실행권 종료 증거로 결속하고 PAUSING/CANCELLING 동안 슬롯을 보존한다. 주체/조건/만료 서명 커서, AX 전용503, 남은 기한 올림·절대 저장 기한, UI의503 후 원 멱등 요청 보존을 추가했다. 실제 테스트·최종 검수와 분리해 기록한다.
- 현재 검증: 프런트 타입/변경 lint/Node6와 새 합성 브라우저10/10 종료0. 물리 node_modules와 .env 없는 복사본의 기본 Next Turbopack build 종료0(`frontend/build-default-escalated.txt`). backend 최초 재작업은48/49 PASS·JVM 하네스 시작1건 실패였으며 클래스패스를 보정한 실제 JVM 강제종료/재시작 타깃은 종료0이다. 전체 최종 회귀 및 새 실제 UI 연결은 대기 중이며 최종 PASS로 기록하지 않는다.

## 최종 완료 기록 — 2026-12-13

- 최종 독립 재검수 PASS: R1–R5 열린 지적0, 추가 재작업 불필요. 최초 FAIL 및 중간 실패 기록은 위 이력과 M1_REVIEW에 보존한다.
- 최종 검증: Gradle 종료0·50/50, 실패/오류/스킵0. AX MySQL13 + live fixture1 + 기존 구매/Chat36. 물리2세션/2슬롯 drain·실 JVM exit137→대체 JVM exit0 확인.
- 프런트: 합성10/10·실제 HTTP/MySQL/Next1/1 종료0, 타입/변경lint/Node6 및 기본 Next build 종료0. backend fixture와 실제 브라우저는 같은 연동 흐름이다.
- 정리: 최종 Testcontainers 전용6개 ID 조회 종료0·잔존0. backend 동결12파일 SHA 검증 종료0. 제품 검증 이후에는 문서·상태·증거 인덱스만 갱신했다.
- 원본: [M1_IMPLEMENTATION](../../autonomous-ax/M1_IMPLEMENTATION.md), [M1_REVIEW](../../autonomous-ax/M1_REVIEW.md). 증거는 지정 tmp 폴더의 backend-rework1-verification.json·최종로그·frontend 로그를 따른다.
- 담당 실행: backend Developer / frontend Developer → 별도 security_reviewer. 역할 모델 설정은 각 세션에서 상속한 설정이며 실제 사용량/비용·정확한 개별 시작종료 시각은 별도 미수집(NOT_AVAILABLE), 추정하지 않는다. 구현 파일/범위는 원본의 변경 파일 표와 manifest에 기록한다.
- 남은 운영 조건: V12 WIP 기적용 DB checksum 확인, 직접 역할 변경 epoch 계약, 단일MySQL named lock의 failover/분리읽기 재검증, 장기 보존·지속부하·운영 롤백은 NOT_TESTED.
- 다음 작업: 사용자 승인 후 M2 범위·실제 모델/데이터 전송/품질·예산 기준 확정. h11 품질FAIL·운영 보류 유지. M2+ 선행 구현 없음.
- Git: 기준 bde6715, feat/autonomous-ax-m1의 재작업·최종 문서 미커밋. 이 재개 작업에서 commit/push/merge/배포 미실행. 외부 사용자 WIP 저장과 구분한다.
- PM 마감 검증: JUnit XML5개 직접 합계50/실패0, backend12파일 및 최종소스manifest 일치, 설계/AS-IS 동결 SHA 일치, 문서 로컬 링크 누락0, git diff --check 종료0, 대상 테스트 프로세스 관측0. `final-verification.json`과 `implementation-and-verification.txt`에 저장했다.
