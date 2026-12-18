# M2 단일 모델 어댑터와 합성 DB 비교 평가 계획

기준은 `feat/autonomous-ax-m1`의 `a9b9dc7`이다. 기존 M2의 로컬 인수 결과는 [구현 기록](M2_IMPLEMENTATION.md)과 [독립 검수](M2_REVIEW.md)에 있다. 이번 인수 대상은 **같은 합성 MySQL 매출 스냅샷에 대해 고정 경로와 모델 제안 경로를 비교할 수 있는가**다. 이번 평가에서 모델은 고정된 함수의 인자를 제안한다. 업무 결과와 근거는 서버가 작성하고 검증한다. [기존 계획](M2_PLAN.md), [상세 설계 3·11·12·15절](DESIGN.md)

## 1. 진입점과 파일 소유권

| 순서·담당 | 소유 경로 | 구현 계약 |
| --- | --- | --- |
| A · Developer · 어댑터와 회계 | `backend/src/{main,test}/java/com/project/backend_api/ax/model/` | 중립적인 모델 요청·영수증·검증 계약, Responses HTTP 어댑터, bootstrap 승인·가격·예약·멱등 검사, 로컬 HTTP 계약 테스트. 업무 경계를 넘는 타입만 공개한다. |
| B · Developer · 업무 연결과 평가 | 같은 Java 루트의 `ax/` 직속 새 브리지·평가 진입점과 테스트, 전용 합성 평가 fixture | 실제 M1 서비스로 목표·스냅샷을 생성하는 격리 실행기, 읽기 전용 브리지, baseline·독립 기대값·paired 결과와 집계. 운영 HTTP endpoint나 스케줄러를 추가하지 않는다. |
| 검수 · 독립 Reviewer | 위 두 변경의 diff, 로컬 실행 결과·동결 manifest·원장 요약 | 안전·정합·재현성 판정. 지적은 소유 Developer가 수정하고 별도 재검수한다. 재작업 최대 2회 후 미해결 FAIL은 BLOCKED로 PM에 전달한다. |

A가 먼저 양쪽에 필요한 Java 계약을 고정한다. A는 모델 패키지에 작은 평가 facade와 읽기 인터페이스를 제공한다. 입력은 합성 출처·시작일·종료일, 서버 내부 동결 식별자, 평가 실행 컨텍스트다. 읽기 인터페이스는 **해당 목표와 이미 동결한 스냅샷**에서 `quantity`(정수 수량)와 `salesAmount`(정규 십진 문자열)만 반환한다. B는 이 인터페이스를 `ax` 패키지 안에서 구현해 package-private `AxStore`, `AxRuntime`, `AxSalesWorkflow`에 접근한다. JDBC, 원장, fixture 행, 임의 질의 문자열을 facade 인자로 열지 않는다.

현재 `ModelPort.propose`가 `ResponsesMock.Request/Reply`를 사용하고 `ModelExperiment` 생성자가 mock과 메모리 `Fixture`를 받는다. A는 요청·응답·strict 인자 검증·공통 직렬화 중 실경로에서 필요한 부분만 mock에서 분리한다. mock 어댑터와 기존 테스트는 동일한 포트를 사용한다. 실제 서비스에 공급하는 모드는 격리 실행기에서만 명시 조립한다. 기존 관리자 Chat, 접수·확인과 기본 매출 worker에는 모델 호출을 연결하지 않는다.

## 2. Responses 제안과 서버 실행

1. 전송 후보는 동결한 합성 typed 목표, 공개 `read_sales_summary` 함수 명세, 고정 지시문과 실행에 필요한 API 옵션이다. 요청 DTO를 allowlist로 직렬화한다. 목표는 동결 manifest에서 생성하고 운영 DB나 사용자 자유 입력에서 가져오지 않는다. DB 행·집계·아티팩트·projection·내부 식별자·예산·소스코드·민감정보는 해당 DTO에 필드가 없다. 요청·응답 원문, 키, reasoning·오류 본문은 로그와 평가 파일에서 제외한다.
2. 허용된 Responses endpoint에 전송하는 단일 비스트리밍 요청에 명시 모델, 출력 상한, `store=false`, strict 함수 하나, `parallel_tool_calls=false`를 지정한다. 이번 bootstrap은 `tool_choice`로 해당 함수를 강제한다. 측정 대상은 강제된 함수의 인자 생성·프로토콜 준수·업무 결과이며 자율 도구 선택 정확도는 미측정이다. 함수 인자는 `source, from, to`를 모두 요구하고 추가 필드를 거부한다. 날짜 형식·서울 기준일·기간·출처/적용 scope는 서버가 검증한다. 커스텀 함수 호출 수의 최종 제한은 서버가 적용한다. 자동 HTTP 재시도·리다이렉트·fallback은 0회다. 로컬 mock HTTP의 주소와 외부 endpoint 선택을 분리해 런타임 사용자 URL을 받지 않는다. [Responses 함수 호출 명세](https://developers.openai.com/api/docs/guides/function-calling)
3. 표준 tier 요청 값은 `service_tier=default`다. 승인 후보는 `prompt_cache_options={mode:"explicit",ttl:"30m"}`와 breakpoint 0개를 사용한다. 명시 캐싱 없는 실행을 검증하며, 지원 불명 옵션이나 다른 tier로 자동 재전송하지 않는다. vendor 응답 파서는 상태·응답의 실제 모델 식별자·tier·response ID·usage와 output item을 추출한다. 허용 metadata와 지원 reasoning item을 좁게 인식하며 실행 인자로 사용하지 않는다. 완료 응답에서 유효한 function call이 정확히 하나일 때만 실행 가능하다. refusal·텍스트만 반환·불완전/failed 상태·미지원 실행 item·복수 함수·위조 인자·JSON 중복 키·trailing token·바이트/깊이 초과는 도구 실행 0회다. 크기는 스트림에서 상한까지 읽고 UTF-8·JSON을 검증한다. usage/청구와 도구 허용 여부를 별도로 판정한다. [Responses 생성 API](https://developers.openai.com/api/reference/resources/responses/methods/create)
4. 각 HTTP 교환을 이미 SENDING인 내부 dispatch 하나에 결속한다. 실제 provider의 response ID와 function call의 call ID를 분리해 길이·자료형을 검증하고, 응답 모델과 요청한 모델/고정한 허용 버전 관계도 검사한다. 모델 자기소개는 기록 근거에서 제외한다. 원격 call ID를 내부 생성 ID로 바꾸지 않는다. 승인 원장 안에서 이미 다른 dispatch에 결속된 응답/호출은 재귀속할 수 없다. 원격 증빙과 내부 dispatch·정규 인자·스냅샷을 결속한 action hash로 재전달을 확인한다. 같은 증빙·같은 인자는 기존 결과, 다른 결속은 거부다.
5. 유효 제안이라면 서버가 현재 owner·권한 세대·출처·기한·예산·스냅샷 결속을 다시 확인한 뒤 projection을 1회 읽고 원장에 결과를 저장한다. 결과를 읽거나 재생할 때에도 현재 권한을 확인한다. 모델 응답 대기 동안 DB 트랜잭션이나 행 잠금을 잡지 않는다. 모델 호출은 목표당 0~1회, 제안이 일으키는 업무 읽기는 0~1회다. `function_call_output`을 외부로 보내거나 모델 최종 문장을 생성하는 두 번째 요청은 없다. 보고서 작성·독립 판정은 로컬 서버 단계다.

## 3. 동결 MySQL, projection과 독립 oracle

1. 격리 MySQL에 버전이 고정된 합성 주문/취소/환불/기간 외 자료·출처 섞임을 적재한다. 모델 입력과 로컬 자료의 생성 경로를 분리한다. 건별 기대 수량·정확한 원 단위 문자열·기간·출처·빈 결과 여부는 후보 코드 실행 전에 독립 fixture로 확정한다. 실행기 DB는 합성 용도로 생성한 연결만 받는다.
2. 기존 typed 목표와 실제 M1 `claim → begin → capture → checkpoint`를 사용한다. `capture`의 읽기 전용 REPEATABLE READ·세션 guard·권한 재확인, checkpoint 및 감사의 동일 TX를 유지한다. 실행 전에 각 쌍의 goal/task/owner/epoch, 허용 기간·출처, artifact id·version·hash·asOf와 fixture hash를 로컬 manifest에 고정한다. 캡처 실패·기한 초과·검증 실패는 baseline 준비 실패로 남기고 모델 요청을 차단한다.
3. baseline은 해당 checkpoint로 M1 `render/verifyArtifact/assertReport`를 수행한다. 단일 모델 경로는 같은 checkpoint를 읽고 `verifyArtifact`가 형식·해시·목표 결속을 통과한 snapshot에서만 정형 projection을 반환한다. 비교는 같은 projection 필드에서 하고 전체 M1 보고서의 기간·출처·근거 id/hash·기대 수량·금액도 별도로 확인한다. 유효한 실제 제안과 projection 성공이 있어야 단일 경로 완료로 센다. baseline을 대신 실행해 단일 경로 성공을 채우지 않는다.
4. snapshot 생성 **이후** 원천 합성 자료를 변경하는 로컬 반례에서 두 경로는 같은 기존 수치와 hash를 반환하고 추가 구매 집계는 0건이어야 한다. 소유권·epoch·다른 artifact로 바꾸기·checkpoint/payload 변조·빈 snapshot·권한 회수 후 멱등 재생을 검증한다. DB 모델 비용 원장과 M1 artifact는 서로 다른 목적이며 모델 dispatch가 M1 상태를 임의로 완료시키지 않는다. projection 조회는 제한된 checkpoint 조회 한 건 단위이며 Redis·RAG·메시지 브로커는 필요하지 않다.

## 4. 실험 승인·원장·비용

| 모드 | 사용 조건과 증거 |
| --- | --- |
| 기본 서비스 및 로컬 계약 검증 | 일반 서비스는 외부 off, 운영 VERIFIED 목록은 빈 집합이다. 격리 loopback HTTP와 일회용 합성 MySQL로 실제 직렬화·응답 파서·브리지·원장을 검증한다. 원격 모델 측정 수는 0이다. |
| 승인 전용 bootstrap | 후보 상태 `UNVERIFIED`를 운영 selector와 별도 타입/진입점으로 관리한다. 가짜 품질·p95 측정치로 기존 VERIFIED 적격 검사를 통과시키지 않는다. 실행에 필요한 승인 식별자·기한, provider·endpoint/허용 리전·모델·프로필/가격/도구 버전, 합성 송신 범위·승인당 총 금액/호출/토큰·fixture hash를 동결한다. 사용자 승인·정확한 가격/상한·실험 전용 원장·합성 provenance 중 하나라도 확인할 수 없으면 요청 0건이다. |
| 향후 운영 승격 | 20개 예비평가의 정확도나 p95는 해당 조건의 표본 관측값이다. 상세 설계 12절의 독립 버킷별 품질·안전·가격·지연·자원 구간 검증과 별도 채택 결정을 거쳐야 한다. 이번 단계에서 VERIFIED 등록은 0건이다. |

승인 요청 당시 한도는 **총 USD 1.00, 최대 24회**다. 동의한 범위가 더 작으면 작은 한도를 적용한다. PM이 2026-12-13 확인한 후보 설정은 `gpt-6-luna`, reasoning effort `low`, Standard, 최대 출력 512토큰이다. 당시 단가는 100만 토큰당 비캐시 입력 USD 0.10, 캐시 입력 USD 0.01, 출력 USD 0.50이다. 실행 시 승인 manifest·유효한 가격 버전과 일치하는지 확인한다. 런타임 모델·가격 조건을 확인할 수 없거나 입력 상한을 증명할 수 없으면 전송을 보류한다. 실제 자격 증명은 승인된 실행 프로세스에만 주입한다. 가격표·계정 접근 가능 여부·원격 실행 관측은 각각 별도 근거를 남긴다. [모델 문서](https://developers.openai.com/api/docs/models/gpt-6-luna)

- 예약 상한은 모든 직렬화 입력·함수 schema·지시문·프로토콜 오버헤드를 포함하는 검증된 입력 토큰 상한과 요청의 최대 출력 토큰을 사용한다. 캐시 쓰기를 끈 계약에서 비캐시 입력·최대 출력의 적용 단가로 계산하고 정수 micro-USD로 올림한다. 해당 계약으로 가능한 모든 청구 항목 상한을 보장할 수 있어야 한다. 영수증은 `input_tokens`, `output_tokens`, `input_tokens_details.cached_tokens/cache_write_tokens`, 선택적 TTL별 write breakdown과 `output_tokens_details.reasoning_tokens`를 구별한다. reasoning·cached 세부 토큰을 총량에 이중 가산하지 않는다. 실제 cache write가 관측되면 TTL에 맞는 단가/증빙으로만 정산한다. 사전 고정 가격에 없는 write/tier·세부값 누락으로 가격 계산 불가·overflow·만료·불일치는 금액 미확정으로 hold 유지 및 다음 송신 중단이다.
- 승인당 고정된 사용자 계정 하나와 동시 슬롯 1, case/root별 실요청 최대 1, fallback 목록 빈 상태에서 V14 user→root 잠금·예약·전송 직전 재검사를 재사용한다. 전체 시도에 대해 지출+hold+debt+신규 상한이 승인 cap 이내여야 한다. 목표당 키는 run/case/반복과 동결 계약으로 결정한다.
- Testcontainers 종료 후에도 승인 총량을 보존하도록 A는 유료 경로에 한해 project `tmp/`의 승인별 로컬 파일 기록을 사용한다. PM이 승인 1건에 고정 경로와 단일 호스트를 결속하고 최초 발급 시 한 번 초기화한다. 실행기가 기록 부재를 새 승인으로 초기화할 수 없다. 별도 고정 lock 파일의 배타 잠금 아래 한도/미결 확인 → 사전 예약(approval·case·dispatch 키·금액/호출 상한) → 임시 파일 fsync → 같은 디렉터리 atomic rename → 디렉터리 fsync를 마친 뒤에만 전송 가능하다. 동일 승인/케이스로 재시작해도 기존 예약을 차감한 상태로 시작한다. 서로 다른 실행 디렉터리·컨테이너에서도 같은 기록을 찾을 수 있는 범위에서만 승인한다. 사용량과 상한만 기록하고 원문·키·DB 값은 제외한다.
- 파일 예약과 MySQL 상태 사이에 분산 TX를 도입하지 않는다. 둘 모두 전송 준비를 확정해야 한 번 전송한다. 송신 전후 종료·기록 쓰기 실패·원장 간 불일치는 더 보수적인 예약을 보존하고 중단한다. 검증한 영수증으로 DB 정산 후 파일 정산을 내구 기록하고 같은 키의 중복 정산을 차단한다. 양쪽이 일치하는 때에만 잔여 한도를 재사용한다. 기록 삭제/손상·경로 미일치·내구성 미지원·다른 호스트로 이전 시 기존 승인을 새로 사용하지 않는다. 로컬 검증은 임시 경로·모의 승인으로 두 JVM 경쟁, 예약 직후 강제 종료, 영수증 기록 경계, 새 MySQL 후 같은 키/승인 재개 및 잔여 cap을 검사한다.
- 연결/읽기 timeout, 응답 유실·파싱 불가 후 종료 미확인, 명백히 미전송임을 입증하지 못한 오류는 UNKNOWN으로 hold·슬롯 유지, 원격 자동 재시도 0회다. 종료 확인과 usage 정산을 분리한다. 종료 확인·비용 미확정은 hold 유지, 뒤늦은 영수증은 한 번만 정산하고 도구 실행을 재개하지 않는다. 승인 중단·취소·debt·원격 불명·가격 변경은 후속 전송 중단 사유다. billing 추정치는 provider 청구서 확정과 구분한다.
- V14의 request_key/request_hash, profile_binding, proof_key, action_hash, projected_result JSON, 계정/슬롯/예약 행을 우선 사용한다. 승인 manifest에 결속한 계정의 잠금 아래 실제 provider 응답·호출 식별자와 dispatch의 매핑·재사용 차단을 내구 저장하고 proof/action hash의 도메인을 구분한다. 결과가 없는 거절/불명 건도 증빙과 결과를 혼동하지 않는다. 신규 테이블/마이그레이션은 현재 선행 조건이 아니다. 기존 컬럼에서 내구 결속·재생/충돌 거부·회계 정합성을 구현할 수 없는 반례가 나오면 A가 해당 제약과 최소 가산 변경을 PM에 보고해 파일 소유권을 확정한다. 적용된 V12~V14는 수정하지 않는다.

## 5. 실행 순서와 합격 근거

1. **합성 HTTP 계약**. 네트워크 전송 0 조건의 기본 모드와 loopback mock을 분리한다. 합성 정상 응답, provider 발급 ID, reasoning item·metadata, refusal/잘림/복수 호출·예상 밖 필드/인자, 모델/출처·기간 불일치, timeout·429·5xx·NULL usage·중복/교차 영수증·절반 수신·요청 경쟁을 주입한다. 네트워크 요청 body 캡처는 로컬 테스트 메모리에서 allowlist·canary 검증에만 쓴다. 관측 전송 0/1, 무권한 조회/추가 전송 0, DB/로그의 금지 필드 0, hold·debt·슬롯과 실제 요청 횟수를 대조한다.
2. **합성 MySQL 통합**. 기존 M1 서비스 → 동결 checkpoint → 모델 포트/HTTP → 읽기 projection → 독립 oracle → 원장을 실제 연결한다. 단계별 호출 수, snapshot evidence id/hash 일치, 정확한 금액과 수량, rollback/replay, 마지막 승인 예산 경쟁, 기존 M1 정상 경로 및 intake 모델 0회를 검증한다. 테스트 클래스명은 구현자가 확정하고 PM이 해당 Gradle 필터, XML 테스트 수·실패·skip, MySQL·합성 서버 로그 위치, exit code를 기록한다.
3. **paired 예비평가**. 예시는 합성 typed case 20개로 정상 8, 기간·출처 경계 4, 빈 결과 4, 권한·무결성 사전 차단 4다. 모델 호출 기회는 최대 16, 차단 4개는 양쪽 모두 0회다. 1회 반복/동시성 1, 같은 기준일·snapshot·권한·도구/출력 상한·서비스 commit·설정·승인된 모델을 고정하고 seed로 baseline/모델 실행 순서를 균형 배정한다. 개발 중 본 질문과 독립 평가 질문을 분리하고 manifest·기대값 hash를 사전 확정한다. 로컬 DB/앱 cold·warm 여부를 기록하고 remote cache 확인 불가는 UNKNOWN이다. 추가 반복·호출로 예산을 늘리지 않는다.
4. **결과**. 모든 예정 case를 분모에 남기고 완료/오류/차단/미실행·부족 근거를 구별한다. 두 방식의 case별 기대 상태·동일 projection의 oracle 일치, 정확한 도구/인자 비율, 중복 호출/무권한 읽기 수, 사용 토큰·가격 버전·정산/hold/UNKNOWN, 각 arm의 경과시간 및 paired 차이를 기록한다. snapshot 사전 준비와 평가 서비스 실행 지연을 분리해 비교 조건을 명시한다. p50/p95는 관측 표본수·실패/검열 수와 함께 기재하고 미확정 비용과 시간을 0으로 채우지 않는다. 평가 진입·DB 결과·실모델 품질·운영 승격을 따로 판정한다.

실제 유료 실행의 선행 조건은 명시 승인, 공식 스펙/가격 확인, 합성 로컬 통합 인수와 전송 경계 확인이다. 승인·접근·예산 취득이 안 되면 유료 경로 상태는 BLOCKED이고 실제 품질·시간·비용은 NOT_TESTED다. 설계 시점에는 신규 구현, 신규 로컬 테스트, 실모델 평가 모두 NOT_TESTED다. UI·운영 DB·배포·재귀 M3는 이 단계의 산출물에서 제외한다.

## 실행 승인 갱신

사용자는 비용 설명 뒤 `+0.5달러 한도로 진행`을 명시했다. 이번 task의 기존 OpenAI Responses·합성 typed 목표/공개 schema만 송신하는 평가에 누적USD0.50을 적용한다. USD1은 이전 제안이며 실행 한도가 아니다. 최대24요청/예정16개 유효 case, 원격결과의 후속POST0과운영VERIFIED빈목록은그대로다. 특정처리리전을보장하지않는global endpoint를사용하며실데이터/소스/집계송신·배포는승인하지않았다.
