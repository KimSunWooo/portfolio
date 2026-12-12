# Autonomous AX M1 구현

- ID: autonomous-ax-m1
- 상태: IN_PROGRESS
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
