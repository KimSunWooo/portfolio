# 검증 기록과 실행 방법

## 2026-12-18 AX main CI/CD 복구 검증

집중, 전체 회귀, 빌드, GitHub Actions 및 배포 후 관측값은 [복구 검증 원본](autonomous-ax/MAIN_CICD_REPAIR.md)을 참조한다.

## 2026-12-14 main 통합 사전 검증

원격 main `05b2a25` 대비 AX `d5bbd4d`는 격리 스키마 전진·구버전 복귀, AX off 기존 브라우저 12/12, AI Compose 및 배포 검사 29건 PASS다. 전체 백엔드의 마이그레이션 이력 단언 3건, 깨끗한 체크아웃 AX 증거 입력 누락, PR 브라우저 목록 불일치로 독립 검수 FAIL 및 통합 보류다. [브랜치별 판정과 실행 근거](autonomous-ax/MAIN_INTEGRATION_AUDIT.md)

## 2026-12-14 TECH 게시 및 코퍼스 보존

독립초안검수PASS·인증POST4건201·공개재조회본문/TECH필드/상태/발행일일치·목록42→46·기존목록필드불변·페이지4주소200·세션종료200. 실제브라우저시각검증/검색색인·성능·신규모델평가는NOT_TESTED다. [실행영수증·한계·원문hash](autonomous-ax/TROUBLESHOOTING_PUBLICATION.md)

## 2026-12-14 클래스패스 입력 검증 후속

키 전달 뒤 재빌드하던 경계를 제거하고 검증한15개 Flyway출력의digest를무키start→Python키공급전→실행JVM에인계했다. 변경영향31/31·모의25/25, 실제run명령dry-run과재빌드없는M1 local1/1을확인했고 독립재작업1/2 LOCAL_SCOPE PASS다. 실제prepare/키인계/유료POST0이며 기존UNKNOWN전액예약·누적0.50달러한도를보존한다. 이전2/2BLOCKED검수는별도역사로유지한다. [최종변경·명령·원시근거·한계](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md) · [독립검수](autonomous-ax/M2_CLASSPATH_INPUT_REVIEW.md)

## 2026-12-13 metadata 복구 · 로컬PASS / 최종 게이트BLOCKED

최종13suite116/116·실패/오류/skip0·Gradle0, Python래퍼16건모의PASS다. metadata27건과 독립parser47개 단언은 별도 범위이며 중복 합산하지 않는다. 금융초도104→재작업113→최종116의 원시XML·후보별SHA를 보존했다. 최종 독립검수에서는 Gradle test 클래스패스의 추가Flyway입력 검사가 미충족이라 필수1건이 남았다. 재작업2/2를 소진하여 실제prepare/key/paid0, 실응답·업무정확도/성공지연은NOT_TESTED다. 과거17POST·600microUSD추정+230884UNKNOWN예약을 유지한다. [명령·원시증거·판정](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md) · [독립검수](autonomous-ax/M2_METADATA_RECOVERY_REVIEW.md)

## 2026-12-13 후속 실행권·실제 스모크

**로컬PASS:** 마지막10suite87/87·실패/오류/skip0/Gradle0·독립안전성PASS,모의wrapper12건. **실제FAIL/BLOCKED:** prepare0/PASS 뒤 run1/FAIL,첫baseline수량1/700일치·MODEL_RESPONSE_FIELDS·POST1/read0·나머지7NOT_TESTED/8행보존. 지문2개가frequency_penalty/presence_penalty후보와일치했다. 신규실사용량/청구액NULL,기존600추정+230884예약=노출231484micro<=500000. 원본6/config/source101불변·gate차단·Docker잔존0을대조했다. 품질/성공성능/운영NOT_TESTED. [명령·raw·독립대조](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md)

## 2026-12-13 Responses 호환성 후속 회귀

`1b163d8` 위 후보의6개 관련 스위트 **60/60 PASS·실패/오류/스킵0**, source manifest3파일·기존 승인 증거6파일·V12–V14/fixture 불변을 PM이 원시 결과로 대조했다. 초기 개발 실행59/60의 fixture ID 오기 실패는 별도 보존했다. 독립 검수 LOCAL_SCOPE PASS이며, 실제 provider 재평가는 NOT_TESTED·실행 gate BLOCKED·추가 유료0이다. 명령/종료 코드/원시 근거와 검수 결과는 [후속 원본](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md)에 관리한다.

## 2026-12-13 M2 실제 API·합성 MySQL 평가

- **PASS — 로컬 안전성:** 최종54/54·실패/오류/스킵0, 소스동일M1/접수26은직전78/78근거재사용. 최초6건FAIL→1차R1/R5잔여→2차local paid-readiness PASS. 실행manifest291파일을동결했다.
- **PASS — 실제 fixture/안전 실행:** one-time prepare/run 각각종료0. 전체20case·동일snapshot·추가집계0·차단4requests/read0·16정산·hold/debt0을확인했다.
- **FAIL / BLOCKED — 실제 연동:** 유효16개모두 `MODEL_RESPONSE_FIELDS`, 도구읽기/결과0. 통과4는사전차단뿐이며모델정확도4/20으로보고하지않는다. 실제어떤미지원키였는지는원문미보관으로미확정이다.
- **NOT_TESTED:** 모델인자/업무정확도·성공workflow성능/절감률·운영승격. 에러응답시간이나CLI0을품질PASS로승격하지않았다.
- **실측 usage / 환산:** input2928/output600, cache/write/reasoning0. 공식단가원값USD0.0005928, 요청별micro-USD올림원장USD0.000600. provider청구서금액NULL. 사용자누적상한USD0.50이내,추가유료호출0·실행코드불변·컨테이너잔존0.

명령·원시JUnit/20개행·원장/독립검수는 [M2 실평가 원본](autonomous-ax/M2_LIVE_IMPLEMENTATION.md)에 연결한다. 이미노출된이fixture는후속회귀자료이며새독립품질평가로재사용하지않는다.

## 2026-12-13 Autonomous AX M2 로컬 시험

- **PASS — 실행:** 마지막 수정 타깃36/36(모델unit6·MySQL16·접수migration1·HTTP13), 실패·오류·스킵0. 소스가 같은 기존 문법5·M1 13·구매26·DEMO4·Chat6의54건은 앞선88/88 원시 회귀에서 재사용했다. 과거80/80·88/88 및 마지막36/36을 합산하지 않는다.
- **PASS — 프런트:** 타입·변경lint·Node6, 기본Next빌드, 합성브라우저22/22·실제HTTP/MySQL/worker/Next1/1. 실제 브라우저와 backend 지원fixture는 같은 흐름이다. 두 새fixture의 정상연동 관측을 독립 모델 품질표본으로 세지 않는다.
- **PASS — 최종 독립 검수:** 최초R1–R7 FAIL→1차R1/R5 잔여FAIL→마지막2차PASS. 원시JUnit·파일SHA·전용Docker잔존0을대조했고열린필수지적0이다.
- **BLOCKED/NOT_TESTED:** 실제provider/모델 품질·비용·p95·paired비교, 모델-실DB oracle 직접연결, 운영migration/rollback·장애전환·지속부하·절감률. h11품질FAIL·운영보류 유지.

명령·분모·초기 실패·변경별 근거는 [M2 원본](autonomous-ax/M2_IMPLEMENTATION.md), 독립 판정은 [검수 원본](autonomous-ax/M2_REVIEW.md)에 관리한다.

## 2026-12-13 Autonomous AX M1 구현·격리 검증

- **PASS:** 최종 백엔드50/50(AX MySQL13·실 브라우저 지원1·기존 구매/Chat36), 실패·오류·스킵0. 물리 구매 SQL2개와 공유2슬롯의 drain, 별도 JVM 종료137→새 JVM 종료0·checkpoint 재사용, 인가·중복·실패 경계를 확인했다.
- **PASS:** 합성 Playwright10/10·실제 HTTP→MySQL→worker→Next1/1, 프런트 타입/변경lint/Node6·기본 Next build. 실제 브라우저와 backend fixture는 같은 흐름이다.
- **PASS:** 별도 Reviewer의 최초 FAIL5건을1차 재작업 후 종결했다. 초기 JVM 하네스 실패와 과거 실행도 보존한다.
- **NOT_TESTED:** 운영 migration/rollback·네트워크 분할/DB failover·지속부하 p50/p95. 전체 저장소 테스트를 전부 실행했다는 의미가 아니다. 기존 h11 품질 FAIL·운영 보류 유지.

명령·분모·실행 로그·manifest·미검증 환경은 [M1 검증 원본](autonomous-ax/M1_IMPLEMENTATION.md#실제-검증-결과), 독립 판정은 [구현 검수](autonomous-ax/M1_REVIEW.md)에 한 번 기록한다. 아래 설계 정적 검수의 NOT_TESTED는 설계 단계 당시의 기록이다.

## Autonomous AX 설계 정적 검수

- **PASS — 문서/설계:** 기준 `05b2a25`, 설계 v3 SHA256 `8b0fd093cd5bdc991f86b1f0998fc569dd5ea7057fd1a894b640bd523e6bec00`. Inspector의 코드·과거 근거 조사, Architect의17절·Mermaid4·JSON3·도구8·세 업무별8시나리오 정적 검사, 별도 Reviewer의 R1–R6 반례 대조와17항목 최종 coverage를 확인했다. 검수자의 정적 명령 종료0이며 수정2회 후 설계 PASS다.
- **NOT_TESTED:** 실제 앱·SQL·모델·GPU·예산 경쟁·복구·보안·부하·운영 검증 및 도식 렌더링. 실행 순서를 이용한 설계 반례 검수는 실제 장애 시험이 아니다. 제안 수치·비용/절감 효과를 실측값으로 보고하지 않는다.
- 기존 h11의 음성 오출처6/12 품질 FAIL·운영 보류는 유효하다. 신규 검색 품질 평가나 운영 확인을 재실행하지 않았다.

정적 명령·수정 인수 기준·미해결 가정은 [독립 검수 원본](autonomous-ax/REVIEW.md), 구현 단계별 완료 조건은 [상세 설계](autonomous-ax/DESIGN.md)를 따른다.

## 2026-12-08 h11 보완·신규 독립 평가 (12월 12일 문서 반영)

- **PASS — 구현 검증:** 기준 `9f125a1` 위 미커밋 후보. 당시 bootJar와 검색 관련3개 테스트 클래스17건, 기본 꺼짐·verify 명시 활성화·prod 및 verify+prod 차단을 확인했다. 별도 Reviewer가 코드·입력/후보 해시와 결과를 대조했다.
- **PASS — 평가 실행:** 실제 E5·Qdrant와 Spring MockMvc/합성 저장소·트랜잭션으로 개발·노출·신규 세트 각각60문항×3모드, 총540개 응답을 수집했다. 누락·중복·폴백0, h11 정답303은2위로 복구됐다. 과거 원시 진단 대조는 기존 각36/60문항에 한정된다.
- **FAIL — 신규 독립 품질:** 직접12/12·조사12/12·의미Hit@3 24/24·MRR47/48은 유지됐고 의미 비정답쌍45→43이지만, 음성 오출처6/12로 절대 기준0/12를 위반했다. 미수록 조치 질문6개 모두 오출처를 반환했다. 운영 반영 보류.
- **NOT_TESTED:** 실제 TCP HTTP·MySQL·운영 인증·반복/동시 부하·운영 질문 대표성. 오늘은 자료를 확인해 문서에 반영했으며 검색/테스트를 재실행하지 않았다.

실행 명령·동결 순서·원시 결과 위치와 한계는 [단일 평가 원본](hybrid-h11-independent-evaluation.md)을 따른다. 수집/채점 종료0을 품질 PASS로 해석하지 않는다.

## 2026-12-07 격리 TECH 검색 후보 진단

- **PASS** · `1ea9360` 위 작업 트리. Java 21 `javac`로 백엔드 전체 소스와 관련 테스트를 컴파일하고, 저장된 Gradle 의존성의 JUnit Platform Launcher로 5개 테스트 클래스 25건을 실행했다. 실패·건너뜀 0건이다. 대상은 `TechRetrievalServiceTest`, `AdminAiSearchVerificationControllerTest`, `TechPostSearchServiceTest`, `AdminAiChatServiceTest`, `AdminAccessWebTest`다.
- **PASS** · MVC 기본 요청에서 진단 필드 생략과 응답 호환, 진단 선택 시의 응답을 확인했다. 서비스 테스트에서 진단 설정에 따른 최종 순위 일치, 후보 제외 사유, 진단 20건 상한, 벡터 실패 시 하이브리드의 키워드 폴백을 확인했다. 관리 권한 회귀와 DB 관리자 권한 재확인 실패 경로도 통과했다.
- **FAIL** · 오프라인 Gradle 실행은 샌드박스에서 파일 잠금에 필요한 로컬 네트워크 주소를 찾지 못해 종료 코드 1로 종료했다. 테스트 실행 전 발생한 오류다.
- **NOT RUN** · Gradle 전체 테스트·패키징, 격리 MySQL·Qdrant 실제 연결, 운영 검증. 검색 점수와 순위 기준에 변경이 없어 기존 60문항과 부하 평가는 재실행하지 않았다.

## 2026-12-07 오케스트레이션 2차 실사용 검증

역할별 실제 Codex sandbox fixture, 프로세스 중단·재개·동시성·독립 재작업 fixture, 실제 ChatGPT 기반 A/B/C 3조건의 사용량·정확한 결과 파일을 확인했다. 접두어/동적 프로필/JSONL 사용량과 새 검수 이력은 [2차 단일 원본](orchestration/PHASE2.md)에 있다. VS Code 직접 입력·실 provider 장애·OmniRoute 실연동과 실제 운영 작업은 통과했다고 보고하지 않는다.

## 2026-12-07 프로젝트 로컬 오케스트레이션

offline 회귀 29건, 실제 5역할 모델·도구·독립 세션과 마지막 fixture 경계 검수 PASS를 확인했다. 전역 설정/App Studio/기존 Combo 및 서비스 소스 불변을 대조했다. OmniRoute 실연동은 BLOCKED이며 IDE 전체 입력·실 provider fallback 등은 NOT_TESTED다. 실행 명령·종료코드·근거 위치와 초기 FAIL/재작업/재개 이력은 [단일 검증 원본](orchestration/VALIDATION.md)을 따른다. 애플리케이션 회귀·운영 재배포는 이 설정 작업에서 수행하지 않았다.

PASS와 FAIL은 실행 결과다. NOT RUN은 해당 환경과 기준에서 실행하지 않은 확인 항목이다. 이 문서의 과거 CI 성공은 연결한 SHA·실행에 적용된다.

## 2026-12-04 CMS 기반 랜딩 개편

`48435d2` 위 작업 트리에서 구현·검증한 뒤 `255322d`로 커밋하고 `acfb170`으로 main 반영·배포했다. 사용자 승인으로 환경변수 관리자 계정을 실제 로그인 화면에서 입력한 뒤 로컬 새 관리자 UI를 통해 운영 CMS에 프로필 소개와 소개글 4건(id 2–5, 순서 101–104)을 저장했다. 원문·측정 조건·한계는 DB 콘텐츠이며 하드코딩하지 않았다. 기존 소개글 id 1 및 프로필의 나머지 업무 필드는 유지했다(updatedAt은 저장 시 갱신).

- PASS · UI 저장 후 공개 API 재조회에서 제목·메타데이터·본문 일치. 기존 소개글 보존.
- PASS · 프로덕션 빌드에서 성과 → 트러블슈팅 → LLM → 캐시 → 프로젝트 → 기술·경력·학력·소개 순서, 해시 링크 같은 탭 이동, 1440/768/390/360px 가로 넘침 없음.
- PASS · 수정된 기존 Playwright `home shows` 검사 1건. 실제 운영 CMS를 사용하는 로컬 화면에서 제목·영역·데모 링크와 쇼핑몰 이동을 확인했다. CI의 빈 CMS에서는 섹션 미등록 동작을 확인한다.
- PASS · 실제 관리자 UI에서 내용 없는 새 홈 글 저장을 시도했을 때 오류를 표시하고 소개글 POST를 0회 유지했다. 검증 세션의 로그아웃 HTTP 200을 확인했다. 자동화의 로그아웃·브라우저 종료 경합은 종료 처리 보완 후 재검증했다.
- PASS · lint 오류0/기존 경고20, typecheck, Node 테스트 파일5개(메타데이터 왕복·기존 소개·빈 글 제외 포함), production build. 별도 프런트 리뷰 보완 완료.
- PASS · 운영 `acfb170` 자동 배포의 CI/CD 5개 작업 모두 성공. 실제 공개 홈·상품 API HTTP 200, 새 CMS 섹션 순서·제목·같은 탭 해시 이동, 1440/768/390/360px 가로 넘침 없음. 관리자 로그인 후 새 위치 선택 편집기와 로그아웃 HTTP 200을 확인했다. 이 검증에서 콘텐츠는 변경하지 않았다.
- PASS · 실행 중 프런트·Green 백엔드 이미지 SHA가 `acfb170`으로 일치하고 Nginx는 8082로 라우팅했다. Redis 컨테이너 ID·`portfolio_redis-data:/data` 보존과 `PONG`을 확인했다. DB 마이그레이션 추가와 운영 벡터 활성화는 없다. [배포 기록](DEPLOYMENT.md#2026-12-04-cms-랜딩-개편-운영-배포)

기록과 DB 콘텐츠 백업·작성본·반응형 캡처는 로컬 `tmp/work-comparisons/2026-12-04-landing-cms-content/`에 있다. 관리자 토큰·비밀번호는 저장하지 않았다. CMS 복구가 필요하면 `resume-before.json`의 원문을 관리자 UI에서 복원하고 새 글 id 2–5를 개별 삭제한다(실행하지 않음).

운영 확인의 구조화된 결과와 익명 화면 캡처는 로컬 `tmp/work-comparisons/2026-12-04-landing-production-deployment/`에 보관했다. 운영 검증 시각은 KST 2026-12-04 19:05경이다.

## 2026-12-04 독립 질문·반복 부하 검증

기준 검색 코드는 `48435d2`이며 실행기와 독립 세트 생성기는 그 위 작업 트리다. 모델 리비전을 복원한 뒤 기존 26문항의 HTTP 순위와 권한·데이터 변경·Qdrant 장애 검증을 재실행하여 PASS를 확인했다. 결과는 로컬 `tmp/work-comparisons/2026-12-04-hybrid-api-regression/`에 있다.

독립 사건 12건·질문 60건은 결과 조회 전에 별도 판정자가 정답·중복·입력 해시·JAR 해시를 확인했다. v1은 실행하지 않았으며, 음성을 인접 코드 6개와 미수록 해결책 6개로 보완한 v2를 최초 실행했다. 실행 전 임계값·RRF·품질 기준과 부하 목표를 고정했다. 결과를 보고 검색 규칙을 바꾸지 않았다.

| 관측 | 키워드 | 벡터 | 하이브리드 |
| --- | --- | --- | --- |
| 식별자·조사 적중 | 24/24 | 19/24 | 24/24 |
| 의미 질문 Hit@3 | 11/24 | 20/24 | 21/24 |
| 의미 질문 MRR@3 | 0.4167 | 0.7639 | 0.7847 |
| 음성 오출처 | 3/12 | 0/12 | 3/12 |
| 의미 질문 중 비정답 출처 포함 | 12/24 | 7/24 | 13/24 |

사전 비교 품질 기준은 PASS지만 하이브리드에도 음성 오출처와 비정답 후보가 남는다. 운영 전체 분포를 대표하지 않는 합성 세트이며 조사는 ‘에 대해 알려줘’ 형태만 검사했다. 운영 도입 완료나 모든 출처의 정확성을 뜻하지 않는다.

부하 조건은 60문항 × 3모드 × 30회 × 동시성 1·4, 총 10,800회다. 예열 2라운드 뒤 시드로 순서를 섞었으며 동시성은 세 모드를 섞은 전체 HTTP 작업자 수다. 전용 모드만으로 동시성 4를 채운 부하와는 다르다. 모델 생성 시간을 제외한 검색 평가 API의 본문 수신까지 측정했다. 상세 p50/p95·오류·폴백·처리량과 환경은 로컬 `tmp/work-comparisons/2026-12-04-hybrid-api-independent-set-validation/`의 `summary.json`, `environment.json`, `load-c*.jsonl`에 보관한다. 실행 완료 판정과 수치는 같은 폴더의 `validation-report.txt`를 따른다.

운영 하이브리드 활성화는 NOT RUN. 검증 코드 자체는 `acfb170` 애플리케이션에 포함되어 배포됐으나 prod는 벡터 클라이언트와 평가 API를 등록하지 않고 기본 모드는 keyword다. 운영 색인 구성·동기화와 전체 deadline 등 미완료 사항은 유지한다.

부하 최종 판정 PASS: 모드별 1,800회씩, 동시성 1의 keyword/vector/hybrid p95는 각각 3.109/17.299/18.007ms, 동시성 4는 3.604/42.912/43.768ms다. 측정 10,800회의 오류·폴백·최초 응답 대비 순위 불일치는 0건이다. 전체 혼합 처리량은 각각 102.14/170.93 req/s다. 별도 검산자가 원시 응답과 사전 정답을 재채점하고 모든 요청 수·집계·p95를 대조해 PASS를 확인했다. 예열 360회의 개별 결과는 저장하지 않았으므로 무오류 주장은 측정 요청에 한정한다. worker별 시간에는 클라이언트 실행 대기열 대기가 포함되지 않는다.

배포 준비 검사도 수행했다. `./gradlew test bootJar --no-daemon`은 48개 스위트·188건, 실패/오류/건너뜀 0으로 PASS다. `bash ops/tests/run-deploy-checks.sh` PASS, 프런트 lint(오류0·기존 경고20), typecheck, Node 테스트4건, production build PASS다. 프런트 빌드는 샌드박스 내 첫 시도가 약5분간 완료되지 않아 중지했으며 제한 밖 재시도에서 성공했다. 운영 실제 배포·헬스체크와 운영 하이브리드 인프라 검증은 포함하지 않는다.

## 2026-12-04 격리 하이브리드 API 1차 검증

기준 `e6f9749` 위 미커밋 작업 트리다. 12월 3일 실행한 Spring verify HTTP 결과와 12월 4일 리뷰 보완 후 회귀 결과를 구분한다. 운영 배포는 수행하지 않았다.

- PASS · 합성 TECH 8건, 고정 26문항 × keyword/vector/hybrid = 78회 HTTP 요청. 하이브리드 반환 ID와 순위가 기존 오프라인 재현과 26/26 일치했다. keyword/vector는 모드 유지 여부를 검사했으며 별도 순위 일치 판정은 하지 않았다.
- PASS · 비인증·일반 회원 403, 잘못된 입력 400, Responses 스텁을 통한 기존 대화 API 출처, 원문 해시 변경·TECH 이탈·삭제 시 출처 제외, Qdrant 중단 시 hybrid 키워드 폴백 및 vector 503. 실제 E5·Qdrant·MySQL을 사용했고 답변 생성만 스텁이다.
- 원시 결과: 로컬 `tmp/work-comparisons/2026-12-03-hybrid-api-regression-attempt-2/{checks,http-results}.json`. 1차 실행은 DB를 유지한 백엔드 재생성 후 검증 계정 파일이 생성되지 않아 실패했다. 전용 임시 Compose를 재생성해 2차 실행을 완료했다.
- PASS · 최종 리뷰에서 관리자 DB 권한 조회 실패를 503으로 변환하고, 검증 계정 파일의 준비 확인을 추가했다. JAR 빌드 및 관련 테스트 22건, 실패·오류·건너뜀 0건. DB 오류와 관리자 역할 회수 시 검색을 호출하지 않는 단위 테스트를 포함한다.
- 실행 명령: `cd backend && ./gradlew bootJar test --tests '*TechRetrievalServiceTest' --tests '*TechPostSearchServiceTest' --tests '*AdminAiChatServiceTest' --tests '*AdminAccessWebTest' --tests '*AdminAiSearchVerificationControllerTest' --no-daemon`.
- NOT RUN · 최종 리뷰 보완 후 전체 HTTP 재실행 및 실제 MySQL 단절 시험. 재개 시 `/tmp`의 E5 모델 캐시와 실행 컨테이너가 없어 이전 HTTP 증거와 최신 단위 테스트를 분리해 기록한다.
- NOT RUN · 독립 60문항, 반복·동시성 부하 및 종단간 지연 합격 판정, 임베딩 장애·본문 지연, prod 프로필의 API 미등록 실행 검증. 78회의 단발 응답 시간은 성능 합격 근거로 사용하지 않는다.

후속 실행은 [구조 설계](hybrid-search-validation-design.md)를 따른다. 모델 리비전 검증, 후보별 제외 사유와 점수, 색인 세대 관리, 전체 요청 deadline은 아직 구현을 보완해야 한다. 현재 벡터 호출 1초와 DB 트랜잭션 1초 설정은 인증 DB 연결 대기까지 포함하는 전체 요청 상한이 아니다.

## 2026-12-03 하이브리드 API·독립 세트 검증 구조 설계

기준은 `e6f9749`이며 설계 문서는 그 위 작업 트리다. 현행 `AdminAiChatService`의 TECH 검색 호출과 관리자 인가·verify 설정을 대조하고 [검증 구조 설계](hybrid-search-validation-design.md)를 작성했다. 별도 사건 12건·질문 60건과 지연 목표는 첫 실행 전에 확정할 제안이다. 설계 당시 API 구현과 실행은 NOT RUN이며, 후속 API 검증은 위 12월 4일 절에 기록했다. 독립 세트 생성·해시 고정 및 실행은 아직 NOT RUN이다.

## 2026-12-03 TECH 벡터 DB 설계 검토

[설계 및 포트폴리오 사례](tech-vector-search-design.md)의 도입 근거를 고정 입력 해시와 키워드 검색 원시 측정으로 재검산했다(PASS). 설계 검토 당시 격리 벡터 검색 실측은 NOT RUN이며, 후속 결과는 하이브리드 검색 재현 절에 기록했다. 항목별 확인 결과와 후속 테스트 조건은 로컬 `tmp/work-comparisons/2026-12-03-tech-vector-database-design-validation/design-review.md`에 보관했다.

## 2026-12-03 TECH 하이브리드 검색 재현

- PASS · 고정 질문 26건의 원시 결과를 독립 재검산했다. 하이브리드 재현은 키워드 대비 Hit@3 19/22 → 21/22, 증상 재서술 5/8 → 7/8이었다. 식별자 14/14, 근거 없는 질문의 오출처 0/4를 유지했다.
- PASS · 저장 순위의 식별자 검사와 RRF 결합을 130,000회 실행했다. p50 1.723µs, p95 2.946µs로 관측했다. 상세 조건은 로컬 `tmp/work-comparisons/2026-12-03-tech-vector-search-isolated-evaluation/hybrid-performance-review.md`에 보관했다.
- NOT RUN · 하이브리드 통합 API의 종단간 지연과 독립 질문 세트 품질.

## 2026-12-03 TECH 키워드 검색 기준선 v1

- PASS · 기준 커밋 `f718225`. 합성 TECH 게시물 8건, 질문 26건과 정답 ID, 판정 기준의 SHA-256을 측정 전에 고정하고 검증했다. 상세 입력과 원시 측정은 Git 제외 경로 `tmp/work-comparisons/2026-12-03-tech-keyword-search-baseline/`에 보관했다.
- PASS · Java 21에서 현행 `TechPostSearchService.search`를 메모리 저장소와 함께 호출했다. 준비 2,600회 이후 측정 5,200회. Hit@3 전체 19/22, 정확 코드 7/7, 조사 결합 7/7, 의미 재서술 5/8. 전체 MRR@3 0.8636, 음성 오출처 0/4, 검색 호출 p50 7.75µs와 p95 19.93µs. 의미 질의 3건은 결과가 비었다.
- NOT RUN · DB·네트워크를 포함한 지연과 모델 응답 평가는 이번 검색 기준선에서 측정하지 않았다.

## 2026-12-02 메인 Introduction 너비 수정

`b5c626e` 기준 후속 수정으로 `frontend/src/components/home/homeShell.module.css`의 `.sectionCompact` 너비 덮어쓰기를 제거했다.

- PASS: 공개 폴백 데이터를 사용하는 로컬 Next.js와 Chrome에서 390·1280·1920px 너비를 수정 전후 측정했다. 수정 전 introduction은 화면 전체 너비였고 수정 후 각각 358·1213.4375·1440px로 SKILLS·EXPERIENCE와 너비·좌우 위치가 일치했다. 페이지 수평 넘침 없음. `git diff --check` 통과.
- PASS: 커밋 전 `cd frontend && npm run lint && npm run typecheck && npm test`. lint 오류 0·기존 경고 20, Node 테스트 4개 파일 통과. `npm run build`도 성공했다. 샌드박스 컴파일 정체로 첫 빌드는 중단했고 승인된 재실행에서 프로덕션 빌드를 확인했다.
- PASS: 사용자 승인 후 `2b5b010`을 main에 푸시했다. [Actions 46905315942](https://github.com/KimSunWooo/portfolio/actions/runs/46905315942)의 검증·이미지·배포 5개 job 성공. 2026-12-03 KST 운영 공개 홈·상품 API HTTP 200, 같은 3개 화면 크기에서 Introduction·SKILLS·EXPERIENCE 너비·좌우 위치 일치와 수평 넘침 없음을 확인했다. 첫 networkidle 대기는 시간 초과됐고 DOM 준비 후 치수 판정을 유지한 재검증에서 통과했다.
- NOT RUN: 전체 E2E와 운영 내부 슬롯·Redis AOF·Flyway 직접 조회. 의존성 추가·롤백 실행 없음.

## 2026-12-02 백엔드 전체 회귀·실제 모델 재평가

기준은 `main`의 `b5c626e` 위 TECH 조사 검색 수정 작업 트리다. 비교 자료는 Git 제외 경로 `tmp/work-comparisons/2026-12-02-ai-live-model-reevaluation-after-tech-search-fix/`에 보관했다.

| 결과 | 실행·확인 범위 |
| --- | --- |
| PASS | `cd backend && ./gradlew bootJar test --no-daemon`. Java 21, JAR 빌드 성공. JUnit XML 46클래스·182개, 실패·오류·건너뜀 0. MySQL·Redis 통합 테스트 포함. `bash ops/tests/check-required-backend-tests.sh backend/build/test-results/test` 통과. |
| PASS | 별도 Docker 프로젝트의 MySQL 8.4·Redis 7·verify 백엔드에서 실제 `gpt-6-luna` 호출. 기존 4종 질문 10회, 최종 검토 10/10. TECH 3/3, 구매 3/3, 재고 3/3, 근거 없음 1/1. 별도 조사 없는 TECH 대조 1/1은 집계 분모에서 제외. |
| PASS | TECH 응답 3회에서 출처 ID 1·`[TECH:1]`, 대기열 정리·임대 45초를 확인. 검토만 한 DB 초기화 미포함. 구매·재고 정답은 격리 API에서 먼저 확인. 일반 회원 403·평가 전후 관리자 대화 기록 비어 있음. |
| 관측 | 기본 10회 전체 왕복 지연 중앙값 1194.5ms, 입력 5520·출력 528토큰. 대조 1회 762ms, 입력 442·출력 32토큰. 실제 청구 금액·캐시 할인·모델 스냅샷 미확인. |
| 비교 한계 | 기존 실제 모델 기준선은 의미 검토 7/10이며 TECH 0/3이었다. 기존 자료에 합성 TECH 본문 전체가 없어 동일 적용·검토 조치로 본문을 재구성했다. 질문·모델·논리 정답은 유지했지만 엄밀한 단일 변수 A/B가 아니다. 작은 순차 표본의 지연 차이를 성능 개선율로 해석하지 않는다. |
| PASS | 새 평가의 컨테이너·네트워크 종료. MySQL·Redis tmpfs 사용, 볼륨 삭제 명령 없음. 원본 응답·호출별 판정·질의별 비교 CSV·실행/판정 스크립트·JUnit 원본 보관. 비밀값은 출력·결과에 저장하지 않았다. |
| NOT RUN | 운영 내부 SHA·Nginx 슬롯·Redis AOF·Flyway 조회는 접속 경로 미확인으로 미실행. 프런트 빌드·Playwright·Redis 교차 인스턴스 Compose 회귀는 이번 후속 실행에서 미실행. 운영 배포·데이터 변경 없음. |

발표용 표와 판정 근거는 로컬 `비교결과-발표용-측정보고서.md`, 원본은 `수정후-11회호출-합성데이터-원본응답.json`이다. 수정 전 검색 회귀 재현은 아래 절을 따른다.

## 2026-12-02 후속 점검·TECH 조사 검색 수정

기준은 `main`의 `b5c626e`와 그 위 미커밋 작업 트리다. Java 21에서 실행했다. 아래 검색 테스트는 합성 TECH 게시물과 모의 Repository를 사용하며 실제 모델 품질 측정과 구분한다.

| 결과 | 확인한 명령·범위 |
| --- | --- |
| FAIL · 수정 전 재현 | `cd backend && ./gradlew test --tests '*TechPostSearchServiceTest' --no-daemon`. 기존 2개와 신규 3개 중 2개 실패. `QuartzLatch-317에`, `403으로` 검색 누락을 확인했다. 최초 샌드박스 실행은 Gradle 캐시 잠금 쓰기 제한으로 시작하지 못했고 승인된 재실행에서 재현했다. |
| PASS · 수정 후 | `cd backend && ./gradlew test --tests '*TechPostSearchServiceTest' --tests '*AdminAiChatServiceTest' --tests '*AdminAiKnowledgeServiceTest' --no-daemon`. 총 14개, 실패·오류·건너뜀 0개. 검색 5개, 답변 처리 6개, 근거 처리 3개. 식별자 조사 13종·조사 없는 대조군, 숫자·점 구분 식별자, 없는 코드·다른 코드 음성을 확인했다. |
| PASS · 앞선 진행 점검 | `cd frontend && npm test` 4개 파일, `npm run lint` 오류 0·경고 20, `npm run typecheck`; `bash ops/tests/run-deploy-checks.sh` 모의 검사 29개. 백엔드 수정 전 실행이며 이번 변경은 프런트·배포 경로를 수정하지 않았다. |
| PASS · 공개 응답 | HTTPS 홈과 `/api/products` GET이 각각 HTTP 200. 본문은 폐기했다. 공개 응답만으로 배포 SHA나 데이터 정합성을 판단하지 않는다. |
| PASS · 자료 정리 | 기존 로컬 자료 9개 이름과 내부 경로 갱신. JSON·CSV 4개의 SHA-256 동일. 로컬 자료 파일 링크 28개·상태 문서 파일 링크 88개와 `git diff --check` 확인. `tmp/work-comparisons/`는 기존 `tmp/` 규칙으로 Git에서 제외한다. |
| NOT RUN | 수정 후 실제 모델 재평가, 전체 Gradle·MySQL·Redis·Compose·Playwright·프로덕션 빌드. 과거 실제 모델 기준선의 7/10을 이번 개선 후 수치로 사용하지 않는다. |
| NOT RUN | 운영 SHA·Nginx 활성 슬롯·Redis AOF 마운트/보존·Flyway 이력. 접속 설정이 확인되지 않아 기존 SSH 경로를 사용자에게 요청했다. 배포·운영 데이터 변경 없음. |

비교 원본은 로컬 `tmp/work-comparisons/2026-12-02-tech-search-korean-particle-fix-before-after/`의 수정 전후 로그·JUnit XML·결과 CSV에 있다. 기존 실제 모델 기준선과 벡터·도구 설계는 같은 최상위 폴더의 내용별 폴더에 보존했다.

## 2026-12-02 컨텍스트 점검

기준은 `67df4c0` 위의 문서·Codex 설정 작업 트리다.

| 결과 | 확인한 명령·범위 |
| --- | --- |
| PASS | `cd frontend && npm test`. Node 24.22.3에서 인증·장바구니·홈 데이터·소개 섹션 테스트 파일 4개 통과. |
| PASS | `bash ops/tests/run-deploy-checks.sh`. 모의 Docker/Nginx의 배포·복구 29개 케이스 통과. |
| PASS | Codex CLI 0.173.0의 `codex debug prompt-input`에서 루트 진입은 루트 AGENTS.md, 프런트 진입은 루트와 하위 AGENTS.md를 함께 반영했다. 샌드박스 안의 첫 진단은 Codex 상태 DB 쓰기 제한으로 실패했고 승인된 로컬 진단에서 확인했다. |
| PASS | 로컬 app-server `config/read`에서 프로젝트 설정 5개 키의 출처, `skills/list`에서 루트·프런트 활성 스킬 각 7개, `hooks/list`에서 SessionStart `startup\|resume` 활성·신뢰 상태를 확인했다. |
| PASS | 컨텍스트 문서 9개, 로컬 링크·앵커 및 인용한 Git SHA, 리뷰어 TOML 3개와 고유 이름, 훅 명령 단독 실행, `codex execpolicy check` 13개 판정, `git diff --check`를 확인했다. |
| NOT RUN | 새 세션에서 모델이 작업별로 문서를 선택하는 전체 턴, 훅 이벤트별 자동 실행, 새 frontend_reviewer 실제 위임. 기존 리뷰어 2개는 작업 시작 당시 카탈로그에서 확인했다. |
| NOT RUN | 이번 작업에서 Java 전체, Playwright, Compose 통합, 프런트 lint·타입·프로덕션 빌드, 벤치마크를 재실행하지 않았다. 기존 실행은 아래에 연결한다. |
| NOT RUN | 운영 호스트·DB·Redis 접속, Nginx 슬롯 전환, 실제 결제사와 OpenAI 운영 호출. |

## 2026-12-02 Codex 업무별 모델·추론 설정 점검

| 결과 | 확인한 범위 |
| --- | --- |
| PASS | CLI 0.173.0의 app-server `account/read`에서 ChatGPT Plus, `model/list`에서 Luna/Low, Sol/Medium, Astra/High·Extra High의 지원 여부를 확인했다. |
| PASS | strict-config app-server의 `config/read`에서 일반 시작의 Medium과 네 가지 업무 조합을 확인했다. 각 조회에서 workspace-write, on-request, 사용자 승인, 샌드박스 네트워크 비활성 값이 유지됐다. |
| PASS | `bash -n scripts/codex/run.sh`와 모의 Codex 호출로 업무·수준 인수 14개의 모델·수준, 저장소 루트, 프롬프트 전달, 도움말·잘못된 인수를 검증했다. 리뷰어 TOML 3개도 파싱했다. 현재 세션 역할 목록에는 백엔드 Sol/Medium과 보안 Astra/High가 표시된다. |
| NOT RUN | 실제 모델 응답과 리뷰어 위임, 프런트 리뷰어의 라이브 역할 노출, 대화형 `/model` 전환, 실사용량 비교는 실행하지 않았다. |

## 2026-12-02 Codex 실사용 검증

기준은 `9476465`와 그 위 Codex 설정·문서 작업 트리다. CLI 0.173.0의 실제 모델을 호출했으며, 점검·개발·오류 분석과 리뷰어 검증 세션은 읽기 전용이었다.

| 결과 | 확인한 범위 |
| --- | --- |
| PASS | 자연어 중간점검, 상품명 필터 사전 검토, 늦은 Refresh 오류 분석 요청에 각각 inspect, develop, troubleshoot 스킬이 선택됐다. CLI 명령 이벤트에서 해당 SKILL.md와 AGENTS.md가 연결한 문서의 실제 읽기를 확인했다. |
| PASS | 일반 읽기 전용 app-server 세션에서 `frontend_reviewer`가 호출되어 `frontend/package.json`의 `scripts.test`를 확인했다. 임시 실행(`--ephemeral`)에서는 앞선 호출이 스레드 실행 기록 누락으로 실패했다. |
| PASS | app-server 알림에서 프로젝트 SessionStart 훅의 시작과 완료, 출력에 브랜치 상태가 포함됨을 확인했다. 재개 이벤트는 미실행이다. |
| PASS | Luna/Low, Sol/Medium, Astra/High로 실사용 세션을 실행했다. `scripts/codex/run.sh --show`로 이 조합과 Astra/Extra High를 확인하고 잘못된 입력을 검사했다. Extra High 모델 호출은 미실행이다. |
| PASS | 실제 `scripts/codex/run.sh medium`으로 대화형 CLI를 시작했다. 초기 상태의 Sol/Medium과 `/model --reasoning=high` 이후 CLI가 표시한 Sol/High 세션 변경 메시지를 확인했다. |
| PASS | `codex execpolicy check` 29개 판정으로 강제 push·git clean·볼륨 정리·배포 명령 변형을 확인했다. 위험 명령의 실제 실행은 미실행이다. |
| 확인된 한계 | Git 전역 경로 옵션을 붙인 강제 push와 절대 경로 배포 스크립트 입력 예시는 일치하는 규칙이 없었다. 접두사 범위는 [명령 승인 절](PROJECT_CONTEXT.md#명령-승인과-리뷰-권한)에 있다. |
| PASS | `cd frontend && npm test` 4개 파일, `bash ops/tests/run-deploy-checks.sh` 29개 모의 케이스, `git diff --check` 통과. 변경 경로가 배포 트리거에 해당하지 않으며 CI/CD와 애플리케이션 경로의 diff가 비어 있음을 확인했다. |
| NOT RUN | 애플리케이션 전체 Gradle·Playwright·Compose 회귀, 운영 DB·서버 접근·배포. 기존 실행 기록은 아래에 있다. |

## 기존 실행 결과

- 격리 테스트 데이터로 실제 모델 기준선을 측정했다. 원본 응답과 발표용 수치표는 로컬에 보관한다.

| 결과와 범위 | 원본 |
| --- | --- |
| PASS · `fa8e853`의 PR Checks에서 백엔드, 프런트, 브라우저, 배포 mock, AI Compose 5개 job 성공. 브라우저 job의 핵심 시나리오 단계 성공을 조회했다. 현재 workflow에 `community-publication.spec.ts`가 포함된다. | [Actions run 46821706655](https://github.com/KimSunWooo/portfolio/actions/runs/46821706655) |
| PASS · Redis 대화 변경 PR에서 위 5개 job 성공. 기존 검증 문서에 브라우저 11건, 실제 Redis 대화 통합 8건, Redis 재시작·재생성과 두 백엔드 교차 복원 근거가 남아 있다. OpenAI 호출은 스텁이다. | [Actions run 46792214027](https://github.com/KimSunWooo/portfolio/actions/runs/46792214027), [상세 결과](redis-conversation-store.md#실행-방법과-확인-결과), `59de9a8` |
| PASS · `83eaae3` 배포 워크플로의 검증과 이미지 빌드, 배포 5개 job 성공. 현재 운영 상태는 별도 확인이 필요하다. | [Actions run 40907382291](https://github.com/KimSunWooo/portfolio/actions/runs/40907382291) |

## 실행 진입점과 테스트 매핑

- 백엔드 전체는 `cd backend && ./gradlew test --no-daemon`이다. MySQL·Redis 통합은 Docker/Testcontainers를 사용한다. 루트의 `bash ops/tests/check-required-backend-tests.sh backend/build/test-results/test`는 필수 테스트가 실행됐는지 확인한다.
- 프런트는 설치 후 `npm run lint`, `npm run typecheck`, `npm test`, `npm run build`를 사용한다. 브라우저는 [PR workflow](../../.github/workflows/pr-checks.yml)의 격리 MySQL·Redis, verify 프로파일과 AI 스텁 준비 후 `cd frontend && npx playwright test e2e/<대상>.spec.ts`를 사용한다.
- 로컬 E2E 전체 반복 검증은 위 격리 환경에서 `cd frontend && npm run test:browser`로 실행한다. 스크립트가 verify 백엔드와 격리 데이터 저장소 실행 여부를 확인한다.
- 배포 분기와 롤백은 `bash ops/tests/run-deploy-checks.sh`로 독립 실행한다. Docker·Nginx는 모의 명령을 사용한다.
- AI 앱·Redis 수명 주기 확인은 `python3 ops/tests/run-ai-chat-compose-checks.py`를 사용한다. [격리 Compose 절차](redis-conversation-store.md#실행-방법과-확인-결과) 및 [로컬 AI 안내](../ops/ai-chat-local.md)의 DB 차이를 확인한다.

| 기능 | 관련 테스트 |
| --- | --- |
| 인증과 장바구니 | `SessionLifecycleMySqlTest`, `RefreshSessionRedisTest`, `CartSyncMySqlTest`, `authSession.test.mts`, `late-refresh.spec.ts`, `merge-retry.spec.ts` |
| 주문·결제·상품 | `DemoOrderMySqlTest`, `DemoOrderProductListCacheMySqlTest`, `ProductListCacheProxyTest`, `PaymentRecoveryMySqlTest`, `demo-order.spec.ts`, `home-and-payment-fail.spec.ts`, `product-network.spec.ts` |
| Flyway·분석·CMS | `CartSyncFlywayExistingSchemaTest`, `ProdProfileExistingSchemaStartupTest`, `PurchaseAnalyticsSqlEquivalenceMySqlTest`, `DemoPurchaseAnalyticsAccessTest`, `CommunityServiceTest`, `purchase-analytics.spec.ts`, `community-publication.spec.ts` |
| 관리자 AI | `TechPostSearchServiceTest`, `AdminAiChatServiceTest`, `AdminAiKnowledgeServiceMySqlTest`, `AdminAiConversationRedisTest`, `admin-ai-chat.spec.ts` |

## 성능 측정

| 측정 | 기록된 결과와 한계 |
| --- | --- |
| 2026-10-29 상품 목록 캐시 비교 | 격리 MySQL·Redis, SALE 상품 54개, k6 10 VU·30초·0.5초 대기, 상태별 3회. p95는 OFF 7.99–11.12ms, 워밍 5.26–6.78ms. 상품 SELECT digest 관측은 OFF 594·595·591회, 워밍 0회. 응답 해시를 대조했다. [원본](../../ops/perf/2026-10-29-cache-ab/summary.json), [digest 차이 후속 계측](../../ops/perf/2026-10-30-sql-gap/probe.json) |
| 2026-11-13 구매 분석 SQL 전환 | 로컬 Testcontainers MySQL 8.4. S3 p50은 1만 주문 52.4→22.1ms, 10만 주문 396.0→105.0ms. S1 10만 주문 365일 전체는 2145.9→2297.9ms. 운영 RDS 지연은 미측정이다. [1천·1만 원본](../../ops/perf/2026-11-13-purchase-analytics/final-single-statement-1k-10k.md), [10만 원본](../../ops/perf/2026-11-13-purchase-analytics/final-single-statement-100k.md) |

원본을 확인하지 못한 과거 138→21ms 표기는 현재 성능 근거에서 제외한다. 해당 이력과 동시 부하 digest 계측 한계는 [구현·설명 대조](../implementation-scope.md#사실-확인)를 참고한다.
