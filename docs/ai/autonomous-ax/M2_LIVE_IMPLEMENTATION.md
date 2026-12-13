# M2 실어댑터·합성 MySQL 평가 결과

후속 기록: 사용자 커밋 `1b163d8` 이후의 [응답 호환성 수정](M2_RESPONSE_COMPATIBILITY.md)을 별도 관리한다. 아래 실제 평가 결과와 당시 판정은 변경하지 않는다.

2026-12-13, 사용자 커밋 `a9b9dc7`의 `feat/autonomous-ax-m1`에서 진행했다. **로컬 안전성·유료 진입 검수는 PASS였으나 실제 Responses 연동은 FAIL이며 최종 상태는 BLOCKED다.** 추가 호출·구현 변경·운영 적용은 중단했다.

계약은 [실행 계획](M2_LIVE_PLAN.md), 독립 판정과 최초 FAIL→1차 FAIL→2차 로컬 PASS→실연동 FAIL 이력은 [검수 원본](M2_LIVE_REVIEW.md), 재개 지점은 [작업 상태](../orchestration/tasks/AUTONOMOUS_AX_M2_LIVE.md)에 관리한다. 이전 [M2 로컬 구현](M2_IMPLEMENTATION.md)의 mock 검증과 이번 실제 모델 실행을 구분한다.

## 승인과 구현

사용자는 비용 설명 뒤 `0.5달러 한도로 진행`을 명시했다. 기존 OpenAI Responses API에 합성 typed 목표와 공개 함수 명세만 전송하는 이번 평가의 누적 한도는 USD0.50, 요청 상한은24회였다. 모델에 매출값·원천 행·내부 ID·소스코드·자유 서술을 보내지 않았고, 도구 결과를 보내는 두 번째 POST도 없다. 서버가 정형 보고서를 작성하는 한 번의 제안 방식이다.

| 경로 | 구현 |
| --- | --- |
| `ax/model/LiveSalesEvaluation`, `FrozenSalesRead` | 평가 전용 typed 공개 계약. 정상 서비스·worker에는 자동 연결하지 않는다 |
| `ResponsesHttp`, `SalesModelProtocol` | 고정 HTTPS·리다이렉트/자동재시도0, 제한된 수신·UTF-8/JSON/단일 함수·인자·실제 vendor ID 검증. metadata와 회계를 분리 |
| `LiveApproval`, `ApprovalJournal`, `LiveModelRun` | 승인 digest·상한·파일 lock/witness·원자 기록/fsync·V14 원장·송신 직전 권한/기한 재검사·비용 전용 대사 |
| `ax/AxFrozenSalesBridge` | 실제 M1 checkpoint·owner/epoch/목표/작업·artifact/hash/기간/출처를 검증하고 수량·원 금액 문자열만 로컬 반환 |
| `AxPairedSales*` 테스트·fixture | 같은 합성 MySQL 스냅샷에서 고정/모델 경로 비교·독립 literal oracle·준비/정리 실패를 포함한20개 분모 보존 |

V12–V14를 수정하거나 새 migration·인프라·UI·운영 endpoint를 추가하지 않았다. 공개 비용 전용 `reconcileCosts`는 과거에 확인한 증빙만 대사하며 신규 HTTP·업무 읽기·projection 공개를 하지 않는다. 정상 `run`과 권한을 분리했다.

## 검증 순서와 판정

| 구분 | 결과와 범위 |
| --- | --- |
| 최초 로컬 | 71건 중69 PASS·유료 opt-in2 제외. 독립 검수R1–R6 FAIL이어서 유료 실행하지 않음 |
| 1차 재작업 | 78/78 PASS, 실패·오류·스킵0. R1/R5 잔여로 독립 재검수FAIL |
| 2차 최종 로컬 | 54/54 PASS, 실패·오류·스킵0. 소스 동일 M1/접수26건은 앞선78건의 원시 결과 재사용 |
| 독립 로컬 진입 검수 | PASS, 열린 필수 지적0. A19/B7·fixture·V12–V14 해시·정리 근거 대조 |
| 실제 평가 실행 | 전용 준비/실행 JUnit 각각 종료0. 실행은16개 실제 요청이며 fixture/안전 조건 통과만 의미 |
| 실제 end-to-end 연동 | **FAIL**. 유효16개 전부 `MODEL_RESPONSE_FIELDS`, 도구 읽기/결과0 |
| 고정 기준선 |20/20 기대 상태·수치 일치, 추가 구매 재집계0 |
| 사전 차단 |4/4 기대대로 차단, 외부 요청/업무 읽기0 |
| 모델의 실제 인자·업무 정확도 | **NOT_TESTED**. 응답 외곽 검사에서 막혀 인자 검증·도구 실행에 도달하지 않음 |
| 운영 채택·VERIFIED | 보류. 운영 VERIFIED 프로필 등록0, 배포0 |

20개는 정상8·기간/출처 경계4·빈 결과4·전송 전 차단4다. 모델 통과4는 차단 사례일 뿐이다. `4/20`을 모델 정확도20%로 계산하지 않는다. 함수를 강제한 설정이므로 자율적인 도구 선택 정확도 역시 측정 대상이 아니다. CLI 종료0이나 완료된 원장 정산으로 업무 품질PASS를 채우지 않았다.

실행 전 fixture는 [SHA256SUMS](../../../backend/src/test/resources/ax/m2-live/SHA256SUMS)로 동결했다. 파일 자체 SHA-256은 `ca8f40ffaef2c9a1393f6ced4d033f8ff0e0a05a4342e89c59db8db49a44f094`다. 실행 코드·설정·fixture·PM 실행기291개 파일을 고정한 뒤 원격 실행했고 실행 후에도 모두 일치했다. 평가 결과를 본 뒤 프롬프트·기대값·코드를 조정하지 않았다.

## 실제 모델 사용량과 비용

요청은 `gpt-6-luna`, reasoning `low`, Standard/default, 최대 출력512, 함수 하나·병렬 호출false·store false였다. 수신 메타데이터도 `gpt-6-luna/default`였으며 계정 접근 GET과 유료 POST를 구분했다. 사용량 단가는 [공식 모델 요금](https://developers.openai.com/api/docs/models/gpt-6-luna)에 고정하고 [Responses 계약](https://developers.openai.com/api/reference/resources/responses/methods/create)의 usage 세부 항목을 확인했다.

| 항목 | 실제 관측 |
| --- | --- |
| 요청 / 원장 증빙 |16 / 서로 다른16개 |
| 입력 / 출력 토큰 |2,928 /600 |
| cached / cache write / reasoning 토큰 |각0 |
| 미결 usage / hold / debt |각0 |
| 토큰×단가 계산 원값 |USD0.0005928 |
| 요청별 micro-USD 올림 원장 합계 |USD0.000600 |
| 승인 누적 상한 |USD0.50 |
| provider 청구서 확정 금액 |미확인(NULL) |

추정 비용은 실측 usage와 가격표로 계산한 값이며 청구서 금액과 다르다. reasoning·cache 상세 토큰을 총량에 중복 가산하지 않았다. Codex 구독 사용량·AWS 운영비·전체 API 계정의 다른 작업 비용은 이 계산에 포함하지 않는다.

승인 ID·run ID·단일 journal/witness는 보존했다. witness 세대48·checksum과16개 정산 합계를 독립 검수자가 대조했다. Testcontainers 재생성이나 실행 디렉터리 변경으로 한도를 초기화하지 않았다. 종료 후 Testcontainers 조회는 종료0·잔존0이었다.

## 실제 실패 원인과 한계

실제16개 응답은 `ResponsesHttp.onlyCall`의 `known(root, ROOT_FIELDS, "MODEL_RESPONSE_FIELDS")`에서 차단됐다. 로컬에 열거한 최상위 필드 집합으로 실제 vendor 응답의 일부 필드를 허용하지 못한 **응답 호환성 문제**다. 모델이 틀린 인자를 생성했다고 결론 내릴 근거는 없다.

어떤 필드가 미지원이었는지는 미확정이다. 개인정보 최소 보존 정책으로 요청/응답 원문·reasoning을 저장하지 않았고, 현재 진단에는 미지원 필드명 집합도 남지 않는다. 특정 키를 원인으로 추측하거나 추가 과금 호출로 원문을 재수집하지 않았다.

로컬 mock 및 공식 예시 일부를 통과한 사실이 실제 provider 호환성을 보장하지 못했다. 다음 후보는 값 없는 필드명·자료형 진단과 vendor의 비실행 metadata 허용 정책을 보완하되, 함수·인자·권한·기한·알 수 없는 청구의 검증은 유지해야 한다. 이미 실행한 집합은 회귀 자료이며 새로운 독립 모델 품질 표본으로 재사용하지 않는다.

실패·차단 경로의 응답시간은 원시 summary에 있다. 모델 성공 workflow가0건이고 paired 성공 표본4개도 사전 차단뿐이므로, 이 시간을 고정 workflow의 성공 시간과 나눠 성능 개선률을 계산하지 않는다. 업무시간·비용 절감 또는 재귀 도입의 효과는 미측정이다.

## 증거와 재개

- [실제20개 결과와 사용량 summary](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/bridge/live-54aab28d-b27d-459e-9cf6-524d9a61d3d7-7366719132861800992/summary.json)
- [PM 실제 평가 대조 JSON](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/real-evaluation-verification.json)
- [최종 로컬 JUnit 집계](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/adapter/test-results-rework2.tsv)
- [실제 평가 Gradle 로그](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/paid-run.log) · [정리 결과](../../../tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/paid-cleanup.txt)

실제 실행에 사용한 PASS gate와 consent 원본은 `*-before-paid.json`으로 보존했고 현재 `evaluation-gate.json`은 BLOCKED로 닫았다. provider 승인 파일·journal·witness와 고정 실행 ID를 삭제·초기화·재발급하지 않는다. 키는 PM 공급 프로세스가 선택한 `OPENAI_API_KEY`를 실행 환경에만 주입했으며 소스·문서·명령 인자에 기록하지 않았다.

재작업2회 제한 이후의 실제 필수FAIL이므로 이번 작업에서는 추가 구현·추가 유료 호출을 하지 않는다. 다음은 구조 진단·metadata 호환 후보를 별도 범위로 확정하고 로컬 회귀와 독립 검수 후 새 평가를 검토하는 것이다. M3·운영 승격은 진행하지 않는다. 기존 h11 품질FAIL·운영 보류도 유지한다.

변경은 `a9b9dc7` 위 미커밋 상태다. 사용자 커밋을 보존했고 이 작업에서 commit/push/merge·운영 DB/AWS 변경·배포는 수행하지 않았다.
