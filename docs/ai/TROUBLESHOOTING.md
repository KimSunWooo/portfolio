# 트러블슈팅 색인

## 2026-12-18 PR #15 병합 후 백엔드 CI 실패

AX 복구 테스트의 Git 제외 증빙 참조를 합성 fixture로 대체하고 Flyway 단언에 V12~V14 명시 계약을 추가했다. 실제 증빙의 원본 해시는 별도 읽기 전용 검사로 확인한다. [실패 원인과 검증](autonomous-ax/MAIN_CICD_REPAIR.md)

## 2026-12-14 운영 TECH 원인별 게시

최근4이슈를기존42본문과중복대조한뒤등록했다. [응답metadata·진행중](https://swportfolioservices.com/community/45), [UNKNOWN비용·진행중](https://swportfolioservices.com/community/46), [Flyway입력집합·격리해결](https://swportfolioservices.com/community/47), [키후재빌드·격리해결](https://swportfolioservices.com/community/48). [게시검증·검색코퍼스기록](autonomous-ax/TROUBLESHOOTING_PUBLICATION.md)

## 2026-12-14 로컬해결 · Flyway 입력·키전검증과 재빌드의 불일치

test클래스패스추가입력누락에대응한뒤무키start와key-bearing run사이재빌드가남는문제를독립검수로확인했다. 같은출력digest인계와run컴파일제외를보완해31건·모의25건·무빌드local1건및독립검수PASS다. 실제Responses호환성문제는재평가하지않아해결완료로닫지않는다. [원인·보완·증거](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md)

## 미해결 · metadata 복구의 실행 입력 검증 게이트

후속1건에서 보존된 숫자형 지문은 frequency_penalty/presence_penalty와 일치한다. 두필드의 한정수신계약은 로컬·독립검사를 통과했지만 공급자 실제값은 미확인이고, 이전16건의원인도같다고단정하지않는다. 금융fixture의마지막검수에서 Gradle test클래스패스에 추가되는Flyway입력을거절하는검사가남아 유료재평가는BLOCKED다. 현재추가된migration발견이나운영장애를의미하지않는다. 최종회귀116건통과·추가유료0, UNKNOWN은전액유지한다. [원인·보완이력·다음조건](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md)

## 미해결 · M2 실제 Responses 최상위 필드 거절

최신 후속1회에서도차단됐다. NUMBER지문2개는 `frequency_penalty`/`presence_penalty` 후보명SHA와일치하며,미분류non-null거부정책이인자검증전에막았다. 값·원문을보관하지않아이전16건까지같은원인이었다고단정하지않는다. 도구0/나머지7미실행/신규UNKNOWN예약230884micro유지,해결완료게시금지. [진단·실비용미확인·재개조건](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md)

후속 `1b163d8` 위에서 제한적 null metadata 호환·구조 로그·청구 검증을 보완했고 로컬60건을 통과했다. 독립 검수 LOCAL_SCOPE PASS이며 추가 실제 API 재평가가 없어 이 오류를 해결 완료로 닫지 않는다. 기존 16건의 정확한 누락 키는 여전히 미확정이다. [후속 수정](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md)

`a9b9dc7` 위 새어댑터의로컬54/54와독립진입검수는통과했으나실제16응답전부 `MODEL_RESPONSE_FIELDS`로차단됐다. `ResponsesHttp.onlyCall`의명시적최상위필드집합이실제vendor응답과호환되지않는다. 원문·필드명진단이보관되지않아누락키는미확정이다. 모델도구0·고정기준선20/20·추정USD0.000600으로기록했고재작업한도후추가실행을중단했다. 해결완료·운영성과로게시하지않는다. [현상/원인/검증/다음후보](autonomous-ax/M2_LIVE_IMPLEMENTATION.md#실제-실패-원인과-한계)

증상과 원인을 구분하고 수정 커밋과 회귀 검증을 함께 확인한다. 이 문서는 원본의 확인 결과를 찾는 용도로 사용한다.

| 증상 | 확인한 원인과 수정 | 회귀 검증 및 재발 방지 |
| --- | --- | --- |
| 로그인 뒤 장바구니 수량 중복 | 응답 유실로 병합이 재전송됐다. 동일 작업의 키·본문을 DB에 기록하고 병합 변경과 같이 커밋한다. `350590a` | `CartSyncMySqlTest`, `merge-retry.spec.ts`. 재전송·다른 본문·상한 롤백을 확인한다. |
| 로그아웃 후 화면이 다시 로그인 상태 | 이미 진행 중인 Refresh가 늦게 도착했다. 프런트 인증 세대와 서버 DB 세대·Redis 회전으로 경계를 맞춘다. | `SessionLifecycleMySqlTest`, `RefreshSessionRedisTest`, `authSession.test.mts`, `late-refresh.spec.ts`. 기존 Access 만료까지의 유효성은 별도 경계다. |
| 장바구니 조회 시 N+1 | 연관 항목을 지연 조회하는 경로를 장바구니 조회용 fetch join으로 바꿨다. `31f9ec0`, 과거 TECH #12. | 관련 쿼리는 `CartRepository`와 `CartService`에서 확인한다. 이 변경의 전후 SQL 개수는 이번 점검에서 재측정하지 않았다. |
| 새 백엔드 준비 검사 실패 | `350590a`의 엔티티가 요구한 테이블을 당시 배포가 생성하지 않아 운영 validate 조건에서 기동이 실패할 수 있음을 격리 환경으로 확인했다. `3ee38ad`, `0b385f5`에서 Flyway와 baseline 0으로 수정했다. | `CartSyncFlywayExistingSchemaTest`, `ProdProfileExistingSchemaStartupTest`. 보존 컨테이너 원본 로그는 미확인이다. [장애 분석 원본](../incidents/2026-10-13-backend-readiness.md) |
| 데모 주문 동시 취소 후 재고 과다 | 동일 라인이 병렬로 복구됐다. 잠금과 조건부 상태 전이로 한 요청만 복구한다. `ab99e69` | `DemoOrderMySqlTest`의 동시 취소·색상·타 사용자 시나리오. |
| 데모 주문 후 상품 목록 재고 불일치 | 주문 변경 경로가 목록 캐시를 비우지 않거나 기존 조회가 늦게 쓰였다. 커밋 후 무효화와 세대 검사로 수정했다. `ab99e69` | `DemoOrderProductListCacheMySqlTest`, `ProductListCacheTest`. 확정·취소·롤백 및 오래된 put을 확인한다. |
| 구매 범위가 커질 때 집계 지연 | 기간 원행을 Java로 옮겨 집계했다. 단일 CTE 집계로 바꿨다. `ab99e69` | `PurchaseAnalyticsSqlEquivalenceMySqlTest`와 [벤치마크](VERIFICATION.md#성능-측정). 좁은 조건과 전체 기간을 따로 비교한다. |
| 결제 승인 불확실·취소 실패 뒤 재시도 | JVM 잠금과 이력만으로는 여러 인스턴스와 불확실한 외부 상태를 처리하기 어려웠다. DB 점유와 결제사 조회 복구를 추가했다. `ab99e69`, `90c040f` | `PaymentRecoveryMySqlTest`로 동시 승인, 응답 유실 및 취소 실패를 확인한다. |
| 홈 이력·프로젝트 지연이나 한쪽 화면 누락 | 순차 조회와 실패 처리 경계를 병렬 요청·타임아웃·공개 폴백으로 바꿨다. `ab99e69` | `homeData.test.mts`, `home-and-payment-fail.spec.ts`. |
| 메인 Introduction이 다른 섹션보다 넓게 표시 | 공통 `.inset`을 뒤의 `.sectionCompact { width: 100%; }`가 덮어썼다. `b5c626e` 기준 후속 수정으로 `homeShell.module.css`의 해당 너비 한 줄을 제거했다. | 모바일·데스크톱 너비와 수평 넘침은 [화면 검증 기록](VERIFICATION.md#2026-12-02-메인-introduction-너비-수정)을 따른다. |
| AI Chat 기록이 백엔드 교체 후 소실 | 기존 대화가 JVM Map에 있었다. Redis 스냅샷과 임대로 저장·초기화를 전환했다. `f69ea77` | [Redis 원본](redis-conversation-store.md)의 교차 인스턴스·AOF·TTL·늦은 저장 검증. |
| AI 구매 기간·TECH 조치·코드 출처 오류 | 기간 표시와 조회 경계가 어긋나거나 검색 근거가 잘못 사용될 수 있었다. 서울 날짜의 서버 집계와 기간 표시, 적용 조치·출처 검사를 보강했다. `8d9020f` | `AdminAiKnowledgeServiceMySqlTest`, `AdminAiChatServiceTest`, `AdminAiKnowledgeServiceTest`. 조회 범위와 모델 문구를 함께 확인한다. |

2026-11-13 TECH 자료는 `a989d4b:docs/community/hardening-2026-11-13-posts.json`의 5개 초안과 같은 커밋의 `backup-tech-all-2026-11-13-before-expand.json`, `expand-tech-contents-15-29.json`에서 확인했다. 과거 TECH #16~19는 병합 멱등성·Redis 폐기 실패·늦은 Refresh·Flyway, #25~29는 취소·캐시·집계·결제·SSR에 대응한다. export 추적 중단은 `2c5c4fc`에 있다. 현재 운영 게시물 수와 게시 상태는 미확인이다. 기존 실측 수치는 소스와 [VERIFICATION](VERIFICATION.md)의 원본으로 대조한다.

## TECH 오류 식별자 뒤 조사로 인한 검색 누락

- 발생 조건: `QuartzLatch-317`은 등록된 TECH 오류지만 `QuartzLatch-317에`로 질문하면 검색 결과가 비었다. 숫자 코드 `403으로`도 같은 원인이다.
- 원인: 토큰 패턴이 영문·숫자·한글을 한 토큰으로 묶는데 조사 제거는 한글만 있는 단어에 적용했다. 식별자 뒤 조사가 남아 게시물 문자열과 일치하지 않았다.
- 수정: `service/TechPostSearchService.java`에서 영문·숫자·식별자 기호 바로 뒤의 기존 조사 목록을 제거한다. 한글 단어 처리·최대 검색 수·가중치·임계값은 유지한다.
- 회귀: `TechPostSearchServiceTest`에 조사 결합, 숫자·점 구분 식별자, 없는 코드·다른 코드 음성 검사를 추가했다. 실제 실행 결과와 미검증 경계는 [VERIFICATION](VERIFICATION.md#2026-12-02-후속-점검tech-조사-검색-수정)에 한 번 기록한다.
- 적용 기준: `b5c626e` 위 미커밋 작업 트리이며 해결 커밋·배포는 아직 없다. 실제 모델 재평가도 수행했으며 표본·합성 본문 재구성의 한계는 VERIFICATION의 전체 회귀·재평가 절을 따른다.
