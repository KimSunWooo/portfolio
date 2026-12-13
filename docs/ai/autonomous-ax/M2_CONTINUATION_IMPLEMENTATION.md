# M2 예산 연속 실행 및 실제 재평가

2026-12-13 · 기준 `feat/autonomous-ax-m1` / 사용자 커밋 `1b163d8` + [호환성 후보](M2_RESPONSE_COMPATIBILITY.md)의 미커밋 수정. **누적 예산 연속 구현·로컬87건·독립 안전성 검수는 PASS지만, 실제 스모크는 FAIL이며 최종 실행 상태는 BLOCKED다.** 첫 실제 요청 후 나머지7건을 중단했다. 운영 변경·배포·commit/push는 없다. 사용자 `.codex/config.toml` 변경도 보존했다.

## 이번 작업의 승인 및 경계

사용자의 기존 `0.5달러 한도로 진행`과 후속 `계속진행` 요청 범위에서 실행한다. 원승인 USD0.50·총24회는 누적 한도다. 과거16회·확정 usage 기반 추정600microUSD를 차감한 최대8회·499400microUSD만 후속에 배정한다. 외부에는 합성 typed 목표와 공개 도구 schema만 보내며, 매출·DB행·소스·사용자 자유 서술·내부 ID를 보내지 않는다.

[연속 실행 설계](M2_CONTINUATION_PLAN.md)는 원본 manifest·journal·witness·identity·gate·consent 6파일을 그대로 두고, 부모 잠금 아래 단일 후속 claim을 확정하는 방식이다. 후속 예산·단일 시작 표식·전송 직전 검증을 추가하며, 부분 파일·중복 발급·UNKNOWN 상태에서 자동 재전송하지 않는다. 만료 시간을 수동 변경하거나 새 빈 원장으로 원승인 전체 금액을 다시 사용할 수 있게 하지 않는다.

| 변경 위치 | 역할 |
| --- | --- |
| `ax/model/LiveApproval`, `LiveSalesEvaluation` | 후속 전용 mode·부모/명세/증거 계약·정산 총계·비용 전용 조립 |
| `ApprovalJournal` | 같은 잠금 채널의 witness 검증·부모/자식 순서 잠금·독립 진행 표식 |
| `LiveContinuation`, `LiveContinuationEvidence` | 고정 부모 증빙·4차원 잔여 cap·단일 claim/start·실행 승인 철회·원본101개 SHA 검사 |
| `AxLiveContinuationTest`, `AxLiveContinuationMySqlTest` | 파일·프로세스·로컬 HTTP/MySQL 안전 반례 |
| `AxContinuation*` 신규 테스트5개·자료3개 | typed 목표8개·literal oracle·M1 checkpoint 재사용·첫 실패 중단·8행 보존 |
| 증거 폴더의 Python 실행기/키 공급 helper | 동결 명세/소스/가격/동의·실제 JUnit 확인, 키는 실행 시 process ENV로만 공급 |

V12–V14·M1 업무·UI·정상 Chat/RAG·운영 연결은 변경하지 않았다. fixture의 LIVE는 합성 데이터 구분값이며 운영 DB가 아니다.

기존 [실패 평가](M2_LIVE_IMPLEMENTATION.md)의16건은 삭제·재채점하지 않는다. 개발 중에는 신규6번 목표가 과거 blocked-04와 겹쳐 단위 검사가 거절했고, 외부호출0 상태에서 LIVE 2025-05-11~13(3주문·9수량·10580원)으로 교체했다. 최종 자료 manifest SHA는 `071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1`다. 후속 8개 typed 목표는 과거20개 목표 tuple과 겹치지 않도록 사전 선정한 작은 표본이다. 같은 합성 주문 원천을 사용하므로 서비스 전반의 자연어 품질·자율 도구 선택·업무 일반화를 검증한 것으로 표현하지 않는다.

## 평가 순서와 중단 조건

첫 목표는 DEMO 2025-05-09 단일 날짜이며 기대 수량1·금액700원이다. 한 번의 모델 제안 뒤 같은 M1 checkpoint를 읽고 고정 baseline과 literal oracle를 비교한다. 모델 호출 뒤 추가 모델 completion은 없다. 사용량 정산 확정·hold/debt0·정확한 결과·추가 집계0을 모두 확인한 경우에만 다음 한 건을 허용한다. 최대8건을 순차 실행하고, 첫 실패·미정산·fixture 오류에서 나머지는 NOT_TESTED로 기록한다.

## 검증과 실제 결과

| 단계 | 실제 실행 | 독립 판정 |
| --- | --- | --- |
| 초도 | 77/77, Gradle0 | HIGH3건(부모 잠금, 두 파일 과거 복원, 실행 중 철회)·MEDIUM1건(Gradle 실패의 PASS 저장)으로 FAIL |
| 1차 보완 | 84/84·Python 모의12건 PASS | 위 지적 수용 후 소스 목록만 검사하는 경계 잔여로 FAIL |
| 마지막2차 | **87/87·실패/오류/스킵0**, Gradle0 | **LOCAL_SAFETY PASS**, 필수 지적0 |

최종87건은 기존 관련60건과 후속27건이며 앞선 실행 수를 합산하지 않는다. [최종 독립 검수](M2_CONTINUATION_REVIEW.md)는 유료 진입 안전성 판정으로, 실모델 품질 PASS를 의미하지 않는다. 마지막2/2 이후 추가 코드 수정을 하지 않았다.

```bash
# backend에서 실제 실행, 종료 코드0
./gradlew test --offline --no-daemon --console=plain --rerun-tasks \
  --tests '*AxLiveResponsesContractTest' --tests '*AxLiveApprovalJournalTest' \
  --tests '*AxLiveModelMySqlTest' --tests '*AxPairedSalesMySqlTest' \
  --tests '*AxModelContractTest' --tests '*AxModelMySqlTest' \
  --tests '*AxLiveContinuationTest' --tests '*AxLiveContinuationMySqlTest' \
  --tests '*AxContinuationManifestTest' --tests '*AxContinuationMySqlTest'
```

별도 JVM이 부모 검증/자식 작업 동안 잠금을 얻지 못하는지, SETTLED/UNKNOWN의 원장+witness 과거쌍 복원, 실행 중 gate/consent 철회, 목록은 유지한 채 원본 바이너리만 변경한 경우를 확인했다. 발급·시작·최종 송신이 차단됐고, 철회·만료 뒤 비용 전용 대사는 유지됐다. [JDK21 FileLock 플랫폼 제약](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/channels/FileLock.html)을 반영해 같은 파일을 다른 fd로 열어 닫지 않는다. 초기 공유 API 미완성 컴파일 실패·테스트 Usage 인자 오기·홀드아웃 중복 검사 실패도 보존했다.

`prepare`는 종료0·타깃 JUnit PASS로 후속 실행권을 발급했다. 유료 POST0·자식 generation0·빈 entries·같은 승인 ID·잔여 cap을 PM이 대조한 후, 키를 환경변수로만 공급해 `run`을 한 번 실행했다.

| 항목 | 실제 관측 |
| --- | --- |
| 계획 / 실제 후속 POST | 8 / **1** |
| 첫 고정 기준선 | 수량1·매출700원, M1 checkpoint와 literal oracle 일치 |
| 첫 모델 결과 | `MODEL_RESPONSE_FIELDS`, UNKNOWN, projection 없음 |
| 도구 읽기 / 결과 / 추가 구매 집계 | 0 / 0 / 0 |
| 남은7개 | NOT_TESTED, 요청0·준비/모델 수행0 |
| 원시 결과 분모 | 8개 고유행 모두 보존 |
| Gradle / 타깃 JUnit | 종료1 / FAIL |
| 평가 / 모델 업무 품질 | BLOCKED / NOT_TESTED |
| 누적 실제 POST | 부모16 + 후속1 = **17** |

오류 경로의 시간은 raw row에 있으나 성공 workflow 비교·p50/p95·비용 절감률을 계산하지 않는다. 이전20문항이나 이번 미실행7개를 품질 통과 분모에 넣지 않는다.

## 응답 경계 진단

| 최상위 필드 지문(SHA-256 앞16자리) | JSON type | 오프라인 후보 이름 대조 |
| --- | --- | --- |
| `1d960da63cffa014` | NUMBER | `frequency_penalty`와 일치 |
| `c5e68f01ab8b81a9` | NUMBER | `presence_penalty`와 일치 |

추가 진단 호출0으로 후보 이름을 독립 계산해 대조했다. 값과 키 원문은 보관하지 않아 실제 값이나 과거16건도 같은 원인이었다는 주장은 하지 않는다. 두 이름은 [Chat Completions 명세](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create)에 생성 조정 인자로 정의되지만, 확인한 [Responses 생성 명세](https://developers.openai.com/api/reference/resources/responses/methods/create)에서는 찾지 못했다. 공식 Responses 응답 지원을 단정하지 않는다.

현재 정책은 미분류 non-null 필드를 거부하므로 여기서 인자/업무 검증에 도달하지 못했다. null 추가 호환만으로는 이 경계를 해소하지 못했다. 모델 도구 인자가 오답이었다고 판정하지 않는다.

## 누적 금액과 보류

| 항목 | microUSD | USD |
| --- | ---: | ---: |
| 과거16건 usage×단가 정산 추정 | 600 | 0.000600 |
| 신규1건 미정산 예약 | 230884 | 0.230884 |
| 합산 예산 노출 | **231484** | **0.231484** |
| 기존 누적 승인 상한 | 500000 | 0.500000 |

예약액은 실제 청구액이 아니다. 신규 usage/추정 비용·provider 청구서는 NULL이며 과거600도 청구서 확정액이 아니다. 자식 generation2의1 entry에 response proof가 있고 actual/usageBinding은 NULL이다. UNKNOWN을0으로 정산하거나 보류를 지우지 않았다. 과거 입력2928/출력600은 이전16회의 관측이며 새1회의 토큰은 보존 자료에서 확인할 수 없다. 숫자상 남은 회차/금액이 있더라도 UNKNOWN과 단일 시작 표식 때문에 추가 송신하지 않는다.

증거 위치는 `tmp/work-comparisons/2026-12-13-ax-budget-continuation/`다. `before.json`에 착수 시 기존6파일과 사용자 설정 해시를 남겼고, `price-check.json`에는 [공식 모델 가격](https://developers.openai.com/api/docs/models/gpt-6-luna)의 확인일·단가·추론 지원을 기록했다. 실제 청구서 금액은 미확인이다. API 비용을 Codex 구독 비용이나 AWS 운영비와 합산하지 않는다.

실행 소스101개 manifest SHA는 `3641ca0614ab1e30787d9d0350edcf59fb8ca22c042191a79902e4d53208e5a4`다. 주요 근거는 다음과 같다.

- [87건 명령/종료 코드](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework2/backend/verification.json), 같은 폴더 `junit/`, `source-snapshot-probe.json`.
- [실제 실행 판정](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/run-result.json), [8행](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/fixture/run-64a6d36d-de8b-41fc-a0d9-a112cc9fbb31-18008944445035376722/holdout-cases.jsonl), [실제 독립 대조](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/actual-evaluation-review.md).
- [PM 금액/횟수 집계](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/real-evaluation-verification.json), [필드 지문](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/metadata-diagnostic.json).

현재 실행 gate는 BLOCKED로 닫고 원래 PASS gate를 `evaluation-gate-before-paid.json`으로 보존했다. spec·bundle·부모6파일·자식 승인/원장/witness/progress/claim/start·결과를 보존한다. 닫힌 gate에서 helper는 키 로드 전에 차단된다. Docker 잔존 조회는 종료0·Testcontainers0이었다.

다음은 메타데이터 후보의 명세/자료형/비실행 분류를 별도 검토하고, UNKNOWN 비용의 신뢰 가능한 대사 또는 보수적 노출 처리 조건을 먼저 확정하는 일이다. 원장/시작 표식 삭제·새 USD0.50 발급·과거 요청 재전송으로 우회하지 않는다. 이 작업의 추가 코드 수정·유료 호출은 중단했다. 독립 진행 표식을 포함한 전체 파일의 동시 과거 복원, 모든 fsync 지점의 전원 장애, 운영 적용·장기 부하는 미검증이다.

작업 상태·다음 절차는 [상태 기록](../orchestration/tasks/AUTONOMOUS_AX_M2_CONTINUATION.md)을 따른다. M3·운영 변경은 진행하지 않으며 h11 품질 FAIL·운영 보류를 유지한다.
