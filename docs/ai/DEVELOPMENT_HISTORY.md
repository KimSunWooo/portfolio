# 개발 이력

## 2026-12-18 AX main CI/CD 복구

깨끗한 체크아웃에서 AX 복구 회귀를 재현하고 V11→V14 이행 계약을 검증하도록 보완했다. 배포 CI에 필수 테스트 확인을 연결하고 운영 홈의 카드와 www 리디렉션을 main 소스에도 반영했다. [복구 원본](autonomous-ax/MAIN_CICD_REPAIR.md)

## 2026-12-14 AX 개발 이슈 TECH 게시

사용자명시요청으로기존42본문중복대조·독립초안검수후4편을인증API로등록했다. Responses호환/UNKNOWN미정산은진행중,클래스패스입력/키후재빌드는격리해결로분리했다. ID45–48·목록46건·공개재조회동일성을확인하고신규4원문과46문서해시를저장했다. [원인별게시·검증·평가분리](autonomous-ax/TROUBLESHOOTING_PUBLICATION.md)

## 2026-12-14 클래스패스 입력 검증 후속

키 전달 뒤 재빌드하던 경계를 제거하고 검증한15개 Flyway출력의digest를무키start→Python키공급전→실행JVM에인계했다. 변경영향31/31·모의25/25, 실제run명령dry-run과재빌드없는M1 local1/1을확인했고 독립재작업1/2 LOCAL_SCOPE PASS다. 실제prepare/키인계/유료POST0이며 기존UNKNOWN전액예약·누적0.50달러한도를보존한다. 이전2/2BLOCKED검수는별도역사로유지한다. [최종변경·명령·원시근거·한계](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md) · [독립검수](autonomous-ax/M2_CLASSPATH_INPUT_REVIEW.md)

## 2026-12-13 metadata 복구 재개와 최종 검수 보류

사용자1b163d8 위 기존작업을보존했다. metadata4파일의로컬27건·독립47단언PASS후 보수예산복구의113건·최종116건회귀와래퍼16건모의를검증했다. 초도금융FAIL5→1차FAIL2→마지막필수1건잔존으로BLOCKED다. main Flyway입력과원시완료증거는보완했지만 test클래스패스 추가입력검사계약이남았다. 새실제prepare/키읽기/POST0, 과거UNKNOWN230884예약·600추정·17POST보존, commit/push/배포없음. [실행·변경·후속](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md)

## 2026-12-13 예산 연속 구현과 첫 실제 스모크 중단

사용자1b163d8 위에서 원본6파일을 보존하는 단일 후속 claim·단조 진행 표식·실행 자료/원본101개 재검사를 구현했다. 초도4건FAIL→1차 source 경계 잔여→마지막2차87/87·독립안전성PASS 후 실제1POST를 실행했다. 숫자형 metadata 거부로 도구0·후속7미실행, UNKNOWN예약230884micro와과거600추정을보존했다. 정확한청구액은미확인이다. 추가송신·코드수정·commit/push/배포없이BLOCKED로종료했다. [원본](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md)

## 2026-12-13 Responses 호환성 후속 수정

사용자가 저장한 `1b163d8` 후 재개했다. 응답의 미확인 null 속성을 제한적으로 허용하고 값이 있는 미분류 속성·청구는 보류한다. 구조 로그는 키 해시·자료형만 남긴다. 로컬60/60 PASS, 독립 검수 LOCAL_SCOPE PASS이다. 초기 fixture ID 오기1건의 실패와 최종 성공을 별도 보존했다. 실제 API 재호출·운영 변경·commit/push는 없으며 실제 문제 해결은 미확정이다. [변경 파일·명령·한계](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md)

## 2026-12-13 M2 실어댑터·합성 데이터 실평가

사용자 커밋 `a9b9dc7` 후 실제 Responses어댑터·파일witness/비용대사·M1snapshot브리지와20개paired평가를추가했다. 두번의보완후local54건·동일소스26회귀와독립유료진입검수를통과했다. 사용자승인USD0.50으로실제16요청을실행했으나최상위응답필드호환성거절로도구실행0·연동FAIL이었다. 토큰2928/600·원장추정USD0.000600·미결0, baseline20/20과차단4/4는유지했다. 추가코드수정/송신은BLOCKED로중단하고원시결과를보존했다. 이번작업의commit/push/배포는없다. [원본](autonomous-ax/M2_LIVE_IMPLEMENTATION.md) · [검수](autonomous-ax/M2_LIVE_REVIEW.md)

## 2026-12-13 Autonomous AX M2 로컬 구현

사용자 진행·재개 승인으로 기존M1을 보존하고 자연어 접수/보완/확인과 V13, 합성 모델 포트/strict 도구 제안·MySQL 예산 원장 V14, 관리자 접수 화면을 추가했다. 최초검수7건과 1차잔여2건을 최대2회 정책 안에서 보완했다. 실행 최종36·재사용54·브라우저22·실연동1·기본빌드를 확인했고 최종 독립 재검수는 PASS다. 실제 모델·운영은미적용이며 branch `feat/autonomous-ax-m1`, 기준 `bde6715` 위 미커밋 변경이다. [구현/검증](autonomous-ax/M2_IMPLEMENTATION.md) · [검수 이력](autonomous-ax/M2_REVIEW.md)

## 2026-12-13 Autonomous AX M1 구현·1차 재작업

설계v3를 바탕으로 고정 매출 보고·MySQL 원장/비동기 실행/checkpoint·관리자 UI를 구현했다. 사용자가 WIP를 `feat/autonomous-ax-m1`의 `bde6715`에 저장한 뒤 재개했으며, 그 위 미커밋 재작업으로 조회 drain·서명 커서·일시 DB503·UI 원 명령 보존·subsecond 기한을 보완했다. 최종 backend50/50·합성 browser10/10·실 연동1/1·Next build와 독립 재검수 PASS를 확인했다. 이 작업에서 commit/push/운영 배포는 하지 않았다. [변경 및 검증](autonomous-ax/M1_IMPLEMENTATION.md) · [검수 FAIL→PASS 이력](autonomous-ax/M1_REVIEW.md)

## Autonomous AX 현행 분석·상세 설계

기준 `05b2a25` 위 문서 작업이다. 기존 구매·상품·발주·AI·인가·인프라·Codex 실행기를 조사하고 17종 설계 산출물, 도식4개, 도구8종, 세 업무별8개 시나리오와 단계별 인수 기준을 작성했다. v1 FAIL(R1–R5)→1차 보완 v2 FAIL(R6)→2차 보완 v3 PASS의 독립 검수 이력을 보존했다. 사용량 제한으로 중단한 R6의 저장본을 재개해 확인했으며 기능 구현·테스트 실행·운영 변경·설치는 하지 않았다. [현행 분석](autonomous-ax/AS_IS.md) · [설계](autonomous-ax/DESIGN.md) · [검수](autonomous-ax/REVIEW.md)

## 2026-12-08 h11 회귀 보완·독립 평가 (12월 12일 기록 반영)

`9f125a1` 위 미커밋 작업에서 검증된 전체 벡터 후보와 ID가 일치하는 약한 키워드 후보를 보존하도록 verify 전용 옵션을 구현했다. 벡터 상위3/RRF는 유지하며 h11 정답303을2위로 복구했다. 관련17개 테스트와 독립 코드 검수는 PASS다. 별도 작성·사전 검수·동결한 신규60문항은 음성 오출처6/12로 품질 FAIL이어서 운영 도입을 보류했다. 후보/평가 세트를 결과에 맞춰 다시 조정하지 않았다. 오늘 작업은 결과 문서 반영이며 재실행·커밋·배포는 포함하지 않는다. [근거와 후속](hybrid-h11-independent-evaluation.md)

## 2026-12-07 격리 TECH 검색 후보 진단

`1ea9360` 위 작업 트리에서 격리 평가 API에 선택형 후보 진단을 추가했다. 기존 독립 평가에서 관측한 오출처·비정답 후보가 키워드 또는 벡터 검색에서 들어와 최종 후보로 남은 경로를 조사하기 위한 것이다. [API와 진단 필드](ARCHITECTURE.md#관리자-ai)

## 2026-12-07 오케스트레이션 2차 고도화

기존 미커밋 설정을 보존하고 `[분석]`, 난이도별 실제 CLI 프로필, 산출물 전용 쓰기, JSONL 관측 사용량/통계와 중단/재작업 검증을 추가했다. 임시 fixture에서 5역할 권한과 동일 오탈자 A/B/C 3조건을 실측했다. 세 조건 품질은 PASS이나 토큰 절감은 관측되지 않았고 JSON 모드의 실제 모델·추론은 미노출/null이다. 독립 검수에서 발견한 결함과 최대 2회 재작업 이력, 최종 상태는 [2차 원본](orchestration/PHASE2.md)을 따른다. 서비스·운영·전역·App Studio·Combo·Git 원격은 변경하지 않았다.

## 2026-12-07 개발·운영 오케스트레이션

기준 `cf13f85` 위 미커밋 작업이다. App Studio를 읽기 전용 참조해 프로젝트 로컬 5역할·접두어·모델 정책·작업 상태·재개·독립 검수·제한 fallback을 구축했다. 29개 offline 회귀와 실제 5역할 도구/모델 검증, fixture 경계 재작업의 독립 검수 PASS를 확인했다. 새 유료 API·운영 게시·배포·애플리케이션 변경은 수행하지 않았다. 실제 완료/외부 BLOCKED/NOT_TESTED는 [검증 원본](orchestration/VALIDATION.md)에 구분한다.

## 커밋별 이력

현재 브랜치 조상과 관련 파일의 커밋을 근거로 정리했다. 커밋별 변경은 `git show <SHA>`, 파일별 이력은 `git log -- <경로>`로 확인한다. 원인과 회귀 근거는 [TROUBLESHOOTING](TROUBLESHOOTING.md) 및 [VERIFICATION](VERIFICATION.md)에 있다.

| 커밋 | 확인된 변화 |
| --- | --- |
| `74ead5d`, `0829026`, `5e3a578`, `7170ce0` | 백엔드 초기화, 포트폴리오, 인증 도입, 장바구니·주문과 쿠키 Refresh가 추가됐다. |
| `ff38111`, `a3433b1`, `5fc5a90` | Docker SSR/API 연결 이슈 수정, GitHub Actions 자동화, Blue-Green 구성 추가. |
| `cdcc017`, `3cc62a6`, `31f9ec0` | 검색·Redis 캐시와 장바구니 조회 N+1 개선. 현재 캐시 경계는 이후 변경도 참고한다. |
| `350590a`, `3ee38ad`, `0b385f5` | 인증·장바구니 정합성 및 배포 처리 변경, 운영 검증 전 Flyway 도입, baseline 0으로 보정. |
| `f52a4f9`, `432abe0`, `f1e5fdc`, `83eaae3` | Kafka·RabbitMQ 경로, 구매 분석과 테스트 및 트러블슈팅 검증 확장. |
| `d6bfd00`, `36e1122`, `3fef5ee`, `47c38b3` | 데모 주문·구매 분석 연동, V9/V10과 프로젝트 이력, 주문·Flyway 통합 테스트 및 브라우저 CI 보완. |
| `ab99e69`, `90c040f` | 취소 잠금과 재고 복구, 캐시 세대, 구매 분석 SQL, 결제 DB 클레임, 홈 SSR 격리 및 이어진 기동·CI 회귀 수정. |
| `a989d4b`, `2c5c4fc` | TECH 해결 본문의 Markdown 렌더링과 초안 기록, 게시물 export 추적 중단. |
| `eb0bb63`, `f1305ec`, `b738160`, `7f1556e` | 관리자 AI Chat, Jackson 매퍼 구성 수정, 대화 길이 제한, TECH 검색 근거 연결. |
| `4e5b196`, `4fb68de`, `7acb092`, `7bcfcf6` | 재입고 미리보기와 데모 날짜 조정, 연간 구매 추이·브라우저 발주 초안, 관련 테스트, 관리자 발주·구매 상세·AI 복원과 근거 보완. |
| `f813987` | 성공 배포 후 현재 및 직전 SHA 이미지 보존과 이전 릴리스 정리. |
| `f69ea77`, `bcf5615`, `59de9a8` | AI 대화를 JVM에서 Redis로 이전, 격리 Compose의 일시적 재연결 처리와 실행 결과 기록. |
| `8d9020f`, `fa8e853`, `24c38ef` | 최근 30일 기간과 TECH·코드 출처 보강, 과거 게시일 입력·정렬 및 표시번호 도입, 커뮤니티 PR 병합. |
| `3bbcb0c`, `67df4c0` | 저장소 공용 Codex 지침·설정·훅·Rules·리뷰어·Skills 등록과 상태 문서 틀 추가. |

저장소에 없는 과거 대화와 개인 메모의 일정·논의·결정 동기는 미확인이다. 확인된 기술 선택의 근거는 [DECISIONS](DECISIONS.md)에 있다.

## 2026-12-04 랜딩 운영 배포

랜딩·검증 후속 작업을 `255322d`로 커밋하고, 원격 main의 README 변경을 보존 병합한 `acfb170`을 main과 작업 브랜치에 푸시했다. [Actions #86](https://github.com/KimSunWooo/portfolio/actions/runs/47310554331)의 검증·빌드·배포 5개 작업이 성공했다. 실제 CMS 섹션·반응형·관리자 편집기와 프런트·Green 이미지, Redis 보존을 확인했다. 롤백은 실행하지 않았다. [운영 기록](DEPLOYMENT.md#2026-12-04-cms-랜딩-개편-운영-배포)

## 2026-12-04 랜딩 성과·LLM 콘텐츠 편집

대표 성과와 트러블슈팅·LLM 연동을 자기소개보다 앞에 배치하고, 기존 소개글 CMS의 위치 선택·Markdown 소제목 기반 카드 렌더링을 추가했다. 승인된 관리자 로그인 UI로 운영 콘텐츠를 작성하고 공개 재조회·로컬 프로덕션 화면을 검증했다. 코드 배포는 수행하지 않았다. [검증 결과와 운영 표시 범위](VERIFICATION.md#2026-12-04-cms-기반-랜딩-개편)

## 2026-12-04 독립 품질·부하 후속 검증

`48435d2`의 검색 구현에 대해 공개 회귀 재실행, 사전 정답 검토와 해시를 고정한 독립 60문항, 10,800회 혼합 동시성 부하를 실행했다. 실행기 확장과 독립 자료 생성기를 추가했으며 검색 규칙은 변경하지 않았다. 품질·부하 및 전체 회귀·배포 준비 검사 결과는 [검증 원본](VERIFICATION.md#2026-12-04-독립-질문반복-부하-검증)을 따른다. 결과에 남은 오출처·비정답 후보를 기록했고 운영 배포는 수행하지 않았다.

## 2026-12-04 격리 하이브리드 검색 1차 구현

`e6f9749` 위 미커밋 작업 트리에서 공통 TECH 검색 서비스, verify 평가 API, E5·Qdrant 클라이언트와 격리 Compose 실행기를 추가했다. 기본 키워드 검색을 유지하고 기존 대화 서비스에도 공통 진입점을 연결했다. 실제 HTTP 순위 재현과 데이터 변경·권한·장애 검증, 리뷰 보완 후 관련 회귀 결과는 [VERIFICATION](VERIFICATION.md#2026-12-04-격리-하이브리드-api-1차-검증)에 기록했다. 비교 자료와 누락 문서를 `tmp/work-comparisons`에 통합 TXT로 갱신했다. 독립 세트·반복 부하 검증은 후속 단계이며 커밋·푸시·배포하지 않았다.

## 2026-12-02 후속 작업

`b5c626e`에 Codex 설정 후속 보완이 커밋됐다. 그 위 미커밋 작업 트리에서 TECH 혼합 식별자·숫자 코드 뒤 한국어 조사로 인한 검색 누락을 수정하고 회귀 검사를 추가했다. 상태 문서의 이전 브랜치·미커밋 설명을 갱신하고 Git 제외 비교 자료의 이름과 내부 링크를 정리했다. 원인·수정은 [TROUBLESHOOTING](TROUBLESHOOTING.md#tech-오류-식별자-뒤-조사로-인한-검색-누락), 실행 결과는 [VERIFICATION](VERIFICATION.md#2026-12-02-후속-점검tech-조사-검색-수정)을 따른다. 운영 내부 확인은 접속 경로 미확인으로 남아 있으며 배포하지 않았다.

후속 검증에서 백엔드 전체 회귀와 JAR 빌드, 필수 테스트 스위트 검사, 합성 데이터의 실제 모델 재평가를 수행했다. 원본·판정·발표용 비교표는 Git 제외 로컬 자료로 보관했다. 실행 결과와 비교 한계는 [VERIFICATION](VERIFICATION.md#2026-12-02-백엔드-전체-회귀실제-모델-재평가)에 기록했다. 운영 내부 접속·배포는 수행하지 않았다.
