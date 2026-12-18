# Autonomous AX M2 구현 계획

기준은 `feat/autonomous-ax-m1`의 `bde6715`와 미커밋 M1 작업 트리다. 승인 범위는 M2 구현과 합성 데이터 로컬 검증이다. M2에서 관리자는 자연어로 요청한 매출 보고의 기간과 출처를 확인한 뒤 기존 M1 workflow를 시작한다. 단일 모델 제안 실험은 별도 격리 경로로 구현한다. 두 경로의 근거는 [상세 설계 3·9·12·16절](DESIGN.md)과 [M1 실행·검증 기록](M1_IMPLEMENTATION.md)이다.

## 1. 결정적 접수와 API

공통 경로는 `/api/admin/ax/goal-intakes`다. 모든 요청에서 인증·현재 ADMIN·goal.create 및 대상 소유권을 검사하고 POST에는 Idempotency-Key를 요구한다. 서버가 기준일(Asia/Seoul), owner, epoch, 허용 출처와 템플릿 버전을 고정한다. 생산 기본값은 AX 및 M2 접수 비활성으로 두고, 합성 로컬 환경에서만 명시적으로 활성화한다.

| 요청 | 서버 동작과 결과 |
| --- | --- |
| POST 컬렉션 `{text}` | 허용 문법으로 매출 업무, 기간, 출처만 추출한다. 201에 intakeId·state·version·missing·기준일·typedCandidate·expiresAt을 반환한다. 완전하면 CONFIRMABLE과 candidateHash, 누락이 있으면 CLARIFY다. 두 상태 모두 goal·업무 조회·모델 호출 0건이다. |
| GET `/{i}` | owner와 현재 정책을 재검사하고 접수 상태와 검토할 후보를 반환한다. 기한이 지난 미확정 후보는 410이다. |
| POST `/{i}/clarifications` | version과 missing에 있는 typed fields만 받는다. 성공 시 200, 같은 TX에서 보완 횟수와 version을 올리고 후보를 다시 계산한다. 최대 3회, 초과 429. |
| POST `/{i}/confirm` | 명시적으로 받은 version·candidateHash가 CONFIRMABLE 후보와 일치하고 권한·기한·기간·출처·서버 한도를 만족하면 202와 M1 Created 응답을 반환한다. 경쟁에서 먼저 확정된 동일 후보는 현재 읽기 권한 확인 후 동일 goal을 반환한다. |

접수·조회·보완 성공 응답의 공통 View는 `{intakeId,state,version,missing,typedCandidate:{template,from,to,source},candidateHash,expiresAt,serverAnchorDate,clarificationCount,goalId,errorCode}`다. 날짜는 YYYY-MM-DD, expiresAt은 UTC ISO instant, missing은 from/to/source의 배열이다. 미결정 필드·미발급 hash·미확정 goalId·정상 errorCode는 null이다. 상태 값은 CLARIFY, CONFIRMABLE, CONFIRMED, REJECTED, EXPIRED다. 보완 요청은 `{version,fields:{from?,to?,source?}}`, 확인 요청은 `{version,candidateHash}`, 202는 기존 `{goalId,rootTaskId,status,version}`이다. 일시 DB 장애는 503 AX_TEMPORARILY_UNAVAILABLE로 반환하도록 `AxHttpFailureAdvice`의 assignableTypes에 접수 컨트롤러를 추가한다. 기존 AX처럼 오류 body의 message로 안정적인 코드를 전달하며 원문은 제외한다.

1. 합성 fixture로 업무 별칭과 날짜·출처 사전을 고정한다. 예를 들어 접수일 2026-12-12의 ‘지난주 매출’은 11-30~12-06이다. 자정을 넘긴 보완·재전달에도 최초 기준일을 적용한다. 기간은 M1의 닫힌 구간 최대 31일과 미래 날짜 금지를 재사용한다. 허용 출처가 유일하면 표시하고, 복수이면 선택을 요청한다. 범위를 확장하거나 권한을 추정하지 않는다.
2. UTF-8/NFC, 공백 정규화, 1~500 유니코드 코드포인트 및 2KiB 상한, 제어문자·개인정보·비밀 패턴, JSON 필드 allowlist를 검사한다. 수신 크기는 파싱 전에 제한하며 잘못된 UTF-8·JSON은 400이다. 금지 패턴 입력, 미지원/해석 불가 업무(422 UNSUPPORTED_INTENT), 명시한 출처 위반(403 SCOPE_DENIED)은 후보와 업무를 만들지 않는다. 허용 업무의 보완 가능한 모호성만 CLARIFY로 보낸다.
3. 요청 원문은 메모리에서 폐기한다. DB·request/URL 로그·예외·trace·Chat·Redis·브라우저 저장소에는 원문을 남기지 않는다. 키를 분리한 버전 지정 서버 HMAC으로 정규화 payload를 비교하고 정형 필드만 보관한다. candidateHash는 정규 직렬화된 intake 식별자·version·템플릿·기간·출처·한도·기준일·권한 세대에 결속한다. 해시 키는 관리된 설정에서 주입하고 합성 테스트에서만 테스트 키를 사용한다.
4. 사용자별 접수는 DB 시간 기준 최근 60초에 10건까지다. 사용자 quota 행을 직렬화하고 같은 키/내용 재전달은 추가 차감하지 않는다. 유효한 접수 시도에는 REJECTED도 포함한다. 최초 생성부터 절대 15분, 보완 시 연장하지 않는다. owner 불일치 404, 미인증 401, 일반 권한 부족 403, version/hash 불일치 409다. 확인 전 최초 정책과 현재 권한·epoch 차이는 후보 폐기 및 409 POLICY_CHANGED로 처리한다. 인가 단계에서 이미 차단된 사용자에게 후보를 반환하지 않는다. 다음 접근·정리 때 폐기를 확정해 권한 복원 뒤 옛 후보 재사용을 차단한다.

## 2. 원자적 확정과 보관

- 백엔드 DB 책임자가 V13 가산 migration을 단독 소유한다. V12의 기존 checksum을 유지한다. V13에는 intake(소유자·정책·상태·기준일·TTL·보완 수·version·typed 후보·hash·UNIQUE goal 참조), 사용자 quota 잠금 및 접수 시각 인덱스, 접수별 멱등 원장을 둔다. 멱등 UNIQUE는 actor·route·resourceKey·key이며 컬렉션 생성의 resourceKey는 고정한다. 15분짜리 재생용 정형 응답 이력과 30일짜리 HMAC·상태·intake/goal 참조는 수명을 분리한다.
- 동일 키/본문은 최신 권한과 만료를 먼저 검사해 유효기간 안 원 응답을 재생한다. 다른 본문은 409 IDEMPOTENCY_CONFLICT. 미확정 만료 키는 30일 원장 보존 중 410이며 새 업무나 quota 차감을 만들지 않는다. 확정된 경우에는 보존한 확정 버전/hash와 goal 참조로 이전 응답을 반환한다. 원문이나 지워진 후보를 재구성하지 않는다. 만료+24시간까지 중간 후보·단기 응답을 제거한다. 만료시각 인덱스에서 제한된 batch로 정리하고 backlog·가장 오래된 예정 시각을 관찰한다. 정리 지연 중에도 API의 TTL 검사는 즉시 적용한다.
- `AxStore.tx`는 READ_COMMITTED·REQUIRES_NEW다. `AxGoalService.create` 안의 typed 검증·goal/root 저장·감사를 **현재 TX에서만** 실행하는 package-private helper로 분리한다. 기존 POST /goals는 자신의 CREATE 원장을 유지하고 기존 응답을 반환한다. confirm은 별도 TX를 여는 create 진입점을 호출하지 않는다. 같은 TX에서 actor/정책 → 접수 명령 키 → intake 행 순으로 잠그고 DB 시각·현재 ACL과 최초 scope 교집합·기한·확정 여부를 재조회한다. helper가 goal/root·기본 예산(매출 모델 cap 0)·감사를 쓴 뒤 intake CONFIRMED·goal 연결·명령 결과를 커밋한다. 기존 CREATE 명령과 intake confirm의 키 공간을 분리한다.
- 서로 다른 키가 한 intake를 동시에 확인해도 목표는 한 건이다. 다른 후보/version에는 409다. 감사/연결 기록 실패는 생성 전체를 롤백한다. 만료·정책 변경·거부처럼 상태를 남기는 오류는 TX에서 결과 코드와 폐기를 커밋한 뒤 HTTP 오류로 매핑한다. 전송 응답 유실과 DB 실패 재시도는 같은 키로 복구한다.

## 3. 단일 모델 실험 계약

| 구현 단위 | 로컬 구현과 인수 경계 |
| --- | --- |
| 입력·포트 | 합성 실행용 진입점에서 동결된 typed 목표·허용 도구 schema·예산·기한을 서버가 구성하고 ModelPort.propose에 전달한다. 최초 대상은 Responses 형식 한 종류, mock transport만 주입한다. 외부 전송 기본 off, 운영 VERIFIED 목록의 초기값은 빈 집합이다. 자연어 접수와 기존 typed 매출에서 이 포트의 호출은 항상 0이다. |
| 프로필 선택 | TaskRequirements, FrozenProfiles, LiveCapacity의 동일 입력은 동일 선택/배제 이유를 낸다. role×난이도×위험 검증, 데이터 정책/리전, schema/tool 버전, 입력+schema·최대출력·동시성 실측 구간, 검증/가격 유효기간·기한(큐+p95+검증시간)·예약가능 상한을 모두 검사한다. UNKNOWN은 제외한다. COST는 관측비용→p95→profileId, LATENCY는 p95→관측비용→profileId다. 로컬 장치는 cold/warm·KV·추가 peak·예약 및 보호 여유가 검증된 구간만 적격이다. LOCAL_ONLY에서 원격 우회는 0회다. 로컬 fixture 값은 합성임을 표시한다. |
| strict 제안과 실행 | 고정된 schema/tool 버전, strict object·필수 필드·추가 속성 금지, 단일 function_call·call_id, 인자 enum/형식·허용 읽기 도구·소유 출처·기간을 서버가 검사한다. 도구 결과는 해당 call_id에 귀속된 최소 정형 projection으로 반환한다. 같은 call 재수신은 결과 재사용, 다른 인자/위조 ID·복수 call·잘림·refusal·미지원·도구 실패는 사유를 기록한다. 불법 제안 실행 0건. 완료 판정은 M1 독립 oracle을 사용한다. 모델에 임의 SQL, URL, 쓰기, 권한 변경, 최종 판정 도구를 제공하지 않는다. |
| 예산과 장애 | 별도 V14 원장에 root·사용자 계정과 dispatch별 예약/정산 키를 둔다. root 하나인 M2 실험에서 사용자→root 순으로 잠그고 호출·토큰·금액마다 spent+held+debt+신규 상한≤cap 및 슬롯/epoch/기한을 검사한 TX에서 예약한다. 전송 직전에 재검사하고 SENDING을 기록한다. receipt/usage는 dispatch별 1회 정산한다. 상한 초과 실제분은 중복 계산 없이 debt로 남겨 다음 dispatch를 차단한다. usage NULL 또는 timeout은 UNKNOWN·hold 유지, 원격 종료 미확인은 슬롯 유지·자동 재전송 0회다. 증명된 미전송만 해제, 늦은 영수증은 업무 재실행 없이 정산한다. 단일 후보 대체 전송은 0회다. mock 다중 후보 테스트에서만 효과 없는 종료가 증명된 일시 장애 후 새 전액 예약·root당 fallback 최대 1회를 검증한다. |

선택·배제 이유, policy/profile/price/schema/fixture 버전과 dispatch 번호, 비용 상한, 사용량·hold·debt·종료 증빙만 기록한다. 적격 후보가 비면 동일 완료 기준의 고정 업무만 수행한다. 다른 확정 목표는 FAILED(NO_ELIGIBLE_PROFILE)로 종결한다. 실제 모델 호출과 paired 실측은 **BLOCKED**다. 실험 전 provider·송신 데이터/리전·비용 한도 승인을 얻고, 독립 oracle과 fixture 해시를 동결해 역할/난이도/위험별 품질·가격·p95·예약 상한을 검증해야 한다. 실험 승인을 받으면 고정/단일에 동일 합성 DB·질문·서울 기준일·권한·도구를 적용해 무작위 순서·반복·cold/warm별 paired 결과와 usage 미상 분모를 기록한다. mock 결과에는 실제 모델 품질·가격·지연을 부여하지 않는다.

## 4. 작업 순서·소유권·인수 검증

1. 백엔드 담당자가 `backend/…/ax/`의 접수 컨트롤러·서비스·파서, AxGoalService 생성 경계, V13 및 MySQL 테스트를 맡는다. 날짜·에러·응답 fixture를 먼저 고정하고, 기존 V12 적용 DB에서 V13 upgrade와 기존 POST /goals 회귀를 검증한다. intake 담당자는 V13만 소유한다. 모델 포트·라우팅·dispatch/예산 원장과 mock fixture는 별도 Developer에 순차 또는 독립 병렬 위임하며, 별도 V14와 model 패키지·model 테스트만 소유한다. 동일 migration 파일을 여러 역할이 편집하지 않는다.
2. 프런트 담당자는 새 `frontend/src/lib/axIntakeApi.ts`, `frontend/src/app/admin/ax/AxIntakeForm.tsx`, 별도 intake E2E spec을 소유하고 기존 `frontend/src/app/admin/ax/page.tsx`에 폼만 연결한다. 기존 typed 등록과 함께 입력→누락 필드 보완→기간·출처·기준일·만료·한도 검토→명시적 시작→기존 목표 상세 흐름을 연결한다. 단계별 키는 동일 요청 재시도 시 유지한다. 클릭 중복·응답 유실·401/403/404/409/410/422/429/503과 로딩을 처리하고 만료·정책 변경·로그아웃 시 후보를 지운다. 브라우저에 자유서술을 영속화하지 않는다.
3. 로컬 MySQL 8.4 Testcontainers, 합성 HTTP/브라우저 fixture와 mock port에서 아래 명령을 실행한다. 실제 코드/클래스명 확정 시 필터를 일치시키고 실행한 케이스 수·실패·스킵·종료 코드 및 로그 경로를 구현 기록에 남긴다. 이번 계획의 모든 구현 검증은 **NOT_TESTED**다.

| 위치·예정 명령 | 관측할 인수 기준 |
| --- | --- |
| backend · `./gradlew test --rerun-tasks --tests '*AxIntake*Test'` | 정상/모호/미지원/권한 초과, 자정·월/연도 경계, 500/501자 및 바이트 상한·비정상 인코딩, 동시 10/11건, 보완 3/4회, TTL 경계, payload 변경·동시 같은/다른 키, epoch 변경·타 owner, 감사 실패 rollback. 확인 전 goal·호출 0, confirm 경쟁 goal/root 1쌍, 원문 canary의 DB·캡처 로그 노출 0, 만료+24h 후보 삭제와 30일 원장 경계. |
| backend · `./gradlew test --rerun-tasks --tests '*AxModel*Test'` | 적격 0/1/복수와 정렬, 만료/금지 지역·LOCAL_ONLY·미측정 context/동시성/VRAM, strict 정상·비정상/중복·도구 실패, 한도 마지막 슬롯 경쟁, 전송 전 취소/epoch, timeout·늦은 중복 usage·NULL hold·debt와 재기동 복구. mock 실제 호출 횟수와 DB 원장을 대조한다. |
| backend · `./gradlew test --rerun-tasks --tests '*AxSalesMySqlTest' --tests '*PurchaseAnalyticsSqlMySqlTest' --tests '*DemoPurchaseAnalyticsAccessTest' --tests '*AdminAiChatServiceTest'` | M1 정상 생성·상태·매출 독립 oracle·DEMO 및 Chat 회귀. V12 checksum과 기존 데이터 보존, V13 신규/업그레이드 모두 성공. |
| frontend · `npm run typecheck`, `npm test`, `npm run build`, `npx playwright test e2e/admin-ax.spec.ts e2e/admin-ax-intake.spec.ts` | M1 브라우저 회귀, 보완·확정·오류·재시도. 실제 로컬 Next→HTTP→격리 MySQL→worker에서 최소 1건의 확정 goal과 M1 보고서 숫자를 확인한다. 합성 응답 브라우저 케이스와 구분해 기록한다. |
| 저장소 · `git diff --check` 및 독립 검수 | 백엔드·프런트 담당자와 별도로 변경 경로, 요청 DTO·DB 상태·원문 흔적·경쟁·mock 전송 격리의 실행 증거를 검증한다. |

운영 비용 검토는 quota 잠금 대기, 후보 정리 backlog/시간·저장량, dispatch별 예약 보유 시간·UNKNOWN 수·실제 usage 수신율·대사 지연을 기준으로 한다. 접수 모델 비용 목표는 0원이다. 실제 단가·사용량 자료가 필요한 월비용과 paired p95는 미측정이다. M3 재귀, 발주, RAG, 실데이터 송신, 운영 DB·배포 및 Git 반영은 승인 범위 밖이다. 실제 provider 비교와 운영 채택은 각각 별도 검증·승인을 요구한다.

## 구현 중 소유권 조정

PM은 파일 충돌을 막기 위해 V13(접수)과 V14(모델 실험 원장)를 별도 가산 migration으로 분리했다. 기존 V12는 그대로 유지한다. 모델 담당은 프런트 역할 종료 후 호출하며 활성 하위 역할 최대2개를 지킨다. 실제모델 비활성/외부BLOCKED 계약은 동일하다.
