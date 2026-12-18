# 아키텍처와 실행 경로

## M2 클래스패스 입력·출력 인계 후속 — 격리 검증만

Python과실제Flyway loader의입력집합을대조하고무키start의출력digest를키공급전과실행JVM에인계한다. key-bearing run은Java컴파일·리소스재생성4작업을제외하여검증한출력을사용한다. 애플리케이션기능과공유DB fixture의기본동작은바꾸지않았다. 격리LOCAL_SCOPE PASS이며 실제공급자연동·권한의OS강제·운영승격과구분한다. [구조·검증·제약](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md)

## M2 metadata 호환·보수적 복구 후보 — 실제 실행 보류

Responses 수신에서 두 penalty metadata만 정확십진수[-2,2]로 검증한다. 금융 복구 fixture는 기존UNKNOWN을 전액예산노출로 유지한 별도잔여cap, 최종송신/투영허가, 무키단일start→승자credential handoff, 불변완료checkpoint를 사용한다. 정상서비스·RAG·M1고정업무 연결은 유지한다. 로컬116건은통과했으나 test클래스패스의 추가Flyway입력 검증이 미충족하여 실제복구는BLOCKED다. [후보 구조·제한](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md)

## M2 후속 예산의 단일 실행 계보

원본 승인과 원장 등 6개 증거 파일을 보존한다. 부모 잠금·단일 claim·후속 전용 mode와 독립 progress/start 표식을 사용하고, 발급·시작·최종 송신 전에 동결 증거와 원본101개를 검사한다. 같은 승인에서 기존16회/600microUSD를 차감하며 회계 조회는 새 송신 권한과 분리한다. 실제 첫 요청이 UNKNOWN이 되어 다음7회를 중단했다. 정상 서비스·DB migration·운영에는 연결하지 않았다. [구조·한계](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md)

## M2 실제 Responses 평가 경로 — 운영 미연결

`1b163d8` 후속 후보는 ResponsesHttp에서 부수 metadata·실행 항목·회계 항목의 검증 경계를 분리한다. 미확인 최상위 null은 허용하고 non-null은 실행/정산을 보류하며, 실제 HTTP 파서가 키 해시/자료형만 최대8개 로그로 남긴다. journal·send gate·M1/정상서비스 연결은 바꾸지 않는다. [로컬 검증과 실제 미검증 경계](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md)

평가 전용 `LiveSalesEvaluation`과 실제M1 checkpoint의 `AxFrozenSalesBridge`를 연결했다. `ResponsesHttp`는 합성목표·공개함수 명세만 고정API로 송신하며 vendor ID/정형인자·동결권한·기한을 검증한다. 승인별 파일witness/원자내구기록과 V14 계정을 함께 사용하고 비용전용대사는 업무읽기와 분리한다. 정상서비스·접수·M1 worker의 모델0·운영VERIFIED빈목록과V12–14는유지했다. 로컬검증후실행한16응답은최상위필드검사에서거절되어현재실연동BLOCKED다. [구현·평가·제한](autonomous-ax/M2_LIVE_IMPLEMENTATION.md)

## Autonomous AX M2 접수와 합성 모델 실험

`/api/admin/ax/goal-intakes`는 결정적 문법의 후보·보완·확인 원장을 관리하며 확인 전에는 업무를 시작하지 않는다. 명시 확인 TX가 기존 M1 생성 helper로 goal/root/감사를 원자적으로 연결한다. V13 접수3테이블과 V14 합성 모델 원장3테이블은 서로 다른 책임이며, 기존 V12는 M2 시작 원문을 보존했다. `ax/model/`의 strict Responses mock·프로필 선택·예산/슬롯·영수증은 합성 실험 경로에만 있고 실제 업무 API/worker에 자동 연결하지 않는다. 실제 provider 및 모델의 실DB oracle 직접 연결은 후속이다. 접수 활성화는 `app.ax.enabled && app.ax.intake-enabled`, 기본 비활성이다. [경계·API·복구·검증](autonomous-ax/M2_IMPLEMENTATION.md)

## Autonomous AX M1 실행 경로

M1은 동일 Spring 앱의 `ax/` 모듈에서 기존 구매 집계를 재사용하는 고정 `SALES_REPORT_V1`이다. `/api/admin/ax/goals` → MySQL 원장 → 비동기 AxWorker → 읽기 스냅샷 → 결정론적 보고서 검증을 수행한다. V12의9테이블, 프로세스 공통2슬롯·fence·물리 조회 세션의 named lock으로 중복·조회 drain을 통제한다. `/admin/ax`는 등록·상태·근거·제어를 제공한다. 기본 `app.ax.enabled=false`, 모델 호출 경로 없음. 구현/복구/권한의 상세와 환경 제한은 [M1 원본](autonomous-ax/M1_IMPLEMENTATION.md)에 있다. 아래의 작업 트리·재귀·모델 구성은 M2 이후 목표 설계이며 구현 경로와 구분한다.

## Autonomous AX 전체 목표 아키텍처 (M2 이후 포함)

기준 `05b2a25`의 [현행 분석](autonomous-ax/AS_IS.md)과 [상세 설계 v3](autonomous-ax/DESIGN.md)를 분리한다. AX 목표 구조는 동일 Spring 애플리케이션의 비동기 워커와 MySQL 상태/작업 트리·형제 DAG·임대·예산 원장을 중심으로 한다. 모델은 제안만 하며 상태 전이·도구 인가·완료 판정은 서버가 통제한다. Redis는 선택적 알림 캐시이고 새 브로커·모델 서버·MCP는 초기 전제가 아니다. [독립 검수](autonomous-ax/REVIEW.md)는 설계에 대한 PASS이며 런타임 검증은 아니다. 아래 기존 운영 경로 기록과 구분하며 이번 설계 작업에서 운영을 재조회하지 않았다.

## 기존 실행 경로

기준 소스와 운영 애플리케이션은 `acfb170`이다. CMS 기반 랜딩과 격리 하이브리드 검증 코드를 포함하며 운영 검색 모드는 keyword다. 표의 Java 경로는 [backend/src/main/java/com/project/backend_api](../../backend/src/main/java/com/project/backend_api), 화면 경로는 [frontend/src](../../frontend/src) 기준이다. 테스트 근거는 [VERIFICATION](VERIFICATION.md)에 있다.

## 서비스와 데이터

- Spring Boot 4.1.0 / Java 21, Spring Security, JPA와 JDBC를 사용한다. Next.js 16.3.0 App Router, React 19.2.8, TypeScript, Zustand는 화면·SSR·공유 상태를 담당한다. 선언 버전은 [build.gradle](../../backend/build.gradle)과 [package.json](../../frontend/package.json)에 있다.
- 브라우저는 Nginx를 통해 Next.js와 `/api`에 접근한다. Next.js SSR은 컨테이너 내부 `INTERNAL_API_URL`을 사용한다. MySQL은 영속 데이터, Redis는 Refresh 세션·상품 목록 캐시·AI 대화, S3는 미디어 저장에 쓰인다. 배포 경계는 [DEPLOYMENT](DEPLOYMENT.md)에 있다.

| 기능 | 실행 경로와 정합성 경계 |
| --- | --- |
| JWT와 Refresh | `frontend/src/lib/api.ts`, `store/useAuthStore.ts`, `security/JwtTokenProvider.java`, `security/RefreshSessionService.java`, `service/UserService.java`. Access는 프런트 메모리와 30분 유효 기간을 사용한다. HttpOnly Refresh 쿠키는 요청 출처 검사, DB `session_epoch`와 Redis 회전·10초 유예를 거친다. 프런트는 갱신 요청을 합치고 로그아웃 이전 세대 응답을 폐기한다. |
| 비회원·회원 장바구니 | `store/useCartStore.ts`, `controller/CartController.java`, `service/CartService.java`. 비회원 상태는 브라우저에 저장된다. 요청 키가 있는 병합은 정규화 본문 해시, 사용자·작업·키 UNIQUE 제약과 장바구니 변경을 같은 트랜잭션으로 처리한다. 다른 본문에 같은 키는 409, 합산 상한 위반은 롤백한다. |
| 데모 주문과 재고 | `order/DemoOrderController.java`, `order/DemoOrderService.java`. 확정은 요청 키와 조건부 상품·색상 재고 차감, DEMO 구매 기록을 처리한다. 취소는 주문 소유권을 확인하고 주문·라인 잠금과 조건부 상태 전이로 재고를 한 번 복구한다. |
| 100원 테스트 결제 | `controller/PaymentController.java`, `service/PaymentService.java`, `service/JdbcPaymentClaimStore.java`. Toss 승인·자동 취소와 DB 클레임을 사용한다. 불확실 상태는 결제사 조회로 복구한다. 데모 주문 및 구매 분석과 별도 경로다. |
| 상품 목록과 캐시 | `service/ProductService.java`, `service/ProductListCache.java`, `service/GenerationBoundCache.java`. 목록은 카테고리·검색 기준 Redis 캐시(10분)를 사용한다. 상품 수정·데모 주문 커밋 이후 무효화한다. 늦은 캐시 쓰기를 막는 `service/ProductListCacheGeneration.java`의 세대는 JVM 내부 AtomicLong 범위다. 관리자 상품 조회는 페이지 기준 색상을 일괄 조회한다. |
| Flyway | [SQL V1, V5–V11](../../backend/src/main/resources/db/migration)과 [Java V2–V4](../../backend/src/main/java/db/migration). prod·verify는 baseline 0과 JPA validate를 사용한다. V1 병합 키, V2 색상, V3 세션 세대, V4 빈 DB 초기 스키마, V5–V7 분석·시드·메시징, V8 시연 역할, V9 데모 주문, V10 프로젝트 이력, V11 결제 클레임을 관리한다. |
| CMS와 커뮤니티 | `app/admin/{resume,projects,shop}/page.tsx`, `controller/{Resume,Project,Product,Community}Controller.java`. Spring Security에서 관리 작업을 제한한다. 프로젝트 설명 이력과 복원은 `service/ProjectService.java` 및 V10에 있다. 커뮤니티는 게시 시각 역순과 고정 노출, 표시번호와 상세 ID 분리를 사용한다. |
| 구매 분석과 발주 검토 | `purchase/PurchaseAnalyticsService.java`, `purchase/PurchaseAnalyticsController.java`, `purchase/PurchaseOrderDetailController.java`, `order/OrderRecommendationController.java`, `app/admin/{purchases,order}/page.tsx`. MySQL CTE 한 문장으로 최대 366일을 집계하고 선택지 조회는 읽기 전용 REPEATABLE READ 트랜잭션으로 묶는다. ROLE_DEMO는 DEMO 집계로 제한한다. 발주 검토와 브라우저 초안은 주문 생성과 분리되어 있다. |

## 홈 콘텐츠 편집 경로

랜딩의 성과·트러블슈팅·LLM·캐시 본문은 기존 `/api/resume`의 `introductions`를 사용한다. 관리자 `/admin/resume`에서 노출 위치·제목·Markdown·순서를 편집한다. 위치는 본문 맨 앞의 `<!-- home-section:highlights -->` 같은 메타데이터로 보관하고 `homeEditorial.ts`가 해석한다. 지원 위치는 highlights/troubleshooting/llm/cache이며 메타데이터가 없는 기존 글은 자기소개로 유지한다. 기존 API·DB 스키마 변경은 없다. 새 글의 수치나 사례 본문을 코드에 저장하지 않는다.

`HomeEditorial`은 ## 소제목을 카드로 분리하고, 저장된 제목·본문이 있는 영역만 렌더링한다. 상단 바로가기도 같은 조건을 적용한다. 등록된 글은 자기소개 캐러셀에서 제외한다. 신규 배치 이전 버전은 메타데이터를 해석하지 않아 이 글을 자기소개 캐러셀에서 보여줄 수 있다. API 실패 시 기존 공개 폴백을 유지하며 신규 측정 성과는 임의 폴백으로 생성하지 않는다.

## 관리자 AI

`9f125a1` 위 미커밋 실험 후보는 `app.ai.search.experimental-keyword-evidence=false`가 기본이다. `verify & !prod`와 명시 true에서만 검증된 전체 벡터 후보의 ID를 약한 키워드 근거 보존에 사용하며 벡터 상위3/RRF는 유지한다. h11은 복구했지만 신규 독립 음성 품질 FAIL로 운영 채택을 보류했다. [동작·평가 경계](hybrid-h11-independent-evaluation.md)

| 단계 | 구현 |
| --- | --- |
| 진입 | `app/admin/ai-chat/page.tsx`, `controller/AdminAiChatController.java`. `security/SecurityConfig.java`에서 관리자 권한을 요구한다. 저장형 POST·GET·DELETE는 JWT 주체를 DB의 관리자 역할과 추가 대조한다. ORDER의 `remember:false`는 비저장 경로다. |
| 자연어 오류 질의 | `service/TechPostSearchService.java`가 질문 토큰으로 MySQL TECH 게시물의 제목·오류·상황·기술·본문에 가중치를 부여해 최대 3건을 선택한다. 질문의 영문·숫자·식별자 기호 바로 뒤 한국어 조사를 제거하며 기존 한글 단어 조사 처리와 점수 기준은 유지한다. `service/AdminAiChatService.java`가 선택된 기록을 모델 입력에 넣고 유효한 TECH 인용을 응답 출처로 반환한다. |
| 운영 조회·코드 검색 | `service/AdminAiKnowledgeService.java`가 키워드로 서버의 정해진 읽기 조회를 선택한다. 구매·재고·회원·커뮤니티·포트폴리오 근거와 GitHub 트리·허용 파일 조각을 가져온다. 최근 30일 집계는 서울 날짜를 쓴다. GitHub 검색의 `AI_CODE_GITHUB_REF` 기본값은 main이며 지정한 ref에 따라 작업 트리와 출처가 달라질 수 있다. |
| 모델 호출 | `AdminAiChatService`가 Responses API 입력을 구성하고 민감 문자열 필터, 요청 타임아웃, 출력 한도, 모델·토큰 메타데이터를 처리한다. 현재 payload에서 모델용 tools 등록 및 function-call 실행 루프가 확인되지 않는다. 구매 분석 자연어 필터는 `purchase/PurchaseAnalyticsQueryParser.java`에서 정규식과 키워드로 변환한다. |
| 대화 복구 | `service/AdminAiConversationStore.java`가 내부 관리자 ID 기준 Redis JSON 스냅샷과 Lua 임대로 읽기·저장·초기화를 처리한다. 기본 TTL 7일, 임대 120초, 최대 20턴을 저장하고 모델 입력은 별도 상한을 적용한다. 중복 진행과 지연 저장은 409, 저장소 오류는 503 경로가 있다. [Redis 설계·검증 원본](redis-conversation-store.md) |
| Vector DB | `TechRetrievalService`를 대화 서비스와 평가 API가 공유한다. 기본 keyword 모드는 기존 `TechPostSearchService`에 위임한다. `TechVectorClient`와 `AdminAiSearchVerificationController`는 `verify & !prod`에서만 등록한다. E5 384차원·Qdrant exact 검색 후보를 MySQL TECH 원문 해시로 재검증한 뒤 임계값·식별자 필터·RRF 60으로 최대 3건을 반환한다. 벡터 실패 시 hybrid는 keyword로 폴백하고 vector는 503을 반환한다. 격리 Compose와 합성 색인 실행기는 `ops/tests/fixtures/hybrid/`, `ops/tests/run-hybrid-search-checks.py`에 있다. 운영 색인 동기화는 미구현이다. |

격리 평가 API `POST /api/admin/ai-search/evaluate`에서 요청 본문의 `diagnostics`를 `true`로 보내면 후보 진단을 받을 수 있다. `keywordRanking`과 `vectorRanking`에는 각 검색 방식의 상위 3건과 결합 검색의 선별 결과가 담긴다. `vectorCandidates`는 벡터 응답 순서대로 최대 20건의 게시물 ID·순위·검증 상태를 보여 주며 전체 및 생략 건수를 함께 반환한다. 진단 상태로 원본 누락, TECH 범주 이탈, 점수 미달, 원본 변경, 식별자 불일치와 최종 순위 제외를 확인할 수 있다. 진단 요청에도 기존 `verify & !prod` 프로필과 관리자 권한 검사가 적용된다.

메시징은 기본 비활성 옵션이다. 비밀번호 변경 RabbitMQ Outbox는 변경과 같은 DB 트랜잭션에 기록하며, Kafka 상품 상세 조회 이벤트는 구매 집계 경로와 별개다. 적용과 장애 경계는 [구현·설명 대조의 메시징 절](../implementation-scope.md#메시징)을 참조한다.
