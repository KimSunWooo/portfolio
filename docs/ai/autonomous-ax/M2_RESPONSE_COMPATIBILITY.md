# M2 Responses 응답 호환성 후속 수정

후속 현재 상태는 [예산 연속 구현·실제 스모크](M2_CONTINUATION_IMPLEMENTATION.md)를 따른다. 아래는 해당 후보/설계 시점의 기록이다.

2026-12-13, `feat/autonomous-ax-m1`의 사용자 커밋 `1b163d8` 위 작업이다. 이전 [실평가](M2_LIVE_IMPLEMENTATION.md)의 16/16 `MODEL_RESPONSE_FIELDS`는 보존한다. 이번에는 파서 경계와 구조 진단을 수정하며, 실제 API 재평가와 업무 품질 통과는 별도 판정한다.

## 확인한 원인과 수정 범위

기존 코드는 최상위 JSON 필드를 닫힌 집합으로 검사했다. [공식 호환 정책](https://developers.openai.com/api/reference/overview)은 JSON 응답에 새 속성을 추가할 수 있다고 명시한다. 따라서 무관한 추가 필드도 함수 실행 전에 차단될 수 있었다. 실제 16건에서 어떤 필드가 추가됐는지는 원문·필드 진단 미보관으로 미확정이며, 특정 필드를 실제 원인으로 단정하지 않는다.

수정 대상은 평가 전용 `ResponsesHttp`와 그 회귀 테스트다. [Responses 명세](https://developers.openai.com/api/reference/resources/responses/methods/create)의 실행 출력·사용량·부수 metadata를 구분한다. 함수명·인자·권한·기한 검증을 약화하지 않고, 분류되지 않은 요금이나 도구 실행은 허용하지 않는다. V12–V14, 승인·원장, M1 업무, UI, 기존 Chat/RAG는 변경하지 않는다.

## 검증 현황

**로컬 회귀 PASS, 독립 검수 LOCAL_SCOPE PASS, 실제 provider 재평가 NOT_TESTED**다. 코드 변경은 다음 3개 파일이다.

- [ResponsesHttp.java](../../../backend/src/main/java/com/project/backend_api/ax/model/ResponsesHttp.java): 응답 metadata·실행·청구 경계, 구조 로그.
- [AxLiveResponsesContractTest.java](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveResponsesContractTest.java): 정상 echo·추가 필드·청구/인자 거부·진단 개인정보 반례.
- [AxLiveModelMySqlTest.java](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveModelMySqlTest.java): 실제 로컬 HTTP/MySQL의 정산 보류 및 후속 전송 중단.

허용 정책은 제한적이다. 기존에 분류한 부수 metadata는 업무 투영에 사용하지 않는다. 미확인 최상위 속성은 `null`일 때만 허용하고, 값이 있으면 업무 실행과 비용 확정을 보류한다. `context_management`·`background_options`의 사용 및 background 실행도 요청하지 않았으므로 차단한다. billing payer는 표준 `developer`, tools는 허용된 함수 선언만 수용하며, 미확인 청구·hosted 도구·토큰 세부 항목은 계속 차단한다. 함수 item과 함수 인자 내부에는 `null` 추가 필드도 허용하지 않는다.

구조 로그에는 미확인 키의 SHA-256 앞16자리와 JSON 자료형만 최대8개 기록한다. 응답 값·키 원문·인자·vendor ID·reasoning을 기록하지 않는다. 실제 HTTP 경로가 같은 파서를 호출하므로 이후 오류에서도 이 로그를 수집할 수 있다. 해시 진단은 키 원문을 복원하는 자료가 아니며, 알려진 공식 속성과 비교하는 제한된 수단이다.

| 스위트 | 실행 / 실패 / 오류 / 스킵 |
| --- | --- |
| AxLiveResponsesContractTest | 11 / 0 / 0 / 0 |
| AxLiveApprovalJournalTest | 6 / 0 / 0 / 0 |
| AxLiveModelMySqlTest | 14 / 0 / 0 / 0 |
| AxPairedSalesMySqlTest | 7 / 0 / 0 / 0 |
| AxModelContractTest | 6 / 0 / 0 / 0 |
| AxModelMySqlTest | 16 / 0 / 0 / 0 |
| 합계 | **60 / 0 / 0 / 0** |

최종 명령은 backend에서 다음과 같으며 종료 코드0이다. `test`가 실제 실행됐고, 변경 없는 main 컴파일의 UP-TO-DATE를 테스트 통과로 대신하지 않았다.

```bash
./gradlew test --offline --no-daemon --console=plain \
  --tests '*AxLiveResponsesContractTest' \
  --tests '*AxLiveApprovalJournalTest' \
  --tests '*AxLiveModelMySqlTest' \
  --tests '*AxPairedSalesMySqlTest' \
  --tests '*AxModelContractTest' \
  --tests '*AxModelMySqlTest'
```

처음 sandbox 실행은 Gradle cache 쓰기 권한으로 테스트 전 차단됐다. 승인된 로컬 실행의 초기 결과는60건 중59 PASS·실패1이었다. 신규 테스트가 승인 case ID `third` 대신 `three`를 사용해 마지막 상태 비교에 실패했으며, ID를 고친 최종 전체60건은 통과했다. 이 개발 중 실패와 독립 검수의 재작업 횟수를 구분한다. 기존 실패 증거를 삭제하거나 이전/최종 실행 수를 합산하지 않았다.

증거 디렉터리: `tmp/work-comparisons/2026-12-13-ax-response-compatibility/`.

- [Developer 명령/종료 코드](../../../tmp/work-comparisons/2026-12-13-ax-response-compatibility/developer-verification.json) · [최종 로그](../../../tmp/work-comparisons/2026-12-13-ax-response-compatibility/gradle-final.log) · `junit/` 원시6개XML.
- [PM 직접 대조](../../../tmp/work-comparisons/2026-12-13-ax-response-compatibility/pm-verification.json):60건 집계·3파일 해시·기존 승인 증거6파일·V12–V14/fixture의 HEAD 동일성·`git diff --check` 종료0.
- 후보 manifest `source.sha256` SHA-256: `d2915a1dcbba289a7d4299fa455931ac4095db3eb3e7dfc30227582da683fccf`.
- Docker 잔존 조회는 sandbox 권한 거절 후 승인된 읽기 조회로 실행했고 종료0·Testcontainers 출력0이었다. 운영 컨테이너는 변경하지 않았다.

[별도 세션 독립 검수](M2_RESPONSE_COMPATIBILITY_REVIEW.md)는 3개 소스 diff·해시·원시 JUnit60건·기존 증거/동결 파일을 직접 대조해 LOCAL_SCOPE PASS로 판정했다. Reviewer의 Gradle 재실행은 없으며 새로 실행한 테스트로 계산하지 않는다. 필수 수정 지적0, 재작업0/2다. 낮은 우선순위 제안1건은 미지 필드가8개를 넘으면 뒤쪽 실제 거부 원인 필드가 로그에서 빠질 수 있다는 관측성 한계이며, 실행 차단·비용 보류에는 영향이 없다.

이 테스트는 합성 응답과 로컬 HTTP/MySQL 회귀다. 실제 provider의 추가 필드·성공 업무 응답시간·새 독립 모델 품질 또는 비용 절감은 측정하지 않았다. `null`이 아닌 새 metadata에 대한 일반적인 전방 호환성을 보장하지 않는다.

## 실제 재평가의 선행 조건

기존 승인 한도 USD0.50은 전체 누적이며, 실제 16회·600 microUSD 정산·hold/debt0을 유지한다. 남은 수치상 호출 한도는 최대8회이고, 금액 여유만으로 호출 한도를 늘리지 않는다. 이전 20문항은 노출된 회귀 세트이므로 새 독립 품질 세트로 표현하지 않는다.

기존 승인 파일의 유효기간은 이미 종료됐고 one-time 실행 완료 플래그와 digest/journal/witness가 결속돼 있다. 닫힌 gate를 다시 열거나 새 ID·빈 원장으로 같은 예산을 초기화하지 않는다. 재평가는 다음 조건을 충족하는 절차를 별도로 구현·검수한 후 진행해야 한다.

1. 기존 16개 지출 증빙·600 microUSD·UNKNOWN/hold/debt와 원장의 연속성을 검증한다.
2. 누적 USD0.50·총24회 이하에서 제한된 후속 호출을 승인 범위에 결속한다. 과거 호출을 재전송하거나 플래그를 수동 초기화하지 않는다.
3. 새 후보·가격·입력 세트·인수 기준을 실행 전에 동결한다. 호환 회귀와 신규 독립 품질 평가를 구분한다.
4. 로컬 안전성 및 독립 검수 PASS 후 소수 호출부터 확인한다. 추가 필드가 다시 발견되면 값 없는 구조 증거를 남기고 차단한다.

이번 작업에서는 추가 유료 POST·운영 변경·배포·commit/push를 수행하지 않는다. 이 기술적 실행 파일의 만료와 사용자 USD0.50 승인을 구분하며, 기존 승인 금액을 새로 요구하거나 새 예산으로 처리하지 않는다. h11 품질 FAIL·운영 보류와 M3 미착수도 유지한다.

작업 복구는 [상태 기록](../orchestration/tasks/AUTONOMOUS_AX_M2_RESPONSE_COMPATIBILITY.md)을 따른다.
