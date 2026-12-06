# 구축 작업 기록

- ID: portfolio-orchestration-setup
- 상태: COMPLETED (프로젝트 로컬 구축·검증 범위)
- 요청: App Studio 읽기 전용 참조, 5역할·기존 접두어·모델/상태/재개/검수 workflow 구축
- 기준 Git: `cf13f85268c8a1689cb6a3ba810a8ae4949e2c61`, 현재 변경 미커밋
- 시작: 2026-12-05 Phase 0, 종료 문서 기준: 2026-12-07. 실모델 UTC 시각은 JSON 원본을 따른다.
- 담당: 메인 PM; 조사 Inspector/구현 Developer/별도 Reviewer. 파일 소유권 분리·최대 2개 병렬·재귀 위임 금지.
- 모델: [정책](../MODEL_POLICY.md)과 [실제 5역할 헤더](../VALIDATION.md) 참조. 주 세션의 기존 모델은 유지.
- 승인: 프로젝트 로컬 변경과 기존 ChatGPT 인증의 fixture 검증. 운영·새 유료 API·외부 provider·App Studio·전역 config·기존 Combo 변경 승인 없음.

## 완료와 증거

기존 구조 조사, 5역할/4호환 TOML, 실제 모델 실행, 접두어 분류, 상태·증거·동시성·재개·fallback 분기, offline 29건 및 실제 5역할 도구/독립 세션 검증, 마지막 fixture 경계의 독립 검수 PASS.

근거는 [VALIDATION](../VALIDATION.md), `tmp/orchestration-validation/offline-tests-final.txt`, `verified-role-summary.json`, `final-integrity.json`, 연결된 `tmp/orchestration-runs/`와 smoke 작업 JSON이다. 전체 서비스 상태는 기존 CURRENT_STATE의 단일 원본을 유지한다.

## QA 이력

초기 FAIL → 1차 재작업 FAIL → 2차 재작업 후 fixture 항목 잔존 BLOCKED로 자동 수정을 중단했다. 새 사용자 계속지시에 따라 남은 항목 하나만 재작업했다. Reviewer 재시도는 계정 사용량 제한으로 NOT_TESTED였고, 다음 사용자 재개에서 같은 역할이 검사해 PASS를 판정했다. 실패·미검증 probe는 보존했다. 이 네이티브 QA 이력과 개별 smoke JSON의 CLI 재작업 카운터를 혼동하지 않는다.

## 남은 범위와 다음 작업

- BLOCKED: OmniRoute 역할별 실제 모델/Combo 연동. 조사 시 서버 미기동, 외부 변경·소스 전송 범위 승인 필요.
- NOT_TESTED: IDE 전체 접두어 입력, 실제 provider 장애/fallback별 도구, 읽기 역할의 별도 고의 쓰기 시험, 운영 CMS 게시(이번 검증 범위에서 금지).
- 기존 서비스 검색 개선·운영 하이브리드 활성화는 별도 ROADMAP 작업.
- 다음 권장 단계는 로컬 변경 검토 후 별도 사용자 요청에 따른 커밋, 또는 허용 범위가 확보된 연동 항목의 별도 task 생성.

커밋·push·merge·배포는 수행하지 않았다. 새 미완료 작업을 시작해도 이번에 완료한 모델 검증·분석을 무조건 반복하지 않는다. Git 제외 근거 파일이 없는 다른 PC에서 JSON만 보고 검증을 재현했다고 보고하지 않는다.
