# M2 Responses 응답 호환성 독립 검수

2026-12-13 | 기준 `feat/autonomous-ax-m1` / `1b163d8e774c92cbd39a1bc7fba66efe8543c81b` | **LOCAL_SCOPE PASS** | 수정 후 실제 API **NOT_TESTED** | 유료 실행 **BLOCKED** | 운영 배포 **불가**

검수 대상은 기준 커밋과 작업 트리 사이의 `ResponsesHttp.java`, `AxLiveResponsesContractTest.java`, `AxLiveModelMySqlTest.java`다. Reviewer는 세 후보 파일의 diff와 Developer가 남긴 원시 JUnit을 독립적으로 대조했다. 별도의 Gradle 실행은 하지 않았다.

## 인수 기준 판정

| 기준 | 관측값 | 판정 |
|---|---|---|
| 정상 응답 호환 | 요청과 같은 tools·tool_choice, developer payer, 영 사용량의 hosted tool, 미지 최상위 null을 넣어도 기존 유효 제안과 회계 영수증이 일치했다. loopback/MySQL에서는 읽기 1회, 29 microUSD 정산, hold 0이었다. | PASS |
| 실행 및 회계 경계 | 값이 있는 미지 필드는 빈 객체·false도 거부한다. loopback의 두 번째 응답은 projection 없음·UNKNOWN·요청 상한 전액 hold였고 세 번째 호출은 송신 전에 차단됐다. 미분류 billing/usage, 별도 hosted tool, background 실행 옵션도 검증한다. | PASS |
| 함수·인자와 metadata | 업무 실행은 output의 허용 함수 1개, call ID, 정확한 source·from·to 검증을 거친다. 부수 metadata는 도구 호출이나 사용량의 입력으로 쓰지 않는다. 함수 및 인자에 추가한 null 필드는 모두 거부됐다. | PASS |
| 구조 진단 | loopback HTTP가 호출한 실제 파서의 JUnit 로그에서 동일 키의 `sha256:6b1c6ecc5782c795=NULL`과 `=OBJECT`를 확인했다. 진단 이벤트는 미지 키의 SHA-256 앞 16자리와 JSON 타입을 최대 8개 담는다. 계약 테스트가 원시 키·값·개행·응답 ID·추론 canary 부재를 확인했다. | PASS |
| 기존 상태 보존 | 착수 시점의 승인, journal, witness, identity, gate, consent 6개 SHA가 모두 일치한다. V12–V14 3개 및 동결 fixture 디렉터리 4개 파일은 기준 커밋과 바이트 단위로 일치한다. | PASS |

OpenAI는 JSON 응답에 속성을 추가하거나 속성 순서를 바꿀 수 있다. 응답 명세는 hosted tool 사용량과 모델 토큰 사용량을 별도 필드로 정의한다. 이번 검증은 승인된 함수·가격 조건에 맞는 합성 응답에 한정된다. [API 호환 정책](https://developers.openai.com/api/reference/overview) · [Responses 생성 명세](https://developers.openai.com/api/reference/resources/responses/methods/create)

## 검증 명령과 증거

증거 경로는 저장소 루트의 `tmp/work-comparisons/2026-12-13-ax-response-compatibility/`다.

| 실제 명령 또는 처리 | 종료 코드 | 결과와 근거 |
|---|---:|---|
| `git rev-parse --short HEAD`, `git status --short --branch`, `git diff --check` | 각각 0 | 기준 1b163d8, 브랜치 origin 대비 1커밋 앞섬, 미커밋 후보·문서 존재, diff 공백 오류 0 |
| `sha256sum -c tmp/work-comparisons/2026-12-13-ax-response-compatibility/source.sha256` | 0 | 현재 세 파일 모두 OK. 전체 SHA는 source.sha256 |
| `python3 -`로 ElementTree의 testcase 및 failure/error/skipped 요소 직접 집계 | 0 | junit/ 최종 6 suite 각 7·6·14·11·6·16건, 60/60, 실패·오류·스킵 0. initial-junit/ 59/60, 실패 1건 |
| `python3 -`로 hashlib.sha256 비교 및 각 동결 파일에 `git show 1b163d8:<path>` 실행 | 0 | prior-evidence-before.json과 기존 6개 증빙 일치. 마이그레이션 3개·fixture 4개 일치 |
| Developer의 backend Gradle 오프라인 6 suite 실행 | 0 | developer-verification.json에 전체 argv·종료 코드, gradle-final.log에 test 실행 및 BUILD SUCCESSFUL, junit/에 원시 결과 |

초기 3 suite 실행은 Gradle 캐시 쓰기 단계에서 종료 1이었다. 이후 6 suite 첫 실행은 테스트의 승인 범위 밖 case ID로 인해 기대한 MODEL_APPROVAL_UNKNOWN 대신 MODEL_APPROVAL_SCOPE를 받아 종료 1이었다. 초기 로그와 원시 XML이 보존돼 있으며, 최종 코드는 승인 fixture의 third를 사용한다.

## 잔여 한계

- [제안/LOW] `ResponsesHttp.java:221`과 `:422`. 미지 필드 중 앞선 8개가 null이고 9번째에 값이 있으면 올바르게 보류하지만 로그에는 허용된 8개만 남는다. 진단 개선 시 거부에 기여한 non-null 필드를 먼저 담으면 8개 상한에서도 원인 추적이 가능하다. 코드 경로로 확인한 관측성 제한이다.
- 기존 실제 16/16 MODEL_RESPONSE_FIELDS와 읽기 0은 과거 FAIL이다. 원본 응답이 없어 거부 필드의 이름과 수정 후 실제 성공 여부는 미확정이다. 이 검수의 추가 유료 POST는 0회다.
- 기존 누적 16/24회, 600/500,000 microUSD, hold/debt 0을 유지한다. 기존 승인 파일 만료와 one-time 실행 완료로 후속 실행은 차단돼 있다. 실제 재평가, 품질 판정 갱신, 운영 배포는 미실행이다.
