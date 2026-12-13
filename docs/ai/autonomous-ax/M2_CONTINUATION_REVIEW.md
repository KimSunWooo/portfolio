# M2 잔여 승인 독립 검수

## 최종 독립 판정 · 2차 재작업

**PASS. 기존 누적 승인 안에서 합성 8문항의 실평가를 시작하기 위한 로컬 안전성 검수가 완료됐다.** 대상은 실행 소스 목록 SHA-256 `3641ca0614ab1e30787d9d0350edcf59fb8ca22c042191a79902e4d53208e5a4`와 fixture SHA-256 `071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1`로 동결한 후보다. 초도와 1차 재검수의 필수 지적은 모두 종결했다. 검수 종료 시점에 실제 추가 POST는 0회이며 실평가 8문항과 운영 적용은 NOT_TESTED다.

- **소스 원본 동결.** 발급과 시작은 `LiveContinuationEvidence.verify`를 호출하고, 실행 중에는 DB의 `beginSend` 뒤 마지막 `requireCurrentApproval`에서 같은 검사를 거친다. 검증기는 승인된 목록과 각 파일의 실제 바이트 SHA-256을 대조한다. 바이너리 JAR 48,462바이트를 포함한 101개 원본을 독립 대조한 결과 모두 일치했다. 소스 목록을 유지하고 원본만 바꾼 세 테스트에서 신규 claim 0, 시작 표식·POST 0, DB 송신 전이 뒤 다음 POST 증가 0을 각각 확인했다. 마지막 경우 미송신 예약은 VOID였으며 직전 정산은 계속 조회할 수 있었다. [검증 구현](../../../backend/src/main/java/com/project/backend_api/ax/model/LiveContinuationEvidence.java), [파일 검증 결과](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework2/backend/source-snapshot-probe.json)
- **이전 지적 회귀.** 별도 JVM의 부모 잠금 유지, 같은 발급의 자식 원장·witness 동시 복원 후 차단, 미정산 보류, 동의·gate 철회 후 추가 송신 차단이 최종 테스트에 포함됐다. [원시 JUnit](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework2/backend/junit) 10개에서 testcase 87개, 실패·오류·skip 각 0개를 직접 집계했다. [Gradle 로그](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework2/backend/gradle-final.log)의 종료 코드는 0이다. wrapper 소스가 [1차 Python 검증](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework-1/wrapper-verification.json)의 해시와 같아 실패 판정 8건·bundle 검사 4건의 결과를 재사용했다.
- **원본과 판정 범위.** 검수 종료 시 부모 증거 6개와 사용자 설정의 SHA가 시작값과 일치했고, 후속 gate·bundle·claim·progress·시작 표식은 미발급이었다. 원승인 24회·500,000 microUSD 중 부모 실적 16회·600 microUSD를 차감한 자식 상한은 8회·499,400 microUSD다. 실제 응답 호환성, 8문항 정답률, 자유 서술 업무 품질, 운영 성능은 각각 별도 평가가 필요하다. progress를 포함한 모든 변경 파일을 권한 있는 관리자가 함께 되돌리는 상황은 로컬 파일 신뢰 경계 밖이다. [실행 후보 원본 목록](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework2/backend/source.sha256)

## 1차 재작업 독립 판정

**FAIL. 초도 네 항목 중 세 항목이 닫혔고, 후속 승인 증거 대조에는 소스 원본 확인이 남아 있다.** 이 판정 시점에 실제 후속 gate·bundle·claim·progress·시작 표식은 없고, 검수의 유료 POST는 0회다.

| 초도 지적 | 재검수 결과 |
| --- | --- |
| 부모 OS 잠금 | PASS. `ApprovalJournal.locked`는 잠긴 채널에서 읽은 witness의 원문 SHA를 snapshot으로 전달한다. `LiveContinuation.withParent`는 그 값을 사용한다. 별도 JVM이 자식 콜백 진행 중에는 잠금을 얻지 못하고 콜백 종료 후에만 얻는 테스트를 원시 XML과 대조했다. |
| 자식 원장·witness 동시 복원 | PASS. `save`는 다음 세대·checksum을 별도 progress 파일에 먼저 기록하고 파일과 디렉터리를 동기화한다. 전송과 회계 조회는 claim에 결속된 원장 상태를 progress와 대조한다. SETTLED와 UNKNOWN 뒤 두 파일만 과거로 되돌린 경우 다음 로컬 POST 증가 0, 재시작 후 회계 조회 거부를 확인했다. 권한 있는 관리자가 progress를 포함한 모든 변경 파일을 함께 복원하는 상황은 이 로컬 신뢰 경계 밖이다. |
| Gradle 실패 판정 | PASS. nonzero, 실패·skip·누락된 대상 JUnit, holdout 차단을 구분한다. 합성 실행의 summary가 PASS여도 Gradle nonzero이면 보존 결과는 FAIL 또는 BLOCKED다. [wrapper 판정 행렬](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework-1/wrapper-regression.json) |
| 후속 승인과 후보 동결 | 동의·gate 철회, 가격·검수·명세·소스 목록 파일의 해시 결속은 PASS. 실행 중 동의 철회 및 DB 송신 전이 뒤 gate 철회에서 다음 POST 증가 0을 확인했다. 이미 정산한 비용은 동의 철회·만료 뒤에도 재전송 없이 읽을 수 있다. 소스 목록에 기재된 **원본 파일** 확인은 아래 HIGH가 남는다. |

**HIGH — 사전 검증과 Gradle 재컴파일 사이의 소스 변경을 감지하지 못한다.** wrapper는 시작 시 목록 내 원본 SHA를 확인한 뒤 동일 작업 트리에서 `--rerun-tasks`로 Gradle을 시작한다. 소스 원본 하나가 사전 검증과 컴파일 사이에 바뀌고 목록 파일은 그대로인 경우, 바뀐 후보가 빌드될 수 있다. Java의 prepare·open·최종 송신 검사는 `source.sha256` 파일 자체만 해시한다. 원본 파일이 목록의 SHA와 일치하는지 검사하는 호출은 여기에 없다. 새 테스트도 목록 파일 변경만 주입한다. 검토한 작업 트리에서 실제 후보 변동이나 추가 송신은 관측하지 않았다. [Python 사전 검증](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/run-continuation.py), [Java 실행 증거 대조](../../../backend/src/main/java/com/project/backend_api/ax/model/LiveContinuationEvidence.java), [증거 변경 검증](../../../backend/src/test/java/com/project/backend_api/ax/model/AxLiveContinuationTest.java)

재검수 기준은 허용된 원본 파일을 원문 바이트 기준으로 대조하거나 검수한 불변 빌드 입력에서 실행하는 것이다. 목록은 정상이고 원본만 달라진 상태에서 신규 claim 생성과 다음 송신이 차단되어야 한다. 목록에는 바이너리인 Gradle wrapper JAR도 포함된다. 실행 권한 철회가 금융 증빙 조회를 막지 않는 조건도 유지한다.

검증 시 [backend 후보 목록](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework1/backend/source.sha256) SHA는 `5ecbeef409366a32b2ea0f4193375d559c423ba2eb02269b7e415003c26597d8`, [wrapper 후보 목록](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework-1/wrapper-source.sha256) SHA는 `5f13466b174b55948208f8e4b7a9d2bd6ee03670d70cd8b3e2f0645a065f724d`이다. 두 목록 전 항목 및 [실행 후보 목록](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/source.sha256)의 101개 원본을 독립 대조했다. 실행 후보 목록 SHA는 `93bb64e1a7c533ef5fc29b148145f8666365e505910e975ff12b3cab9e969e2a`다. [Gradle 로그](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework1/backend/gradle-final.log)의 종료 코드는 0이다. [원시 XML](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/rework1/backend/junit) 10개의 testcase 84개를 집계했고 실패·오류·skip은 모두 0이다. Python 결과는 합성 실행 8건과 bundle 4건이며, 경로 직렬화 대조는 종료 코드 0이다. 부모 증거 6개·사용자 설정과 비교 기준의 SHA도 일치한다.

## 초도 판정

**FAIL. 후속 유료 실행은 보류한다.** 기준 커밋은 `1b163d8`이고, 검토한 후보의 backend 소스 목록 SHA-256은 `cc1f9b2b0ebe981772ec64d71255b9d19ad9ee638b3821e4c948809e0932f349`이다. 아래 네 항목을 한 배치로 개발자에게 전달했다.

| 심각도 | 발생 조건과 근거 | 영향 및 재검수 기준 |
| --- | --- | --- |
| HIGH | 부모 원장을 잠근 상태에서 `LiveContinuation.withParent`가 증거 6개를 다시 읽는다. 이 중 witness는 방금 잠근 파일이고, `ApprovalJournal.readFile`은 별도 스트림을 열었다가 닫는다. 근거는 초도 `LiveContinuation.java` 224–232행, `ApprovalJournal.java` 285행 및 340–345행이다. | 이 호스트 JDK 21의 `libnio.so`에서 파일 잠금이 프로세스 연계 `fcntl` 명령 6·7을 쓰는 것을 확인했다. 다른 파일 기술자를 닫으면 부모의 OS 잠금이 임계 구역 중간에 풀릴 수 있다. 배타적 생성은 남지만 동시 동일 명세 조회가 부분 발급 상태를 볼 수 있다. 잠긴 단일 채널에서 witness 해시를 구하고, 실제 별도 JVM이 자식 작업 도중에는 잠금을 취득할 수 없고 종료 후에만 취득함을 검증한다. [JDK FileLock](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/channels/FileLock.html), [Linux 레코드 잠금](https://man7.org/linux/man-pages/man2/fcntl_locking.2.html) |
| HIGH | 같은 발급의 자식 journal·witness **두 파일**이 서로 일치하는 과거 상태로 복원된 경우다. `verifiedChild`는 고정 lockId와 초기 checksum을 알지만 이후에 관측한 최신 세대를 보관하지 않는다. 근거는 `LiveContinuation.java` 185–194행 및 305–322행, `ApprovalJournal.java` 285–299행이다. | 부모와 시작 표식이 그대로여도 이전 세대를 승인하고 정산 합계가 작아질 수 있다. 직전 성공 결과를 기록한 runner는 다음 회차 송신이 끝난 뒤에야 합계를 대조한다. DB에도 예산 방어가 있으며 실제 한도 초과를 관측한 것은 없다. 발송과 재시작 후 회계 조회 모두 독립적인 최신 세대 근거로 대조하고, 정상 정산 및 UNKNOWN 뒤 두 파일만 과거로 돌아간 fixture에서 추가 송신 0과 회계 결과 차단을 확인한다. |
| HIGH | wrapper가 새 consent·가격·소스·review 근거를 대조한 뒤 Gradle을 기동한다. Java의 `spec`은 테스트 진입 시 새 gate를 읽는다. `LiveContinuation.withParent` 및 `LiveModelRun.requireCurrentApproval`는 이후 원부모의 동의 파일과 자식 manifest·claim·시작 표식을 읽지만, 새 consent와 gate의 현재 상태는 확인하지 않는다. 초도 `run-continuation.py` 121–159행, `AxContinuationLiveEvaluationTest.java` 92–121행, `LiveModelRun.java` 134–151행이다. | 실행 중 후속 동의 또는 gate가 철회되어도 다음 POST의 승인 검사가 이를 반영하지 못한다. PM이 동결한 증거 묶음을 child 발급에 결속하고 발급·시작·최종 송신 경계에서 변경·철회를 차단한다. 실행 중 동의 철회와 gate 교체에 대한 로컬 증거로 다음 송신 0을 확인한다. |
| MEDIUM | Gradle이 nonzero를 반환해도 유효한 holdout summary에 PASS가 있으면 `run-continuation.py` 249–261행에서 `observed.status`에 이 값을 복사한다. 같은 분기에서 원시 JUnit 검증 실패도 무시한다. | 프로세스 종료는 실패지만 보존된 `run-result.json`에 PASS가 남을 수 있다. Gradle nonzero와 대상 JUnit 실패·skip은 원본 판정에 반영하고, 이미 수집된 holdout 판정과 호출 수를 별도 관측값으로 보존한다. 유료 호출 없이 대체 실행 결과로 판정 행렬을 확인한다. |

## 대조한 증거

- [원시 JUnit](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/backend/junit)에서 테스트 77개를 직접 집계했다. 기존 60개, 신규 원장·MySQL 11개, 신규 평가 6개이고 failure·error·skip은 모두 0이다. [Gradle 실행 기록](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/backend/verification.json)에 종료 코드 0이 있다. 원시 통과가 위 미검증 경계의 통과를 의미하지 않는다.
- [발급 전 비교 기준](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/before.json)과 원부모 여섯 파일 및 사용자 설정의 실제 SHA-256이 모두 일치했다. 부모는 16회·입력 2,928·출력 600·600 microUSD, 세대 48이다. 자식 상한 8회·입력 7,376,000·출력 4,096·499,400 microUSD와 부모·자식 합산 검사, 부모 root·proof 중복 거부, 다른 경로로 복제한 부모 및 심볼릭 링크 거부를 소스·로컬 결과에서 확인했다.
- 새 8문항 fixture SHA-256은 `071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1`이다. [수정 근거](../../../tmp/work-comparisons/2026-12-13-ax-budget-continuation/fixture-rework-verification.json)에 과거 20개와 중복 0이 기록되어 있다. 초기 컴파일 실패와 중복 goal로 인한 fixture 테스트 실패도 개발 기록에 남아 있다.
- 독립 검수 시점에 실제 부모의 자식 산출물 0개, 후속 gate 미발급을 확인했다. 이번 검수의 실제 provider POST는 0회다. 실제 응답 호환성과 8문항의 유료 평가, 일반 업무 품질 및 운영 영향의 실측은 NOT_TESTED다. 신규 live 진입점의 저장소 내 호출자는 opt-in 합성 평가 테스트이며 CMS나 운영에서 실행한 조치는 없다. Git·배포 작업도 수행하지 않았다.
