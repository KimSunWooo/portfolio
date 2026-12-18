# M2 응답 메타데이터 복구 독립 검수

**최종 판정 · BLOCKED (재작업 2/2 소진).** 금융 평가의 기술적 필수 지적 HIGH 1건이 남았다. 최종 로컬 회귀는 116/116 PASS, 메타데이터 계약은 로컬 PASS다. 실제 유료 실행은 NOT_TESTED이며 이번 복구 작업의 신규 유료 POST는 0건이다. [최종 독립 판정](#금융-복구-후보-재작업-22-최종-독립-검수)

### 초도 판정 기록

2026-12-13. **로컬 메타데이터 계약 PASS, 금융 복구 후보 독립 검수 FAIL, 실제 유료 재평가 BLOCKED / NOT_TESTED.** 첫 단계에서 동결한 메타데이터 소스 네 개의 판정은 유지한다. 이번 검수의 신규 유료 POST는 0건이다.

## 계약과 권한 경계

| 항목 | 대조 결과 |
| --- | --- |
| 허용 범위 | `ResponsesHttp`는 응답 최상위의 정확한 두 이름 `frequency_penalty`, `presence_penalty`에만 관측 호환 규칙을 적용한다. 생략과 null을 수용한다. 숫자는 절댓값을 십진수 2와 직접 비교한다. 범위 직외와 잘못된 타입은 usage 미확정·실행 불가이고, 비표준 숫자 리터럴·중복 키는 JSON 단계에서 거절된다. |
| 정밀도와 호환성 | 전용 `ObjectReader`가 응답 본문을 BigDecimal로 읽는다. 기본 `tree`, `decode`, 도구 인자 파서는 기존 mapper를 사용한다. 응답의 다른 소수도 전용 reader를 거치지만 토큰 수는 여전히 정수 노드·long 범위·비음수를 요구한다. 합산 및 비용 산식은 검증된 토큰을 사용한다. |
| 실행과 노출 | 두 필드의 값은 허용 범위 판단에서만 소비된다. 요청 본문, 도구 선택·인자, Reply의 결속 자료·사용량·가격에 값을 복사하는 경로가 없다. 알려진 두 필드는 진단 목록 생성을 건너뛴다. 미분류 키의 진단은 최대 8개의 키 해시 접두부와 값 종류로 제한된다. |
| 별도 검증 유지 | 미분류 최상위 non-null, 미지원 실행 옵션은 응답 거절이다. 함수 항목과 인자에는 각각 기존 키 제한이 적용된다. billing의 알 수 없는 키·payer, hosted 사용량의 미지원 구조와 신규 token 상세 키는 usage를 확정할 수 없다. 인자 오류만 있는 응답에서는 도구 거절과 이미 관측한 비용 정산을 별도로 판단한다. |

[응답 파서·본문·사용량](../../../backend/src/main/java/com/project/backend_api/ax/model/ResponsesHttp.java) · [공통 및 전용 JSON reader](../../../backend/src/main/java/com/project/backend_api/ax/model/SalesModelProtocol.java) · [파서 계약 테스트](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveResponsesContractTest.java) · [MySQL·loopback 테스트](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveModelMySqlTest.java)

## 검증 근거

- 기준은 검증 기록의 `feat/autonomous-ax-m1` / `1b163d8` 및 미커밋 작업 트리다. 검수 시점 네 파일의 실제 바이트를 `sha256sum -c`로 확인했다. 매니페스트 SHA-256은 `34caf07b5278fa6674d130bab4fea072554a4804c9b977fecc5f601b447bba5c`다. [소스 매니페스트](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/metadata/source-sha256.txt)
- 저장된 JUnit XML 두 개의 SHA-256, 개별 testcase 이름·수·실패·오류·스킵 노드를 직접 대조했다. 파서 13/13, MySQL·loopback 14/14, 실패·오류·스킵 각 0이다. 개발 실행의 최초 종료 1은 Gradle 캐시 잠금 접근 실패이며, 승인된 재실행 기록은 종료 0, 로그는 `BUILD SUCCESSFUL`이다. 이 검수에서는 MySQL 스위트를 다시 기동하지 않았다. [실행 기록](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/metadata/verification.json) · [Gradle 로그](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/metadata/gradle-rerun.log) · [원시 XML 두 개](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/metadata/junit/)
- 검수자는 네 소스를 임시 디렉터리에 다시 컴파일하고 실제 `ResponsesHttp.parse`와 기본·전용 reader를 호출했다. 임시 합성 검사 **47개 PASS**, 종료 0. 필드별 독립 입력, null·양끝 지수표기·작은 소수, 양방향 경계 직외, 비표준 숫자, 다른 타입, 중복 키, usage의 소수·지수표기 정수 거절, 기본 Double과 전용 BigDecimal을 확인했다. 이 수는 JUnit 27건과 별도다.
- MySQL 사례에서 합성 정상 응답은 기준 투영·SETTLED·29 microUSD 추정·hold 0이고, 뒤이은 미분류 필드 응답은 투영 없음·UNKNOWN·추정액 null·최대 예약 보류다. 세 번째 실행에서 추가 송신이 차단되어 수신 합계 2건·도구 읽기 합계 1건이다. [해당 테스트](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveModelMySqlTest.java)

## 실제 관측과 남은 범위

두 이름의 SHA-256 접두부를 다시 계산해 보존된 NUMBER 지문 `1d960da63cffa014`, `c5e68f01ab8b81a9`와 대조했다. 공급자의 실제 값은 미확인이다. Chat Completions 생성 명세는 두 인자에 −2부터 2까지를 명시하며, 확인한 Responses 생성 명세에서는 두 이름을 찾지 못했다. 이 판정은 로컬의 관측 호환 규칙에 한정된다. [보존된 지문](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/metadata-diagnostic.json) · [Chat Completions 생성](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create) · [Responses 생성](https://developers.openai.com/api/reference/resources/responses/methods/create)

이전 16 POST의 추정 600 microUSD와 첫 후속 1 POST의 UNKNOWN 예약 230,884 microUSD는 기존 기록을 따른다. 이전 16건의 원인과 첫 후속 실제 사용량·청구액은 미확인이다. 복구 권한 단일 발급, 전송 직전 철회, 누적 4차원 예산, 실제 공급자·SDK 성공, 배포는 이 검수의 시험 범위 밖이다. [기존 실행 기록](M2_CONTINUATION_IMPLEMENTATION.md) · [복구 인수 기준](M2_METADATA_RECOVERY_PLAN.md)

## 금융 복구 후보 1차 독립 검수

**후보 SHA-256 `23871181dba176620d92a34155f8acc16ea617a24f0879a3816fa6aa4540d8f4`, FAIL.** 아래 다섯 항목을 한 번의 재작업 대상으로 전달한다. 보존된 회귀 테스트는 모두 통과했다. 필수 지적은 실제 조립 경로를 읽어 확인했으며, 철회를 유료 엔드포인트에서 재현하지 않았다.

| 심각도 | 발생 조건과 영향 | 필요한 수정 및 검증 |
| --- | --- | --- |
| HIGH | **회차 간 원시 행 유실을 정상 실행기가 덮어쓴다.** `AxContinuationEvaluation.evaluate` 62–64행은 매 회차 시작에 메모리의 전체 행을 먼저 쓰고, 230–235행은 기존 파일을 교체한다. `AxMetadataRecoveryLiveEvaluationTest.evaluate` 99행에서 이전 행을 처음 대조하는 시점은 그 뒤다. 이전 결과 저장과 다음 회차 사이에 파일이 삭제되거나 이전 행이 손상되어도 정상 실행기가 그 행을 복원해 다음 송신을 허용할 수 있다. 개별 Session의 삭제 테스트에는 이 쓰기 순서가 없다. | 정상 평가 진입점에서 영속화한 완료 행을 다음 기록으로 교체하기 **전** 원본과 대조한다. 최초 쓰기 이후 파일 소실과 선행 행 변경은 중단하고 증거를 보존한다. 정상 M1 평가기에서 1행 저장 뒤 손실·변경 시 후속 wire 0을 확인한다. |
| HIGH | **발급된 승인 파일의 철회가 마지막 검사에서 빠진다.** `LiveModelRun` 162–165행에서 일반 승인 파일을 읽은 뒤 `requireSend`가 조상·새 원장 잠금을 기다린다. `AxMetadataRecovery` 261–279행은 그 대기 뒤 메모리에 보관한 승인 객체의 유효시간만 확인한다. 그 사이 새 승인 파일이 사라지거나 교체되면 gate가 열려 있는 동안 송신할 수 있다. 응답 뒤 285–294행도 새 승인 파일을 다시 확인하지 않고, 이전 gate 중 첫 후속 gate만 대조한다. | 최종 인계 잠금 안에서 발급 결과에 결속된 현재 승인 파일의 해시·경로·scope를 재확인한다. 투영 직전에도 새 승인 파일과 두 이전 gate를 검사한다. 최종 일반 검사 이후의 대기에서 승인 철회 시 wire 0, 응답 후 철회 시 정산 가능·투영 0을 별도로 확인한다. |
| HIGH | **자격증명 전달이 단일 시작권 소비보다 빠르다.** Python `preflight("run")` 115–122행은 준비 산출물의 존재만 확인하고 시작 표식은 없어야 통과한다. `supply-key-and-run.py` 31–36행은 이때 키를 읽거나 상속하고, `recovery.py` 175–188행은 이를 Gradle 자식 환경에 전달한다. 실제 발급 내용 검증과 단일 start 소비는 이후 JVM의 `AxMetadataRecovery.start` 113–135행이다. 손상된 준비 자료나 시작 경쟁에서 패한 프로세스도 키를 전달받을 수 있다. Java의 지연된 credential callback은 앞선 프로세스 전달을 회수할 수 없다. | 승인된 단 하나의 시작과 준비 산출물 결속을 검증한 뒤 실행 프로세스에 자격증명을 인계한다. 가짜 키 공급 카운터로 손상된 발급 자료와 동시 시작의 패자에서 키 읽기·인계 0을 확인한다. |
| MEDIUM | **준비 전에는 제공된 철회 명령이 동작하지 않는다.** `recovery.py` 126–130행은 기존 lease를 열어야 gate를 닫는다. 이 파일은 `AxMetadataRecovery.prepare` 81–87행이 열린 gate를 검증하고 claim까지 쓴 뒤 생성한다. 그 전의 close 요청은 파일 열기에서 실패하고 gate는 계속 열려 있다. | gate가 열리는 시점부터 동일한 권한 잠금 또는 영속 철회 표식을 사용한다. prepare 전·준비와 동시에 명시한 철회가 성공하면 이후 시작·송신 0임을 검증한다. |
| MEDIUM | **가격 배수의 십진 정밀도를 양쪽에서 잃는다.** `AxMetadataRecoveryEvidence.bound` 137행은 기본 Double 트리로 가격 JSON을 읽고, 163–164행에서 그 값을 1.5와 비교한다. Python 63·102행도 기본 float를 비교한다. 예컨대 `1.5000000000000001`은 양쪽에서 1.5로 반올림되어 가격 자료와 실행 단가의 일치 검사를 통과한다. | 가격 증거 검증에 정확한 십진수 파서를 적용한다. 1.5와 수학적으로 같은 지수형은 수용하고 양쪽 직외 값이 있는 재결속 자료는 키·발급·송신 전에 거절하는지 확인한다. |

[실제 평가의 행 기록 순서](../../../backend/src/test/java/com/project/backend_api/ax/AxContinuationEvaluation.java) · [복구 평가 조립](../../../backend/src/test/java/com/project/backend_api/ax/AxMetadataRecoveryLiveEvaluationTest.java) · [최종 승인·투영](../../../backend/src/main/java/com/project/backend_api/ax/model/LiveModelRun.java) · [복구 발급·송신·투영 허가](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecovery.java) · [가격·증거 검증](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java) · [실행·철회 래퍼](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py) · [키 전달 래퍼](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/supply-key-and-run.py)

### 독립 대조 결과

- 후보 109개 파일과 조상 증거 26개의 현재 바이트가 각각의 매니페스트와 일치했다. 부모와 첫 후속은 이 순서로 잠그며 witness는 잠근 채널에서 읽는다. 원래 승인 ID와 16개 정산, 후속 1개 proof·actual null·usageBinding null이 고정되고 네 차원의 누적 노출은 (17, 924928, 1112, 231484), 잔여 cap은 (7, 6454000, 3584, 268516)이다. 37,632 microUSD를 초과해 정산하면 다음 최대 예약 230,884를 수용할 수 없다. [후보 매니페스트](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery/candidate-source.sha256) · [조상 매니페스트](../../../backend/src/test/resources/ax/m2-metadata-recovery/ancestors.sha256)
- 13개 XML 해시와 104개 testcase를 직접 대조했다. 실패·오류·스킵 0. 최종 Gradle 실행 기록 종료 0, 로그 해시 일치. 원시 stdout에서 기준 수량 1·매출 700, wire 7·결과 7·추가 집계 0·8행, credential·DB·일반 원장 잠금 대기 중 gate 철회 후 wire 0, 응답 후 gate 철회 시 wire 1·투영 0·SETTLED·후속 wire 0을 확인했다. 08은 회차 한도로 제외됐다. 초기 10건 중 2건 실패는 관측 메모만 보존됐고 이후 10·102·104건의 원시 XML이 남아 있다. Python 모의검사 9건은 집계 파일에 기록되어 있다. [원시 XML](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery/junit/) · [검증 기록](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery/verification.json) · [래퍼 모의검사](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery/wrapper-local-probes.json)
- 모델 단가 100/500/10/125 nanoUSD/token은 입력·출력·캐시 읽기·쓰기 순서다. 272,000 입력 토큰을 넘을 때 적용하는 입력·캐시 2배, 출력 1.5배와도 일치한다. 표준 단가로 계산한 추정액과 공급자 청구액은 별개로 기록한다. [공식 모델 가격](https://developers.openai.com/api/docs/models/gpt-6-luna)
- 이번 검수에서 실제 복구 명세·gate·승인·원장·bundle은 미생성 상태임을 확인했다. 검수자는 자격증명, 실제 prepare, 외부 유료 API, 운영 및 배포에 접근하지 않았다. 사용자 설정 보존은 PM의 기존 해시 대조 기록을 사용했다. 격리된 신뢰 실행기 외의 일반 운영 환경과 유료 응답 품질은 NOT_TESTED다. [보존 자료 대조](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery/integrity-local.json)

## 금융 복구 후보 재작업 1/2 독립 재검수

**FAIL. 소스 후보 `78512e184654c23270236af71cd1f13c839259a61dd46cea993544fa658a97f3`의 전체 회귀는 113/113 PASS다. 아래 두 조건이 남아 실제 유료 평가의 기술적 준비 판정은 BLOCKED다.**

| 심각도 | 코드에서 확인한 조건과 영향 | 최종 재작업 인수 기준 |
| --- | --- | --- |
| HIGH | 실행 소스 목록에 실제 합성 DB를 만드는 Flyway 입력이 빠졌다. 유료 실행 JVM은 `AxMetadataRecoveryLiveEvaluationTest` 94–97행에서 MySQL을 띄우고, `AxPairedSalesDatabase` 50–53행에서 빈 DB를 마이그레이션한 뒤 현재 버전 14를 검사한다. 저장소의 실행 입력 15개 중 109개 해시 목록에 포함된 것은 V12–V14 SQL 세 개다. V2–V4 Java 세 개, V1·V5–V11 SQL 여덟 개, V4가 읽는 `db/schema/current-schema.sql` 한 개가 빠졌다. 이 파일만 바뀌면 Python 및 Java의 기존 109개 대조는 같은 결과를 낸다. 새 DB의 Flyway 자체 검증과 버전 14 확인으로 검수 당시 파일과의 동일성을 입증할 수 없다. | 실제 fixture가 실행하는 마이그레이션 및 스키마 리소스의 내용과 경로 집합을 결속한다. 누락·변경·추가된 입력은 키 인계 전에 거절하고, JVM도 같은 범위를 검사한다. 검증된 불변 실행 산출물을 결속하는 방식도 가능하다. |
| MEDIUM | `AxContinuationEvaluation.writeRows` 288–294행에서 이전 파일을 읽고 닫은 다음 `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`으로 그 경로를 교체한다. 읽기가 끝난 뒤 교체 전 발생한 삭제나 변경은 감지할 수 없다. 교체가 성공하면 정상 실행기가 이전 완료 행을 다시 만들고, 이후 원시 행과 체크포인트의 해시 대조도 통과할 수 있다. 회차 사이에서 미리 손상·삭제한 두 JUnit 사례는 이 시점을 다루지 않는다. | 완료 원본을 이후 회차에서 재작성하지 않도록 저장하고 다음 인계 전에 원본과 체크포인트를 대조하거나, 유실·교체를 함께 직렬화하는 동등한 방법을 적용한다. 유실된 원본을 실행기가 복원하지 않고 후속 송신을 중단하는지를 확인한다. |

[실제 평가 JVM](../../../backend/src/test/java/com/project/backend_api/ax/AxMetadataRecoveryLiveEvaluationTest.java) · [Flyway 실행과 fixture 생성](../../../backend/src/test/java/com/project/backend_api/ax/AxPairedSalesDatabase.java) · [V4 스키마 리소스 로드](../../../backend/src/main/java/db/migration/V4__CreateCurrentSchemaWhenEmpty.java) · [Java 소스 목록 검증](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java) · [Python 소스 목록 검증](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py) · [원시 행 교체](../../../backend/src/test/java/com/project/backend_api/ax/AxContinuationEvaluation.java)

### 이번 후보에서 확인한 개선

- 최종 송신 인계에서 원장 잠금 대기 뒤 두 이전 gate와 현재 발급 승인 파일의 digest·scope·기한을 확인한다. 투영 전에도 두 gate와 승인 파일을 재검사한다. 원시 결과에서 승인 삭제·변경을 포함한 송신 전 거절은 wire 0, 응답 후 철회는 wire 1·투영 0·SETTLED·후속 wire 0이다. [최종 권한 검사](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecovery.java) · [대상 XML](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework1/targeted-junit/)
- Python helper는 무키 start JVM의 성공 후 lease 안에서 발급 결과·generation 0 원장·witness·start 양쪽 표식과 handoff를 대조한 뒤 키 공급자를 호출한다. run JVM은 같은 handoff의 join 표식을 한 번 소비한다. 실제 Java의 발급·승인·원장 자료형과 Python이 읽는 필드도 대조했다. Java 독립 프로세스 경쟁 및 중복 join 거절은 로컬 JUnit으로 확인했다. helper 경쟁의 승자 1회·패자 0회 키 읽기는 Gradle 자식을 대체한 Python 모의검사 결과다. 실제 자격증명 인계는 NOT_TESTED다. [키 인계 helper](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/supply-key-and-run.py) · [Java 시작·인계 시험](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryTest.java) · [래퍼 모의검사 11건](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework1/wrapper-probes.json)
- close가 prepare 전에 같은 lease를 생성할 수 있다. 별도 프로세스가 gate를 먼저 닫고 대기 중인 prepare가 발급에 실패하는 로컬 시험을 확인했다. Python Decimal과 Java 정확 십진 reader는 `1.5e0`을 수용하고 양쪽 경계 직외 값을 거절한다. 입력·출력·캐시 입력·캐시 쓰기의 계약 단위는 각각 100·500·10·125 nanoUSD/token이다. [철회와 정확 가격 시험](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryTest.java)

### 증거와 실행 범위

검수 시점 후보 109개·고정 조상 26개·메타데이터 소스 네 개의 해시 대조가 모두 성공했다. 별도로 작업 전 기록 19개와 사용자 설정 해시도 일치했다. 대상 XML 2개 20건 및 전체 XML 13개 113건의 해시, 개별 testcase 수, 실패·오류·스킵 각 0을 직접 대조했다. 두 집계는 겹친다. 전체 실행 기록은 Gradle 종료 0이며 전체 콘솔 로그 파일은 보존되지 않았다. 실제 M1 로컬 평가 stdout에는 정상 wire 7·도구 결과 7·추가 집계 0·8행, 회차 사이 원본 변경·삭제 각 wire 1·후속 0이 남아 있다. [후보 해시](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework1/candidate-source.sha256) · [전체 실행 기록](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework1/full-result.json) · [전체 원시 XML](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework1/full-junit/)

기존 메타데이터 계약의 로컬 PASS를 유지한다. 기존 17 POST 중 16건 추정 600 microUSD, UNKNOWN 1건 보류 230,884 microUSD로 누적 노출은 231,484 microUSD다. UNKNOWN의 actual·usage binding은 미확정이다. 산술상 잔여는 최대 7건·268,516 microUSD다. 이번 검수의 신규 유료 POST는 0건이다. 실제 prepare·자격증명·운영·배포는 수행하지 않았다.

## 금융 복구 후보 재작업 2/2 최종 독립 검수

**금융 복구 후보 FAIL, 유료 실행 BLOCKED.** 후보 매니페스트 SHA-256은 `f2772c198aa909240871aab1fef4eb5db86ce55fa6a5250a815dff0dec3193f3`이다. 이전 필수 지적 두 건 중 원시 행 재작성 문제는 해소됐고, 실행 입력 검증 한 건이 남았다.

**HIGH · Flyway가 테스트 클래스패스에서 발견하는 추가 입력을 키 인계 전에 거절할 수 없다.** Python의 `verify_sources` 117–121행과 Java의 `verifySources` 209–219행은 main의 Java·SQL 마이그레이션 디렉터리만 열거한다. 현재 존재하는 마이그레이션 14개와 스키마 리소스 한 개는 모두 후보 해시에 포함돼 있다. 그러나 실제 실행기는 Gradle `test`를 사용하고, `AxPairedSalesDatabase` 50–53행은 별도 검색 경로를 제한하지 않은 Flyway Java API로 먼저 migrate를 실행한다. 이 API의 기본 검색 위치는 테스트 출력도 포함하는 클래스패스의 `db/migration`이다. 테스트 소스나 테스트 리소스에서 추가된 마이그레이션은 두 검사의 열거 대상에서 빠진다. V4가 이름으로 읽는 스키마 리소스 역시 테스트 클래스패스에 중복으로 추가될 수 있다. 검수 시점에 해당 테스트 마이그레이션 디렉터리나 중복 스키마 파일은 존재하지 않았다. 이번 판정은 검수 이후 추가된 실행 입력을 차단한다는 인수 조건에 관한 것이다. 현재 변경이나 자격증명 노출을 관찰한 사실은 없다. [Python 검사](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py) · [Java 검사](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java) · [실제 fixture의 migrate 호출](../../../backend/src/test/java/com/project/backend_api/ax/AxPairedSalesDatabase.java) · [Flyway Java API의 기본 검색 위치](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-locations-setting) · [Gradle Java 플러그인의 테스트 소스와 클래스패스](https://docs.gradle.org/current/userguide/java_plugin.html)

후속 작업의 인수 조건은 키 인계와 실제 fixture가 동일한 Flyway 입력 집합을 사용한다는 근거다. 실행기를 검증한 입력으로 제한하거나, 실제 테스트 클래스패스에서 발견되는 마이그레이션과 중복 스키마 리소스까지 결속하고 추가·대체를 키 인계 전에 거절해야 한다. 기존 재작업 두 회를 모두 사용해 이번 작업은 여기서 종료한다.

### 해소된 지적과 검증 근거

- 실제 복구 경로는 완료 원시 행을 건별 `CREATE_NEW` 파일에 기록하고 동기화한다. JSONL은 선행 내용을 같은 열린 파일에서 대조한 뒤 뒤에 한 행을 쓰고 경로를 다시 읽어 대조한다. 파일 소실 시 누적 파일을 새로 만들거나 과거 행을 복원하는 경로가 사라졌다. 개별 원본과 원장 체크포인트의 대조도 유지한다. 실제 M1 로컬 조립에서 회차 사이 손상·삭제, 중간 검사 직후 교체·삭제 모두 첫 wire 1·후속 wire 0이었다. 정상 경로는 기준 1/700, wire·도구 결과 각각 7, 추가 집계 0, 원시 8행이었다. [행 기록](../../../backend/src/test/java/com/project/backend_api/ax/AxContinuationEvaluation.java) · [원장 대조](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecovery.java) · [실제 M1 로컬 조립](../../../backend/src/test/java/com/project/backend_api/ax/AxMetadataRecoveryLiveEvaluationTest.java)
- 전체 JUnit XML 13개의 SHA-256과 개별 testcase를 다시 셌다. **116/116 PASS, 실패·오류·스킵 각 0**이다. Gradle 종료 0, 캡처한 콘솔 로그 해시와 `BUILD SUCCESSFUL`을 확인했다. 최초 샌드박스 시도의 Gradle 캐시 잠금 실패 기록은 별도로 보존됐다. Python 16건은 자식 프로세스를 대체한 모의검사다. 추가된 Flyway 검사 5건은 main 경로의 추가·변경만 다룬다. [원시 XML 13개](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2/full-junit/) · [명령·종료 코드·해시](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2/full-result.json) · [캡처한 콘솔 로그](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2-gradle-captured-stdout.log) · [래퍼 모의검사](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2/wrapper-probes.json)
- 후보 소스 121개·조상 증거 26개·메타데이터 소스 네 개의 해시, 작업 전 기록 19개와 사용자 설정 해시가 일치했다. 기존 17 POST의 누적 노출 231,484 microUSD 중 UNKNOWN 보류 230,884 microUSD와 미확정 actual·usage binding을 보존했다. 실제 prepare, 키 인계, 공급자 호출, 운영 배포는 수행하지 않았다. 기존 h11 품질 FAIL과 운영 보류도 유지한다. [최종 후보](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2/candidate-source.sha256) · [무결성 기록](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/rework2/integrity-local.json)
