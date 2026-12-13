# M2 실모델 어댑터와 합성 매출 평가 독립 검수

이후 사용자 `진행` 요청의 [호환성 후속 작업](M2_RESPONSE_COMPATIBILITY.md)은 별도 후보·검수로 관리한다. 아래 실제 실패·재작업 이력은 보존한다.

**최종 판정은 실제 Responses 연동 FAIL, 추가 실행 BLOCKED다.** 승인된 요청 16건 모두 응답의 최상위 필드 검사에서 거절됐다. 모델 인자·업무 정확도와 성공 경로 성능은 NOT_TESTED다. 로컬 안전·회계 진입 조건 PASS 및 아래 검수 이력은 해당 시점의 판정이다.

**최초 판정은 FAIL이다. 유료 POST는 0건이며 실모델 평가 진입을 보류한다.** 현재 승인은 합성 목표와 공개 함수 명세에 대해 누적 USD 0.50, 최대 24회이고, 이번 평가의 실제 호출 기회는 16회다. 공식 함수 호출 응답에 대한 호환성 오류와 승인·회계 경계 결함을 확인했다. 이 판정은 `feat/autonomous-ax-m1`의 기준 커밋 `a9b9dc7` 위 미커밋 변경에 적용한다.

## 최초 지적 및 재검수 수용 기준

Java 경로에서 `model/`은 `backend/src/main/java/com/project/backend_api/ax/model/`을 뜻한다. 평가 테스트의 기준 경로는 `backend/src/test/java/com/project/backend_api/ax/`다.

| 번호·담당 | 발생 조건과 영향 | 소스 근거 | 재검수 수용 기준 |
| --- | --- | --- | --- |
| R1 · A · HIGH | DB가 SENDING을 커밋한 뒤 첫 HTTP 클라이언트 생성이나 자격증명 준비가 지연되면 승인·가격·목표의 기한이 지난 후에도 유료 POST를 시작한다. 그 사이 승인이 철회되거나 원래 업무 권한이 취소되어도 같은 경로를 탄다. | `model/LiveModelRun.java` 84–96행에서 마지막 검사를 마친 뒤 `port`를 생성한다. `model/ResponsesHttp.java` 86–100행의 마지막 콜백은 요청 횟수만 증가시킨다. | 실제 전송에 필요한 준비가 끝난 뒤 승인 digest·가격·기한·현 권한·동결 결속을 다시 검사하고 성공한 경우에만 전송한다. 로컬에서 준비 중 만료·철회를 유도해 수신 POST 0건, 업무 읽기 0건을 확인한다. 원격 응답을 기다리는 동안 DB 잠금을 보유하지 않는다. |
| R2 · A · HIGH | 발급과 lock이 살아 있어도 승인 원장 파일 한 개가 같은 발급의 정상 과거본으로 복원되면 이전 지출·미결 예약이 사라진다. 일회용 DB가 새로 만들어진 뒤 동일 승인으로 사용한 case나 예산을 다시 쓸 수 있다. | `model/ApprovalJournal.java` 64–72, 154–169, 177–179행. 별도 lock은 발급 UUID만 보존한다. 매 변경 후 최신 세대를 확인할 독립 근거가 없으며 과거 파일 자체의 내용과 checksum은 일치한다. | 정산 이후와 미결 예약 이후 각각 원장 파일만 정상 과거본이 된 상태에서 새 DB·새 JVM의 추가 전송이 0건이어야 한다. 고정 lock 등 독립 내구 기록에 최신 세대와 내용을 결속하고 두 기록 갱신 중 종료·불일치는 보수적으로 차단한다. 범위는 단일 호스트에서 원장 한 파일의 사고 복원이다. |
| R3 · A · HIGH | 공식 함수 호출 예시의 `access_programs: null`이 포함되면 정상 함수 인자가 거절된다. 동일 형태가 반복될 때 이후 case에서도 유료 요청과 프로토콜 오류가 반복될 수 있다. | `model/ResponsesHttp.java` 40–45, 151–164, 193–195행은 모든 최상위 필드명을 검사한다. 검수자가 컴파일된 파서에 같은 정상 fixture를 두 번 입력했다. 기본 결과는 `PROPOSAL_VALID`, 문서의 null 필드 1개를 더한 결과는 `MODEL_RESPONSE_FIELDS`였다. 실모델 호출 없이 확인했다. | 문서화된 정상 부수 필드를 제한된 형식으로 허용한 공급자 형태의 계약 fixture가 유효한 함수 1개로 처리되어야 한다. 알 수 없는 실행 item·복수 함수·거절·잘림·모델/인자 불일치에는 업무 읽기 0건을 유지한다. [공식 함수 호출 응답 예시](https://developers.openai.com/api/reference/resources/responses/methods/create) |
| R4 · A · HIGH | 응답에 별도 유료 도구 사용 증거가 있어도 기본 토큰 usage만으로 양쪽 원장을 정산해 hold를 해제한다. 비어 있지 않은 고정 입력과 완료된 함수 출력을 보고하면서 입출력·총량이 모두 0인 영수증도 유효 제안·0 micro-USD로 처리할 수 있다. | `model/ResponsesHttp.java` 144–164, 246–286행은 제안 검증 전에 기본 usage를 해석하며 `tool_usage` 및 출력 내용과 토큰의 모순을 회계에 반영하지 않는다. `model/LiveModelRun.java` 103–117행은 이 usage를 DB와 파일에 정산한다. 공급자 명세에서 hosted tool 사용량은 기본 usage와 별도이며 검색 횟수에는 유료 검색이 집계된다. | 추가 청구가 양수·미확정이거나 완료 함수와 usage가 모순이면 예상 금액·토큰을 미확정으로 보존하고 hold 유지, 도구 0회, 후속 POST 0회여야 한다. 공식 zero/omitted tool usage 형태와 과금 가능한 비영·불완전 형태를 각각 검증한다. 확인된 일반 usage의 캐시·reasoning 이중 가산도 계속 차단한다. [Responses 사용량 명세](https://developers.openai.com/api/reference/resources/responses/methods/create) |
| R5 · A · MEDIUM | DB 정산 커밋 직후 파일 정산 전에 종료되면, 파일에 이미 결속된 응답 ID와 동일한 검증 영수증을 DB에 보유해도 복구할 수 없다. 재실행 결과는 `MODEL_APPROVAL_UNKNOWN`인데 내부 DB 정산만 반영해 표시 hold가 0일 수 있다. 늦은 비용 영수증의 기존 MySQL 시험도 파일 정산을 거치지 않는다. | `model/LiveModelRun.java` 98–118, 132–143, 171–183행. `previous.actual()==null`이면 결속을 대조하기 전에 반환한다. `model/AxLiveModelMySqlTest.java`의 `lateDatabaseReceiptSettlesOnlyCostAndRepeatedReceiptRemainsIdempotent`는 내부 DB 메서드를 직접 호출한다. | 승인·dispatch·동결 입력·공급자 proof/call·사용 증빙이 모두 일치할 때 보수적인 대사로 두 원장을 정확히 한 번 정산한다. 장애 주입 후 재시작과 중복 영수증에서 추가 POST·도구 읽기·이중 정산 0건을 확인한다. 미확정/충돌 시 파일 hold를 결과에도 보존한다. 기존 업무 결과가 유실된 경우 `RESULT_UNCONFIRMED`를 유지한다. |
| R6 · B · MEDIUM | 준비 실패를 보존하는 분기가 실제 fixture의 검증 실패를 받지 못한다. 예를 들어 checkpoint 완료의 false 반환은 JUnit assertion 예외가 되어 그 시점에 평가 전체가 끝난다. 남은 예정 case와 집계가 결과에서 사라진다. | `AxPairedSalesDatabase.java` 99–128행은 claim·capture·checkpoint·감사를 assertion으로 검사한다. `AxPairedSalesEvaluation.java` 56–65행은 `RuntimeException`만 처리하고 74–103행의 사전 차단 주입 및 정리 실패도 전체 반복을 중단시킬 수 있다. | 실제 준비 검증과 정리 실패를 각각 격리 fixture에서 주입한다. 정상적으로 진행할 수 없는 후속 case도 중단 사유와 NOT_TESTED로 남기고, 모든 경로에서 20개 고유 case와 요약이 일치해야 한다. 실패한 case의 미관측 비용·지연은 null이고 검수 실패 자체도 명시적으로 보고한다. |

## 확인한 경계와 실행 근거

- A의 요청 body는 서버 상수·공개 함수 명세·합성 출처와 기간으로 조립된다. endpoint는 고정 HTTPS이고 loopback은 IPv4 로컬 주소·포트만 받는다. 모드별 자격증명, redirect 금지, 요청 body 단일 발행, 64 KiB 수신 상한, 엄격한 UTF-8·중복 JSON·깊이, 공급자 response ID와 call ID의 서로 다른 해시 도메인을 확인했다. 새 adapter의 호출자가 운영 Chat·M1 기본 worker에 연결된 경로는 발견되지 않았다. 외부 모델은 실험 전용 UNVERIFIED이며 운영 VERIFIED 목록은 비어 있다.
- B는 실제 M1 claim·begin·읽기 guard·capture·fence를 거친 checkpoint를 만들고, 두 arm이 같은 goal/task/artifact/version/hash/asOf를 사용한다. 실제 브리지는 owner·관리자 epoch·출처·기간·기한 및 checkpoint와 payload를 읽기 직전과 결과 재생 시 검사한다. 독립 CSV 기대값과 정상·빈 결과를 비교하며 모델 제안 실패에 baseline 값을 넣지 않는다.
- 전용 `tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/bridge/`의 정상 loopback 요약에서 baseline 20/20, 모델 경로 20/20, HTTP와 도구 결과 각각 16, 추가 구매 집계 0이었다. 503 반례에서는 baseline 20/20, 첫 HTTP 1회, 업무 읽기 0회, 나머지 19개 NOT_TESTED, 토큰·예상 비용 null, hold 230884 micro-USD였다. 이 수치는 합성 loopback 영수증의 기록이다. `final-TEST-*.xml` 두 파일은 MySQL 5건 성공, opt-in 2건 제외였다.
- A의 최초 동결본 최종 로컬 통합 로그 `adapter/gradle-final.log`에서 BUILD SUCCESSFUL을 확인했다. `backend/build/test-results/test/TEST-*.xml` 9개를 직접 합산해 총 71건, 성공 69건, 유료 실행 opt-in 제외 2건, 실패와 오류 0건을 확인했다. `adapter/test-results-final.tsv`와 일치한다. 이 실행에는 M1 매출 13건과 M2 접수 13건도 포함된다. R1–R6의 누락된 조건은 기존 통과 수에 포함되지 않는다.
- `sha256sum -c`로 V12~V14와 B 동결 목록을 대조했고 모두 일치했다. fixture manifest SHA-256은 `ca8f40ffaef2c9a1393f6ced4d033f8ff0e0a05a4342e89c59db8db49a44f094`이다. 신규 migration은 없다. `git diff --check`의 종료 코드는 0이었다. 전체 과거 테스트는 이번 검수에서 재실행하지 않았다.
- 기존 M2의 R1–R7 로컬 인수 범위를 유지한다. 이번 실험은 지정된 함수의 인자와 서버가 반환하는 동결 매출 projection을 평가한다. 실모델 응답, 품질·지연·사용량·비용, 자율 도구 선택, 운영 승격 및 M3는 **NOT_TESTED**다. PM이 확인한 모델 접근 GET은 유료 Responses POST의 근거로 사용하지 않았다.

검수자가 변경한 파일은 이 보고서 한 개다. 커밋·push·운영 배포는 수행하지 않았다. 유료 실행 전 A와 B의 1차 재작업, 로컬 통합 실행 원시 결과 및 별도 재검수가 필요하다. 이번 최초 판정까지 사용한 재작업 횟수는 0/2다.

## 1차 재작업 독립 재검수

**FAIL.** R1의 승인 파일 철회와 R5의 업무 종료 후 비용 대사가 남았다. 유료 POST는 0건이며 재작업 기회는 1회 남았다.

| 항목 | 확인한 수정과 남은 조건 |
| --- | --- |
| R1 · A · HIGH · 일부 미해결 | `LiveModelRun.run`은 HTTP 및 자격증명 준비 후 승인 파일·원장을 재검사한다. 준비 중 만료·권한 회수·승인 삭제를 다루는 fixture를 확인했다. 그러나 94–107행에서 파일 재검사 이후 `ledger.beginSend`가 계정·목표 잠금 및 checkpoint 검증을 기다린다. 이 대기 중 승인 파일이 철회되면 마지막 `approval.check`는 이전에 읽은 객체의 시각만 검사해 전송을 허용한다. **수용 조건**은 이 마지막 DB 대기 중에도 발생할 수 있는 철회·불일치를 실제 전송 직전에 확인하고, 해당 요청의 수신과 업무 읽기를 모두 0건으로 유지하는 것이다. |
| R2 · A · 소스 수용 | `ApprovalJournal` 183–223행은 고정 lock 파일에서 발급 ID·세대·현재 원장 checksum을 확인한다. 원장의 원자적 교체와 디렉터리 동기화 이후 독립 lock의 내용을 쓰고 fsync한다. 정상 과거 원장만 복원하거나 두 기록의 세대가 다른 상태로 중단된 경우 전송 허가가 나오지 않는다. 보호 범위는 단일 호스트에서 두 기록 중 하나의 과거본 복원이다. |
| R3 · A · 소스 수용 | `ResponsesHttp`가 문서화된 부수 필드와 `access_programs: null`을 처리한다. 공식 형태의 정상 입력, 허용 범위를 벗어난 access program, 서로 다른 출력 item과 불완전 사용량에 대한 테스트 분기를 확인했다. |
| R4 · A · 소스 수용 | `ResponsesHttp` 146–171, 269–330행이 기본 usage 정산 전에 별도 hosted usage, 모델·tier·프로그램, 입출력과 합계를 확인한다. 0건인 정상 hosted tool 증거와 모순·누락·양수 증거를 구분한다. 업무 거절과 비용 미확정은 독립적으로 기록된다. |
| R5 · A · MEDIUM · 일부 미해결 | `journal.stage`가 영수증과 사용량 결속을 내구 기록한다. `prior`에서 DB에 정산된 동일 증빙을 확인한 뒤 파일 정산을 한 번 마치고, 불일치에는 파일 hold와 null 비용을 보존한다. 그러나 `LiveModelRun.run` 69–79행의 승인 기한과 M1 목표·권한 확인이 항상 이 대사보다 먼저다. DB 커밋 후 파일 쓰기가 실패하고 목표가 정리·취소되거나 승인 기한이 지난 경우에는 여전히 확정된 비용을 대사할 수 없다. 평가기는 정상적으로도 각 case 종료 시 `releaseFixtureSlot`을 호출한다. **수용 조건**은 기존 승인 digest 및 보관된 동일 증빙에만 결속된 비용 대사가 종료된 목표·만료 승인에서도 동작하는 것이다. 이때 추가 POST·업무 읽기·projection 공개는 0건이고, 업무 결과 유실은 `RESULT_UNCONFIRMED`, 증빙 충돌·부재는 기존 hold로 보존한다. |
| R6 · B · 소스 수용 | 준비·사전 차단·복원·슬롯 정리의 실패 상태를 별도로 기록한다. `AxPairedSalesEvaluation` 59–72, 82–99, 114–149행은 실패 전에 관측한 결과를 보존하고 이후 예정 case도 일관된 중단 사유로 기록한다. 미실행 arm의 projection·시간·회계는 null이다. 두 실제 MySQL 반례의 테스트가 20개 고유 case를 검사한다. |

PM 실행기 최초 검토에서 `run-approved-evaluation.py` 69–70행이 승인 2시간·가격 1시간으로 발급을 요청한 것을 확인했다. `LiveApproval` 55행은 가격 기한이 승인 기한 이상이어야 하므로 prepare가 항상 거절된다. 당시 실행기는 승인·실행 UUID와 정규 경로를 가변 identity에서 읽어 PASS 기록과 직접 대조하지 않았고, 환경변수 부재 시 프로젝트 비밀 파일 전체를 읽는 fallback이 있었다. 이 검사에서는 비밀 파일을 열거나 실행기를 가동하지 않았다. 두 기한 및 불변 승인 식별자·경로 결속을 맞추고, 프로세스 자격증명의 실제 공급 경계를 명시해야 한다.

PM 수정본 22–55, 63–89행을 다시 확인했다. 두 기한을 같은 1시간으로 정하고, 식별자·정규 경로·금액·호출 수·fixture의 불변 필드 digest, 동의 기록 digest, 검수 대상 파일 manifest digest 및 개별 파일 hash를 gate와 대조한다. prepare의 자식 프로세스 환경에는 API 키가 없고 run만 전달받은 환경변수로 인증한다. run은 영속 시작 표시와 배타 생성 로그를 사용한다. 이 실행기 수정은 소스 수용이며 실제 발급·유료 실행 성과는 미측정이다.

**로컬 실행 결과는 78/78 PASS**다. `adapter/gradle-rework1.log`에서 BUILD SUCCESSFUL, 원시 JUnit XML 8개에서 실패·오류·스킵 0건을 확인했다. 접수 13건, paired MySQL 7건, M1 매출 13건, 승인 파일 원장 6건, 실어댑터 MySQL 11건, Responses 계약 6건, 기존 모델 계약 6건, 기존 모델 MySQL 16건이다. 이번 필터는 유료 opt-in 진입점을 제외했다. A·B 1차 동결 manifest와 V12~V14 해시가 일치하고 `git diff --check`도 통과했다. 이 실행은 준비 중 철회와 권한이 유효한 상태에서의 파일 정산 복구를 검증했다. R1과 R5에 남은 두 종료 순서는 검사 범위 밖이다.

PM의 별도 공급기 `supply-key-and-run.py` 6–28행도 소스로 확인했다. PASS 파일 확인 후 환경변수를 우선 사용하고 값이 없으면 프로젝트 비밀 파일에서 대상 키 한 개를 선택해 wrapper 프로세스의 환경으로 전달한다. 키를 인자·로그·산출 파일에 기록하는 경로는 발견되지 않았다. PM은 승인 gate 부재 시 prepare가 종료 코드 2로 멈춘 결과를 보고했다. 검수자는 공급기를 실행하지 않았다.

## 2차 재작업 독립 재검수

**PASS.** 이전 재검수에서 수용한 R2·R3·R4·R6에 이어 R1·R5를 수용했다. 이 판정은 사용자가 승인한 합성 평가 1건의 로컬 진입 조건에 적용된다.

- **R1.** `LiveModelRun.run` 93–117행은 자격증명과 요청 준비, DB SENDING 전환, 동결 권한 재검사가 끝난 뒤 현재 파일 원장·승인 digest와 기한을 다시 확인하고 HTTP 전송을 시작한다. `AxLiveModelMySqlTest`는 실제 MySQL named lock으로 두 번째 동결 검사를 지연시켜 승인 삭제·업무 권한 회수·기한 만료·witness 손상을 각각 검사한다. 네 조건 모두 수신 POST 0건이고 업무 읽기가 실행되면 테스트가 실패한다. 입증된 미전송만 DB에서 VOID 처리하며 파일 증빙이 손상된 경우 결과에 보수적인 hold가 남는다. 원격 대기 중 DB 트랜잭션은 열려 있지 않다.
- **R5.** `LiveSalesEvaluation.reconcileCosts`는 동결 context·goal·binding과 기존 승인 digest를 사용해 회계 코드·금액만 돌려준다. `ModelLedger.lookupForAccounting` 603–610행은 매출 projection을 조회 대상에서 제외한다. 파일의 호스트·경로·모드·세대·checksum과 기존 case fingerprint, DB의 승인·proof·call·인자·사용 증빙이 일치해야 해당 지출을 한 번 정산한다. 만료·권한 회수·승인 파일 삭제를 모두 적용한 재기동 테스트에서 최초 loopback POST 1건·업무 읽기 1건이 그대로 유지됐다. 같은 영수증을 두 번 대사해도 29 micro-USD가 한 번만 반영됐고, 다른 동결 binding은 거절됐다. 이는 합성 시험 금액이다. 불일치는 기존 hold, 늦은 비용만 확인된 업무 결과는 `RESULT_UNCONFIRMED`로 유지한다.
- **최종 실행.** `adapter/gradle-rework2.log`에서 BUILD SUCCESSFUL 및 52초를 확인했다. `adapter/xml-rework2/`와 대응하는 JUnit 6개 suite는 paired MySQL 7건, 승인 파일 원장 6건, 실어댑터 MySQL 13건, Responses 계약 6건, 기존 모델 계약 6건, 기존 모델 MySQL 16건으로 **54/54 PASS**, 실패·오류·스킵 0건이었다. R1·R5의 새 시나리오가 실제 testcase에 있음을 확인했다. 이번 필터에서 제외한 M1 매출·접수 각 13건의 결과는 1차 통합 실행에서 재사용했다.
- **평가 자료.** 최종 정상 loopback은 20개 고유 case에서 양쪽 20/20, HTTP와 도구 결과 각각 16회, 추가 구매 집계 0건이다. 첫 응답 미확정 시 1 POST·도구 0건·후속 19개 미실행·hold 230884 micro-USD였다. 준비 거부와 정리 거부에서는 각각 20개 고유 행을 보존했고 HTTP가 0회와 1회였다. 실모델의 함수 인자 품질과 서비스 시간은 이후 원격 평가 결과에서 판단한다.
- **동결·범위.** A 19개 파일 manifest의 SHA-256은 `f364c00c11e69fcd1571d1e3f06787173c39f5af1395d841755c110c91de8949`다. A 19개·B 7개 항목과 V12~V14 해시, 고정 fixture를 작업 트리에 대조했다. PM은 전용 fixture label의 컨테이너 재조회에서 종료 코드 0·결과 0개를 확인했다. PM 실행기는 동의 기록·불변 승인·소스 해시와 독립 PASS를 검사한다. 사용자의 실제 승인은 기존 OpenAI Responses, 합성 typed 목표와 공개 schema, 누적 USD 0.50·최대 24회이며 예정 모델 호출은 16회다. 검수자는 승인 발급·유료 요청을 실행하지 않았다.

남은 필수 로컬 지적은 0건이고 2회의 재작업을 사용했다. 실제 Responses 프로토콜 관측, 공급자 보고 토큰·비용 및 품질은 별도 검증 대상이다. 운영 VERIFIED 목록은 비어 있고 커밋·push·배포는 수행하지 않았다.

## 실제 승인 평가 독립 검수

**실제 연동은 FAIL이다.** 고정 매출 경로는 20/20을 통과했다. 모델 호출이 예정된 정상 8건·경계 4건·빈 결과 4건은 각각 한 번 전송됐고, 16건 모두 `MODEL_RESPONSE_FIELDS`로 끝났다. 모델 경로 통과 수에 포함된 4건은 사전 차단을 기대한 케이스로, 실제로 외부 전송과 도구 읽기가 모두 0회였다.

| 독립 대조 항목 | 확인 결과 |
| --- | --- |
| 범위·무결성 | 실제 run의 스냅샷과 결과에 20개 고유 case가 모두 있었다. case별 출처와 기간이 동결 CSV와 일치했다. 유료 실행 전 manifest의 291개 항목, gate에 결속된 manifest SHA-256, fixture SHA-256, V12~V14를 다시 대조했다. |
| 제안과 업무 실행 | `ResponsesHttp.onlyCall` 210–211행에서 응답 최상위 필드명을 검사한다. 이 검사가 실패하면 `parse` 159–162행의 함수 인자 검증까지 도달하지 않는다. 16건의 업무 읽기 시도·결과는 모두 0건이고 추가 구매 집계도 0건이다. 응답 원문이나 거절한 필드명을 보관하지 않아 어떤 키가 실제 응답에 있었는지는 확정할 수 없다. 모델의 인자·업무 정확도는 **NOT_TESTED**다. |
| 전송·회계 | 공급자 표시 모델은 `gpt-6-luna`, tier는 `default`다. 16개의 서로 다른 응답 증빙이 모두 정산됐다. 합계는 입력 2,928·출력 600토큰이며 캐시 읽기·쓰기·reasoning 세부 토큰은 각각 0이었다. 승인 가격 버전 `openai-standard-2026-12-13`으로 요청별 올림을 적용한 비용은 **600 micro-USD(USD 0.000600)**다. 공급자 청구서의 최종 금액은 미확인이다. 원장 16건, witness 세대 48과 checksum이 일치했고 미정산·hold·debt는 모두 0이었다. 누적 USD 0.50·최대 24회 승인 안에서 종료됐다. |
| 시간·비교 | 모델 결과 20개 중 오류 16개, 성공한 원격 업무 경로는 0개다. paired 차이를 계산한 4개는 모두 HTTP 0회의 사전 차단 케이스였다. 성공 경로의 p50·p95와 baseline 대비 개선 폭은 측정되지 않았다. |
| JUnit | 실제 prepare와 run 로그 모두 BUILD SUCCESSFUL이고, run 종료 코드는 0이다. run 원시 XML은 `runsApprovedPairsAndPreservesEveryOutcome` 1건 성공, 오류·실패·스킵 0건이다. 이 메서드는 case 수·baseline·fixture·요청 상한·차단 시 무호출 등을 검사한다. 별도로 기록된 `execution-status.txt`는 `FIXTURE_STATUS: PASS`, `MODEL_QUALITY: FAIL`이다. 여기서 실패가 확인된 단계는 실제 응답 프로토콜 연동이다. |

증거는 `tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/`의 `paid-prepare.log`, `paid-run.log`, 승인 원장과 witness, `bridge/live-54aab28d-b27d-459e-9cf6-524d9a61d3d7-7366719132861800992/` 아래 `paired-cases.jsonl`, `snapshot-manifest.jsonl`, `summary.json`, `execution-status.txt`다. 로컬 안전성 PASS는 유지한다. 두 차례 재작업 뒤 필수 실연동이 실패해 추가 유료 호출과 운영 승격은 **BLOCKED**다. 독립 대조 중 추가 호출·구현 변경·커밋·배포는 없었다.
