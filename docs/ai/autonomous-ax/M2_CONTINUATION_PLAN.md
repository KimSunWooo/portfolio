# M2 실평가의 잔여 8회 사용 설계

후속 현재 상태는 [예산 연속 구현·실제 스모크](M2_CONTINUATION_IMPLEMENTATION.md)를 따른다. 아래는 해당 후보/설계 시점의 기록이다.

2026-12-13 · 설계 완료. 구현·로컬 장애 주입·독립 검수·실제 재평가는 NOT_TESTED다. 사용자의 기존 누적 USD 0.50 승인과 후속 진행 요청을 전제로 한다.

## 원본과 사용할 한도

동일 호스트의 합성 평가에서 **만료된 부모 승인에 단 하나의 후속 실행을 결속**한다. 부모의 실제 원장·witness·manifest와 닫힌 실행 gate는 보존한다. 후속 원장에는 부모 지출의 근거와 잔여 한도를 결속하고, 합계는 두 원장에서 계산한다. 이 방식을 선택하면 기존 영수증과 요청 키를 생성한 승인 digest를 교체하거나, 과거 DB dispatch를 재정산할 필요가 없다.

| 차원 | 원승인 | 기존 사용 | 수치상 잔여 | 후속 승인 상한 |
| --- | ---: | ---: | ---: | ---: |
| POST 횟수 | 24 | 16 | 8 | 8 |
| 입력 토큰 | 22,128,000 | 2,928 | 22,125,072 | 7,376,000 |
| 출력 토큰 | 12,288 | 600 | 11,688 | 4,096 |
| 추정 비용(microUSD) | 500,000 | 600 | 499,400 | 499,400 |

원본 경로는 `tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/`이다. `live-approval.json`의 approval ID는 `888bf04e-2588-401b-aa4a-d36cf1aab638`, run ID는 `54aab28d-b27d-459e-9cf6-524d9a61d3d7`이다. 기한은 2026-12-12 20:07:18 UTC에 지났다. `live-journal.json`은 generation 48, entry 16개이며 16개 모두 proof·receiptBinding·usageBinding과 actual이 있다. 기존 결과는 16건 모두 `MODEL_RESPONSE_FIELDS`, 도구 결과 0, hold/debt 0이다. 원본 후보·동의·gate와 지출 증거는 [작업 기록](../orchestration/tasks/AUTONOMOUS_AX_M2_RESPONSE_COMPATIBILITY.md)에서 추적한다.

| 발급 시 고정할 파일 | SHA-256 |
| --- | --- |
| live-approval.json | `29d0c5c89f34fc3514ef64960fcd412a93cc7670af3a6aab7c206f68571714c8` |
| live-journal.json | `36704318b6490aa7b9cbb70aed941e3ce99822c9e9a7ad94f8071632b5c44ea4` |
| live-journal.json.lock | `dfb58410e7bb55d4259eff7ed03eca551c9a52b7045ce33932c891bd57ffea5d` |

## 발급과 단일 실행

1. PM이 새 run ID·issuance ID, 만료·가격 기한, 같은 모델/티어/endpoint, 후보 소스·8문항 순서·정답·fixture 해시, 공식 가격 및 사용자 동의 근거를 새 실행 명세에 동결한다. 새 합성 DB의 관리자 owner 1·epoch 0이 원승인과 같은지 확인하고 프로필·도구·스키마·서비스 범위를 유지한다. 후보 검수 및 현재 가격 검증이 끝난 명세만 발급 대상으로 삼는다.
2. 평가 전용 `LiveSalesEvaluation.prepareContinuation(parent, frozenSpec)`은 자격증명 인자를 받지 않는다. 정규화한 부모 원장 경로에서 단 하나의 claim 경로와 후속 저장 위치를 도출한다. 기존 JVM 잠금과 부모 `.lock`의 파일 잠금 아래 기존 [PM 검증](../../../tmp/work-comparisons/2026-12-13-ax-response-compatibility/pm-verification.json)의 승인·원장·witness·identity·gate·동의 증거 6개 SHA, manifest scope/host/ID, 만료, journal 내부 checksum·lockId·generation·witness, 기존 완료 gate/identity를 검증한다. 실제 entries에서 네 차원의 actual을 합산한다. 현 건은 16개 모두 1회 정산, proof·usage 증빙, actual ≤ reserved가 필요하다. 하나라도 미정산·누락·상충·초과하거나 위 표와 다르면 발급을 중단한다.
3. 후속 승인에 동일 approval ID, 새 run/issuance ID, 부모 digest·원장 경로/해시·witness·세대, 발급 명세 해시, 잔여 cap을 넣는다. 후속 형태를 스키마로 식별해 일반 `initializeLive`/`live` 경로에서 후속 승인 사용을 거부한다. 부모와 무관한 신규 발급 경로를 후속 runner가 호출할 수 없게 한다. 새 원장의 초기 entries는 후속분 전용이며 부모 실적은 위 고정값으로 항상 더한다.
4. 같은 잠금 아래 child manifest·journal·witness를 새 고정 경로에 단 한 번 만들고 파일·디렉터리를 fsync한다. 그 뒤 child manifest digest, 초기 journal checksum·lockId와 양쪽 경로, 명세 digest를 담은 claim을 **마지막에** 배타적으로 생성하고 fsync한다. 기존 `atomicWrite(... REPLACE_EXISTING)`를 claim 발급에 재사용하지 않는다. 완전한 동일 claim 재요청은 상태 조회만 반환한다. 다른 명세·경로·run, 불완전한 파일·claim, 이미 시작한 실행은 자동 복구·재발급 없이 BLOCKED다.
5. `openContinuation(...)`은 단일 runner의 시작 표식을 고정 위치에 `CREATE_NEW`로 기록하고 파일과 디렉터리를 fsync한 뒤 첫 송신을 허용한다. 표식은 종료·실패 뒤에도 보존한다. 한 프로세스에서 순차 실행하며 동시 실행과 재시작 송신을 거절한다. 시작 후 장애는 남은 회차를 포기하고 보존된 원장으로 회계 상태만 확인한다. 이 제한으로 별도 복구 서비스 없이 중복 지출을 차단한다.
6. `reserve`와 두 차례의 기존 `requireCurrentApproval`(특히 `beginSend` 뒤)에서 후속 전용 검증을 실행한다. 부모→자식 순서로 파일 잠금을 취해 claim, 부모 SHA/세대, child digest·scope·witness, 실행 표식, 선택 case·기한을 검사한다. reserve 시 부모 actual + 자식 actual + 이번 `UPPER`가 원승인의 모든 차원 안에 있어야 한다. 전송 직전에는 이번 예약분을 **한 번만** 포함하고, 다른 미확정분·debt를 차단한다. 자식 cap에도 기존 `remainingAfter(...).covers(UPPER)`를 적용한다. 부모 rootHash 중복은 reserve에서, 기존 proof·call 해시의 재사용은 stage에서 차단한다. 새 run의 새 합성 goal을 사용하고 과거 업무 요청을 재전송하지 않는다. 기존 DB 트랜잭션·frozen 검사·발송 불확실 시 보류·영수증 정산 순서를 유지한다.

원장 교체 직후 witness 기록 전의 장애는 기존 checksum/세대 검사가 차단한다. claim 확정 전의 부분 파일, 확정 후 child 파일 유실, 잘린 witness, 한쪽 파일만 복원한 경우는 모두 발송 0으로 중단한다. 원본 보존 경로로부터 재발급하거나 표식을 지우는 복구는 제공하지 않는다. 기존과 같은 로컬 파일 신뢰 경계에서 동작하며 권한 있는 관리자가 디렉터리 전체와 증거까지 과거 시점으로 되돌리는 상황의 탐지는 이 방식이 보장하지 않는다.

## 구현 순서와 인수 기준

| 순서 | 예상 변경 위치 | 완료 조건 |
| --- | --- | --- |
| 1 | `ax/model/LiveApproval.java`, `ApprovalJournal.java`, `LiveSalesEvaluation.java` | 레거시 manifest/State 원문을 기존 방식으로 읽고, 후속 결속·정산합·단일 claim 발급·시작 표식을 별도 경로에서 검증한다. 부모 증거 6개는 전후 SHA 동일, 신규 파일 심볼릭 링크·경로 별칭·기존 파일 덮어쓰기 거부. |
| 2 | `ax/model/LiveModelRun.java` | 후속 runner에서만 부모와 자식 합산, 기한·claim 재검사, 중복 검사를 추가한다. 자식 manifest만 일반 runner에 넣거나 같은 child를 다른 runner에서 시작하면 전송 0. |
| 3 | `AxPairedSalesLiveEvaluationTest.java` 및 필요한 paired 평가 선택 루프 | 기존 20문항 runner와 독립된 opt-in prepare/run 모드, 결정적인 8개 case·한 번에 1회·중단 후 자동 재시도 0. 초기 gate·실행 결과·중단 이유를 새 디렉터리에 보존. |
| 4 | `AxLiveApprovalJournalTest.java`, `AxLiveModelMySqlTest.java` | 아래 파일 장애/경합과 실제 로컬 HTTP 횟수 검증. 변경된 스위트와 [기존 6개 회귀 스위트](M2_RESPONSE_COMPATIBILITY.md)를 실행해 raw JUnit·skip·종료 코드를 확보하고 별도 Reviewer 확인. |

- 기존 v1 원장 16/600/g48을 재현한 fixture에서 동일 명세 동시 발급, 다른 명세로 이중 발급, 두 프로세스 동시 시작을 시험한다. 발급 결과 한 개, 실제 실행 소유자 한 개, parent 3개 SHA 동일이어야 한다. 발급 단계별 파일 쓰기·fsync 전후 장애, child journal rename 뒤 witness 갱신 전 장애, 시작 표식 생성 뒤 강제 종료를 재현한다. 양쪽 경로에 깨끗하게 발급된 단 한 실행만 송신 가능하며 부분 상태에서 재시도 시 HTTP 0이어야 한다.
- 차원별 한도 직전·정확히 일치·1단위 초과, 부모 UNKNOWN/hold/debt, 위조된 parent actual·witness, stale child generation, 누락/복사된 claim, 같은 root 및 재사용 receipt를 시험한다. reserve 뒤에 scope·가격·승인 기한·witness가 달라지면 전송 직전 차단한다. 송신 뒤 단절·불확실한 정산은 hold를 유지하고 다음 HTTP 0이어야 한다. 정상 8회면 총 24회, 9번째 추가 HTTP 0을 검증한다.
- DB·파일 간 장애도 분리한다. `beginSend` 전후의 미송신은 기존 VOID 증명으로만 해제한다. HTTP 뒤 DB 확정과 파일 settle 사이에 중단되면 회계 경로로만 동일 영수증을 대조한다. 서로 다른 증거, 실제 발송 여부 미확정, 누락된 DB 근거는 보류한다. 복구 중 도구 실행·HTTP 재송신은 0이어야 한다.

## 유료 smoke 판정

기존 합성 주문 데이터를 재사용하되 이전20개 goal tuple과 겹치지 않는 신규 typed 목표8개를 외부 실행 전에 동결한다. 첫 번째는 DEMO 2025-05-09 단일 날짜(수량1·700원)이며, 이어서 LIVE·다중 기간·큰 정수 금액·빈 결과를 포함한다. 구체적인 literal oracle와 해시는 신규 `backend/src/test/resources/ax/m2-continuation/` manifest를 따른다. 매 회차 전 승인·잔여량과 모든 선행 결과를 대조한다. 매 회차 뒤 HTTP 증분 1, 사용량/가격 확정, hold/debt 0, `TOOL_RESULT` 및 읽기 1회, 동결한 기준값과 투영 일치, 원장 네 차원 합산 일치를 확인하고 다음 **한 회만** 연다. 미지 응답 필드·정산 보류·값 불일치·테스트 skip·증거 쓰기 실패면 즉시 중단하며 남은 문항은 NOT_TESTED다. 원본 값·자격증명 대신 case ID, 단계, 오류 코드, 구조 해시, 정산 집계만 남긴다.

후속 최대 8회의 **응답 호환 smoke**를 케이스별로 보고한다. 미실행, 예상 결과 실패, 회계 확인 불가를 각각 NOT_TESTED, FAIL, BLOCKED로 구분한다. 8/8이어도 고정된 합성 typed 목표의 작은 신규 세트에 대한 결과일 뿐, 자유 서술 목표·자율 도구 선택·넓은 업무 품질과 운영 성능은 NOT_TESTED이며 기존 h11 품질 FAIL과 M3 보류를 유지한다. 이 설계의 운영비 추가액은 0이다. 후속 실험에서는 각 요청 전에 최악 사용량을 예약하므로 금액·토큰 잔여량에 따라 8회 미만에서 정상 중단할 수 있다. 운영 API/DB·마이그레이션·캐시·메시징·RAG·배포 변경은 필요하지 않다.
