# Portfolio main 통합 사전 검증

2026-12-14 KST. `git ls-remote --heads origin`에서 19개 원격 head를 확인했다. 기준 main은 `05b2a25230da2449968e5c68261182541900caee`, AX 후보는 `d5bbd4de2e5119b0e5b649bf1c78ca36043686dc`다. AX 후보는 main 이후 7커밋, 132파일(+20,425/−3)이다. **독립 검수 FAIL, 현 SHA의 병합·배포 보류**다. 사용자 승인 범위는 검증까지이며 유료 API, 병합, push, 배포, 브랜치 삭제는 0회다.

## 원격 브랜치별 판정

뒤/앞은 `git rev-list --left-right --count origin/main...origin/<branch>`다. 조상은 커밋의 포함 여부이며, 이후 main 변경이 그 기능의 구현을 교체했을 수 있다. 동일 트리 두 건은 `git rev-parse <commit>^{tree}`로 검증했다.

| 원격 브랜치 | main 대비 뒤/앞 | 판정과 선행 조건 |
| --- | ---: | --- |
| `main` | 0/0 | 비교 기준 |
| `chore/codex-project-config` | 15/0 | 반영 완료. 추가 통합 불필요 |
| `chore/untrack-community-post-data` | 49/1 | 내용 반영 완료. `702caff`와 main의 `2c5c4fc` 트리 동일 |
| `develop` | 87/0 | 반영 완료. 추가 통합 불필요 |
| `docs/portfolio-positioning-20261011` | 84/1 | 미반영 `f606547`. README 전체 병합 보류. 직무별 탐색 안내만 최신 문서에 맞춰 선별 |
| `feat/admin-ai-chat` | 38/0 | 반영 완료. 추가 통합 불필요 |
| `feat/autonomous-ax-m1` | 0/7 | 핵심 미반영 후보. 아래 CI·회귀·비활성 UI 해결 및 재검수 후 병합 심사 |
| `feat/home-layout-alignment` | 26/0 | 반영 완료. 추가 통합 불필요 |
| `feat/intro-carousel` | 59/0 | 반영 완료. 현 CMS 랜딩 동작은 브라우저 회귀로 확인 |
| `feat/order-dashboard-stock-sync` | 34/0 | 반영 완료. 추가 통합 불필요 |
| `feat/order-planning-annual-demo` | 35/0 | 반영 완료. 추가 통합 불필요 |
| `feat/redis-ai-conversation-store` | 22/0 | 반영 완료. 추가 통합 불필요 |
| `fix/admin-ai-purchase-period` | 20/0 | 반영 완료. 추가 통합 불필요 |
| `fix/cache-wiring-flyway-v11` | 48/3 | 내용 반영 완료. `c6857c3`와 main의 `90c040f` 트리 동일. 최신 main의 후속 E2E·CI 변경을 유지 |
| `fix/ci-demo-orders` | 62/0 | 반영 완료. 추가 통합 불필요 |
| `fix/ci-flyway-legacy-schema` | 60/0 | 반영 완료. 추가 통합 불필요 |
| `fix/community-publication-order` | 19/0 | 반영 완료. 추가 통합 불필요 |
| `review-improvements-20261114` | 47/1 | 미반영 `343e579`. 34파일 중 9개가 main 후속 변경과 겹친다. 기능별 이식과 독립 회귀 선행 |
| `work/hybrid-search-validation` | 4/0 | 반영 완료. 검색 품질 FAIL과 운영 활성화 보류는 별도 |

`343e579`의 우선 선별 후보는 `DemoOrderService.listMine`의 N+1 개선과 MySQL 시험, 구매 분석 파서의 날짜·범주 검증, 쇼핑 URL 필터·정렬과 단위 시험, 커뮤니티 링크와 삭제 버튼 분리다. Redis 세대 키 변경과 결제 락 변경은 각각 구·신 인스턴스 공존과 별개 결제 요청의 직렬화 영향 확인이 필요하다. 최신 CMS와 게시 순서가 겹치는 홈·헤더·게시판 파일은 최신 구현 위에서 변경 단위로 검토한다.

## 핵심 통합 차단과 독립 판정

1. **기존 마이그레이션 회귀 3건 FAIL.** `CartSyncFlywayExistingSchemaTest:105`는 이력 0–11, `CartSyncFlywayMigrationTest:58`은 11건, `ProdProfileExistingSchemaStartupTest:206`은 V11 뒤 행 없음으로 고정돼 V14 적용을 실패 처리한다. main의 동일 세 클래스는 5건 PASS다. 현재 데이터·기존 스키마 보존 검사를 유지하면서 V12–V14의 순서, 성공 상태, 추가 객체를 단언해야 한다.
2. **깨끗한 체크아웃의 AX 테스트 FAIL.** `AxMetadataRecoveryTest:88`의 단일 재현은 `source.sha256` 부재로 1/1 FAIL이다. 다른 기본 실행 사례에도 Git에 없는 `recovery.py`와 기존 평가 증거 참조가 있다. 합성 fixture와 무키 실행 도구를 CI에서 재현 가능하게 만들고 역사 원장 및 지역 파일 참조를 기본 테스트에서 분리해야 한다.
3. **PR 브라우저 목록 FAIL.** `.github/workflows/pr-checks.yml:205`의 스펙 8개와 실제 10개를 비교하면 `admin-ax.spec.ts`, `admin-ax-intake.spec.ts`가 누락되어 실행 전 종료 1이다. 두 스펙과 필요한 무키 fixture를 CI에 포함하고 목록 정합 검사를 유지해야 한다.
4. **AX off UI 경고.** 백엔드 컨트롤러·워커·정리 작업은 플래그에 따라 등록된다. `frontend/src/app/admin/layout.tsx:111`은 정식 관리자에게 AX 링크를 노출하고 이동 시 페이지가 API를 요청한다. 비활성 시 메뉴와 직접 URL의 일관된 동작을 확인해야 한다.

별도 Reviewer는 원시 JUnit 69개, 복제 테스트 실패, 워크플로 목록, 격리 마이그레이션 및 브라우저 로그를 독립 대조했다. 결론은 현 후보 FAIL이다. 구현 보완과 재검수는 별도 작업이다.

## 실행 검증

| 항목 | 결과 | 근거와 범위 |
| --- | --- | --- |
| 전체 백엔드, AX 기본 비활성 | **FAIL** | `APP_AX_ENABLED=false ./gradlew test bootJar --offline --no-daemon --console=plain --rerun-tasks`, 실제 키와 실행 opt-in 환경 제외. 69 suite, 355건 중 343 PASS·3 FAIL·9 SKIP·오류 0, 종료 1. SKIP은 유료 실행 준비·실행 7건과 AX 브라우저 fixture 2건. 컴파일과 JAR 빌드 성공 |
| main의 영향받는 세 클래스 | PASS | `./gradlew test --offline --no-daemon --console=plain --tests '*CartSyncFlywayExistingSchemaTest' --tests '*CartSyncFlywayMigrationTest' --tests '*ProdProfileExistingSchemaStartupTest'`, 5/5, 종료 0. 첫 부분 추출본의 배포 스크립트 누락을 바로잡은 후 재실행 |
| 기존 PR 필수 백엔드 스위트 | PASS | `bash ops/tests/check-required-backend-tests.sh backend/build/test-results/test`, 지정 18개 스위트 종료 0. 전체 백엔드 실패와 양립하며 AX 실행 고정 항목은 0개 |
| 기존 서비스 브라우저 | PASS | CI의 기존 8개 스펙, AX off 및 루프백 모의 모델에서 12/12, Playwright 종료 0. 최초 기본 실행의 DB 유틸리티 고정 경로로 8 PASS/4 FAIL을 관측했다. 전용 실행 래퍼의 Docker 인자만 테스트 스키마·Redis에 연결한 재실행에서 통과. Webpack 대체 실행은 기존 `.mts` 파싱 오류 확인 후 중단 |
| 기존 AI 대화 Compose | PASS | `env -u OPENAI_API_KEY python3 ops/tests/run-ai-chat-compose-checks.py` 종료 0. 로그인·업무 DB 근거, 백엔드 재시작/교체, 슬롯 간 대화 유지, Redis AOF 복원, 대화 삭제를 임시 컨테이너와 모의 API로 확인 |
| 배포 검증 스크립트 | PASS | `bash ops/tests/run-deploy-checks.sh`, 모의 배포·실패 복구·보존 29건, 종료 0 |
| 프런트 lint·타입·단위 | PASS | `npm run lint`, `npm run typecheck`, `npm test`, 모두 종료 0. lint 오류 0·경고 20, Node 시험 6/6 |
| 프런트 빌드 | PASS · 운영 Dockerfile 로컬 빌드 | 깨끗한 Git 소스에서 `docker build --build-arg NEXT_PUBLIC_API_URL=http://localhost:8080 --tag portfolio-ax-integration-audit:d5bbd4d …/ax-clean/frontend` 종료 0. Turbopack 컴파일, TypeScript, 정적 페이지 21/21 성공. 호스트 직접 실행에서 관측한 EPERM과 Webpack 대체의 `.mts` 파싱 오류는 별도 환경 기록 |
| 신규 AX E2E 두 스펙 | NOT_TESTED | 이 검증의 브라우저 범위는 기존 서비스의 AX off다. 최신 기능별 검수 기록과 이번 후보 전체 CI를 구분 |

### V12–V14와 Blue-Green

- 기존 V1–V11 스크립트의 바이트 변경은 0이다. V12–V14는 AX 전용 테이블 9+3+3개를 생성하고 작업 슬롯 2행을 추가한다. 기존 테이블에 대한 DDL/DML은 없다. `prod`의 Flyway는 AX 플래그와 별개이므로 AX를 꺼도 새 슬롯 기동 때 스키마가 적용된다.
- **격리 PASS.** MySQL 8.4의 새 전용 스키마에 main `prod` JAR로 V11을 조성했다. 구버전을 유지한 채 AX `prod` JAR를 기동해 V12–14 적용 성공과 15개 AX 테이블을 확인했다. 기존 열 정의와 `/api/resume`, `/api/products`, `/api/community/posts` 응답은 두 버전에서 일치했다. V14를 보존한 채 main JAR를 종료 후 다시 시작했다. Flyway가 최신 로컬 버전 11보다 스키마가 앞선다는 경고를 남겼지만 기동에 성공했고 세 응답은 그대로였다.
- 운영 RDS의 실제 스키마·권한·부하·잠금·부분 DDL 실패 복구와 실제 EC2/Nginx 트래픽 전환은 **NOT_TESTED**다. 롤백 절차는 애플리케이션 슬롯 복구와 가산 스키마 보존을 전제로 한다. 운영 전 스키마 버전·백업 복구 지점·DDL 권한과 적용 중 쓰기 영향을 확인해야 한다.

## 검증 문서와 남은 위험

- 최신 [M1 구현](M1_IMPLEMENTATION.md), [M1 독립 검수](M1_REVIEW.md), [M2 로컬 검수](M2_REVIEW.md), [클래스패스 후속 독립 검수](M2_CLASSPATH_INPUT_REVIEW.md)는 각각의 **격리 범위 PASS**다. 최신 31건·모의 25건 및 무빌드 실행은 기능별 기록이며 이번 통합 분모에 더하지 않는다.
- 이전 [실제 응답](M2_LIVE_IMPLEMENTATION.md) 및 [후속 스모크](M2_CONTINUATION_IMPLEMENTATION.md)는 응답 계약 **FAIL**이다. [이전 복구 후보](M2_METADATA_RECOVERY_REVIEW.md)의 최종 **BLOCKED**는 후속 로컬 PASS와 서로 다른 후보 판정이다. 수정 후 실제 공급자 재평가·업무 품질·지연과 미정산 사용량은 **NOT_TESTED/미확정**이다. 기존 유료 요청 17건, 추정 600 microUSD, UNKNOWN 보류 230,884 microUSD, 누적 예산 노출 231,484 microUSD를 보존했다.
- h11 신규 독립 질문의 오출처 6/12는 품질 **FAIL**이며 운영 적용 보류다. 구조화 AX 기능 및 게시물 검색 코퍼스 보존과 별건이다. [독립 검색 평가](../hybrid-h11-independent-evaluation.md)

## CI, 파일 및 민감정보

PR와 배포 워크플로 모두 일반 Gradle 테스트를 실행한다. 일반 AX 단위·MySQL 테스트는 발견 대상이며 유료 테스트는 명시 opt-in 대상이다. 기본 PR 필수 XML 검사에는 AX 스위트가 없고 신규 브라우저 두 파일은 목록 동기화에서 차단된다. 무키 AX 테스트의 필수 실행 검사와 브라우저 스펙을 추가한 뒤 깨끗한 체크아웃에서 검증해야 한다. GitHub main의 classic 필수 상태 API는 `404 Branch not protected`, 적용 규칙 조회는 빈 배열, 후보 SHA의 PR 및 push 워크플로 실행 조회는 모두 0건이었다. YAML 실행 구성과 GitHub 강제 병합 조건은 별개다.

AX PR에서 기능과 무관한 `e18bb3b`의 `.codex/config.toml` 승인 정책 변경, `1b163d8`의 빈 `resume`을 제외할 후보다. `tmp/work-comparisons`의 원시 근거는 Git에 없으므로 문서·시험 재현성을 따로 확인한다. TECH 게시 결과와 코퍼스 매니페스트는 기능 커밋과 분리 가능하다.

원격 도달 이력의 텍스트 blob 1,461개에 제공자 키·AWS 접근 ID·GitHub 토큰·개인키 패턴을 검사해 일치 0건을 확인했다. `.env`·PEM·KEY 경로도 이력 경로 검색에서 발견하지 못했다. 패턴 검사는 비밀정보 부재를 보증하지 않는다. **현재 main README와 과거 이력에 공개 로그인 값이 있다.** 값과 권한은 이 보고서에 싣지 않았다. 점검 중 하위 도구 출력에 해당 행이 포함됐으며, 실제 계정 유효성·권한은 확인하지 않았다. 실제 로그인에 쓰인다면 회전과 최소 권한 확인이 선행돼야 한다. 과거 제거된 커뮤니티 내보내기 파일 6개도 Git 이력에는 남아 있어 공개 범위를 확인할 항목이다.

원시 XML, 로컬 하니스, 스키마 이력, 브라우저 증거, 마스킹된 검사 결과는 `tmp/work-comparisons/ax-main-integration-audit/`에 보존했다. AX 코드가 포함된 main 갱신은 배포 워크플로 경로 조건에 해당하므로, 차단 항목 해소와 독립 재검수 후 운영 반영 승인 범위를 명시해야 한다.
