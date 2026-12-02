# 검증 기록과 실행 방법

PASS와 FAIL은 실행 결과다. NOT RUN은 해당 환경과 기준에서 실행하지 않은 확인 항목이다. 이 문서의 과거 CI 성공은 연결한 SHA·실행에 적용된다.

## 2026-12-02 컨텍스트 점검

기준은 `67df4c0` 위의 문서·Codex 설정 작업 트리다.

| 결과 | 확인한 명령·범위 |
| --- | --- |
| PASS | `cd frontend && npm test`. Node 24.22.3에서 인증·장바구니·홈 데이터·소개 섹션 테스트 파일 4개 통과. |
| PASS | `bash ops/tests/run-deploy-checks.sh`. 모의 Docker/Nginx의 배포·복구 29개 케이스 통과. |
| PASS | Codex CLI 0.173.0의 `codex debug prompt-input`에서 루트 진입은 루트 AGENTS.md, 프런트 진입은 루트와 하위 AGENTS.md를 함께 반영했다. 샌드박스 안의 첫 진단은 Codex 상태 DB 쓰기 제한으로 실패했고 승인된 로컬 진단에서 확인했다. |
| PASS | 로컬 app-server `config/read`에서 프로젝트 설정 5개 키의 출처, `skills/list`에서 루트·프런트 활성 스킬 각 7개, `hooks/list`에서 SessionStart `startup\|resume` 활성·신뢰 상태를 확인했다. |
| PASS | 컨텍스트 문서 9개, 로컬 링크·앵커 및 인용한 Git SHA, 리뷰어 TOML 3개와 고유 이름, 훅 명령 단독 실행, `codex execpolicy check` 13개 판정, `git diff --check`를 확인했다. |
| NOT RUN | 새 세션에서 모델이 작업별로 문서를 선택하는 전체 턴, 훅 이벤트별 자동 실행, 새 frontend_reviewer 실제 위임. 기존 리뷰어 2개는 작업 시작 당시 카탈로그에서 확인했다. |
| NOT RUN | 이번 작업에서 Java 전체, Playwright, Compose 통합, 프런트 lint·타입·프로덕션 빌드, 벤치마크를 재실행하지 않았다. 기존 실행은 아래에 연결한다. |
| NOT RUN | 운영 호스트·DB·Redis 접속, Nginx 슬롯 전환, 실제 결제사와 OpenAI 운영 호출. |

## 2026-12-02 Codex 업무별 모델·추론 설정 점검

| 결과 | 확인한 범위 |
| --- | --- |
| PASS | CLI 0.173.0의 app-server `account/read`에서 ChatGPT Plus, `model/list`에서 Luna/Low, Sol/Medium, Astra/High·Extra High의 지원 여부를 확인했다. |
| PASS | strict-config app-server의 `config/read`에서 일반 시작의 Medium과 네 가지 업무 조합을 확인했다. 각 조회에서 workspace-write, on-request, 사용자 승인, 샌드박스 네트워크 비활성 값이 유지됐다. |
| PASS | `bash -n scripts/codex/run.sh`와 모의 Codex 호출로 업무·수준 인수 14개의 모델·수준, 저장소 루트, 프롬프트 전달, 도움말·잘못된 인수를 검증했다. 리뷰어 TOML 3개도 파싱했다. 현재 세션 역할 목록에는 백엔드 Sol/Medium과 보안 Astra/High가 표시된다. |
| NOT RUN | 실제 모델 응답과 리뷰어 위임, 프런트 리뷰어의 라이브 역할 노출, 대화형 `/model` 전환, 실사용량 비교는 실행하지 않았다. |

## 기존 실행 결과

| 결과와 범위 | 원본 |
| --- | --- |
| PASS · `fa8e853`의 PR Checks에서 백엔드, 프런트, 브라우저, 배포 mock, AI Compose 5개 job 성공. 브라우저 job의 핵심 시나리오 단계 성공을 조회했다. 현재 workflow에 `community-publication.spec.ts`가 포함된다. | [Actions run 46821706655](https://github.com/KimSunWooo/portfolio/actions/runs/46821706655) |
| PASS · Redis 대화 변경 PR에서 위 5개 job 성공. 기존 검증 문서에 브라우저 11건, 실제 Redis 대화 통합 8건, Redis 재시작·재생성과 두 백엔드 교차 복원 근거가 남아 있다. OpenAI 호출은 스텁이다. | [Actions run 46792214027](https://github.com/KimSunWooo/portfolio/actions/runs/46792214027), [상세 결과](redis-conversation-store.md#실행-방법과-확인-결과), `59de9a8` |
| PASS · `83eaae3` 배포 워크플로의 검증과 이미지 빌드, 배포 5개 job 성공. 현재 운영 상태는 별도 확인이 필요하다. | [Actions run 40907382291](https://github.com/KimSunWooo/portfolio/actions/runs/40907382291) |

## 실행 진입점과 테스트 매핑

- 백엔드 전체는 `cd backend && ./gradlew test --no-daemon`이다. MySQL·Redis 통합은 Docker/Testcontainers를 사용한다. 루트의 `bash ops/tests/check-required-backend-tests.sh backend/build/test-results/test`는 필수 테스트가 실행됐는지 확인한다.
- 프런트는 설치 후 `npm run lint`, `npm run typecheck`, `npm test`, `npm run build`를 사용한다. 브라우저는 [PR workflow](../../.github/workflows/pr-checks.yml)의 격리 MySQL·Redis, verify 프로파일과 AI 스텁 준비 후 `cd frontend && npx playwright test e2e/<대상>.spec.ts`를 사용한다.
- AI 앱·Redis 수명 주기 확인은 `python3 ops/tests/run-ai-chat-compose-checks.py`를 사용한다. [격리 Compose 절차](redis-conversation-store.md#실행-방법과-확인-결과) 및 [로컬 AI 안내](../ops/ai-chat-local.md)의 DB 차이를 확인한다.

| 기능 | 관련 테스트 |
| --- | --- |
| 인증과 장바구니 | `SessionLifecycleMySqlTest`, `RefreshSessionRedisTest`, `CartSyncMySqlTest`, `authSession.test.mts`, `late-refresh.spec.ts`, `merge-retry.spec.ts` |
| 주문·결제·상품 | `DemoOrderMySqlTest`, `DemoOrderProductListCacheMySqlTest`, `ProductListCacheProxyTest`, `PaymentRecoveryMySqlTest`, `demo-order.spec.ts`, `home-and-payment-fail.spec.ts`, `product-network.spec.ts` |
| Flyway·분석·CMS | `CartSyncFlywayExistingSchemaTest`, `ProdProfileExistingSchemaStartupTest`, `PurchaseAnalyticsSqlEquivalenceMySqlTest`, `DemoPurchaseAnalyticsAccessTest`, `CommunityServiceTest`, `purchase-analytics.spec.ts`, `community-publication.spec.ts` |
| 관리자 AI | `TechPostSearchServiceTest`, `AdminAiChatServiceTest`, `AdminAiKnowledgeServiceMySqlTest`, `AdminAiConversationRedisTest`, `admin-ai-chat.spec.ts` |

## 성능 측정

| 측정 | 기록된 결과와 한계 |
| --- | --- |
| 2026-10-29 상품 목록 캐시 비교 | 격리 MySQL·Redis, SALE 상품 54개, k6 10 VU·30초·0.5초 대기, 상태별 3회. p95는 OFF 7.99–11.12ms, 워밍 5.26–6.78ms. 상품 SELECT digest 관측은 OFF 594·595·591회, 워밍 0회. 응답 해시를 대조했다. [원본](../../ops/perf/2026-10-29-cache-ab/summary.json), [digest 차이 후속 계측](../../ops/perf/2026-10-30-sql-gap/probe.json) |
| 2026-11-13 구매 분석 SQL 전환 | 로컬 Testcontainers MySQL 8.4. S3 p50은 1만 주문 52.4→22.1ms, 10만 주문 396.0→105.0ms. S1 10만 주문 365일 전체는 2145.9→2297.9ms. 운영 RDS 지연은 미측정이다. [1천·1만 원본](../../ops/perf/2026-11-13-purchase-analytics/final-single-statement-1k-10k.md), [10만 원본](../../ops/perf/2026-11-13-purchase-analytics/final-single-statement-100k.md) |

원본을 확인하지 못한 과거 138→21ms 표기는 현재 성능 근거에서 제외한다. 해당 이력과 동시 부하 digest 계측 한계는 [구현·설명 대조](../implementation-scope.md#사실-확인)를 참고한다.
