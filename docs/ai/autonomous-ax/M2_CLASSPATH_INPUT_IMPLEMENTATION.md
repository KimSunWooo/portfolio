# M2 테스트 클래스패스 입력과 검증 출력 인계

2026-12-14 · 기준 `feat/autonomous-ax-m1` / `a1f4ca0` 이후 별도 후속 작업이다. 사용자의 커밋·푸시 요청으로 이전 상태47파일을 `a1f4ca0`에 보존하고 GitHub 작업 브랜치의 같은 SHA를 확인한 뒤 착수했다. main 반영과 운영 배포는 하지 않았다. **이번 후속은 독립 검수 LOCAL_SCOPE PASS로 완료했으며 실제 발급·키 인계·유료 재평가는 NOT_TESTED다.** 이전 metadata recovery의 최종2/2 BLOCKED 및 모든 검수 이력은 변경하지 않는다.

## 문제와 보완

이전 실행 입력 검사는 main의 Flyway migration과 schema15개만 결속했다. 실제 Gradle test의 Flyway loader가 test 클래스패스에서 발견하는 새 입력이나 동명 schema를 키 인계 전에 차단하는 계약이 남았다. 새 후속은 이 경계만 보완하며 기존 매출 집계·M1·Chat/RAG·운영 연결은 바꾸지 않는다.

Python은 테스트 Java·리소스의 migration과 동명 schema 추가를 거절한다. JVM은 실제 fixture와 같은 Flyway 기본 loader에서 migration 디렉터리와 파일 집합, SQL·스키마 digest, Java migration 클래스 위치와 단일 schema URL을 확인한다. 공유 MySQL fixture의 기본 Flyway 동작을 바꾸지 않는다.

초도30/30과 모의21건은 통과했지만 독립 검수에서 무키 start 이후 key-bearing Gradle이 다시 컴파일하여 입력을 재조립할 수 있다는 HIGH1건을 확인했다. 1차 재작업은 무키 start JVM이 검증한 Java3·SQL11·schema1의 출력 바이트 집합 해시를 JUnit stdout으로 인계하고, Python이 키 공급과 실행 인계 전에 대조하도록 했다. run은 `--rerun`과 `-x compileJava -x processResources -x compileTestJava -x processTestResources`를 사용하여 검증한 출력을 재생성하지 않는다. run JVM도 fixture 생성 전에 같은 해시를 확인한다.

이는 검증된 신뢰 PM의 격리 실행기 계약이며, 동일 UID 공격자의 모든 프로세스·파일 조작을 막는 OS sandbox로 확대하지 않는다. 실제 키 인계나 공급자 응답 성공을 시험했다는 의미도 아니다.

## 변경 파일

- `backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java`: 소스/실제 loader/실행 출력 검증.
- `backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryTest.java`: 테스트 migration·중복 schema·출력 인계 반례.
- `backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecovery.java`: 검증한 fixture 출력 digest 인계·대조.
- `backend/src/test/java/com/project/backend_api/ax/AxMetadataRecoveryLiveEvaluationTest.java`: 무키 start의 digest 증거 및 run 진입 전 대조.
- `tmp/work-comparisons/2026-12-13-ax-metadata-recovery/recovery.py`, `supply-key-and-run.py`: 시작 검증과 재빌드 제외 명령·키 공급 전 출력 대조.

두 Python 실행기는 기존 `tmp/` Git ignore 범위다. 이번 후속 Java·문서 변경도 최초 보존 커밋 이후 작업 트리의 변경이며 재커밋하지 않았다. 이 실행기를 GitHub의 독립 실행 가능한 패키지로 제공했다고 보고하지 않는다. 실제 유료 진입점과 증거는 로컬에 남는다. 이전 소스121 매니페스트 파일은 역사 기록으로 그대로 두고 새 후보 매니페스트를 별도로 저장한다.

## 검증 근거

최종 후보는 121개, SHA-256 `7f200137963397b79eaeb62a6d57150cc2b5c42e30ad0a1e0055526011dcd2af`다. 초도 대비 지정6개 파일만 변경됐으며 부모 증거26개·metadata동결4개·이전 검수/config는 보존한다. 변경 영향이 없는 다른 기존 회귀를 재실행하거나 결과를 중복 합산하지 않는다.

| 항목 | 결과 |
| --- | --- |
| 초도 JVM/MySQL/M1 | 3suite30/30, 실패·오류·skip0·Gradle0/1m4s. 독립HIGH1건으로FAIL |
| 1차 재작업 JVM/MySQL/M1 | 3suite31/31, 실패·오류·skip0·Gradle0/58s. `rework1/verification.json`, `junit/` |
| Python | 초도21건·재작업25건 모의PASS. 실제 provider나 실제 비밀키 인계와 구분 |
| 실제 run 명령 dry-run | Gradle0/4s, classes/testClasses/test만 SKIPPED, 컴파일·리소스 재생성 없음. 실행 자체는 수행하지 않은 그래프 확인 |
| 재빌드 없는 실제 로컬 M1 | 1/1·Gradle0/14s, test action1개만 실행. 기준1/700, loopback wire7/tool7/추가집계0·8행. 31건에 포함된 시나리오의 다른 실행 방식이며 합산하지 않음 |
| 독립 재검수 | 재작업1/2 PASS·열린필수지적0. 원시31건·모의25건·출력해시·무빌드그래프/실제실행 직접대조 |
| 실제 발급·키 인계·공급자 | NOT_TESTED, 이번 새prepare/실제키읽기/유료POST0 |

원시 자료는 `tmp/work-comparisons/2026-12-14-ax-classpath-input-validation/`에 둔다. 이전 로컬116건·metadata27건·독립47단언은 각각의 원본 범위에 적용되며 이번31건과 합산하지 않는다.

## 로컬 서버 실행과 중지

추가 요청으로 기존 격리 MySQL3307과 Redis6380을 사용해 Next3000/Spring8080을 loopback에서 기동했다. 비어 있는 `portfolio_verify`에 기존 V1–V14가 적용됐고 홈·상품·이력 API200, CORS 및 비로그인 관리자403을 확인했다. 운영 `.env`를 로드하거나 유료 모델 키를 전달하지 않았다. AX 기본 비활성을 유지했다. 후속 `서버중지` 요청으로 프런트·백엔드·Redis를 중지하고 포트3000/8080/6380 해제를 확인했다. 기존 MySQL은 유지했다. `local-server-check.json`에 시점과 관측값을 보존한다.

## 비용·한계·다음 절차

누적17POST, 기존16건 추정600microUSD와 이전UNKNOWN 예약230884microUSD를 보존한다. 누적 예산 노출231484microUSD·승인500000microUSD이며, 새 전체예산을 발급하거나 UNKNOWN의 actual/usage binding을0으로 바꾸지 않는다. 청구서 확정액은미확인이다. 이번 작업의 신규 유료 요청은0건이다.

독립 검수 후에도 실제 공급자 호환·typed 업무 정확도·성공 지연·운영 승격은 별도다. 후속 실제 평가를 하려면 새 동결 명세·가격·동의·잔여cap·단일 발급/시작권을 검수된 출력과 결속해야 한다. 이전 만료 파일을 연장하거나 표식/원장을 삭제하지 않는다. 예산상 최대7회는 회귀1+기존미실행typed6 범위이며 일반 독립 질문 품질로 확대하지 않는다. h11 품질FAIL과 운영 보류는 유지하고 M3를 선행 구현하지 않는다.

[독립 검수](M2_CLASSPATH_INPUT_REVIEW.md) · [작업 상태](../orchestration/tasks/AUTONOMOUS_AX_M2_CLASSPATH_INPUT_VALIDATION.md)

최종 독립검수 SHA-256: `e713c32f4490fb9a31f6673ba1ed5d27e96dcbfd477542611fbefa6bfd75db95`. PM의 `pm-integrity.json`에서 후보121 및 이전33개 자료, 애플리케이션 소스 무변경을 확인했다. 원시시험 임시컨테이너는 종료됐고 사용자가중지한3000/8080/6380은중지상태다. 코드·검수·명령·결과·후속조건을 `implementation-and-verification.txt`에 통합했다.

## Git 보존 후속

사용자의 커밋·푸시 요청으로 동일 검증 후보의 Java4개와 관련 문서를 작업 브랜치의 별도 커밋 대상으로 확정했다. Git ignore인 Python2개는 [검수 소스 TXT](evidence/classpath-input-scripts.txt)에 원본 경로·SHA·전체 바이트를 보존한다. 실제키·운영.env·기존원장/발급자료는 포함하지 않는다. 이전 본문의 미커밋 설명은 검증 종료 당시 상태이며 이 후속 요청과 구분한다. 사용자 `.codex/config.toml`은 커밋에서 제외하고 그대로 보존한다. main반영·배포는 수행하지 않는다.
