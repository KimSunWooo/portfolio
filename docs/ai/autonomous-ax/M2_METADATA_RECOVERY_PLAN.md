# M2 응답 메타데이터 수정 후 제한 재평가 설계

2026-12-13, 기준 `feat/autonomous-ax-m1`의 `1b163d8` 및 기존 미커밋 작업 트리. 이 문서는 설계다. 로컬 계약 수정은 지금 검증할 수 있다. 유료 재평가는 아래의 단일 발급·전송 직전 검사·정산 검증을 갖춘 합성 fixture가 독립 검수를 통과한 뒤에만 가능하다. 기존 실행권은 닫혀 있다.

## 현재 확인한 원장

순서대로 호출 수, 입력 토큰, 출력 토큰, microUSD를 사용한다. 부모의 금액은 관측 usage에 고정 단가를 적용한 값이다.

| 구분 | 호출 | 입력 | 출력 | microUSD |
| --- | ---: | ---: | ---: | ---: |
| 원승인 상한 | 24 | 22,128,000 | 12,288 | 500,000 |
| 원부모 generation 48, 16개 정산 합 | 16 | 2,928 | 600 | 600 |
| 첫 후속 generation 2, UNKNOWN 1개 전체 예약 | 1 | 922,000 | 512 | 230,884 |
| 새 실험 전에 차감할 누적 노출 | 17 | 924,928 | 1,112 | 231,484 |
| 재평가에 배정할 최대치 | 7 | 6,454,000 | 3,584 | 268,516 |

호출별 상한은 `(1, 922000, 512, 230884)`이다. 배정량은 네 차원 각각의 잔여량과 잔여 회차에 적용한 토큰 상한 중 작은 값이다. 새 실험에서 앞선 정산 합계가 37,632 microUSD를 넘으면 다음 한 건의 최대 예약을 수용할 수 없어 종료한다. 매 예약 시 네 차원 모두를 검사한다. 새 UNKNOWN이 발생하면 금액 여유와 관계없이 종료한다. 미래 세션에 남은 회차를 재발급하지 않는다.

첫 후속의 응답 proof·receipt binding·모델·티어는 남았지만 actual·usage binding·원시 usage가 없다. 응답 필드 지문과 토큰 상한으로 과거 사용량을 복원할 수 없다. 원장 행의 actual·usage binding을 계속 NULL로 보존하고, 누적 예산에만 전체 예약을 고정 차감한다. 노출액을 실제 청구액이나 측정 사용량으로 보고하지 않는다. 대사에는 해당 요청과 결속된 신뢰 가능한 사용량·가격·영수증이 필요하며, 그 증거가 없는 현재 과거 비용 정산은 BLOCKED다. [이전 실제 독립 대조](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/actual-evaluation-review.md)

## 최소 구현과 신뢰 경계

1. **계약 보완을 먼저 끝낸다.** 응답 최상위 `frequency_penalty`, `presence_penalty`만 비실행 메타데이터로 다룬다. non-null 값은 유한 JSON 숫자이면서 양 끝을 포함해 −2 이상 2 이하여야 한다. 기존 null 정책을 적용한다. 필드 값은 도구 선택·인자·가격·usage에 영향을 주지 않는다. 다른 non-null 필드, 이름 착오, 유효하지 않은 도구·인자·usage의 거절을 유지한다. 과거 두 지문이 이 이름과 일치하더라도 당시 값이나 원인 전부는 확인할 수 없다.
2. **신뢰된 PM이 동일 승인에서 잔여 권한 1개만 인계한다.** 고정 원부모와 첫 후속의 정규 경로, approval ID·run ID, 원장·witness·progress·claim·start, 폐쇄 gate, 원시 결과의 SHA-256과 상태를 검증한다. 원래 제출·동의·가격·검수 자료도 연결한다. 이전 실행 소스 목록과 증거는 당시 자료로 보존하고, 수정본의 실행 소스·fixture·runner·검수·유효 가격·명세·새 실행 동의를 새 bundle에 결속한다. 현재 파일을 다시 읽어 해시를 확인한다. 자기발급한 PASS 파일만으로 사용자 범위를 정하지 않는다. 승인 모델·티어·엔드포인트·owner/epoch·도구·합성 데이터 범위는 원승인에 맞추고 만료된 실행권을 연장하지 않는다.
3. **고정한 위치에서 발급과 시작을 소진한다.** 원부모 → 첫 후속 순서로 기존 원장 잠금을 잡고 검증한다. witness는 잠근 동일 채널로 읽는다. 첫 후속 원장 옆의 단 하나의 고정 경로에 복구 claim을 `CREATE_NEW`로 먼저 기록하고 파일·디렉터리를 동기화한다. claim은 두 조상의 고정 해시·4차원 차감·새 run ID·발급 명세·대상 경로를 결속한다. 매 실행 디렉터리마다 claim을 만드는 방식은 중복 발급을 막지 못한다. 새 고정 경로에만 `initializeLive`를 호출해 **원 approval ID와 잔여 cap**으로 발급한다. 이 메서드는 내부에서 issuance ID를 생성하므로 실제 생성된 ID·approval digest·journal lock ID·generation 0을 검증해 발급 결과로 결속한다. 준비/시작 전 고아 파일·중복·불일치가 있으면 BLOCKED다. 시작 전 재검증하고 claim digest와 이 발급 결과를 묶은 단일 start를 `CREATE_NEW`로 소비한다. 중단·충돌·부분 쓰기 뒤 자동 재발급·재시도는 없다. 과거 표식과 원장은 그대로 둔다.
4. **평가 fixture에서 직렬로 배정한다.** 일반 서비스가 조립하지 않는 `LiveSalesEvaluation.live` 경로에만 적용한다. 별도 고정 명세에는 회귀 smoke와 선택한 다음 사례, 순서, literal oracle, 새로운 실행 및 snapshot 신원이 들어간다. 평가기에서 계수·초기화한 M1 합성 자료만 읽는다. 같은 요청/목표 ID 재송신, 임의 사례, 다른 발급 경로와 두 번째 프로세스를 거절한다. 한 실행 안에서도 다음 사례는 앞선 원시 행·DB 정산·파일 원장과 일치하고 누적 cap 안일 때에만 진입한다. 진행 증거에는 소진된 사례·횟수·세대·원장 checksum을 결속해 과거 journal+witness 쌍 복원 또는 행 유실 시 중단한다. 기존 `AxContinuationEvaluation.LedgerAudit`는 후속 합계와 hold 0을 전제하므로 새 fixture의 대조식으로 대체한다. 비용 대사와 도구 실행을 분리한다.
5. **종료 시** 매 행과 원장 상태를 기록하고 별도 재평가 gate를 닫는다. 기존 두 gate 및 과거 claim/start/진행 자료는 보존한다. 결과 해석에는 기존 실패를 포함한 이력과 새 시도의 분모를 함께 남긴다. 예상 외 과금·불일치·검증 실패가 생기면 관측값과 미확정 예약 상태를 남기고 후속 전송을 멈춘다.

`initializeLive`는 허용 범위 안의 입력 cap을 받지만 조상 원장이나 전역 단일성을 확인하지 않는다. 평가는 **신뢰된 단일 발급 주체와 검수된 실행기가 유일한 자격증명 인계 경로**라는 조건에 의존한다. 임의 호출자가 일반 발급·라이브 조립을 호출할 수 있는 배포 환경에서는 이 설계를 적용할 수 없다. 새 production 모드로 조상 탐색·누적 잠금·대사·재개·권한을 일반화하려면 모든 발급/송신 진입점을 통제하고 별도 운영 검토가 필요하다. 기존 연속 실행에는 `LiveContinuation.withParent`의 all-settled 조건을 유지한다. 복구 fixture는 별도의 단일 발급 근거를 검증하고 자기 원장의 `ApprovalJournal.settledExposure`를 통해 새 UNKNOWN/debt를 차단한다. 운영 API·DB 스키마·RAG·캐시·메시징·일반 프로필 변경 없이 진행 가능한 범위다. [발급 및 조립 코드](../../../backend/src/main/java/com/project/backend_api/ax/model/LiveSalesEvaluation.java) · [원장 검증](../../../backend/src/main/java/com/project/backend_api/ax/model/ApprovalJournal.java)

## 송신과 철회가 겹치는 경우

현재 `LiveModelRun.execute`의 순서는 준비/credential callback → 첫 `requireCurrentApproval` → DB `beginSend` 내부의 `verifyFrozen` → DB 전이 후 `verifyFrozen` → 마지막 `requireCurrentApproval` → HTTP다. 마지막 검사는 journal을 잠그고 generic approval을 다시 로드해 scope와 만료를 검사한다. generic 모드에는 외부 복구 gate·조상 증거 검사가 없다. [송신 코드](../../../backend/src/main/java/com/project/backend_api/ax/model/LiveModelRun.java)

- `FrozenSalesRead.verify`를 감싸면 위 세 지점에서 원래 delegate를 먼저 실행하고 마지막에 복구 증거를 검증할 수 있다. `read`도 투영 직전 권한을 검사한다. 초기 gate만 보거나 임의 delegate를 최종 증거 검사 뒤에 호출하면 실행 중 철회를 놓친다. 읽기 차단 뒤에도 비용 대사는 허용한다.
- **verify 주입만으로 충분한지 판정하는 기준**은 최종 generic 원장 잠금 대기 중 gate가 철회되는 경우다. 위의 DB 전이 후 verify와 실제 전송 사이에 이 대기가 있다. 기존 generic 조립만 그대로 사용하면 이 구간의 외부 철회를 보장할 수 없다. fixture만 바꾸려면 같은 권한 잠금으로 송신 인계와 모든 철회 주체를 직렬화하고 대기/철회 순서를 테스트로 입증해야 한다. 잠금 미준수 파일 쓰기를 정책으로 허용하면 이 대안은 성립하지 않는다.
- 대안은 generic의 기존 최종 approval 검사 **뒤**, `sending=true` 및 HTTP 호출 **앞**에서 고정된 복구 권한을 검사하는 작은 내부 결합점이다. prepare나 credential supplier, 원래 snapshot delegate 등 임의 callback을 이 검사 뒤에 실행하지 않는다. 검사는 현재 세대·원본 해시·폐쇄된 옛 gate·새 동의/gate·가격·기간·대상 사례·남은 예약을 대조한다. 거절은 기존 `abortBeforeTransport` 경로 안에서 처리한다. DB와 파일 양쪽의 void가 확인된 이 새 미전송 건만 해제할 수 있다. 철회와 송신 인계가 동시에 일어날 수 있으므로 동일 권한 잠금 아래 인계 시점을 정의하고, 그 뒤 이미 인계된 요청은 대사 대상으로 남긴다. DB 트랜잭션/원장 잠금을 잡은 채 반대 순서로 다른 잠금을 기다리지 않게 한다.
- credential을 받기 전 새 bundle과 start를 확인한다. 과거 gate를 PASS로 되돌리거나 기존 helper를 다시 기동하지 않는다. 기존 시작권으로 실행 불가, 묶이지 않은 일반 엔트리로 실험 실행 불가, 신규 직렬 실행 중 미확정 건 발생 시 다음 POST 0을 독립 검수가 확인할 때까지 유료 실행은 BLOCKED다.

실험의 로컬 비용은 송신별 파일 해시 검사·잠금 대기와 합성 fixture 실행이다. 실제 지연과 비용 절감률은 미측정이다. 파일 검증을 DB 전이 안에서 수행할 때는 대기 시간을 제한하고, 시간 초과 시 폐쇄한다. 외부 과금은 각 신규 요청의 관측 usage와 승인 단가로만 새 원장에 합산한다.

## 구현 순서와 인수 기준

| 단계 | 필수 관측과 판정 |
| --- | --- |
| 1. 응답 계약 로컬 검증 | 두 필드를 각각·같이 추가, 경계값과 exponent/소수, null, 범위 직외 및 잘못된 타입·중복·중첩·미분류 키를 검증한다. 유효 입력은 원래와 같은 도구/회계 결과, 무효 입력은 실행 0이다. 거절된 usage를 추정 대체하지 않는다. |
| 2. 발급과 회계 단위 검증 | 정확한 두 세대에서만 준비 1회·POST 0. 원본/gate/bundle/실행 소스 변경, 심볼릭 링크·경로 교체, 4차원 중 하나 변조, 예상 외 entry·정산·proof·도구 효과, 만료, 부분 쓰기, 동시 JVM 발급/시작, 새 경로 재발급은 POST 0. 복구 원장/증거 복원 시 중단. 새로운 세대 산출과 기존 두 원장 불변을 해시로 확인한다. |
| 3. 합성 MySQL + loopback | 정상 smoke에서 기준선 수량 1·매출 700, 요청/도구 읽기/결과 각 1, 추가 집계 0, 새 요청 SETTLED·새 hold/debt 0을 대조한다. 기존 UNKNOWN 보류 230,884는 모든 행에서 유지한다. smoke 실패·UNKNOWN·예산/원장 불일치·응답 후 철회에서는 후속 POST 0이다. credential callback, DB beginSend 대기, 마지막 원장 잠금 대기 각각에서 철회해 HTTP 수신 0을 확인한다. 응답 후 철회의 경우 이미 도착한 POST는 산입하고 신규 투영·다음 POST 0을 확인한다. |
| 4. 독립 검수 후 실험 | 타깃 JUnit 실제 실행·실패/스킵·Gradle 종료 코드, 별도 wire 서버 관측, 증거 해시를 검수한다. 모두 충족한 새 bundle에만 잔여 권한을 인계한다. 첫 유료 1건은 `holdout-01` 회귀다. 과거 요청은 도구 읽기·결과 0인 사실을 묶는다. 동일 합성 목표에 새 실행·snapshot·요청을 생성하며 과거 HTTP 요청을 재생하지 않는다. |
| 5. 조건부 잔여 | smoke와 누적 대조가 모두 PASS인 경우에만 기존 미실행 7개 중 사전에 고정한 최대 6개를 차례로 실행한다. 기본 선택은 02–07이며 08은 회차 제한으로 NOT_TESTED다. 첫 실패 이후의 원본 행은 모두 NOT_TESTED로 남긴다. 합성 typed 사례의 재현/미실행 여부와 분모를 따로 표시한다. 독립 자유질문 표본이나 서비스 일반 품질은 측정하지 않는다. |

기존 로컬 87건과 실제 Gradle 종료 1은 과거 버전의 기록이다. 수정본의 계약·복구 단위·DB/loopback·독립 검수와 신규 smoke는 **이 설계 단계에서 NOT_TESTED**다. 이미 관측한 첫 후속의 실제 요청은 1건, `MODEL_RESPONSE_FIELDS`로 중단됐고 나머지 7개는 요청 0건이다. [실측 집계](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/real-evaluation-verification.json) · [8개 원시 행](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/fixture/run-64a6d36d-de8b-41fc-a0d9-a112cc9fbb31-18008944445035376722/holdout-cases.jsonl)

## 설계 단계의 읽기 전용 검증

- `git rev-parse --short HEAD` 및 `git status --short --branch` 종료 0. 기준은 `1b163d8`, 브랜치는 `feat/autonomous-ax-m1`, 다수의 기존 미커밋 변경이 있다.
- `python3 -`로 두 원장 JSON 내부 content의 SHA-256, witness의 checksum·세대·lock ID, 후속 progress·start/claim 결속을 대조했다. 종료 0, 부모 48세대·후속 2세대, 위 표의 네 차원 합계 일치 **PASS**. 원장 두 파일 SHA-256은 순서대로 `36704318b6490aa7b9cbb70aed941e3ce99822c9e9a7ad94f8071632b5c44ea4`, `81113422c35a2593e68125473d681defe3be7e97ba55742470416bf67b5d255f`다. [원부모 원장](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/live-journal.json) · [첫 후속 원장](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/live-journal.json.continuation-journal.json)
- `python3 -`로 gate와 8행을 직접 대조했다. 종료 0, 첫 후속 gate는 BLOCKED이고 추가 송신 허용은 false다. 첫 행은 요청 1·도구 읽기 0·결과 0, 이후 7행은 모두 요청 0임을 확인했다. 폐쇄 gate SHA-256은 `ac3b79fa36872c4e489b8809cb67f7a7a95ccb523fe42155901687da1f158491`다. [닫힌 gate](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/evaluation-gate.json)

증거·권한·전송 경계 중 하나라도 구현 또는 검증할 수 없으면 완료 범위는 로컬 메타데이터 호환성까지다. 그때의 블로커는 동일 원승인에서 복구 발급이 한 번만 이루어졌고 마지막 송신 시점에도 유효했다는 증명이 부족하다는 점이다. 원금 증액으로 해결할 수 없다. 이 설계의 외부 POST·배포·운영 변경은 모두 0이다.
