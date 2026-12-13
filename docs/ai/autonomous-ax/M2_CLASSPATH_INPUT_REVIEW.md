# M2 복구 평가 클래스패스 입력 독립 검수

## 재작업 1/2 후보

**최종 PASS · Flyway 클래스패스와 키 인계 순서에 관한 필수 지적 0건.** 초도 HIGH를 해소했다. 이 결과는 해당 후보로 새 승인·발급 조건을 검토할 기술적 근거다. 실제 발급, 자격증명 인계, 유료 API 요청과 실응답 품질은 이번 검수에서 미실행이다. 누적 17 POST, 추정액 600 microUSD, UNKNOWN 보류 230,884 microUSD, 누적 노출 231,484 microUSD를 유지한다.

후보 매니페스트 SHA-256은 `7f200137963397b79eaeb62a6d57150cc2b5c42e30ad0a1e0055526011dcd2af`이다. 121개 항목의 실제 바이트, 조상 26개, 작업 전 보존 항목 33개를 각각 대조했다. [재작업 후보 매니페스트](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/candidate-source.sha256) · [보존 항목](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/before.json)

- `start`는 무키 JVM에서 Flyway 로더를 검사하고 Java 마이그레이션 클래스 3개, SQL 11개, 스키마 1개의 경로와 내용으로 SHA-256을 만든다. 부모는 지정한 단일 성공 사례의 JUnit XML에서 출력 해시 하나를 읽는다. 부모가 디스크에서 다시 계산한 값과 일치해야 키 공급자를 호출하며, 자식 프로세스 생성 직전에도 출력 집합을 확인한다. 실제 평가 JVM은 전달받은 해시를 확인한 다음 MySQL을 시작한다. [JVM 출력 집합 232–263행](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java) · [키 인계 25–40행](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/supply-key-and-run.py) · [평가 기동 119–137행](../../../backend/src/test/java/com/project/backend_api/ax/AxMetadataRecoveryLiveEvaluationTest.java)
- `run`은 `test --rerun`만 강제하고 `compileJava`, `processResources`, `compileTestJava`, `processTestResources`를 제외한다. 키 인계 뒤의 소스 변경을 다시 컴파일하던 초도 후보의 경로를 제거했다. 부모가 확인한 세 클래스의 바이트도 최종 해시에 포함된다. 디스크에서 독립 계산한 15개 입력 해시는 `694d9623edba96781012b7c87ad048d11d23079d3d3ee80739e63289bc9c5078`이며 실제 JVM 단위 테스트의 출력과 일치했다. [실행 명령 290–310행](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py) · [단위 테스트 XML](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/junit/TEST-com.project.backend_api.ax.model.AxMetadataRecoveryTest.xml)
- 타깃 JUnit **31/31 PASS**. 단위 11건, MySQL 15건, 로컬 M1 5건의 원시 XML SHA-256과 개별 testcase 수가 실행 기록과 일치했다. 실패·오류·스킵 각 0, Gradle 종료 0이다. Python 래퍼 **25/25 모의 PASS**. 클래스 바이트 변경, JVM 해시 누락·불일치는 키 공급자 호출 0회였다. 패키지 경로와 디렉터리 배치가 다른 Java 소스 추가 사례는 재컴파일이 제외된 모의 명령을 검사했다. [원시 XML](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/junit/) · [종료 코드와 XML 해시](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/verification.json) · [래퍼 모의검사](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/wrapper-probes.json)

- 실제 `run`의 Gradle `--dry-run`에는 `classes`, `testClasses`, `test`만 나타났다. 같은 네 작업 제외 옵션을 사용한 로컬 M1 재실행은 `test` 작업 한 개를 실행하고 14초 만에 종료 0으로 끝났다. 원시 XML의 단일 사례가 PASS였으며 해시는 `43de15fc823f275d3b50110568893f6b25358c9838bf77707f0ced7b2d488632`였다. 기준 수량 1·매출 700, 루프백 요청 7회·도구 결과 7건, 추가 집계 0·원시 행 8개를 확인했다. 이 재실행은 위 31건에 포함된 사례이며 실행 전후 15개 출력의 해시가 같았다. [Gradle 작업 그래프](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/no-build-dry-run.json) · [재실행 기록](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/no-build-result.json) · [원시 XML](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/rework1/no-build-junit/TEST-com.project.backend_api.ax.AxMetadataRecoveryLiveEvaluationTest.xml)

## 최초 후보 판정

**FAIL · 키 인계 전 실행 입력 검증에 HIGH 1건이 남았다.** 기준 커밋은 `a1f4ca0`이며, 121개 파일 매니페스트의 SHA-256은 `014d4e88f0c61c6cf28467e0a6e3564077d45dc47542f359a7cac8e19d2c9bbb`이다. 이번 후보의 실제 발급과 유료 재평가는 BLOCKED다. [후보 매니페스트](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/candidate-source.sha256)

**HIGH · 키를 전달한 뒤 Gradle이 실행 입력을 다시 빌드한다.** `authorized_run` 30–38행은 무키 `start`가 끝나면 그때의 소스·출력을 확인하고 키 공급자를 호출한다. `invoke` 279–293행은 키를 자식 환경에 넣고 `run`에서도 `test --rerun-tasks`를 실행한다. 두 번째 빌드는 테스트 의존 작업과 함께 실행 입력을 다시 조립한다. `preflight` 120–149행과 175–180행은 지정된 경로·해시와 직전 빌드 출력만 본다. 예를 들어 무키 빌드 뒤 패키지 선언과 디렉터리 배치가 다른 Java 소스가 테스트 소스 집합에 추가되면, 이미 저장된 변경도 이 단계의 경로 검사에서 빠질 수 있다. 새 출력에서 검사가 작동해도 부모는 이미 키를 읽어 Gradle에 전달했다. 이는 호출 순서와 빌드 입력에 대한 정적 판정이다. 현재 키 유출이나 유료 요청이 발생했다는 관측은 없다. [키 인계](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/supply-key-and-run.py) · [입력 검증과 Gradle 호출](../../../tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py) · [Gradle 재실행 옵션](https://docs.gradle.org/current/userguide/command_line_interface.html#sec:rerun_tasks) · [JDK 21 컴파일 입력과 출력 디렉터리](https://docs.oracle.com/en/java/javase/21/docs/specs/man/javac.html#configuring-a-compilation)

**수정 인수 기준.** 키를 받는 평가 프로세스가 검증된 실행 입력을 그대로 사용하도록 한다. 예를 들어 실제 평가 JVM을 무키로 기동하고 최종 클래스패스 검증이 성공한 뒤에만 해당 프로세스에 키를 인계할 수 있다. 무키 빌드와 평가 기동 사이에 입력이 달라지는 경우를 합성 자격증명으로 검증하고, 거절 경로의 키 공급자 호출과 공급자 요청이 모두 0인지 확인한다.

## 독립 대조 결과

- JVM은 Flyway가 반환한 로더에서 두 migration 디렉터리와 허용 파일을 대조하고, SQL·스키마 복사본의 해시와 V4 로더의 스키마 URL까지 검사한다. Java 클래스는 이름·실제 URL·정규 파일 여부를 검사한다. 실제 fixture는 같은 기본 Flyway 설정으로 migrate를 실행한다. [JVM 검사 216–248행](../../../backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java) · [fixture 50–53행](../../../backend/src/test/java/com/project/backend_api/ax/AxPairedSalesDatabase.java)
- JUnit 원시 XML에서 testcase **30/30 PASS**를 직접 셌다. 실패·오류·스킵은 각각 0이다. 단위 10건 중 새 세 사례는 중첩 Java 출력, 중첩 SQL, 내용이 같은 중복 스키마를 검사했다. MySQL 15건, 로컬 M1 5건이 통과했다. M1 정상 사례의 기준 수량 1·매출 700, 루프백 요청 7회·도구 결과 7건, 추가 집계 0·원시 행 8개를 확인했다. Gradle 종료 코드는 0이다. [원본 XML 3개](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/initial-junit/) · [검증 명령과 종료 코드](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/initial-result.json)

| 원시 XML 제품군 | 사례 수 | SHA-256 |
| --- | ---: | --- |
| AxMetadataRecoveryTest | 10 | `23121fde298be5c8870ff740774ce033df071be6ddcb4ed723b7773069bdb5cc` |
| AxMetadataRecoveryMySqlTest | 15 | `0b89423f508c74ebdb4fcffa31d29a696ffd26c80efb5c9b2fb0a1f46c22ee5d` |
| AxMetadataRecoveryLiveEvaluationTest | 5 | `9453c97ca02425d4f6fe3c3efc66a29cf36c6f7272a62916e9fe97e450f8b59f` |

- Python 래퍼 모의검사 21건이 PASS다. 추가 테스트 입력·중복 스키마와 대상 출력 변조의 거절 사례는 키 읽기 0이다. 이 검사는 Gradle 자식을 대체했고, 실제 공급자 POST는 0이다. [실행 목록](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/wrapper-probes.json) · [모의검사 조립](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/wrapper-probes.py)
- 후보 121/121, 조상 26/26, 작업 전 보존 항목 33/33의 SHA-256이 일치했다. 직전 후보에서 바뀐 매니페스트 항목은 Java 검증기·단위 테스트·Python 래퍼 세 파일이다. 과거 17 POST 중 추정액 600 microUSD와 UNKNOWN 보류 230,884 microUSD를 합한 노출은 231,484 microUSD다. 기존 검수 2/2 BLOCKED와 신규 후보 판정은 각 기록에 보존한다. 이번 검수에서 실제 prepare, 키 인계와 유료 호출, 운영 배포는 미실행이다. [작업 전 기록](../../../tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/before.json) · [기존 검수](M2_METADATA_RECOVERY_REVIEW.md)
