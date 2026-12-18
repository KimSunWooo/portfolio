# M2 생성 metadata 호환과 보수적 예산 인계

2026-12-13 · `feat/autonomous-ax-m1` / 사용자 커밋 `1b163d8` 위 기존 미커밋 작업을 보존한 후속 작업이다. **metadata 로컬 계약은 PASS, 금융 복구 최종 독립 검수는 필수 지적 1건으로 BLOCKED, 실제 재평가는 NOT_TESTED**다. 이전 [실제 스모크 실패](M2_CONTINUATION_IMPLEMENTATION.md)의 UNKNOWN과 실제 전송17회는 변경하지 않는다.

## 계약 수정

`ResponsesHttp`는 관측 지문과 일치하는 `frequency_penalty`, `presence_penalty`를 최상위 비실행 metadata로 분리했다. 누락·null 또는 −2 이상 2 이하인 유한한 JSON 숫자만 수용한다. 값은 도구 선택·인자·업무·가격·로그에 사용하지 않고, 요청에 새 parameter를 추가하지 않는다. 값이0이었다고 가정하지 않으며 이전16건의 응답 필드도 같았다고 단정하지 않는다.

`SalesModelProtocol`의 기존 strict mapper에서 opt-in exact decimal reader를 만들고 Responses 수신에서만 사용한다. `2.0000000000000001`을 Double의2.0으로 반올림해 허용하지 않는다. 다른 기본 codec은 유지하며 함수/인자·usage·billing·hosted tool과 미분류 non-null 필드의 거부도 유지한다. 구현2개와 관련 테스트2개만 이 계약 범위에서 변경했다.

[공식 Chat Completions 명세](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create)는 두 생성 조정 인자의 숫자 범위를 정의한다. 확인한 Responses 명세에서 지원을 찾지 못했으므로 관측된 수신 호환 계약으로만 적용한다.

| 검증 | 실제 결과 |
| --- | --- |
| parser/MySQL | 13+14=27/27, 실패·오류·skip0, Gradle0 |
| 독립 검수 | 실제 parser 재컴파일47개 단언 PASS, 필수 지적0 |
| 원본 보존 | 과거2세대 증거·사용자 config SHA 불변, 새 API0 |
| 실제 공급자 응답 | 아직 NOT_TESTED |

명령·원시XML·소스SHA는 `tmp/work-comparisons/2026-12-13-ax-metadata-recovery/metadata/verification.json` 및 `source-sha256.txt`, 독립 판정은 [검수 원본](M2_METADATA_RECOVERY_REVIEW.md)을 따른다. 전체 금융 검수와 구분한다.

## UNKNOWN과 잔여 권한

기존600microUSD는16건의 usage×단가 정산 추정이다. 첫 후속1건은 actual/usageBinding이NULL이고 예약230884microUSD가 남아 있다. 이를 측정액·청구액 또는0으로 바꾸지 않는다. 예산에만 최대 예약을 차감한 뒤 새 실험에 배정할 수 있는 상한은 다음과 같다.

| 구분 | 호출 | 입력 토큰 | 출력 토큰 | microUSD |
| --- | ---: | ---: | ---: | ---: |
| 기존 정산 추정 | 16 | 2928 | 600 | 600 |
| 기존 UNKNOWN 전체 예약 | 1 | 922000 | 512 | 230884 |
| 고정 예산 노출 | 17 | 924928 | 1112 | 231484 |
| 새 제한 실험 최대치 | 7 | 6454000 | 3584 | 268516 |

새 예산500000microUSD를 만드는 것이 아니다. 기존2세대·닫힌 gate·실제 결과·시작 표식을 보존하고 고정한 위치에서 단일 recovery claim/start를 소비하는 [설계](M2_METADATA_RECOVERY_PLAN.md)다. 임의 호출자가 자격증명에 접근하는 운영 환경에는 적용하지 않는다. 신뢰된 PM과 검수된 실행기만 합성 평가를 조립하며, 기존 코어의 UNKNOWN 차단은 약화하지 않는다.

이전 실행 만료는 그대로 둔다. 사용자의 새 `진행` 요청으로 인계하는 별도 실험의 실행 창은 검수 후 새 명세에 고정하되 누적 금액·회차를 늘리지 않는다. 가격 자료의100/500/10/125는 nanoUSD/token 단위이며 microUSD/1M과 혼동하지 않는다.

새 smoke는 `holdout-01`의 회귀이며 과거 도구0·사업 효과0을 확인한 새 실행 신원으로 수행한다. 통과할 때만 이전 미실행02–07 중 최대6개를 추가한다.08은 호출 한도에서 제외한다. 새7건 모두 독립 질문 세트였다고 표현하지 않는다. 첫 오류·새UNKNOWN·불일치에서 중단하고, 구현 또는 검수 조건을 충족하지 못하면 유료 실행은 BLOCKED다.

## 상태와 증거

금융 초도 후보는 13개 suite 104/104·실패/오류/skip0·Gradle0을 통과했으나 독립 검수 필수5건으로 FAIL이었다. 실제 evaluator의 행 덮어쓰기 경계, 마지막 잠금 뒤 현재 승인 파일 확인, 키 전달 전 단일 시작권, 준비 전 gate 철회, 가격 십진 정밀도를 1차 재작업에서 보완했다. 1차 전체 회귀는113/113을 통과했지만 Flyway 입력 결속과 검사·교체 사이 원시 증거 보존2건이 남았다. 초도 및 각 재작업 판정·후보 매니페스트·원시XML은 별도로 보존한다.

마지막 2차 재작업은 실제 main Flyway14개와 current-schema를 포함해 소스121개를 결속하고, Java/Python 양쪽에서 main migration의 추가·교체를 거절하도록 했다. 완료 checkpoint는 CREATE_NEW, 기존 JSONL은 동일 descriptor의 prefix를 확인한 뒤 확장하고 다음 송신 전에 다시 대조한다. 같은 비교 직후 삭제·교체의 실제 M1 조립 경로 시험도 추가했다. 임의의 동일 UID 파일 조작 전체를 막는 OS 보장으로 확대하지 않는다.

**독립 최종 판정은 BLOCKED다.** Flyway Java API의 `classpath:db/migration`은 Gradle test의 Java·리소스 클래스패스도 검색한다. 현재 추가 입력 검사는 main 경로만 열거하여 test 경로의 새 migration이나 동명 current-schema 리소스가 추가되는 경우를 검증하지 못한다. 실제로 새 파일이 발견됐다는 의미는 아니다. 승인된 실행 입력 외의 추가를 키 인계 전에 거절한다는 계약이 미충족이다. 두 번의 재작업을 소진했으므로 자동3차수정·실제prepare·키읽기·유료실행을 중단했다.

| 구분 | 결과·근거 |
| --- | --- |
| metadata | parser/MySQL27건·독립 parser47개 단언 PASS. 두 범위는 중복 가능성이 있어 합산하지 않는다. |
| 초도 금융 회귀 | 104/104 PASS, 독립 검수 FAIL5건. `recovery/junit/`, `review-financial-initial.md` |
| 1차 금융 회귀 | 13suite113/113·실패/오류/skip0·Gradle0. `rework1/full-result.json`, `full-junit/`. 독립 FAIL2건. |
| 최종 금융 회귀 | 13suite116/116·실패/오류/skip0·Gradle0·2m6s. `rework2/full-result.json`, `full-junit/`, `rework2-gradle-captured-stdout.log`. 독립 최종필수1건 잔존으로BLOCKED. |
| 래퍼 | 1차11건, 최종16건 모의검사 PASS. 최종16에는 main migration 추가/교체5건 포함. 실제 provider 시험과 구분한다. |
| 실행 권한 | 무키 JVM에서 단일 start를 소비하고 검증된 승자만 키를 읽는 절차와 일회 handoff를 구현했다. mock/로컬 범위의 검증이며 전체 실행 입력 게이트 PASS를 대체하지 않는다. |
| 실제 재평가 | NOT_TESTED. 이번 작업 새POST0·키읽기0·실제prepare/start0. 새 실행용spec/gate/consent/bundle/원장은 미발급. |
| 비용 | 이전16건 추정600microUSD와 UNKNOWN230884microUSD 예약을 보존. 실제17POST·예산노출231484microUSD, 사용자한도500000microUSD. 새 사용량/청구액NULL. |
| 운영 | Chat/RAG/UI·운영DB·배포변경 없음. 기본 VERIFIED 비활성, h11 품질FAIL·운영 보류 유지. |

## 변경 범위와 다음 단계

현재 기준은 사용자 커밋 `1b163d8` 위 미커밋 작업이다. 파서4파일, 기존 `LiveModelRun`·`LiveSalesEvaluation`의 허가 결합점, test 전용 복구 실행기/평가기·원시 증거 hook와 시험, tmp의 한정된 실행 래퍼, 문서가 대상이다. 원래 UNKNOWN 처리·기존 정상 서비스의 모델 연결·M1 비즈니스 로직·V12–V14의 바이트는 바꾸지 않았다. 현재 소스121 매니페스트는 `rework2/candidate-source.sha256`, SHA는 `f2772c198aa909240871aab1fef4eb5db86ce55fa6a5250a815dff0dec3193f3`다.

후속은 별도 범위에서 **실제 test 클래스패스 전체의 실행 입력 또는 검증된 불변 실행 산출물**을 결속하는 최소 방안을 확정하고 검증하는 일이다. 기존 미정산을0으로 바꾸거나 표식·원장·실패 이력을 삭제하지 않는다. 이를 검수하기 전 새 유료 평가를 실행하지 않으며 이전0.50달러를 신규 예산으로 재발급하지 않는다. 실행 권한을 얻더라도 회귀1+미노출typed6의 좁은 평가만 가능하고, 자유 질문·일반 업무 품질·운영 성능·M3를 통과한 것으로 해석하지 않는다.

이번 재개에서 commit/push/merge/배포는 수행하지 않았다. `.codex/config.toml` 등 사용자의 기존 변경을 보존한다. 독립 검수의 테스트 통과와 최종 필수 지적을 구분하고, 실제 청구서는 여전히 미확인이다.

[작업 상태](../orchestration/tasks/AUTONOMOUS_AX_M2_METADATA_RECOVERY.md) · [독립 검수](M2_METADATA_RECOVERY_REVIEW.md) · 증거: `tmp/work-comparisons/2026-12-13-ax-metadata-recovery/`.
