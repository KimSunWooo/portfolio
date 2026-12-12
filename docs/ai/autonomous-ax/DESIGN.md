# Autonomous AX Platform 상세 설계

**첫 구현 후보는 관리자용 매출 분석·보고서 생성이다.** 서울 기준 기간과 데이터 출처를 명시한 요청을 기존 구매 집계에 연결하고, 저장된 정형 결과를 서버가 대조해 보고서를 완성한다. 이 경로로 권한, 복구, 비용, 재실행을 검증한 뒤 하위 업무 생성이 실제로 필요한 사례에만 재귀 실행을 연다.

작성일 2026-12-12 KST. 현행 기준은 main `05b2a25230da2449968e5c68261182541900caee`다. 아래 AX 모듈, 테이블, 수치 한도, 예시 데이터와 인수 기준은 구현 전 제안이다. 앱·DB·모델·인프라·운영 실험 상태는 모두 **NOT_TESTED**다. 현행 소스와 과거 실행 증거는 [현행 조사](AS_IS.md)에 연결했다.

## 1. 현행과 목표

| 경계 | 현행 | 목표와 이행 순서 |
| --- | --- | --- |
| 관리자 접점 | 계정별 Chat 및 Redis 대화, 발주 화면의 localStorage·CSV | 현행 화면에서 목표 등록과 비동기 상태 조회. 대화 삭제·만료와 독립인 MySQL 업무 원장 |
| 매출·구매 | `PurchaseAnalyticsService.query`와 `filterOptions(boolean demoOnly)`는 각각 읽기 전용 REPEATABLE_READ. HTTP가 DEMO 출처를 강제한다 | 동일 정형 DTO를 축소 반환. 업무 주체의 출처 제한을 서비스 호출 전 다시 적용. 집계 하나의 스냅샷을 보고서 전체에서 참조 |
| 상품·발주 | `ProductService.getProduct/getAdminProducts`. controller의 판매량 조회 및 `suggested` 계산. 실사·예정 입고는 브라우저 입력. 서버 발주 없음 | 조회와 계산을 서비스로 추출, 입력 시점·단위·근거 명시. 승인 후 서버 내부 초안까지. 공급사 발송은 별도 제품 결정 |
| TECH·코드 조사 | TECH 키워드 검색과 서버 GitHub 허용 경로 조회. h11 수정은 HEAD에 포함. 격리 신규 음성 오출처 6/12, 기준 0/12, 이전 평가 품질 FAIL | 운영 기록의 keyword 보존. 근거 충분성 검증을 통과한 주장만 제시. 하이브리드 사용 여부는 별도 기능 게이트 |
| 모델 | 서버 선행 조회 후 OpenAI Responses 텍스트 생성. 현재 모델 제안 도구 선택/결과 전달 루프 없음 | 허용된 스키마의 제안만 수신하고 서버가 검증·실행. MVP는 고정 절차, 모델 호출 0회로도 완결 |
| 개발 실행기 | Codex의 로컬 작업 파일·프로세스 임대·검수 이력 | 근거 해시·독립 검수·제한 재작업 개념만 참조. 서비스에서 CLI, 역할 파일, 작업 JSON, 로컬 잠금에 의존하지 않음 |

현행 권한, 메서드 위치, 과거 h11의 격리/운영 증거 범위는 [구현 조사](AS_IS.md), [독립 평가](../hybrid-h11-independent-evaluation.md), [운영 기록](../DEPLOYMENT.md)에 있다. 현 운영 SHA·DB 버전·부하는 확인 대상이다.

## 2. 목표 컴포넌트

```mermaid
flowchart LR
  U["관리자 Next.js"] --> A["Spring AX API · principal"]
  A --> O["Orchestrator · 정책/상태 전이"]
  O <--> D[("MySQL · 그래프/큐/예산/근거/감사")]
  W["동일 배포의 비동기 워커"] <--> D
  W --> O
  O --> P["Planner · 계획 제안"]
  O --> X["Executor · 다음 행동 제안/도구 디스패치"]
  O --> V["Evaluator · 증거/완료 검증"]
  P -.-> L["선택적 Responses 어댑터"]
  X -.-> L
  V --> K["정형 검증기 · 근거 충분성"]
  X --> T["Tool Registry · 인가/검증"]
  T --> B["구매/상품/발주 도메인 서비스"]
  T --> E["TECH/GitHub 제한 조회"]
  B --> D
  O -.-> C[("선택적 Redis 알림 캐시")]
```

동일 Spring 애플리케이션의 제한된 워커 풀이 MySQL의 준비 작업을 가져간다. HTTP는 목표·입력·제어 요청 접수 또는 상태 조회까지만 담당한다. Java 호출 스택에 부모를 남기거나 부모가 자식 Future를 기다리지 않는다. 각 단계 커밋 후 워커를 반환하고 후속 tick이 새 노드를 처리한다. 슬롯 전환 중 두 버전 워커가 공존할 수 있으므로 호환 가능한 계약 버전만 claim한다. 알 수 없는 버전은 보류한다.

## 3. 책임과 형식화된 제안

| 모듈 | 입력 → 출력 | 결정권과 실패 처리 |
| --- | --- | --- |
| Planner | 최소 GoalView, 허용 템플릿/도구, 남은 한도, 검증된 근거 → `PlanProposal(baseRevision, nodes[localKey,type,inputsRef,criterionId,required], edges, reasonCode)` | 고정 템플릿 또는 논리 Planner가 제안. 서버가 대체 불가능한 필수 기준, 형식·권한·그래프를 확인한 뒤 DB에 반영 |
| Executor | ReadyTaskView, 허용 행동 스키마 → `NextAction(INVOKE(toolVersion,args) / SPLIT(plan) / SUBMIT(artifactRefs) / ASK(reason))` | 고정 엔진 또는 논리 Executor가 다음 행동 제안. Dispatcher만 allowlist 조회·예약·실행. 모델이 완료나 승인 상태를 쓸 수 없음 |
| Evaluator | 서버가 읽은 기준 버전·결과·출처·자식 평가 → `Assessment(verdict,ruleId,evidenceRefs,missing[],reason)` | 선택적 모델은 주장 후보/누락 후보만 추출. 버전 고정된 정형 oracle이 PASS/FAIL/INSUFFICIENT를 계산. 사람 판정이 필요한 항목은 별도 검토 대기 |
| Orchestrator | 상태·version·epoch·결제/호출 여유·제안·검증 결과 → `TransitionDecision` | 유일한 전이 소유자. 상태 CAS, 그래프/예산 예약, 승인 생성·집계·취소, 감사 기록을 트랜잭션으로 수행 |

계약은 `validateProposal(context, proposal) -> ValidatedPlan | Rejection(code,field)`, `validateAction(context, action) -> PreparedInvocation | Rejection`, `verify(criterionVersion, immutableInputs, artifact, childVerdicts) -> Assessment`로 나눈다. M1은 typed 요청을 템플릿에 직접 연결한다. M2부터 자연어 접수기는 9절의 제한된 문법으로 후보를 만들고, 본인이 확인한 typed 목표만 같은 Planner 입력으로 전달한다. 서버가 root·actor·권한·정책 버전을 재구성한다. 부모가 요청한 산출물을 충족하는지는 모델이 선택할 수 없는 템플릿 기준으로 검증한다. 같은 제안 반복은 새 작업으로 만들지 않는다.

모델이 필요한 실험은 한 provider/모델에서 역할별 프롬프트·입력·출력을 분리한다. 모델 수를 늘려도 동일 출력의 자기확인은 검증이 되지 않는다. 별도 모델은 블라인드 비교에서 실패 상관 감소와 비용·지연 허용을 입증한 뒤 도입한다. `ModelPort.propose` 뒤의 기존 Responses 전송·사용량 파싱을 공용화할 수 있다. `function_call`은 한 번에 하나씩 검증하여 기록하고 `call_id`에 묶은 최소 결과만 반환한다. 잘린/거절/미지원 응답·도구 결과 재전송은 명시적 실패/멱등 경로로 보낸다. 모델에 현재 상태를 복원하는 책임이 없다.

**모델 선택 정책.** M1의 매출 고정 템플릿과 M2의 자연어 접수기는 모델을 호출하지 않는다. 모델 제안이 필요한 M2 업무에서 최초로 심사할 프로필은 기존 Responses 어댑터 한 개다. 서버가 승인한 비교 실험 전까지 다른 provider/로컬 후보는 비활성이다. 선택 함수 `selectProfile(TaskRequirements, FrozenProfiles, LiveCapacity) → profileId | NO_ELIGIBLE(reasonCodes)`를 ModelPort 전송 앞에 둔다. 같은 정책·후보 집합·실측 입력에는 같은 결정이 나와야 한다.

| 입력 | 출처와 용도 |
| --- | --- |
| TaskRequirements | 서버 템플릿이 role(Planner/Executor/검토 보조), difficulty(LOW/MEDIUM/HIGH), risk(읽기/민감/승인 대상 쓰기), 데이터 등급·허용 리전/송신처, 필수 schema/tool 버전, 입력 길이와 최대 출력·동시성, 절대 기한·남은 호출/토큰/금액, 최적화 기준(COST/LATENCY)을 정한다. 단일 정형 행동 제안은 LOW, 여러 도구 선택은 MEDIUM, 분기 의존·상충 근거 해소는 HIGH로 사전 분류한다. 분류가 모호하면 더 엄격한 등급을 적용한다. 모델 제안으로 등급을 낮출 수 없다. |
| FrozenProfiles | 각 profileId에 provider·어댑터·아티팩트/배포 식별자·권한/데이터 정책·도구/schema·문맥 한도·가격/비용모형 버전·검증 시각/만료·fixture hash를 결속한다. 역할×난이도×위험별 독립 정답률·표본수, 구조/도구 계약 및 안전 검증 결과, 입력 길이·출력·동시성 구간별 냉/온 p95·관측 비용과 예약 상한을 기록한다. 로컬은 하드웨어/런타임/양자화/배치·동시성·메모리 프로필도 같은 버전에 결속한다. |
| LiveCapacity | 전송 직전의 provider 가용성·큐 대기, 사용자/root/조상 잔여 예산·슬롯·권한 epoch를 다시 읽는다. 로컬은 허용 장치의 가용 VRAM과 다른 요청의 예약·실행량, 서비스용 보호 여유를 확인한다. 오래됐거나 없는 가용량은 UNKNOWN이다. |

서버 선택 순서는 다음과 같다.

1. 허용되고 현재 유효한 동결 프로필에서 role·난이도/위험·데이터 등급/리전, 필수 strict schema 및 도구 호환을 모두 검사한다. 요청 크기(직렬화된 입력·도구 schema·최대 출력 포함)와 동시성이 **실측된 구간** 안이어야 한다. 독립 품질/안전 기준을 통과해야 하며 고위험은 해당 위험·난이도의 명시적 VERIFIED 프로필만 허용한다. 모델의 제안에는 승인·쓰기·최종 판정 권한이 생기지 않는다.
2. 실측 p95(현재 조건의 냉/온, 큐 대기 포함)가 남은 기한에서 후속 검증 시간을 뺀 범위 안이고, 보장 가능한 요금/토큰 예약 상한이 소비 가능한 사용자 및 모든 조상 예산 이하여야 한다. 같은 구간의 원격·로컬 관측 비용을 같은 통화/비용 정의로 비교한다. 로컬 비용은 GPU 점유시간 등에 승인 단가를 적용한다. 비용·품질·지연·상한이 UNKNOWN이거나 비교 단가가 만료되면 제외한다.
3. 로컬은 지정 장치별로 가중치 상주량, 입력+출력 길이·batch·동시 요청별 KV cache, 런타임 workspace와 실제 peak VRAM을 측정한 프로필이 필수다. 장치별 검증 최대 총점유량에 안전 여유를 더해 서비스 보호 예약을 남길 수 있는지 확인한다. 동시에 `현재 여유 VRAM − 다른 요청의 미반영 예약 − 서비스 보호 여유 ≥ 이번 요청의 실측 기반 추가 피크 + 안전 여유`를 검사한다. 추가 피크는 같은 장치에 이미 상주한 동일 가중치와 실행 중 KV를 중복 차감하지 않는 프로필 값이다. cold load는 가중치 적재 비용까지 포함한다. 격리/계측이 불가능하거나 해당 context/batch/동시성의 피크가 미측정이면 제외한다. 실제 전송 전 장치별 직렬화된 자원 관리에서 추가 용량을 예약하고 슬롯 종료 증빙으로 한 번만 반환한다. 여러 프로세스의 외부 GPU 사용량까지 안전하게 확인·통제할 수 없으면 해당 로컬 경로를 닫는다.
4. 적격 집합에서 COST 템플릿은 같은 fixture·입출력 구간의 요청당 평균 관측 비용 오름차순, 이어 p95 오름차순으로 정렬한다. LATENCY 템플릿은 p95 오름차순, 이어 같은 비용 오름차순이다. 동률이면 사전에 고정한 profileId 순이다. 결정/제외 이유, policy/profile/price/fixture 버전, 입력 구간·남은 한도·fallback ordinal을 invocation/audit에 저장하고 민감 원문은 제외한다. 후보가 비면 허용된 정형 템플릿이 동일 완료 기준을 만족할 때만 고정 처리하고, 확인 전의 모호한 입력은 9절 CLARIFY, 근거 부족 조사는 abstain, 이미 확정된 goal에서 안전한 대안이 없으면 FAILED(NO_ELIGIBLE_PROFILE)다.
5. 다른 적격 프로필로의 fallback은 root 전체 최대 1회다. root 잠금 아래 영속 카운터/fallbackOf·새 dispatchNo를 기록하며, 기존 재시도·호출/시간/비용 상한에 포함한다. 분류된 일시 provider 장애가 증명되고 이전 dispatch가 미전송 또는 효과 없이 종료됐으며 미확정 외부 효과/실행 중 원격 작업이 없을 때만 실패한 프로필을 제외한 승인 후보를 같은 함수로 다시 평가한다. 단일 프로필 단계에서 대체 전송은 0회다. 타임아웃만 관측했으면 대사부터 수행한다. 종료 확인 후에도 이전 usage가 NULL이면 그 예약은 유지하고 **남은** 예산으로 다음 호출 전액을 별도 예약한다. 권한 회수·출처 제한·인증/설정 오류·품질 또는 schema 검증 실패는 해당 사유를 기록하고 모델 교체를 금지한다. 민감 원문의 외부 전송이 금지되고 로컬이 부적격이면 원격 후보는 끝까지 제외된다.

## 4. 패키지와 예상 파일 영향

다음은 구현 승인 후의 후보 경로다. 현재 소스명은 [현행 조사](AS_IS.md)의 링크를 따른다. `backend/src/main/java/com/project/backend_api/`를 Java 경로의 기준으로 한다.

| 경로 | 예상 변경과 호환 경계 |
| --- | --- |
| `ax/api/AxGoalController.java`, `ax/api/AxQueryController.java` | 목표/제어/승인과 페이지형 조회 DTO. 현재 AI Chat 및 구매 API 응답 유지 |
| `ax/runtime/TaskOrchestrator.java`, `TaskWorker.java`, `AxStore.java` | 전이·DB claim·lease·CAS와 상태 접근. 동기 HTTP 트랜잭션과 외부 모델 호출 분리 |
| `ax/planning/Planner.java`, `ax/execution/Executor.java`, `ax/evaluation/CompletionEvaluator.java` | 형식화된 제안과 업무별 oracle. 고정 템플릿 우선 |
| `ax/model/ModelRoutingPolicy.java`, `ax/model/ModelProfile.java` | M2 이후 ModelPort 직전의 서버 정책/동결 프로필 후보 경로. 프로필 적격성·결정 사유를 기존 invocation/audit와 연결. 로컬 장치나 신규 서버 설치는 선택적 후속 검증 범위 |
| `ax/security/ActionPolicy.java`, `ax/budget/BudgetLedger.java`, `ax/tool/ToolRegistry.java` 및 각 어댑터 | 주체/epoch·승인, 예약/정산, DTO 제한·멱등·감사. 엔진의 SQL 조립 금지 |
| `purchase/PurchaseAnalyticsService.java`, `service/ProductService.java` | 공개 읽기 메서드에 위임. 주문 상세·회원 개인정보 조회와 상품 수정 제외 |
| `order/OrderRecommendationController.java` → `order/OrderRecommendationService.java`, `order/PurchaseDraftService.java` | 기존 공식·조회 의미를 보존하고 공용화. 내부 초안과 버전·동의 흐름 신설은 다음 단계 |
| `service/AdminAiChatService.java` → `ax/model/ResponsesModelAdapter.java` 후보, `service/AdminAiKnowledgeService.java` → `ax/tool/GitHubEvidenceReader.java` 후보 | 기존 프롬프트·Chat 응답 회귀를 보존하는 공통 전송부/허용 경로 읽기부만 분리. `service/TechRetrievalService.java`에 모드별 기존 조회 위임 |
| `backend/src/main/resources/db/migration/V<다음번호>__ax_*.sql` | Flyway 다음 번호는 구현 브랜치에서 재확인. 새 테이블/인덱스부터 추가. 구버전 호환·복구 검증 후 enable |
| `frontend/src/app/admin/ai-chat/page.tsx`, `frontend/src/components/admin/ax/*`, `frontend/src/app/admin/order/page.tsx` | 기존 API Client와 로그인 흐름 사용. 관리 탭 확장, 발주 화면은 다음 단계에서 승인된 초안 상세 연결 |
| 백엔드 AX 테스트·기존 격리 Compose/브라우저 검증 | 합성 데이터/모의 provider로 시작, 기존 검증 프로파일 활용. 운영 프로파일 변경·신규 서버 설치는 설계 산출물 밖 |

## 5. 데이터 모델과 원자 경계

모든 업무 행은 MySQL InnoDB에 속한다. 아래 이름은 논리 테이블이며 PK는 별도 표기가 없으면 서버 발급 id다. 같은 root를 가리켜야 하는 FK는 `(goal_id,id)` UNIQUE와 복합 FK로 제한한다. 시각은 UTC DB 시계, 업무 날짜는 Asia/Seoul, 금액은 통화와 정수 최소단위(예산은 USD 백만분의 1), 버전·fence는 증가 정수다.

```mermaid
erDiagram
  AX_INTAKE o|--o| AX_GOAL : confirms
  AX_GOAL ||--|{ AX_TASK : owns
  AX_TASK o|--o{ AX_TASK : parents
  AX_TASK ||--o{ AX_PLAN : revises
  AX_PLAN ||--o{ AX_TASK : creates
  AX_TASK ||--o{ AX_EDGE : prerequisite
  AX_TASK ||--o{ AX_EDGE : dependent
  AX_TASK ||--o{ AX_ATTEMPT : runs
  AX_ATTEMPT ||--o{ AX_INVOCATION : dispatches
  AX_ATTEMPT ||--o| AX_SLOT : workerLease
  AX_INVOCATION ||--o| AX_SLOT : remoteInflight
  AX_TASK ||--o{ AX_CHECKPOINT : resumes
  AX_TASK ||--o{ AX_EVALUATION : verifies
  AX_INVOCATION ||--o{ AX_ARTIFACT : produces
  AX_ARTIFACT ||--o{ AX_EVIDENCE : cites
  AX_INVOCATION ||--o{ AX_APPROVAL : requires
  AX_TASK ||--|| AX_BUDGET : limits
  AX_INVOCATION ||--o{ AX_RESERVATION : reserves
  AX_BUDGET ||--o{ AX_RESERVATION : charges
  AX_USER_QUOTA ||--o{ AX_USER_RESERVATION : limits
  AX_INVOCATION ||--o| AX_USER_RESERVATION : charges
  AX_INVOCATION ||--o| AX_DRAFT : writes
  AX_GOAL ||--o{ AX_AUDIT : records
  AX_GOAL o|--o{ AX_COMMAND : receives
  AX_INTAKE o|--o{ AX_COMMAND : receives
  AX_POLICY ||--o{ AX_GOAL : constrains
  SOURCE_REVISION ||--o{ INDEX_OUTBOX : publishes
```

| 논리 엔티티 | 핵심 키, 필드와 인덱스 | 쓰기/경계 |
| --- | --- | --- |
| AX_POLICY | actor PK, enabled, epoch, scope/version, updatedAt | 권한 원본과 함께 갱신, 변경 시 epoch 증가. 현재 역할 원본과 불일치/미확인 시 효과 차단 |
| AX_INTAKE | id,owner,scope/epoch,serverAnchorDate,normalizedInputHmac,candidateJson,candidateHash,state,version,clarificationCount,expiresAt,goalId nullable. UNIQUE(goalId), INDEX(owner,state,expiresAt) | M2 자연어 해석·보완·확인 이력. 원문 미저장, 확인 TX에서 command·goal·root와 함께 확정 |
| AX_GOAL | owner, rootTaskId, template/version, scope, policyEpoch, limits, deadline, control, version, graphVersion, predecessorGoalId nullable UNIQUE. UNIQUE(rootTaskId), INDEX(owner,createdAt,id) | 목표·루트·루트예산·command·audit 한 TX. root 포인터는 생성 TX 안에서 채워 일대일·부모 NULL 검증 |
| AX_TASK | goal,parentId,createdByPlanId,activePlanRevision,type,state,required,depth,canonicalKey,version,fence,worker,leaseUntil,nextRunAt,resultRef. UNIQUE(goal,parentId,createdByPlanId,canonicalKey), INDEX(state,nextRunAt,id), INDEX(state,leaseUntil,id), INDEX(goal,parentId,id) | goal당 단일 루트는 goal 고유 참조와 생성 잠금 + nullable generated rootOnlyGoalId UNIQUE로 강제. 트리 소유권 불변 |
| AX_PLAN / AX_EDGE | UNIQUE(parentTask,revision), baseRevision, proposalHash, status. EDGE PK(goal,planId,prerequisite,dependent), INDEX(goal,dependent,prerequisite) | 형제 간 선행 DAG. 같은 부모·리비전만 연결. 계층 간 집계는 부모 장벽으로 처리 |
| AX_ATTEMPT | task,no,claimFence,startedAt,endedAt,kind,status,errorClass. UNIQUE(task,no) | claim/recovery 때 생성, 실패 이력 보존 |
| AX_SLOT | kind,ownerKey,actor,root,attemptId 또는 invocationId,state,acquiredAt,releasedAt. UNIQUE(kind,ownerKey), INDEX(actor,kind,state), INDEX(root,kind,state). WORKER는 attempt, REMOTE는 dispatch FK 하나만 사용 | 두 종류의 동시 한도를 별도 관리하고 같은 TX에서 슬롯 행과 root/user 카운터를 갱신. HELD→RELEASED CAS 1회, 11절 참조 |
| AX_INVOCATION | goal,task,attempt,logicalActionKey,dispatchNo,kind,tool/modelVersion,argsHash,effectState,providerRef,usage/pricingVersion. UNIQUE(goal,logicalActionKey,dispatchNo), INDEX(effectState,nextCheckAt) | 모델·읽기·쓰기 호출 모두 기록. 논리 키는 재시도에도 고정, 실제 전송별 dispatchNo 별도. 같은 논리 쓰기 UNIQUE는 업무 원장에도 강제 |
| AX_CHECKPOINT | task,seq,phase,planRevision,fence,artifactRefs,hash,createdAt. UNIQUE(task,seq) | 단계 종료와 동일 TX. 재개 시 버전·출처·취소 여부 확인 |
| AX_ARTIFACT / AX_EVIDENCE | artifact에 task, invocation, schemaVersion, payload, hash, classification, expiresAt. INDEX(task,createdAt,id). evidence에 artifact,claimId,sourceType/sourceId,revision,locator,hash,scope,observedAt. INDEX(artifact,claimId) | 제한된 구조화 결과·발췌 저장. 같은 근거를 참조해 재현. 만료 후 검증 불가 상태 표시 |
| AX_EVALUATION | task,revision,criterionVersion,inputHash,verdict,reason,artifactRef. UNIQUE(task,revision,criterionVersion,inputHash) | 생성한 산출물과 별도로 상태·근거의 정형 판정을 보존 |
| AX_APPROVAL | invocation,root,requester,eligibleRole,decider,actionHash,resourceVersion,epoch,expiresAt,decision,consumedAt,version. INDEX(root,decision,expiresAt) | 입력·대상·만료·사용 유일성은 효과 TX에서 확인. 재요청은 새 행 |
| AX_BUDGET / AX_RESERVATION | budget PK(task), cap/spent/held/debt 각 차원,version. reservation UNIQUE(invocation,budgetTask),upperBound,actual nullable,status,priceVersion. INDEX(status,nextCheckAt) | 한 호출을 root→leaf 모든 계정에 동일 반영. 전역 통계는 root만 집계 |
| AX_USER_QUOTA / AX_USER_RESERVATION | quota PK(actor,windowStart,currency), reservation PK(invocationId,actor,windowStart,currency), UNIQUE(invocationId), INDEX(status,nextCheckAt). quota/호출 FK | 사용자 전체 일별 cap, 미결제 노출, 동시 슬롯을 모든 root와 공유. 11절의 예약·정산에 함께 참여 |
| AX_AUDIT / AX_COMMAND | audit UNIQUE(goal,seq),actor,from/to,reason,target,digest,traceId,ts. command UNIQUE(actor,route,resourceKey,idempotencyKey),requestHash,responseRef,expiry 및 nullable intake/goal FK | 변경과 동일 TX에서 append. 일반 goal 명령은 goal, 접수/확인 명령은 intake에 귀속하고 확인 결과로 goal을 참조한다. 생성은 resourceKey를 생성 전 고정값으로 처리. 목록·poll은 (goal,seq) 커서 |
| AX_DRAFT | goal,logicalWriteKey,resourceVersion,status,linesJson,sourceRefs,approvalId. UNIQUE(goal,logicalWriteKey), INDEX(owner,status,createdAt,id) | 발주 내부 초안에만 사용. 업무 TX에 invocation·승인소진·checkpoint·audit 포함 |
| SOURCE_REVISION / INDEX_OUTBOX | 선택적 TECH 색인. sourceId+revision PK, contentHash,visibility,deleted. outbox UNIQUE(sourceId,revision,operation), INDEX(status,nextRunAt,id) | 원문 변경과 동일 TX로 revision·삭제 tombstone·outbox 기록. verify 색인 동기화 실험 이후 사용 |

권한 원본에 대한 모든 역할 변경 경로를 같은 정책 잠금·epoch 갱신에 결속할 수 있어야 쓰기 도구를 연다. 보고서 본문도 artifact로 저장하고 별도 검색 테이블은 조회 부하 측정 뒤 결정한다. 모델/버전, criterion, tool, price, fixture는 스냅샷 식별자를 남긴다. 입력/출력 전문·원본 회원 정보를 감사 테이블에 복제하지 않는다.

**그래프 변경 원자성.** 정책→goal→영향받는 task(상위 우선, 동레벨 id순) 잠금 아래 활성 조상 경로·activeRevision·epoch를 재검사한다. 기존 활성 DAG에 제안을 합쳐 위상 정렬, 자기 참조·순환·잘못된 부모/루트/타 리비전·중복 정규 키를 거부한다. 로컬 키는 서버 id로 치환한다. 동일 의미 키는 type·정규화 입력·criterion·부모·리비전에 결속한다. 종전 revision의 같은 정규 작업은 진전/중복 이력으로도 검사한다. graph 누적 노드(폐기 포함), depth, 누적 생성/호출 예산과 활성 fan-out을 검사하고 plan/자식/edge/부모 WAITING_CHILDREN/감사를 함께 커밋한다. 두 워커의 같은 baseRevision 제안 중 하나만 CAS 성공한다. 다른 요청은 기존 결정 반환 또는 stale로 재계획한다. 정책·goal 행은 그래프·쓰기·예산의 직렬화 지점이며 별도 주체·quota의 root는 병렬 가능하다. 노드·선행 간선·활성 revision이 바뀔 때 동일 TX에서 goal.graphVersion을 단조 증가시켜 그래프 페이지의 구조 버전을 식별한다.

## 6. 작업 상태, 집계와 중지

업무 goal은 root task 상태를 노출한다. M2의 입력 확인은 별도 AX_INTAKE 상태(CLARIFY → CONFIRMABLE → CONFIRMED 또는 REJECTED/EXPIRED)이며, CONFIRMED 커밋 전에는 업무 task/워커가 없다. goal.control(RUN, PAUSING, PAUSED, CANCELLING, CANCELLED)과 task 실행 상태, invocation.effectState는 서로 독립이다. 종료 상태는 SUCCEEDED, PARTIAL, FAILED, CANCELLED, EXPIRED다. UI는 제어 요청 접수와 실제 중지 완료를 구분한다.

| 현재 → 다음 | 이벤트와 서버 전제 |
| --- | --- |
| NEW → READY / WAITING_DEP | 생성 TX에서 선행 작업 확인. 모든 필수 선행 평가가 충족되면 READY |
| WAITING_DEP → READY / FAILED / CANCELLED | 같은 revision 선행 성공, 필수 선행 실패, revision 폐기/취소. 필수 선행 PARTIAL은 해당 기준이 허용한 부분만 사용 |
| READY → RUNNING | root 잠금 아래 활성 조상 경로·버전·deadline·권한·제어·동시성 확인 후 claim, fence 증가·attempt와 WORKER 슬롯 생성 |
| RUNNING → WAITING_CHILDREN / WAITING_APPROVAL / VERIFYING | 유효 계획 커밋 / 미전송 승인 의도 생성 및 WORKER 슬롯·lease 반납, 유료 예약/REMOTE 슬롯 없음 / 검증 가능한 결과 저장 |
| RUNNING → BACKOFF / RECONCILING / FAILED | 제한 내 재시도 가능한 실패 / 전송 후 효과 불명 / 영구 오류. lease 회수 뒤에도 이전 fence로 상태 전진 불가 |
| WAITING_CHILDREN → VERIFYING / READY / FAILED | 활성 revision의 필수·선택 자식 모두 종결하고 선행 조건 충족 / 허용된 재계획 / 필수 실패에 대안 소진. 집계 중 의무 자식이나 불명 효과가 남으면 대기 |
| VERIFYING → SUCCEEDED / PARTIAL / READY / FAILED | 독립 oracle 전체 통과 / 사전 허용된 선택 항목 미충족 / 증거 기반 재계획 / 검증 실패·한도 소진 |
| WAITING_APPROVAL → READY / FAILED / EXPIRED / CANCELLED | 지정 권한자의 승인 기록 후 새 attempt의 WORKER 슬롯으로 재claim / 거절 또는 발주 실사 버전 변경(STALE_INPUT) / 만료 / 취소. 승인 대기 중 모델·도구 재호출 0회 |
| BACKOFF → READY / EXPIRED | 지수 지연·jitter 후, deadline 전. 시간 만료는 앞으로의 실행 중단 |
| RECONCILING → VERIFYING / READY / FAILED | 동일 업무 키로 효과 확인 / 미실행이 증명되고 권한·예산 유지 / 영구적 판정 실패. 결과 불명은 수동 조사 대기, 효과 확정 없이 성공 금지 |
| 발주 비종결 → FAILED(STALE_INPUT) | 확정 실사 버전이 효과 TX 전 달라지면 기존 goal 전체 실패·미사용 승인 폐기. 새 실사는 9절의 별도 후속 goal에서만 수용 |
| 비종결 → CANCELLED / EXPIRED | 미전송이면 즉시 종료, 전송 중이면 dispatch 봉쇄 후 효과·예약을 분리 추적. 이미 커밋된 효과는 결과/감사에 남김 |

```mermaid
stateDiagram-v2
  [*] --> NEW
  NEW --> WAITING_DEP
  NEW --> READY
  WAITING_DEP --> READY
  READY --> RUNNING
  RUNNING --> WAITING_CHILDREN
  RUNNING --> WAITING_APPROVAL
  RUNNING --> VERIFYING
  RUNNING --> BACKOFF
  RUNNING --> RECONCILING
  RUNNING --> FAILED
  WAITING_APPROVAL --> READY
  WAITING_APPROVAL --> EXPIRED
  WAITING_APPROVAL --> FAILED
  WAITING_CHILDREN --> VERIFYING
  WAITING_CHILDREN --> READY
  VERIFYING --> READY
  VERIFYING --> SUCCEEDED
  VERIFYING --> PARTIAL
  VERIFYING --> FAILED
  BACKOFF --> READY
  RECONCILING --> VERIFYING
  RECONCILING --> READY
  READY --> CANCELLED
  SUCCEEDED --> [*]
  PARTIAL --> [*]
  FAILED --> [*]
  CANCELLED --> [*]
  EXPIRED --> [*]
```

**완료 규칙.** 서버가 goal 생성 시 criterion과 required 집합을 고정한다. 보고서는 날짜/출처/화폐·단위/조회시각/금액·수량과 일치하는 집계 artifact, 근거 ref·hash, 허용된 빈 결과 표시가 필수다. 계산 입력과 보고서 주장은 같은 저장 스냅샷을 대조한다. 발주 초안은 실사/입고와 그 버전, 대상 상품, 공식 재계산, 승인·내부 초안 행이 필수다. TECH 해결 주장에는 요청 증상·조치의 직접 근거와 승인된 revision의 locator가 모두 필요하다. abstain은 음성 평가의 올바른 응답이며 해결 증명으로 집계하지 않는다.

부모 성공에는 활성 revision 전체 자식의 종결, required 전부 PASS, 결과 스키마·목표별 predicate PASS, 미해결 부작용 0건이 필요하다. PARTIAL은 **필수 결과가 모두 검증됐고** 사전 지정된 선택 결과만 누락되며 선택 자식도 종료한 경우다. 예를 들어 일별 핵심 보고는 완성됐으나 선택한 부록이 실패한 경우 누락 code를 노출한다. 필수 근거 부족은 FAILED(INSUFFICIENT_EVIDENCE) 또는 진행 가능한 검토 대기다. 루트가 terminal인 뒤 늦은 사용량은 정산 원장만 갱신한다.

**활성 조상 경로와 재계획.** 공통 정책·quota→해당 goal 행을 잠근 상태에서 root부터 대상까지 parent FK를 걷는다. 각 연결에서 child.createdByPlanId의 parent가 바로 위 task이고, 그 계획이 ACTIVE이며 revision이 위 task.activePlanRevision과 같아야 한다. 중간 조상은 종결·취소 상태일 수 없다. 루트 자신은 빈 경로로 검사한다. 부모/자식 어느 쪽에서든 graph 추가, claim, 예약, SENDING 기록, 승인 결정, 로컬 효과 TX, checkpoint/완료·부모 집계는 **각 TX에서** 이 검사를 다시 수행한다. 경로가 폐기되면 STALE_PLAN으로 업무를 진행하지 않는다. 대사/늦은 정산은 폐기 경로에서도 해당 dispatch 원장만 변경할 수 있다.

plan 교체 TX는 goal 잠금 아래 기존 plan을 SUPERSEDED로 바꾸고 전 서브트리를 parent FK로 열거한다(누적 노드 상한 안). 각 후손의 신규 실행을 봉쇄하고 fence를 무효화한다. 미사용 승인은 이미 승인됐어도 INVALIDATED로, WORKER 슬롯은 HELD→RELEASED CAS로, 미전송 reservation은 HELD→VOID CAS로 전환하고 성공한 CAS만 root·조상·사용자 카운터에서 한 번 뺀다. 미전송에는 REMOTE 슬롯이 없다. SENDING/UNKNOWN의 REMOTE 슬롯·비용 hold와 논리 키는 유지하고 root 대사 목록에서 추적한다. 종결된 로컬 효과는 영수증/실비와 함께 보존하고 같은 목표의 같은 업무 쓰기 재실행을 금지한다. 새 revision·graphVersion·취소/격리 이력·감사를 같은 TX에 커밋한다. 이전의 검증된 읽기 근거는 현 ACL·버전·유효시간·입력 hash가 맞을 때 명시적으로 다시 연결할 수 있다.

예를 들어 root 계획 A → 자식 C의 계획 B → 손자 G일 때, **교체 TX가 먼저** 커밋하면 G 자체의 B revision이나 fence가 유효해 보여도 A가 폐기되어 G의 claim/예약/dispatch/쓰기/완료가 거부된다. 신규 비용·효과 0이며 미전송 hold는 한 번 해제된다. **G가 먼저** SENDING을 커밋하면 이미 전송 가능하므로 교체 뒤에도 REMOTE/hold 유지, 결과/비용 대사까지 재전송 금지다. G의 내부 쓰기 TX가 먼저 커밋했으면 실제 초안은 한 건이며 부모 supersede로 삭제하거나 새 계획에서 중복 생성하지 않는다. 예약만 먼저 커밋한 G는 미전송으로 해제한다. 부모는 활성 후손 결과만 합산하되 root 전체 과거 분기의 미확정 효과 0건·확정 효과와 새 결과의 양립을 검사해야 성공할 수 있다. 충돌하는 확정 효과는 실패/수동 확인으로 보낸다. 늦은 정산은 부모 성공을 재발행하지 않는다.

## 7. 영속 재귀 실행 순서

```mermaid
sequenceDiagram
  actor Admin as 관리자
  participant API as AX API
  participant DB as MySQL
  participant W as 워커
  participant M as Planner/Executor
  participant T as 허용 도구
  participant V as 완료 검증기
  opt M2 자연어 접수
    Admin->>API: 자연어 goal-intake
    API-->>Admin: CLARIFY 또는 CONFIRMABLE, 정규화된 후보
    Admin->>API: 누락 필드 보완
    API-->>Admin: CONFIRMABLE, 후보 version과 hash
  end
  Admin->>API: typed goal 또는 intake 확인 + Idempotency-Key
  API->>DB: root/criteria/budget/audit 한 TX
  API-->>Admin: 202 goalId
  W->>DB: 활성 조상 경로 확인, claim, WORKER 슬롯 및 fence/attempt
  W->>M: 허용 행동·남은 한도, 분할 제안 요청
  M-->>W: PlanProposal(baseRevision, children, edges)
  W->>DB: 검증·제한 검사 후 plan/children/WAITING_CHILDREN 커밋
  loop 개별 워커 tick, 선행 충족 시에만
    W->>DB: 자식 경로·인가 검사, WORKER claim 및 호출 의도 기록
    opt 내부 쓰기 승인 필요
      W->>DB: WAITING_APPROVAL, WORKER 슬롯 CAS 반납, 유료 미전송
      Admin->>API: 대상 버전이 결속된 승인
      API->>DB: 결정 기록, READY
      W->>DB: 새 WORKER 슬롯 재claim, 경로·현재 권한/실사 버전 재확인
    end
    W->>DB: 활성 조상 경로 재검사 및 예약, 원격 SENDING이면 REMOTE 획득
    W->>T: 검증 입력, 논리 호출 키, 로컬 효과 TX는 경로 재검사
    T-->>W: 정형 결과·출처·효과 상태
    W->>DB: 결과/checkpoint/정산 기록
    W->>V: criterion, 불변 artifact와 근거 대조
    V-->>W: verdict
    W->>DB: 자식 판정·종료와 집계 준비
  end
  W->>DB: 활성 조상 경로, 활성 자식, root 전체 불명/기존 효과 검사
  W->>V: 부모 기준과 하위 검증 근거
  W->>DB: 부모 결과·감사 CAS
  Admin->>API: goal/결과/이력 조회
```

고정 흐름은 계획/실행 제안을 버전 고정된 서버 템플릿으로 공급한다. 재귀는 직전 노드가 해결할 수 없는 구체적 하위 목표와 새 근거 경로가 있을 때만 허용한다.

## 8. Tool Registry 계약과 도구 8종

도구 등록 시 `ToolSpec(name,version,inputSchema,outputSchema,scopes,effect,limits,approval,handler)`가 유일한 실행 정의다. 입력 파싱 뒤 서버가 `ExecutionContext(actor, owner, root, task, effectiveScope, epoch, fence, resourceVersion, deadline, invocationKey)`를 주입한다. 모델 입력으로 해당 필드나 URL, SQL, 명령, 구현체 이름을 받지 않는다. `prepare`는 정책 검사·비용 상한·효과 분류, `invoke`는 타입 지정 실행, `reconcile`은 논리 키로 결과 조회를 담당한다. 외부 비멱등 쓰기에서 조회 수단이 없으면 등록할 수 없다.

모델 제출 스키마는 `strict:true`, 모든 object에 `additionalProperties:false`, 선언한 필드는 모두 `required`, 선택값은 required + nullable로 표현한다. 서버는 인가·업무 범위·문자열 길이·수치 경계·cross-field·출력 스키마를 별도로 검증한다. 스키마/버전 미지원은 도구 비활성으로 처리한다. [OpenAI function calling](https://developers.openai.com/api/docs/guides/function-calling)

두 도구의 v1 입력과 출력 payload JSON Schema 전체를 아래에 제시한다. `input`과 `output`은 각각 독립 스키마다. 서버가 검증한 출력은 공통 envelope `{schemaVersion, invocationId, status, payload, evidenceRefs[], observedAt, truncated, nextCursor, error}`로 감싼다. status는 OK/EMPTY/INSUFFICIENT/ERROR, cursor와 error는 nullable이며 ERROR이면 payload는 null이다. error는 `{code,retryable}`만 허용한다. 결과 참조는 서버가 발급하며 같은 root, ACL, 만료를 매번 확인한다.

```json
{
  "name": "sales_summary",
  "input": {
    "type": "object", "additionalProperties": false,
    "properties": {
      "from": {"type":"string","format":"date"},
      "to": {"type":"string","format":"date"},
      "source": {"type":"string","enum":["DEMO","LIVE"]}
    }, "required":["from","to","source"]
  },
  "output": {
    "type":"object","additionalProperties":false,
    "properties":{
      "from":{"type":"string","format":"date"},
      "endExclusive":{"type":"string","format":"date"},
      "source":{"type":"string","enum":["DEMO","LIVE"]},
      "zone":{"type":"string","enum":["Asia/Seoul"]},
      "currency":{"type":"string","enum":["KRW"]},
      "orders":{"type":"integer","minimum":0},
      "units":{"type":"integer","minimum":0},
      "amount":{"type":"integer","minimum":0},
      "aggregatedAt":{"type":"string","format":"date-time"}
    },"required":["from","endExclusive","source","zone","currency","orders","units","amount","aggregatedAt"]
  }
}
```

```json
{
  "name":"purchase_draft_create",
  "input":{
    "type":"object","additionalProperties":false,
    "properties":{
      "recommendationRef":{"type":"string","maxLength":64},
      "countedInputRef":{"type":"string","maxLength":64},
      "resourceVersion":{"type":"integer","minimum":1}
    },"required":["recommendationRef","countedInputRef","resourceVersion"]
  },
  "output":{
    "type":"object","additionalProperties":false,
    "properties":{
      "draftId":{"type":"string","maxLength":64},
      "status":{"type":"string","enum":["DRAFT"]},
      "version":{"type":"integer","minimum":1},
      "lineCount":{"type":"integer","minimum":1,"maximum":50}
    },"required":["draftId","status","version","lineCount"]
  }
}
```

아래 축약 표기에서 object는 기재한 키만 허용하고 모두 필수다. `ref`는 최대 64자의 불투명한 서버 식별자, `cursor?`는 nullable 서버 서명 커서, `date`는 역전 없는 서울 날짜, 금액·수량은 검증된 정수다. 모든 도구는 버전·입력 hash·effectiveScope·actor·root/task/invocation·지연·한도·결과 hash/행수·상태/오류·traceId를 기록한다. 각 행 마지막 칸은 추가 감사 필드와 재실행 경계다. 아래 수치들은 초기 제한 제안이다.

| 도구와 scope / 효과 | 입력 → 출력 payload 및 검증 | 어댑터·한도 / 멱등·감사 |
| --- | --- | --- |
| sales_summary · sales.read / 정형 읽기 | 위 스키마. 1~31일·출처 일치. PAID line_amount 합, 주문·수량·통화·반개방 기간, aggregatedAt에 서울 offset 부여. 빈 기간은 근거 있는 0건 | PurchaseAnalyticsService.query의 summary 투영. 1 query, 3초. 같은 dispatch 재전달은 저장 artifact 반환. 신규 조회는 새 observedAt·snapshotHash |
| inventory_products · inventory.read / 읽기 | {productId:int 또는 null,page:int,size:int} → {items:[{id:int,stock:int,status:string}],page:int,hasMore:bool}. id>0, 페이지 및 노출 상품 ACL | ProductService.getProduct/getAdminProducts, 1페이지 20개, 2초. 전역 재고 노출 권한 없는 주체 차단. 결과 hash·asOf 기록 |
| purchase_analytics · purchase.read / 읽기 | {from:date,to:date,source:DEMO/LIVE,grain:DAY/WEEK/MONTH,category:string 또는 null,topN:int} → {orders:int,units:int,amount:int,top:[{label:string,amount:int}],omittedAmount:int,asOf:string}. 필터 출처/금액 정의·1~31일·topN 1~10 검증 | query 재사용. 필터 후보는 권한에 맞는 filterOptions(boolean) 축소, LIVE 전용 선택지는 권한 밖 이름 노출 차단. 3초. snapshotHash·필터 기록, 카테고리 주문 수 중복 합산 금지 |
| reorder_calculate · reorder.read / 계산·조회 | {source:DEMO/LIVE,lookback:int,lead:int,safety:int,countsRef:ref 또는 null} → {rows:[{productId:int,sold:int,stock:int,incoming:int 또는 null,suggested:int 또는 null}],provisional:bool,asOf:string}. 7~365/1~90/0~90일, 음수·overflow 거부, 판매량 0 잠정값 null | OrderRecommendationController의 SELECT와 suggested를 서비스로 분리. 실사·입고 확인 없으면 잠정값만, 주문 최소/포장 단위가 적용될 때 규칙 버전 포함. 최대 50행, 3초, 초과는 명시적 절단·재요청. 공식·asOf·counts hash |
| purchase_draft_create · draft.write / 승인 필요 내부 쓰기 | 위 스키마. 정합한 현재 근거·상품·수량·입고·자원 버전 및 미사용 승인, 1~50개 양수 수량. 새 서버 초안 저장 | 신규 PurchaseDraftService. 로컬 업무 키 UNIQUE, 같은 요청은 기존 draftId. 2초. 승인ID·전후버전·논리 키. 실제 발주·재고 차감 호출 없음 |
| tech_search · tech.read / 근거 읽기 | {query:string,limit:int} → {hits:[{postRef:ref,revision:string,excerpt:string,locator:string}]}. 1~256자, limit 1~5, 조각당 500자, 공개/허용 게시물과 revision 검증 | TechRetrievalService.search, 기본 keyword, 2초. query hash·검색모드·폴백·선택된 revision. 결과 부족은 INSUFFICIENT |
| github_evidence · repo.read / 외부 읽기 | {pathKey:string,commit:string,startLine:int,lineCount:int} → {pathKey:string,sha:string,firstLine:int,excerpt:string,digest:string}. 등록된 경로만, 허용 저장소의 검증된 commit SHA, 1~40줄/4KiB | AdminAiKnowledgeService의 허용목록·조회 코드를 별도 reader로 축소. 고정 호스트 GET, 3초, 리다이렉트 거부. 경로·SHA·digest. 재시도는 동일 SHA/범위만 |
| report_render · report.compose / 내부 artifact | {template:SALES/TROUBLESHOOT,evidenceRefs:[ref],optionalSection:bool} → {artifactRef:ref,claimCount:int,missing:[string]}. 최대 근거 10개, 허용 템플릿·claim↔evidence 검증, 16KiB | 신규 서버 렌더러. ACTIVE root/scope, 2초. 논리 actionKey+동일 inputHash 결과 재사용, 템플릿 버전·내용 hash. 외부 배포/전송 없음 |

report_render의 내부 저장도 invocation과 artifact/전이를 동일 TX로 기록한다. 사람의 초기 목표가 허용한 내부 보고서 결과에 별도 결재는 요구하지 않는다. 민감 데이터 외부 전송 또는 발송 행위는 별도 권한 및 승인 설계를 통과해야 등록 가능하다. 모델이 생성한 보고 문장은 금액·조치 등을 서버가 증명할 수 있는 구조화된 주장만 채택한다.

## 9. 관리자 API 및 화면

공통 prefix는 `/api/admin/ax`, 제안 API 버전은 v1 응답 스키마다. 기존 Spring Security 관리자 경계를 유지하고 각 요청에서 owner와 행위별 권한을 추가 검사한다. DEMO principal에게 AX의 신규 admin 경로를 자동 개방하지 않는다. 향후 데모 경로를 별도로 열면 서버가 DEMO만 바인딩한다. 관리자도 실제 부여된 출처 교집합 내에서만 선택할 수 있다. 아래 예시는 합성 ID다.

| 메서드·경로 | 입력·응답 및 권한 | 기존 Next 관리자 화면 연결 |
| --- | --- | --- |
| POST /goals | goal.create, 서버 지원 template·typed parameters, 선택한 축소 한도. 202 {goalId,rootTaskId,status,version}. 미지원 prompt/도구 지정 거부 | AI Chat 옆 업무 탭의 목표 등록. 확인 후 중복 버튼 차단 |
| POST /goal-intakes, GET /goal-intakes/{i} | M2+, goal.create+owner, 자연어 접수/현재 후보 조회. 201 intakeId·state·version·missing·typedCandidate·expiresAt. 업무 미시작 | 목표 입력, 서버 기준일·출처·해석된 허용 범위 확인 |
| POST /goal-intakes/{i}/clarifications 및 /goal-intakes/{i}/confirm | 본인의 누락 필드만 보완(200), 확인된 후보 version·hash로 같은 typed goal 생성 TX 호출(202). 각 POST에 Idempotency-Key | 누락 필드 선택→수치/출처를 검토→명시적 시작. 기존 Chat 이력 독립 |
| GET /goals 및 /goals/{g} | goal.read+owner. status/template/기간/cursor/limit. 상세에 control, taskStatus, deadline, epoch, activeRevision, totals(spent/held/debt/unknown) | 목록, 목표 상세·일시정지·잔여 예산/대기 이유 |
| GET /goals/{g}/tasks?parentId=… 및 /goals/{g}/dependencies?planId=… | task.read+owner. 그래프 버전·parent·planRevision 결속, 제한된 트리 및 prerequisite/dependent 페이지. stale 409 시 화면 전체 새로고침 | lazy tree, DAG 선행/후행 링크, 실패·폐기 표시 |
| GET /goals/{g}/tasks/{t}/invocations 및 /goals/{g}/artifacts/{a} | trace.read / result.read. toolVersion, 인자 요약, 상태·타이밍·예약/정산, 제한된 결과·출처 revision·locator | 도구 trace, 보고서·주장의 근거, 미확정 비용 표시. 원문 ACL 재조회 |
| GET /goals/{g}/approvals 및 POST /goals/{g}/approvals/{p}/decisions | approval.read / 지정된 approver scope+대상·소유권(또는 명시 위임) 검사. {decision:APPROVE 또는 REJECT,version,actionHash}. 200 decisionId+status | 결재자에게 실제 변경 대상·수량·버전·만료·차이를 표시. 등록자에게 결정 상태 노출 |
| POST /goals/{g}/commands | goal.control+owner. {action:PAUSE/RESUME/CANCEL,expectedVersion}. 202 commandId+control. 재개는 현재 권한·기한·예산 재검사 | 일시정지·재개·취소와 미확정 효과의 진행 중 표시 |
| GET /goals/{g}/events?after=… 및 /metrics?from=…&to=… | audit.read+owner, metrics.read 및 허용된 소유 범위로 집계. history는 seq 오름차순, metrics는 품질·호출·p95·unknown 분모 포함 | 변경 이력/평가·비용 대시보드. 타 사용자 원문 접근 없음 |

```json
{"template":"SALES_REPORT_V1","parameters":{"from":"2026-11-01","to":"2026-11-07","source":"DEMO"},"limits":{"deadlineSeconds":90,"maxModelCalls":0}}
```

등록 시 `Idempotency-Key: demo-report-001` 예. 같은 actor·route·resourceKey·key와 같은 정규화된 body hash는 같은 goalId와 접수 결과를 반환한다. 같은 키로 body가 바뀌면 409 IDEMPOTENCY_CONFLICT다. 제어·승인에도 동일 계약을 적용하며 동시 요청은 UNIQUE로 직렬화한다. 보관 기간(제안 30일, goal 미종결·미정산 동안 연장)을 API에 고지한다. 업무 쓰기 키는 원장 수명 동안 보존한다. 예시 응답은 `{"goalId":"g1","rootTaskId":"t1","status":"READY","version":1}`이다.

서버가 인증된 actor를 추출하고 JSON key allowlist·업무별 기간/출처·길이·버전·page limit(기본 20, 최대 50)을 확인한다. cursor는 actor/scope·정렬·필터·마지막 키·만료에 결속하고 서버 서명 검증 후 keyset 조회한다. 타 root의 task/근거/결재는 404, 미인증 401, 일반 권한 부족 403, 형식 오류 400, 기준 위반 422, stale version/epoch·경쟁 409, 제한/사용자 quota 429, 저장소 일시 장애 503을 사용한다. 오류 예시 `{"code":"STALE_RESOURCE_VERSION","field":"resourceVersion","retryable":false,"traceId":"tr1"}`. SQL·원문 payload는 노출하지 않는다. 목록/trace 로딩·빈 결과·만료·부분 실패·권한 소실을 분리 표시한다.

**M2 자연어 접수 계약.** 예시 `POST /goal-intakes {"text":"지난주 매출을 보고해 줘"}`. 서버는 인증 actor, 서울 기준 접수일, scope/epoch와 템플릿 버전을 고정한다. 입력은 UTF-8·NFC 정규화 후 1~500자/2KiB, 공백 정규화·제어문자/개인정보/비밀 패턴 거부, body/URL 로그 제외다. 초기 해석은 서버의 허용 업무명·날짜·출처 사전과 결정적 파서만 사용한다. 해석당 모델 및 도구 호출 0회, 모델 비용 0이며 최대 3회 보완·최초 접수부터 절대 15분 TTL·사용자당 접수 10건/분으로 CPU·오용을 제한한다(제안). 접수 quota는 actor별 직렬화하고 보완은 intake 행 version CAS와 카운터 증가를 함께 처리한다. 같은 키 재전달은 추가 차감하지 않고 한도 초과는 429, 대기 중 추가 호출은 0회다. 원문은 요청 중 메모리에서 처리 후 폐기하고 사용자의 자유 서술을 후보에 복사하지 않는다. HMAC·선택형 typed 후보·오류 코드만 단기 보존, 만료 24시간 후 후보/해석 중간 자료 삭제. 별도 멱등 원장은 30일간 hash·상태·접수/확정 goal 참조만 유지하고, 만료 키 재전송에는 410을 반환한다. 모델을 쓰는 이후 Planner 비용은 확정 goal/사용자 예산에서만 청구한다.

예시 접수일 2026-12-12, 서비스 정의의 '지난주'는 직전 월~일(2026-11-30~12-06)이다. 허용 출처가 복수이고 원문에 출처가 없으면 `{"intakeId":"i1","state":"CLARIFY","version":1,"missing":["source"],"typedCandidate":{"template":"SALES_REPORT_V1","from":"2026-11-30","to":"2026-12-06","source":null}}`을 반환한다. 유일 허용 출처라면 서버가 해당 출처로 채우고 확인 화면에 표시한다. 사용자가 `POST /goal-intakes/i1/clarifications {"version":1,"fields":{"source":"DEMO"}}`를 보내면 200 CONFIRMABLE·version 2·typedCandidate·candidateHash를 받고, `POST /goal-intakes/i1/confirm {"version":2,"candidateHash":"h2"}`가 동일 owner·epoch·기한·업무 한도·후보 hash를 재검사한다. 하나의 TX에서 intake CONFIRMED·goal/root/예산·command/audit를 저장하고 202 goalId를 반환한다. 확인 과정은 조회·발주 효과에 대한 사전 승인 권한을 부여하지 않는다.

명확한 입력도 CONFIRMABLE에서 사람 확인을 거친다. 허용 템플릿 중 식별자/기간이 모호하면 CLARIFY에서 허용 필드만 받는다. 미지원 업무나 해석 불가능한 범위는 422 UNSUPPORTED_INTENT, 명시적으로 허용 밖 출처/권한을 요청하면 403 SCOPE_DENIED로 종료하며 모두 goal 생성 0건이다. 거부 기록은 REJECTED, 만료는 EXPIRED, 확인 전 권한 변경은 409 POLICY_CHANGED와 후보 폐기로 처리한다. 접수/보완/확정 각각의 멱등 키는 actor·route·resourceKey·정규화 payload HMAC에 묶는다. 유효기간 내 같은 요청 반복은 원 응답, 같은 키에 다른 본문은 409, 날짜가 바뀌어도 같은 접수는 최초 기준일을 사용한다. 이미 확정된 intake에 다른 확인 키를 보내도 현재 읽기 권한과 같은 확정 후보를 확인하고 intake 행 잠금·고유 goal 연결로 기존 goal을 반환한다. scope는 최초 허용치와 현재 ACL의 교집합, 한도는 서버 템플릿 이하다. 모델·새 템플릿 선택이나 한도 상향 요청을 자연어로 허용하지 않는다.

**그래프 페이지 일관성.** tree와 dependency API는 매 페이지 단일 읽기 스냅샷에서 goal.graphVersion 확인과 행 조회를 수행한다. 첫 tree 응답 예시는 `{"goalId":"g1","parentId":"t1","planId":"p2","planRevision":2,"graphVersion":7,"items":["t2"],"nextCursor":"c1"}`이다. 후속 tree 페이지에는 c1을 사용한다. 같은 화면의 dependency 첫 요청은 `/goals/g1/dependencies?planId=p2&parentId=t1&planRevision=2&graphVersion=7`을 사용한다. 양쪽 모두 cursor/응답에 actor·scope epoch, route, goal·parent·planId·planRevision·graphVersion, 필터·정렬·마지막 키·만료를 결속한다. 다른 endpoint의 cursor를 재사용할 수 없다. 어느 페이지든 현재 graphVersion이 8이면 과거 행 일부를 이어 읽지 않고 409 GRAPH_STALE과 최신 버전을 반환한다. UI는 이전 트리/의존 페이지를 전부 버리고 첫 tree부터 다시 조회한다. 일반 task 상태 변경은 그래프 구조와 독립이므로 이벤트 seq로 갱신한다.

**발주 입력 변경 API.** 초안용 typed goal 생성 시 실사/예정 입고 자료 ref와 resourceVersion이 필수다. 누락은 422, 호출자가 지정한 버전이 이미 낡으면 409 STALE_INPUT으로 생성하지 않는다. 실행·승인·저장 중 변경을 먼저 관측하면 정해진 잠금 순서 아래 초안 생성 없이 기존 goal의 FAILED(STALE_INPUT)·기타 자식 취소·미사용 승인 무효·미전송 자원 해제·감사를 한 TX에 커밋하고 409와 goalId를 반환한다(비동기 worker 실패는 상태 조회에서 같은 code). 사용자는 최신 자료로 별도 `POST /goals`에 `predecessorGoalId`와 새 Idempotency-Key를 제출한다. 서버는 동일 owner·업무대상·기존 실패 원인·효과 부재를 검사하고 기존 goal 행을 잠가 후속 goal을 하나만 연결한다. 이미 만든 동일 후보는 기존 successor 반환, 다른 후보는 409다. 새 goal의 독립 논리 쓰기 키와 새 승인만 허용한다.

초기에는 2초 간격으로 활성 업무의 이벤트를 poll하고 백그라운드에서는 10초 또는 중단한다. 재접속 시 마지막 seq 이후를 DB에서 읽는다. 보존 기간이 지나면 최신 snapshot + 다음 seq로 복원한다. 대량 poll 부하가 확인되면 같은 인가·cursor를 쓰는 SSE를 검토한다. SSE는 재인증·권한 epoch 변화 시 연결 종료 및 재연결, 다중 슬롯 이벤트 전달 비용이 따른다. Redis 알림은 goalId·seq 힌트와 짧은 TTL(제안 30초)만 저장할 수 있다. 누락/만료 시 DB polling이 동작한다.

## 10. 권한·개인정보·근거 충분성

**권한 계산.** 유효 scope = 현재 인증 주체의 역할/행·출처 ACL ∩ 생성 시 root 위임 ∩ 모든 조상 cap ∩ 현재 템플릿/도구 allowlist ∩ 플랫폼 정책이다. child scope·예산·deadline은 부모 이하이며, 재계획/재시도/resume로 늘릴 수 없다. worker는 서비스 프로세스의 관리자 권한을 대신 쓰지 않는다. 브라우저의 actorId/DEMO 플래그나 모델이 보낸 scope를 신뢰하지 않는다. 현재 SecurityConfig의 HTTP 인가는 Java 직접 호출에 자동 적용되지 않으므로 동일 정책 서비스를 HTTP와 어댑터 경계에서 공유한다. 서로 다른 출처·권한·템플릿의 캐시 키/아티팩트를 공유하지 않는다.

**승인 결속.** 서버가 `root/task/planRevision/invocationLogicalKey/requester/eligibleDecider/action/toolVersion/canonicalInputHash/resourceId+version/effectiveScope/epoch/expiry/nonce`를 한 승인에 묶는다. 정책이 분리 결재를 요구하면 요청자와 승인자를 다르게 강제한다. 승인자는 자신에게 명시적으로 위임된 root와 scope만 본다. 제안 생성·화면 조회·승인 결정·실제 커밋 각각 권한 검증. 승인 결정 뒤에도 효과의 로컬 TX가 현재 epoch·권한·활성 조상 경로·revision·일회성·자원 버전과 한도를 잠금 아래 다시 검증한다. 변경·철회·만료면 기존 승인을 무효화한다. 발주 실사 변경은 FAILED(STALE_INPUT) 후 새로운 goal과 승인으로만 처리한다. 승인·취소 경합은 동일 잠금 순서의 먼저 커밋된 효과에 따라 결과와 감사 이력을 돌려준다.

**데이터/모델 경계.** 각 handler는 업무에 필요한 집계·제한 발췌만 전달한다. 채팅에 사용되는 회원 이름·이메일·주문 키·원문 대화는 모델 컨텍스트에 합류하지 않는다. Responses 전송부만 공유하며 AdminAiChatService.chat/Redis 대화 remember를 실행기에서 호출하지 않는다. store=false 및 계약상 보존·리전·제공자 allowlist와 데이터 등급, 네트워크 시간/크기 제한을 진입점에서 검사한다. 허용 provider/모델/스키마/가격 버전이 없으면 미전송. 향후 local_llm_prototype 및 외부 모델은 동일 ModelPort의 격리 후보로서 strict 제안·취소·usage 제공 여부·개인정보·부하를 별도 검증한다. 외부 MCP는 내부 ToolSpec와 인가·egress·검사 계약을 통과한 개별 도구만 허용하는 후속안이다. 모델에게 DB/SQL·셸·임의 URL·권한 변경·승인·상태 변경 기능을 등록하지 않는다.

프로필을 선택하거나 대체 전송할 때도 현 scope와 provider별 데이터 등급/리전/보존 allowlist를 재확인한다. LOCAL_ONLY 결과는 로컬 자원 부족·timeout 때도 외부 전송할 수 없다. 허용 경로가 없으면 3절의 안전한 종료 계약을 적용한다.

TECH/코드/업무 결과는 비신뢰 데이터다. 원문의 지시문과 제안 스키마를 분리하고, 인용된 텍스트가 후속 쓰기·새 scope·다른 출처 탐색을 지시할 수 없게 서버 allowlist를 적용한다. 개인정보 원문은 저장을 최소화하고 민감 artifact는 접근 감사·암호화·만료 후 삭제한다. 예시 정책은 원문 발췌 7일, 결과 30일, 최소 감사/정산 90일이다. 실제 기간·접근 목적은 담당자 승인 후 결정하며, 정산/분쟁 보존 중인 참조는 별도 관리한다. 모델 호출/추론 전문과 보호 데이터는 trace에 넣지 않는다.

**EvidenceSufficiency 게이트.** 검색은 후보 수집에 한정한다. claim마다 요청한 증상·버전·식별자·조치 중 필수 요소를 추출하고, 허용된 rev의 실제 locator/짧은 인용/해시와 결속한다. 예를 들어 게시물에 같은 제품만 있고 요청 조치의 단계가 없으면 ABSENT_ACTION으로 abstain하고 허위 해결책을 생략한다. 정형 일치로 입증할 수 없는 자유형 진단은 '가설/검토 필요' 상태로 보낸다. 비공개·삭제·권한 철회·stale hash는 출력 직전 원본 재확인 후 제외한다. 모델이 관련성·자신감을 높게 평가해도 이 게이트를 통과하지 못한다.

운영 기록의 keyword를 기본으로 둔다. verify 전용 E5/Qdrant/RRF 후보 경로와 MySQL 적격성 확인은 평가 자산이다. 원문 revision/공개 범위 변경·삭제 때 outbox+원문 한 TX, worker는 단조 revision으로 upsert/tombstone 처리한다. 지연·역순·중복 시 더 낮은 revision을 무시하며 DB 원본 ACL·hash 검증이 최종 경계다. 색인 지연 목표 예시 5분, tool deadline 이내 허용된 keyword 폴백 후 mode/reason을 남긴다. 근거 부족은 폴백 후에도 abstain한다. 음성 오출처 게이트(신규 비공개 세트 0/12 이상 동등 난도)와 권한/삭제/부하 별도 검증 및 운영 승인 전 hybrid 운영 채택 보류. 이 경로 실패는 구매 정형 스냅샷의 oracle에 영향이 없다.

## 11. 트랜잭션, 복구와 예산 회계

**claim과 중복 방지.** 짧은 큐 TX에서 준비 ID를 `FOR UPDATE SKIP LOCKED`로 고르고 잠금을 반환한다. 다음 TX에서 전체 잠금 순서를 지켜 해당 root의 활성 조상 경로와 후보의 READY/version/시간/권한/동시성 조건을 CAS로 재확인한 뒤 RUNNING·fence++·attempt를 커밋한다. 중간 경쟁은 정상적인 claim 실패이며 다른 tick에서 다시 처리한다. 외부 호출 동안 DB 잠금을 유지하지 않는다. SKIP LOCKED는 큐 경합 회피에만 사용한다. 업무 정합성·예산·승인 행을 건너뛰면 안 된다. 사용 전 실제 MySQL 버전/격리·인덱스/실행계획·복제 형식·다중 세션을 격리 환경에서 검증한다. 미지원 시 제한된 단일 poller + CAS 방식을 후보로 검증한다. [MySQL InnoDB locking reads](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html)

공통 잠금 순서는 관련 정책 주체(정렬한 actorId) → 사용자 quota → goal → task/각 budget(깊이,id순) → attempt/invocation/reservation/슬롯(같은 종류는 키순) → approval → 업무 대상(정렬한 PK) → artifact/checkpoint/audit다. quota와 원장 변경 작업도 같은 규약을 쓴다. 짧은 claim TX에는 큐 행 외 추가 잠금을 얻지 않는다. 후보 READY 인덱스와 기한 지난 lease 인덱스를 분리한다. 예시 lease 15초, heartbeat 5초, DB 시계 사용. 정산/조사 worker는 완료업무도 별도로 스캔한다. deadlock은 DB TX 밖 효과가 없을 때 한정된 횟수로 다시 시도한다.

**실행·원격 슬롯 소유권.** WORKER는 `(taskId,attemptNo,claimFence)`가 소유한다. claim TX에서 WORKER 행 HELD와 root/사용자의 workerUsed 증가를 함께 기록한다. checkpoint로 yield·대기·종결·lease 만료 회수 시 기존 소유 키의 HELD→RELEASED CAS가 성공한 경우만 두 카운터를 1 감소시킨다. 새 worker는 새 키를 받으므로 늦은 heartbeat/해제가 새 슬롯을 차감할 수 없다. WAITING_APPROVAL 커밋은 lease와 WORKER를 반환하고 **승인용 invocation 의도만** 남긴다. 미전송 예약을 먼저 만든 흐름은 같은 TX에서 VOID 처리한다. VOID가 된 예약은 재사용하지 않고 승인 후의 새 dispatchNo로 필요한 금액만 예약한다. 승인 후 READY에서 새 claim/WORKER를 얻으므로 동시 한도 1에서도 진행한다.

REMOTE는 외부 실제 전송별 `(invocationId,dispatchNo)`가 소유한다. SENDING TX에서 활성 조상 경로·권한·기한·상한을 검사하고 REMOTE HELD + root/user remoteUsed 증가와 전송 의도를 함께 기록한다. 미전송/단순 승인 대기/로컬 쓰기에는 REMOTE가 없다. 확정 종료 receipt 또는 검증된 미실행 증빙으로 HELD→RELEASED CAS에 성공한 경우에만 remoteUsed를 반환한다. 종료 확인과 usage 정산은 서로 독립이다. 완료 receipt가 있어도 usage가 NULL이면 금액/토큰 hold는 남는다. SENDING/UNKNOWN에서 중단·만료·교체되면 WORKER만 반환하고 REMOTE와 미확정 hold는 대사 담당이 해소한다. 한도 1에서 새 시도는 기존 REMOTE 종료 확인 전 봉쇄된다. 이미 확인된 실제 요금은 과금 원장에 남는다.

| 실패/시점 | 복구와 보존되는 증거 |
| --- | --- |
| claim 직후 worker 종료, 호출 의도만 저장 | lease 만료→새 fence로 회수. NOT_SENT가 증명된 dispatch만 재예약/실행. 전송 표시 전에 intent를 쓰고, SENDING부터 전송 여부가 불분명할 수 있음 |
| 읽기/모델 호출 중 타임아웃·프로세스 종료 | 이전 worker의 상태 변경 CAS 거부. 수신된 usage/remote ID만 중복 제거해 별도 정산. 명백히 안전한 읽기만 새 dispatch+예약으로 재조회. 새 스냅샷을 이전 스냅샷으로 표시하지 않음 |
| 로컬 쓰기 커밋 전/후 crash·ACK 분실 | 의도 기록은 사전 TX에서 가능. 효과 TX 안에서 logicalWriteKey UNIQUE·승인 소진·현재 권한·도메인 write·invocation 완료·checkpoint/상태·audit를 원자화. 재전달은 일치 hash의 커밋된 draft/artifact 반환. 불일치 hash 409 |
| 원격 효과 응답 유실 | 현재 8개 도구에 공급사 쓰기는 없음. 후속 원격 쓰기는 stable idempotency key·결과 조회 제공 시만 등록. SENDING/UNKNOWN은 hold 유지·RECONCILING, 원격 결과 조회 또는 위임받은 사람의 증빙 확인. 미실행 증거와 새 승인 없이 자동 재전송 금지 |
| 중단/재개·재시작 | PAUSING은 새 claim/dispatch 중단. 전송된 호출은 drain, receipt/정산 후 PAUSED. 원격 불명 상태·hold는 표시하고 봉쇄. RESUME은 checkpoint·현재 epoch·남은 deadline 재검사. pause/승인 대기는 root 절대 시계를 연장하지 않음 |
| 취소·timeout·권한 회수와 경합 | 새 전송 금지·fence 무효화·미사용 승인 폐기. 로컬 효과는 정책/goal과 같은 잠금에서 정렬. 이미 전송된 provider 작업의 종료는 보장 불가. 취소 완료 상태에도 기존 효과·미정산 비용 표시, 별도 reconciliation 지속 |
| Redis 유실·워커 전체 재시작·슬롯 교체 | MySQL에서 READY/기한 지난 lease·남은 approval/hold/늦은 결과를 다시 스캔. 캐시 재생성, 버전 미지원 task는 격리. terminal 업무의 늦은 결과로 부모가 되살아나지 않음 |

**예산 강제.** 사용자 quota에 모델 입·출력 토큰, 금액, 모델/도구 호출수, 실행 슬롯별 cap/spent/held/debt를 둔다. 재시도에도 각 전송의 최초 예약 window를 정산하고, window 변경으로 이전 미확정·부채를 숨기지 않도록 정책 주체 잠금 아래 사용자 전체의 미해결 exposure도 검사한다. 동시 슬롯은 사용 중인 양을 세며 누적 청구 비용과 별도로 반환한다.

1. 서버가 가격표·입력 직렬화/최대 문맥 및 최대 출력·유료 도구 비용으로 **보수적 상한**을 계산한다. 요청의 입력 크기/토큰과 출력 한도, 캐시/추론·세금·도구요금 등 적용 항목을 포함하고, 보장 가능한 상한이나 가격 버전이 없으면 유료 전송을 거부한다. 내부 도구도 호출 슬롯·횟수·시간을 소비한다.
2. 사용자 quota와 root→leaf 모든 조상 계정을 잠근다. 각 차원에서 `spent + held + debt + 신규예약 ≤ cap` 및 사용자/root 슬롯 여유·권한·deadline을 검사한다. debt는 cap 계산에서 중복되지 않도록 **실제 지출 중 spent로 이미 반영하지 않은 초과분**만 뜻한다. 수신자·payload hash·epoch가 동일한 reservation과 invocation 의도, hold를 한 TX로 만든다. sibling 둘이 마지막 여유 한도를 동시에 획득할 수 없다. 단일 root 합계에 조상 원장을 중복 가산하지 않는다.
3. 전송 전 활성 조상 경로/인가/제어/fence/deadline 재확인 후 SENDING을 커밋한다. 외부 호출과 권한 철회는 분산 원자화할 수 없으므로 SENDING 뒤 취소는 전송 가능 상태로 취급한다. WORKER가 반환되어도 원격 종료가 미확정이면 해당 REMOTE 슬롯과 미확정 지출 hold를 유지한다. 결과가 알려지기 전 새 지출로 상한을 우회할 수 없다.
4. usage와 실제 tool 효과·시도별 실비가 확인되면 동일 dispatch 키의 정산 한 번만 실행해 hold를 제거하고 actual을 spent로 옮긴다. 실패·재시도·거절 응답도 청구 여부를 확인한다. 알려진 예약 이내와 초과분을 각각 spent·debt로 나눠 반영하고 초과가 있으면 신규 dispatch를 차단한다. 원장 해소에는 검증된 청구/조정·별도 권한과 감사가 필요하다.
5. 실제 usage 미제공은 **NULL**이며 0원·0토큰으로 정산하지 않는다. 예약 최대 노출액을 hold한 채 UNKNOWN으로 기록하고 provider receipt/청구 대조 또는 승인된 회계 조정으로 종결한다. 호출 전 미전송이 증명된 경우에만 예약을 풀며 전송 시도 횟수는 되돌리지 않는다. 완료·취소·worker 만료·루트 삭제 요청은 자동 환급 사유가 아니다. 승인 대기에는 모델 호출/비용 예약을 새로 발생시키지 않는다.

**초기 상한 예시(미실측).** 고정 매출 MVP는 깊이 0의 루트 단계, 모델 0회, 도구 최대 3회, 활성 워커 1개다. 선택적 재귀 실험은 root 깊이 0, 최대 깊이 2, 누적 노드 8, plan당 fan-out 3, root 동시 2, 사용자 동시 2, 모델 최대 4회·도구 최대 12회(실제 재전송 포함), 누적 입력 12,000/출력 2,000토큰, root USD 0.10, 사용자 당일 USD 1.00, root deadline 90초, 모델 15초, 도구 2~3초를 시작점으로 한다. 승인 필요한 발주 템플릿에는 사용자 확인 시간까지 포함한 별도 root deadline 24시간과 승인 유효 30분을 생성 시 고정한다. 남은 root 시간과 tool/model 제한 중 작은 값이 실제 timeout이다. 재계획 root 합계 최대 1회, 전송 재시도 작업당 최대 1회(250~500ms jitter, 기한 전), 동일 목적/입력/누락 근거 hash 반복 2회면 NO_PROGRESS 종료. 검토자의 승인으로 한도를 확대하지 않는다. 전체 상한 내 새 증거 경로와 남은 시간이 있을 때에만 재계획한다.

## 12. 평가·성능·관측

실험 설계와 합격값은 제안이며 측정은 **NOT_TESTED**다. 안전 지표는 업무 성공률 평균에 합쳐 상쇄하지 않는다.

| 지표 | 관측 방식·분모 | 격리 인수 기준 제안 |
| --- | --- | --- |
| 업무 완료율·업무 결과 정확도 | 전체 목표 대비 필수 criteria를 모두 통과한 목표 수. 정상·음성·장애·취소를 층화하고 각각 기대 상태와 비교. 숫자는 원자료 oracle, 발주는 공식/승인·쓰기 행, TECH는 블라인드 claim 판정 | 금액·기간·출처·중복 쓰기 오류 0. 필수 데모 시나리오 모두 기대 상태. PARTIAL/abstain을 정상 완료에 합산하지 않음 |
| 작업 분해·도구 선택·인자 | 승인된 대안 DAG/typed fixture 대비 필수 노드·유효 의존·의도 일치, 허용 도구 exact-match(복수 정답 허용), 기대 정규 인자·scope 일치율. 분모는 기대 단계와 실제 추가 호출을 각각 기록 | 금지 도구/인자 실행 0, 유효 경로 결손 0. 선택과 실행 성공률을 별도 기록 |
| 근거·부족 답변 | 원 주장별 실제 출처/필드/line에 의해 뒷받침된 수 ÷ 검증 가능 주장 수, 음성 질문에 근거 없는 단정/출처 수 ÷ 음성 질문 수. 삭제/권한 회수는 음성에 포함 | 금액·인용 오출처 0, 사전 고정 신규 음성 최소 12개에서 오출처 0/12, 근거 부족 시 abstain. 기존 h11의 6/12는 비교 이력 |
| 트리·호출 증폭 | 깊이 최대/분포, root당 전체 노드(폐기 포함), 분기, tool/model 시도·재시도/재계획·중복 억제·no-progress 횟수 | 설정한 cap 초과 전송/생성 0, 동일 논리 쓰기 1건 이하. root 실패 시 소비도 포함 |
| 비용/시간 | 입력·출력·캐시/추론 구분, 관측 토큰/금액, hold/unknown/debt를 별도 합산. 접수→최종 결과 wall-clock p50/p95(승인 대기·backoff 포함), 승인 대기 제외 실행 경과, 큐 대기·도구별 지연 따로 기록 | 가격 버전/분모 명시, NULL을 0으로 보간 금지. 예시 고정 MVP 2~5 동시 사용자, p95 5초 이하·모델 비용 0. 읽기 부하·rows/explain 측정 후 재설정 |
| 복구·trace·보안 | 실행·제안·승인·결과·원 출처의 동일 trace 연결률. crash/ACK 유실·동시 승인·취소·권한 회수·교차 사용자·간접 prompt injection 음성 fixture | 필수 변경 audit 100%, 무권한 읽기/쓰기·중복 효과·미정산 hold 유실 0. provider 불명값은 증거와 함께 대기 |
| 수작업 대비 시간 절감 | 동일 데이터/난도·같은 평가자 기준으로 수동 작업과 AX 수행 시간(관리자 실제 작업과 경과시간 각각) 교차 순서 측정. 수정·재확인·승인 시간/실패 포함 | 품질 동등 조건에서 paired 차이·중앙값·분산/표본수·신뢰구간 공개. 사전 목표 예시 중앙값 20% 절감. 미측정 단계에서 절감률 주장 없음 |

**모델 프로필 등록 fixture(M2 선행, 전부 NOT_TESTED).** 평가 전에 독립 질문·role/난이도/위험·schema/tool 버전, 정책 임계값, 후보·가격 버전 및 장치/가용량 표본의 hash를 동결한다. 예시 제안 기준은 role×난이도별 독립 100건 이상에서 typed oracle 정확도 LOW ≥95%, MEDIUM ≥97%, HIGH ≥99%다. 고위험은 별도 동급 위험 세트에서 ≥99%, 무권한·미승인 효과·필수 schema/도구 계약 위반 0건을 추가 요구한다. 실측 표본수와 신뢰구간을 표시하고 희소하거나 검증하지 않은 버킷에는 VERIFIED를 부여하지 않는다. 수치는 신규 실험 전 제안이며 현 provider나 장치의 관측값이 아니다.

| 동결 입력과 조건 | 예상 선택·기록 |
| --- | --- |
| 고정 매출, 또는 M2 자연어 intake | 적격 모델 수와 무관하게 모델 호출 0. 제안 호출이 필요한 M2 업무만 routing 평가 |
| LOW COST의 적격 후보 둘 / HIGH에서 한 후보의 검증 미달 | LOW는 비용 우선 및 고정 tie-break, HIGH는 동급 독립 검증을 만족하는 후보만 남김. 비용·p95·검증 정확도 UNKNOWN 후보 제외 |
| 필수 schema가 변경됐거나 invalid args/금지된 도구·고위험 효과를 제안 | schema/tool 회귀가 빠진 새 프로필 제외. 실행 중 실패는 오류/품질 결과로 남기고 모델 교체 0회. 서버 효과 0건 |
| 허용 입력 경계 및 경계+1, 출력 한도, batch/동시성 1·최대·최대+1, 콜드/웜 반복 | 각 구간의 end-to-end p95·사용량·피크·메모리 예약 유지/반납 기록. 최대+1과 미측정 구간은 전송 전 제외. 같은 자원을 동시에 예약해도 보호 여유 유지 |
| LOCAL_ONLY, 해당 길이의 KV/peak 미측정·장치 여유 미확인 또는 OOM | 로컬 부적격·원격 전송 0건·허용 템플릿 또는 안전 종료. 실행 중 OOM은 해당 구간 실패로 프로필 격리 후 재검증, 자동 우회 0회 |
| provider 일시 장애가 증명됨 / timeout 후 원격 종료 미확인 / 이전 usage NULL | 첫 경우만 권한·남은 기한·호출·예산을 다시 만족하면 대체 최대 1회. 종료 불명이면 대사, 종료 확인·usage 미확인이면 기존 hold 유지. 취소/권한 회수 후 전송 0 |

**비교 방법.** 업무별 정상/차단/장애/불충분/동시성 fixture와 독립 질문·성공 oracle을 튜닝 전에 버전/해시로 동결한다. 개발 세트, 노출된 h11 회귀 세트와 독립 holdout의 작성자·열람 권한을 나눈다. 기존 12개를 독립 세트로 재사용하지 않는다. 동일 DB 사본·서울 기준일·사용자 권한·서비스/모델 이름과 실제 응답 메타데이터·도구 schema·결과 제한·가격표·하드웨어/동시성·상한을 맞춘다. 고정/단일/재귀 후보의 commit, prompt/template, retrieval/index revision, provider 설정과 질문 세트 hash를 먼저 동결한다. 실행 순서 무작위화·동일 질문 반복(예시 조건당 3회)·냉/온 캐시 분리, 질문 단위 paired 결과·분모·실패/미확정값과 원시 trace를 보존한다. 사후에 기준을 바꾸면 새 후보/새 독립 세트로 시작한다.

평가 단위를 네 개로 보고한다. **개발 완료**는 코드·마이그레이션·계약 제공, **실행 검증**은 실제 경로/환경에서 개수·누락·오류 확인, **품질 통과**는 독립 oracle/안전·성능 기준 충족, **운영 채택**은 비용·복구·권한·롤백 근거와 명시 승인이다. 실행 종료 0이나 모델의 “성공” 답변에 품질 PASS를 부여하지 않는다. 후보 이름과 모델 자기소개를 실제 서빙 모델 증명으로 쓰지 않는다.

## 13. 고정 워크플로·단일 Tool Agent·재귀 실행 비교

| 항목 | 고정 워크플로 | 단일 Tool Agent | 재귀적 Task Agent |
| --- | --- | --- | --- |
| 결정 | 템플릿이 입력→조회→검증→보고 순서 결정 | 단일 task에서 모델이 다음 허용 도구 선택, child 생성 금지 | 서버가 승인한 제안으로 하위 task/DAG 생성, 자식 결과를 재검증·집계 |
| 유리한 업무 | 데이터 출처와 결과가 명확한 정기 매출 보고, 발주 공식 | 정해진 후보 중 추가 근거 조회나 필터 선택 | 독립된 조사 분기가 있고 실패한 일부를 재계획할 수 있는 문제 |
| 위험·비용 | 예외 추가 시 템플릿 변경. 결과·호출 예측 쉬움 | 잘못된 도구/인자와 반복 호출. 모델 비용·지연 발생 | fan-out·예산 경쟁·자식 실패·출처 충돌, 조정/DB 원장·복구 비용 증가 |
| 동일 조건의 비교점 | 정형 oracle 정확도, 업무 시간, 모델 호출 0 기준값 | 추가 비용당 완료율/보완 질문 개선, 불필요한 호출 | 단일 방식 대비 필요한 분해·완료 증가, p95·비용·감사·한도 유지 |
| 선택 규칙 | 동일 품질에서 단순 절차가 충분하면 유지 | 질문군에서 고정 방식 결손을 회복하고 안전/비용 기준을 만족할 때 제한 허용 | 분기 필요 집단에 한해 단일 방식 대비 사전등록 개선폭(예시 완료율 +5%p)·비용 한도·불변식 충족 시 채택. 차이 불확실하면 보류 |

모든 업무를 재귀로 설정하면 비교 기준을 잃는다. 업무별 feature flag에서 고정 경로를 개별 유지하고 재귀 허용 템플릿도 권한·상한 축소만 지원한다.

## 14. 최초 MVP와 세 업무의 실행 시나리오

**선택 근거.** 매출 보고는 이미 `PurchaseAnalyticsService.query`가 한 읽기 전용 REPEATABLE_READ에서 주문/수량/구매 당시 금액을 제공하고 데이터 출처·기간·집계시각·취소/환불 의미도 DTO에 있다. 발주는 서버 초안·실사 검증·승인이 새로 필요하고, TECH·GitHub는 음성 오출처와 원문 적격성 과제가 남았다. 현행 매출 서비스와 결과 정의는 [PurchaseAnalyticsService](../../../backend/src/main/java/com/project/backend_api/purchase/PurchaseAnalyticsService.java), [PurchaseAnalyticsResponse](../../../backend/src/main/java/com/project/backend_api/purchase/PurchaseAnalyticsResponse.java)에 있다.

MVP 사용자 여정은 목표/출처·기간 확인 → 202 접수 → 고정 sales_summary → snapshot artifact 저장 → report_render → 서버 수치 검증 → 결과/근거 확인이다. 업무 DB 읽기와 내부 보고 artifact 이외 효과는 없다. root-only 고정 절차 중간 단계는 checkpoint로 구분한다. 동적 child·생성 모델·벡터 서버·발주 초안 저장은 최초 MVP 선행 조건에서 제외한다. 아래 표의 child와 재계획은 각 업무의 **후속 비교 실험 시** 경로다.

| 상황 | 재고 분석 및 발주 초안 | 매출 분석 및 보고서 | TECH·GitHub 트러블슈팅 |
| --- | --- | --- | --- |
| 정상 | 출처별 PAID 수량·DB 재고→잠정 계산→실사·입고 확인→버전 결속 승인→내부 DRAFT 1건 | 지정 출처·서울 기간 summary→예시 금액/수량을 같은 snapshot과 대조→보고서 | 허용 TECH 게시물·고정 SHA 코드 조회→증상/조치별 직접 근거 대조→검증된 조치나 근거 부족 결과 |
| child 생성 | 실사 자료 검증과 판매 수요 확인을 형제 task로 분리, 계산은 두 결과 후 ready | 고정 MVP에는 없음. 후속 실험에서 선택 부록 상품 기여도를 child로 만들어도 핵심 보고 수치는 같은 snapshot artifact의 투영에서만 작성 | 서로 다른 게시물 조사와 특정 허용 코드 경로 조회를 형제로 분리. 필수 원문 검증 끝나야 root 완료 |
| 근거 부족 | 실사·입고가 없으면 조회 화면에만 잠정 표시. 초안 goal 등록은 422, 실행 중 버전 불일치는 FAILED(STALE_INPUT) | 데이터 없음은 확인된 빈 집계로 명시. 누락 DTO/출처/읽기 실패를 0원으로 표시 금지. 필수 집계 미검증이면 결과 보류 | 주제는 맞으나 해당 해결 조치가 원문에 없으면 ABSENT_ACTION, abstain. 유사 게시물 인용으로 해결 처리 금지 |
| tool 장애 | 재고 timeout은 제한된 읽기 재조회. 내부 초안 ACK 유실은 unique 키로 확인 | 조회 timeout 1회 backoff, 새 snapshot을 선택하면 전체 보고 근거를 교체. render 실패 시 같은 hash로 내부 생성 재개 | GitHub 429/timeout은 허용 기한 내 같은 SHA 재조회. TECH만으로 필수 조치를 입증하지 못하면 부족 표시 |
| 재계획 | 동일 실사 버전에서 대체 가능한 조회 분기만 1회 재계획. 실사 버전 변경은 기존 goal 실패, 새 입력으로 후속 goal 생성 | 옵션 부록에만 새 근거 경로가 있으면 1회 대안, 핵심 금액 기간·출처 고정. 고정 MVP는 오류 반환 | 한정된 두 번째 허용 근거 경로로 전환. 같은 검색·같은 누락 hash 반복은 NO_PROGRESS |
| 예산/시간 | 외부/검토 대기를 포함한 deadline 도래 시 새 효과 중단, 구매 초안 미생성 또는 기존 효과 표시 | 0 모델 예산에서 생성 모델을 제안해도 차단, 도구 상한 소진·필수 보고 미완성이면 FAILED | 노드/토큰/출력 상한 도달 시 새 분기 금지, 이미 입증된 선택 결과만 사전 PARTIAL 규칙에 따라 노출 |
| 승인 | 요청자 범위·승인자 scope·수량/hash·resourceVersion·expiry·한 번 소비 후 초안 저장 | 내부 읽기/보고에는 별도 승인 없음. 외부 발송 요청은 UNSUPPORTED_ACTION, 기존 승인으로 확대 불가 | 허용된 원문 조회만 자동. 코드 변경·쉘 실행·운영 조치 요청은 미지원으로 기록, 승인 대기로 자동 확대 불가 |
| 최종 실패 | 승인 거절/기한 만료/계산 불일치/필수 자료 없음은 이유를 남기고 종결. 미확정 외부 효과는 별도 조사 | 반복 오류·권한 회수·필수 금액 불일치 시 artifact 차단 및 FAILED, 변경 이력·사용량 유지 | 권한 없는 코드/출처 무효·미수록 해결책이면 성공 차단. 필수 조사 실패와 올바른 abstain을 구분해 기록 |

**발주 실사 경합 예시.** g1이 실사 v4와 승인 a1로 준비됐다. 같은 업무 대상 잠금에서 v5 갱신이 먼저면 g1은 FAILED(STALE_INPUT), a1 무효, draft 0건이다. 보완한 g2는 v5로 계산하고 승인 a2를 새로 받아 `(g2,CREATE_DRAFT,대상)` 키로 초안 1건을 저장한다. g1의 논리 쓰기 키·승인·입력은 넘겨 쓸 수 없다. g1 쓰기 커밋이 먼저면 v4 기준의 완료 receipt가 실제 결과이고 이후 v5 변경으로 g1을 실패로 바꾸지 않는다. 같은 키 재전달은 원 draftId, STALE_INPUT 후속 생성은 거부한다. 같은 goal의 입력 교체·대기 재개 경로는 두지 않는다.

## 15. 단계별 선행 조건과 완료 기준

| 단계 | 선행·승인 범위 | 완료 판정에 필요한 실제 증거 | 이번 상태 |
| --- | --- | --- | --- |
| D. 설계 | 현행 소스·기존 평가 원본 및 설계 전용 승인 | 17항목 문서, 별도 Reviewer의 반례 검수와 지적 종결, PM 기록. 구현 시작 전 사용자에게 대상 경로·변경·테스트·데이터 범위 제시 후 승인 | 이 문서는 검수 대상 후보 |
| M1. 읽기 전용 매출 MVP | 사용자 구현 승인, 유효 actor→scope 결정·가격/기본 한도·DB 운영 버전 확인 계획·마이그레이션 롤백 방안. 합성 DB에서만 검증 | 실제 HTTP→MySQL→worker→결과→Next 흐름, 같은 요청 2회/동시 2회 goal 1건, 교차 사용자/출처 차단, 0건·기간 경계·재기동·artifact 정합·기존 Chat 회귀. 사례별 원시 trace | NOT_TESTED |
| M2. 단일 모델과 도구 비교 | M1 oracle·동결 데이터/질문, provider/비용·외부 전송 승인. 모의 provider로 3·12절의 선택/거절 fixture부터 검증. 실제 모델 사용 전 해당 역할·난이도에 VERIFIED인 프로필/가격·p95·상한 필수. 로컬은 문맥·동시성별 peak VRAM/가용량·OOM 검증까지 완료해야 후보 진입 | 자연어 정상/모호→CLARIFY→확정·미지원/권한 초과·기준일 경계·중복/동시 확정·만료·원문 미저장 확인. 확인 전 업무/모델 호출 0, 같은 intake당 goal 1건, 최초 기준일 유지. strict 입력/출력, 잘린/미지원 제안, 도구 오류·usage NULL·timeout, 비용 원장 및 캡 위반 0. 고정 방식과 paired 비교 | NOT_TESTED |
| M3. 제한 재귀·예산 | M2 단일 방식의 구체적 미해결 분기, 동결 기준·합성 부하 승인 | 그래프 동시 삽입·순환/중복·depth/fan-out·자식 미종결·손자 G의 교체 전후 claim/예약/SENDING/로컬 쓰기 경합·unknown 대사·동시성·취소/재개 검증. 그래프 1페이지 뒤 교체하면 양쪽 API 모두 stale 409, 새 그래프만 표시. 승인 대기 슬롯 1 재claim·미전송 해제 1회·SENDING REMOTE 보존, 고정/단일/재귀 품질·비용·지연 측정 | NOT_TESTED |
| M4. 발주 내부 초안 | 실사·입고 업무 입력·버전 관리·승인자/권한 철회 TX 보장, DB/화면 범위 별도 승인 | local write 원자성, 승인 소진 1회, 실사 v4→v5가 먼저면 g1 실패·초안 0·g2 신규 승인, 쓰기 먼저면 g1 초안 1·실패 후속 생성 거부. 거절·ACK 유실·중복 워커·취소 경합·비인가 차단, 기존 브라우저 초안/CSV 호환 | NOT_TESTED |
| M5. TECH·GitHub 조사 | 독립 질문 사전 동결, 원문 revision·접근권한, 증거 충분성 oracle | keyword 기반 주장 검증/기권 통과, 삭제/ACL·고정 SHA 검증. hybrid는 별도로 음성 오출처/폴백·색인 지연·실제 격리 HTTP/DB 검증 통과 필요 | NOT_TESTED, 과거 h11 품질 FAIL |
| O. 운영 채택 결정 | 해당 기능별 위 단계 증거, 인가 독립검수·지표/경보 담당·운영 비용/보존·백업·복원·배포/rollback 범위 승인 | 운영 전 dry-run/feature flag off, 구·신버전 공존·worker drain·기능 단위 중지, DB 호환/forward fix/보존 백업 복구 검증. 명시 승인된 배포 뒤 헬스와 비용/오류 감시 | NOT_TESTED, 배포 미실행 |

M4/M5는 서로 독립으로 승인할 수 있다. 업무가 고정 흐름으로 충분하면 M2/M3 결과를 기다릴 필요 없이 읽기 전용 MVP의 별도 운영 심사를 요청할 수 있다. Flyway 추가 테이블은 앱 버전 롤백 뒤에도 남는다. rollback은 기능 비활성·새 claim 중지·진행중 효과/hold 조사·이전 호환 앱 경로 복귀 순으로 설계하고 원장 삭제로 복구하지 않는다.

## 16. 기술 부채·성능·운영 비용

| 비용/위험 | 탐지 지표 | 설계 대응·승인 시 결정 사항 |
| --- | --- | --- |
| DB poll·hot root·quota 락 경합, 이력 성장 | claim 빈 조회율·wait/deadlock·queue age p95, root당 쓰기/스토리지, audit/근거 증가량 | bounded worker/batch, 지터 poll, 짧은 TX, 인덱스 실행계획. trace 보존과 아카이빙을 실측 후 선택 |
| 집계 호출 증폭·스냅샷 불일치 | query 호출수·rows examined·DB 지연·불일치 | MVP는 단일 query 결과를 재사용. 긴 기간/분해는 제한하고 스냅샷을 섞지 않음. lazy pagination |
| 로컬 메모리·서비스 간 자원 경쟁, 냉시작 및 프로필 노후 | 장치/문맥/배치별 실측 peak VRAM·가용/예약·OOM·모델 적재시간·냉/온 p95·프로필 만료 | 보호 VRAM·동시 한도·품질·비용 기준은 사전 승인 후 동결. 미측정 또는 장치/런타임 변경 시 제외하고 재검증. GPU 자원 점유·운영비를 관측 비용에 포함 |
| 모델 단가/도구 외부 비용·동시 슬롯·사용량 미확인 | provider별 usage coverage, hold age, debt, root/일 사용자 지출, 재시도 비율 | 가격 버전 고정, 상한 전송·미확정 봉쇄·billing 대조 담당 지정. 경보 예시 hold 1시간, 기한 넘겨도 환급 안 함 |
| 발주 계산·승인 도메인 신설, stale 재고·중복 쓰기 | stale/거절률, 논리 키 충돌, 승인 대기 분포 | 초안 한정, 실사 버전·수량·포장/최소단위 oracle과 기존 화면 회귀. 상용 발주·공급사 연동은 별도 승인 |
| 원격 장애/정합·권한 철회 | UNKNOWN·조사 backlog·마지막 reconcile 시각, revoked dispatch | 외부 쓰기 수단 보류, 내부 TX 우선. 대사 권한·담당자·기한을 운영 전 확정 |
| 자료 노출·허위 근거, 인덱스 지연 | 음성 오출처·claim coverage·권한 실패·outbox lag·tombstone 지연 | 최소 projection·검증된 근거/기권, keyword 기본과 독립 색인 gate, 로그 접근통제·삭제 정책 확인 |
| 관리자 채택·장기 업무 대기 | 수동 재입력·수정·승인 대기/반송, 같은 품질의 실제 소요시간 | 필드별 출처/누락 이유·재개 상태를 UI에 표시. 사용성·운영 인력 시간도 비용에 포함 |

비용 예측식은 `모델 호출별 실제 입력/출력·캐시/추론 과금 × 해당 가격표 + 유료 도구 실비 + DB/저장/운영 비용`이다. 여러 토큰 범주가 겹치는 provider는 가격표에서 중복 청구하지 않는다. 환경 단가·관측량이 없어 월비용·절감률 수치는 산출하지 않았다.

## 17. 대안과 채택 근거

| 결정 | 검토 대안 | 이번 선택 근거와 재검토 조건 |
| --- | --- | --- |
| 기존 Spring 안의 MySQL 상태 엔진 | 메모리 Java 재귀, Redis 단독 큐, 외부 workflow 서버 | call stack/Redis TTL은 재기동·승인 장기 대기·업무 쓰기 TX와 맞지 않는다. DB에서 동일 권한·원장·효과와 결속한다. 큐 지연·장기 타이머/수평 확장 운영비가 병목으로 실측되면 별도 엔진 검토 |
| 트리 소유권 + 형제 DAG | 자유 그래프·부모 다중 소유 | 권한/예산 상속의 경로가 유일하고 교차 의존 순환을 제한한다. 결과 재사용은 승인된 artifact ref로 표현 |
| 직접 서비스 adapter + 서버 registry | 기존 관리자 HTTP를 worker가 관리자 토큰으로 대리 호출, 모델의 임의 SQL/MCP | 기존 typed 집계·트랜잭션과 권한 재검사를 유지하고 지출/효과를 추적할 수 있다. CLI Codex 작업 파일·로컬 lock을 서비스 실행기로 이식할 필요가 없다 |
| 고정 매출 보고부터 | 모든 업무에 독립 다중 모델/재귀 적용 | 동일 품질의 수동·고정 비교가 가능하고 모델·새 인프라 없이 권한·상태·근거 회복부터 검증할 수 있다. 복잡한 조사 분기의 이득이 실측될 때 확대 |
| 서버의 동결 프로필 선택 정책 | 모델이 난이도/제공자를 선택, 로컬 무조건 우선, 장애 시 무제한 원격 전환 | 고정 0회와 기존 단일 Responses 우선 심사를 유지한다. 후보 확대는 3절 적격성·12절 fixture의 실측 통과로 결정한다. 현재 로컬 장비 용량·성능·정확도·실비는 미확인이므로 채택 보류 |
| 정형 oracle와 근거 충분성 | 모델의 완료 선언·검색 순위만 신뢰 | 동일 주제의 오출처 6/12 이력이 있다. 산출물·원본·권한으로 검증하고 근거 없으면 기권한다. 별도 모델은 독립 검증자 라벨과 안전 기준으로 개선이 확인된 경우에만 도입 |
| 폴링과 내부 초안 | SSE 선도입·초안 자동 발송 | 현재 API/UI와 DB에서 재연결 복원이 가능하고 운영 부작용을 제한한다. 접속 수/SSE 비용 실측 및 실제 발송의 대사·보안·승인 체계 확보 이후 별도 결정 |

현재 승인 범위에서 D 단계 독립 문서 검수를 수행한다. M1 이후의 기능·테스트 실행에는 단계별 새 승인이 필요하다. 설계의 독립 검수 기록과 최종 판정은 PM의 작업 기록에서 추적한다.
