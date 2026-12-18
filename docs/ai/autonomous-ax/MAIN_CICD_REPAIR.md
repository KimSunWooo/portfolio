# AX main CI/CD 실패 복구

## 실패와 원인

PR #15 병합 커밋 `f686386dce5d1e6a8665da9070f109194b3d4bec`에서 [배포 워크플로](https://github.com/KimSunWooo/portfolio/actions/runs/50201412930)의 백엔드 단계는 355건 중 315 통과, 31 실패, 9 스킵을 기록했다. `verify-deploy`와 `frontend-checks`는 성공했다. 백엔드 검증이 실패해 `build-and-push`와 `deploy`는 건너뛰었다.

AX 복구 시험 28건은 기본 로컬 시험의 fixture가 실제 실험 폴더의 파일을 읽으면서 실패했다. 로컬에는 두 지점의 `evaluation-gate.json`과 `source.sha256`가 있었지만 `tmp/` Git 제외 규칙으로 체크아웃에는 없었다. 파일 미존재는 유료 후보의 거부를 확인하는 의도된 입력이 아니라, 루프백 테스트 준비 단계의 외부 의존성에서 발생했다. 추가로 세 Flyway 테스트가 V11에서 이력이 끝난다고 단언하여, 정상 적용된 V12~V14에도 실패했다. 두 원인은 [기존 통합 사전 검증](MAIN_INTEGRATION_AUDIT.md)에도 기록돼 있다.

## 변경 범위

- 기본 AX 회귀는 임시 디렉터리의 합성 부모·자식 원장과 게이트, 증거 및 소스 해시를 사용한다. 시험 전용 모드와 경로를 사용한다. 실제 유료 평가 진입점은 기존 opt-in과 고정 증거 해시 검사, 승인 파일과 예산 검증을 유지한다. 수정 전 실제 증거 및 사용량은 보존한다.
- Flyway 테스트는 명시적인 V1~V14 이력과 기존 스키마 조건을 대조한다. 신규 AX 15개 테이블의 컬럼과 주요 인덱스·외래 키·강제 CHECK 제약을 확인한다. 빈 DB 초기화, V11에 남아 있는 장바구니·사용자·상품·프로젝트 데이터 보존, V14로 업그레이드, 재호출·재기동을 검사한다. 적용된 SQL에는 변경이 없다.
- PR 브라우저 목록에 두 모의 AX 화면 스펙을 연결했다. PR과 배포 워크플로에서 백엔드 필수 스위트 실행 여부를 확인한다. 운영 프런트에 이미 적용한 카드 복원과 www 리디렉션은 `8e75db4`의 두 파일과 동일하게 복원했다. 홈 브라우저 시나리오에서 두 카드를 확인하고 쇼핑몰 이동을 검증한다.

## 운영 실행 경계

M1에는 MySQL로 상태와 복구 기록을 관리하는 고정 매출 보고, 관리자용 목표·작업·결과 API가 포함된다. Intake API와 정리 작업은 AX와 Intake 플래그가 모두 참일 때 등록된다. AX 목표, 실행 워커와 관리 인가는 AX 플래그를 따르며 기본값은 비활성이다. 관리자 범위와 요청 소유자·세션 세대를 검사한다. 모델 실험 및 실제 공급자 어댑터는 명시적인 평가 경로를 사용하며 운영 Spring 컴포넌트로 자동 등록되지 않는다. 실험의 승인·예산·중복 요청·유한 재시도 검증은 합성 회귀와 실제 평가의 범위를 구분한다.

## 로컬 검증

기준 커밋의 Git 아카이브에 수정 파일을 복사한 뒤 일치 여부를 검사했다. 격리 소스 루트에 `.env`와 `tmp`가 없었고 백엔드 기본 회귀에서 AX·Intake를 비활성으로 고정했다. 최초 아카이브에는 일부 변경이 전달되지 않아, 반영 파일을 바이트 단위로 대조한 후보를 다시 만들었다.

| 검증 | 결과 | 근거 |
| --- | --- | --- |
| 기존 실패 6개 클래스 집중 실행 | PASS | Gradle 종료 0, 39건 중 36 통과·3 opt-in 스킵. 혼합 스위트의 루프백 5건 통과. `verified-gates/1-targeted-junit/` |
| 실제 과거 증빙 재검사 | PASS | `AX_M2_VERIFY_HISTORICAL_EVIDENCE=true ./gradlew test --tests '*AxArchivedRecoveryEvidenceTest'` 종료 0. 고정 SHA 26개 및 해시 목록 101→121개를 읽기 전용으로 대조했다. |
| 별도 세션 독립 검수 | PASS | 실제 승인·비용 경계, 오프라인 행위 검증, 스키마 계약, 배포 회귀 검사와 운영 기능 플래그를 검토했다. |
| 프런트 lint·typecheck·단위 시험 | PASS | `npm run lint && npm run typecheck && npm test` 종료 0. 단위 24건 통과, lint 경고 있음. |
| AX 전체 회귀 | PASS | `./gradlew test --tests '*ax.*' --rerun-tasks` 종료 0. 162건 중 152 통과·10 스킵. `verified-gates/2-ax-all-junit/` |
| 백엔드 전체 및 필수 스위트 | PASS | Java 21, `./gradlew clean test --stacktrace` 종료 0. 356건 중 346 통과·10 스킵. 기존 스킵 9건과 신규 실제 증빙 opt-in 1건. XML 필수 스위트 검사도 통과. `verified-gates/3-backend-full-junit/`, `required-suites.log` |
| 백엔드와 프런트 빌드 | PASS | `./gradlew build`와 Node 20 이미지에서 `npm run build` 종료 0. `verified-gates/4-backend-build.log` |
| 브라우저 | PASS | 격리 MySQL·Redis, verify 프로필, 모의 Responses 서버에서 34건 통과. AX 화면은 모의 HTTP 응답으로 검증했다. 첫 실행의 계정 파일 경로를 CI와 동일한 형제 디렉터리 배치로 맞춘 뒤 전체를 재실행했다. `browser-tests.log` |
| 배포 로직 | PASS | `bash ops/tests/run-deploy-checks.sh` 종료 0. Blue-Green 슬롯 전환과 실패 복구·보존 검증. |

새로운 유료 모델 평가와 하이브리드 품질 재평가는 이번 회귀 범위에서 실행하지 않았다. 기존 하이브리드 품질 FAIL 및 운영 적용 보류를 유지한다.

로컬 실행 증거는 `tmp/work-comparisons/ax-main-cicd-repair/`에 있다. [작업 상태](../orchestration/tasks/AX_MAIN_CICD_REPAIR.md)

## GitHub Actions 및 운영 확인

`main`의 `2a3e9a96019eef5e97f640d0863fde06633f3546` 푸시로 [CI/CD 실행 50207256930](https://github.com/KimSunWooo/portfolio/actions/runs/50207256930)이 시작됐다. `verify-deploy`, `frontend-checks`, `backend-tests`, `build-and-push`, `deploy`가 모두 성공했다. GitHub JUnit에서도 356건 중 346 통과·실패 0·스킵 10을 확인했다. 워크플로는 11:10:47부터 11:23:28까지 12분 41초, EC2 배포 작업은 11:21:25부터 11:23:27까지 2분 2초가 걸렸다(KST).

| 운영 항목 | 판정과 근거 |
| --- | --- |
| Blue-Green 전환 | PASS. Green 8082에서 Blue 8081로 전환했고 기존 Green은 중지 상태다. Nginx 활성, 프런트 SSR이 Blue를 향하며 프런트·백엔드 이미지 태그가 모두 배포 SHA와 일치한다. 같은 Redis 컨테이너가 유지됐다. `production-remote.json` |
| MySQL 마이그레이션 | PASS. 활성 백엔드의 시작 로그에서 V12·V13·V14 실행과 최종 V14 적용을 확인했다. 시작 오류 0건, 내부 `/api/products` 200. |
| 홈·커머스·게시판·AX 화면 | PASS. 홈, 상품 상세·목록, 장바구니와 결제 진입 화면, 게시판, 로그인, AX 관리자 경로 200. 1440px 두 열, 390px 한 열에서 대표 카드 2개를 확인했다. `production-http.json`, `production-layout.jsonl` |
| CORS와 접근 제어 | PASS. www 로그인 URL 307과 경로·쿼리 보존, 대표 호스트 로그인 preflight 200, 비인증 장바구니·주문·AX 목표 API 403. 운영 AX 및 Intake는 플래그 기본 비활성이다. |
| 직접 운영 계정 로그인 및 쓰기 업무 | NOT_TESTED. 관리자 로그인은 기존 세션 세대를 변경하므로 배포 점검은 읽기 전용으로 수행했다. 관리자 로그인·권한과 기존 주문 동작은 격리 회귀로 검증했다. 운영 실주문·결제·AX 실행·실제 모델 평가와 운영 DB 직접 조회는 이번 검증 범위에서 실행하지 않았다. |
