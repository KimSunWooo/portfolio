# 현재 프로젝트 상태

2026-12-18 11:23 KST `2a3e9a9`를 운영 프런트와 Blue 백엔드에 자동 배포했다. GitHub 백엔드 346 통과·실패 0·스킵 10, 배포 작업 5개 성공이다. 운영 Flyway V14, 공개 홈·쇼핑몰·게시판, 관리자 AX 경로·인가, 카드 표시와 www 리디렉션을 읽기 전용으로 확인했다. AX 매출 보고·Intake 코드는 배포됐고 실행은 기본 비활성이다. 기존 하이브리드 독립 평가 FAIL·운영 적용 보류를 유지한다. [검증 원본](autonomous-ax/MAIN_CICD_REPAIR.md)

운영 `www` 접속의 CORS 오류를 교정했다. `2026-12-14T12:11:13+09:00` 프런트 단독 교체 이후 대표 주소로 이동하며 로그인 경로·쿼리, 게시판 API 및 Selected Work 카드를 확인했다. [운영 검증](DEPLOYMENT.md#www-접속-시-로그인게시판-cors-차단-복구)

운영 홈 Selected Work의 트러블슈팅·쇼핑몰 데모 카드가 복원됐다. `2026-12-14T12:02:01+09:00`에 `05b2a25` 기반 프런트 이미지를 단독 교체하고 공개 홈·상품 API 및 1440px·390px Chromium을 확인했다. [배포·복구 기록](DEPLOYMENT.md#selected-work-카드-복원--운영-프런트-단독-교체)

2026-12-14 게시 반영: 최근 AX 이슈4편을운영TECH게시판에등록했다(ID45–48).45·46은진행중,47·48은격리검증해결이다. 공개재조회/본문해시·상태·날짜와페이지4주소200을확인했고검색코퍼스46문서스냅샷/manifest를보존했다. 신규LLM호출·색인동기화·서비스배포없음. [게시결과·검색자료](autonomous-ax/TROUBLESHOOTING_PUBLICATION.md)

2026-12-14 최신: **클래스패스 실행입력 검증 후속 LOCAL_SCOPE PASS**. 회귀31건·모의25건·재빌드없는M1 1건(동일시나리오재실행), 독립재작업1/2PASS를확인했다. 기존상태는a1f4ca0으로작업브랜치에push했고새후속도사용자요청으로별도커밋에보존한다. Git제외Python2개의검수소스는연결한TXT자료에남긴다. 추가실제API0·UNKNOWN예약230884/누적노출231484microUSD보존,실제공급자재평가는NOT_TESTED다. 요청받은로컬서버는기동·HTTP확인뒤중지완료했다. 운영/M3/h11FAIL보류유지. [후속결과](autonomous-ax/M2_CLASSPATH_INPUT_IMPLEMENTATION.md) · [검수](autonomous-ax/M2_CLASSPATH_INPUT_REVIEW.md)

2026-12-13 후속 최종: **metadata 계약 로컬PASS·금융 복구 독립검수BLOCKED**다. 최종회귀116/116·모의래퍼16건은통과했으나 test클래스패스의 추가Flyway입력 검사1건이남아 재작업2/2후종료했다. 새실제prepare/키읽기/유료POST0, 누적17POST·600microUSD추정+230884UNKNOWN예약=노출231484microUSD를보존한다. 실제응답·업무정확도·운영은NOT_TESTED, h11FAIL/운영보류유지다. [진행 원본](autonomous-ax/M2_METADATA_RECOVERY_IMPLEMENTATION.md) · [독립 검수](autonomous-ax/M2_METADATA_RECOVERY_REVIEW.md) · [상태](orchestration/tasks/AUTONOMOUS_AX_M2_METADATA_RECOVERY.md)

2026-12-13 이전 후속 실행: **누적 예산 연속 구현·87/87·독립 안전성 검수 PASS, 실제 스모크 FAIL/BLOCKED**다. 후속1회가 MODEL_RESPONSE_FIELDS로 차단돼 도구0·나머지7건 NOT_TESTED다. 숫자형 지문2개가 frequency_penalty/presence_penalty와 일치했다. 누적17POST, 기존 정산추정600microUSD + 신규UNKNOWN예약230884 = 노출231484microUSD로 승인500000 이내다. 예약은 청구액이 아니며 신규 실비용은NULL이다. gate를닫고원장/표식을보존했다. 운영/Git반영0. [실제결과·다음조건](autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md) · [재개 상태](orchestration/tasks/AUTONOMOUS_AX_M2_CONTINUATION.md)

2026-12-13 후속: 사용자 커밋 `1b163d8` 위에서 **Responses의 제한적 metadata 호환·안전한 구조 진단을 보완했고 로컬60/60 PASS, 독립 검수 LOCAL_SCOPE PASS**이다. 실제 API 재평가는 NOT_TESTED·기존 실행 gate는 BLOCKED다. 추가 유료0, 누적 원장 추정USD0.000600과 승인USD0.50을 보존했다. 만료된 실행 파일과 누적 예산을 이어가는 절차가 다음 작업이다. [후속 수정·증거·한계](autonomous-ax/M2_RESPONSE_COMPATIBILITY.md)

2026-12-13: **M2 실어댑터의 실제 평가를 실행했으나 응답 호환성 FAIL로 BLOCKED**다. 기준 `a9b9dc7` 위 미커밋 구현의 로컬54/54·재사용M1/접수26·독립 안전성 검수는PASS였다. 실제16개 요청 모두 `MODEL_RESPONSE_FIELDS`로 도구 실행 전 거절됐으며 고정 기준선20/20·사전차단4/4는통과했다. 모델 인자/업무 정확도와 성공 성능은미측정이다. 입력2928·출력600토큰, 원장 추정USD0.000600·hold/debt0으로 사용자승인0.50이내다. 추가호출/3차수정/운영승격은중단했다. [실평가 원본](autonomous-ax/M2_LIVE_IMPLEMENTATION.md) · [독립 판정](autonomous-ax/M2_LIVE_REVIEW.md)

2026-12-13: **M2 로컬 자연어 접수·모의 모델 실험 구현·시험·독립 재검수 PASS.** 매출 요청의 기간/출처 보완→명시확인→M1 목표 원자 생성과 V13 접수 원장을 추가했다. V14는 실제 provider가 없는 합성 모델/도구·예산 실험 원장이다. 최종 변경 영역36/36과 소스 동일 회귀54/54, 브라우저22/22·실연동1/1·기본Next빌드를 확인했다. 실제 모델 품질/비용/paired 비교는BLOCKED, 실DB oracle와 모델 직접 연결은NOT_TESTED다. 기본 접수 비활성·운영 미적용·재작업 미커밋. [M2 구현 원본](autonomous-ax/M2_IMPLEMENTATION.md) · [검수 이력](autonomous-ax/M2_REVIEW.md)

2026-12-13: Autonomous AX **M1 고정 매출 보고서의 로컬 구현·격리 검증·독립 재검수 PASS**. `feat/autonomous-ax-m1`의 사용자 저장 WIP `bde6715` 위 재작업은 미커밋이다. MySQL 영속 원장·비동기 실행·체크포인트·중복 방지·관리자 UI를 구현했고, 백엔드50/50·합성 브라우저10/10·실제 HTTP/MySQL/Next1/1·기본 Next 빌드를 확인했다. 기본 AX 비활성, 운영 적용 없음. 동적 재귀·모델 Tool Calling은 M2 이후 미구현이다. 기존 h11 음성 오출처6/12 품질 FAIL·운영 보류를 유지한다. [M1 구현·검증 원본](autonomous-ax/M1_IMPLEMENTATION.md) · [독립 구현 검수](autonomous-ax/M1_REVIEW.md) · [설계 v3](autonomous-ax/DESIGN.md)

2026-12-12 문서 반영: `9f125a1` 위 미커밋 작업에서 h11 회귀 보완과 12월 8일 격리 재평가를 완료했다. h11 정답303은 2위로 복구됐고 코드 검수·관련 테스트17건은 PASS지만, 신규 독립60문항의 음성 오출처6/12가 사전 기준0/12를 위반해 **품질 FAIL·운영 도입 보류**다. 후보는 기본 꺼짐이며 `verify & !prod`와 명시 옵션에서만 활성화된다. 오늘 테스트·운영 상태를 재확인한 것은 아니다. [최종 평가 원본](hybrid-h11-independent-evaluation.md) · [다음 절차](ROADMAP.md#ai-assistant-후속-계획)

2026-12-04 기준 운영 애플리케이션 배포 SHA는 `acfb170`이다. CMS 기반 랜딩·관리자 편집기와 격리 하이브리드 검증 코드를 main에 반영하고 자동 배포했다. 운영 프런트·Green 백엔드의 동일 SHA, Nginx 8082 라우팅, 공개 홈·상품 API와 관리자 편집기를 확인했다. 운영 검색은 keyword이며 하이브리드 활성화는 포함하지 않는다. 이전 릴리스는 `f718225`이고 Redis 컨테이너와 영속 볼륨은 보존됐다.

| 영역 | 구현 확인 | 검증 상태 |
| --- | --- | --- |
| 웹·API·CMS·커뮤니티 | App Router, Spring Boot, 관리자 API, 프로젝트 설명 이력, 커뮤니티 게시일·표시번호 구현 | 기존 CI 요약 확인. 커뮤니티 게시일 변경의 해당 SHA 성공 여부는 [VERIFICATION](VERIFICATION.md) 참조 |
| 인증·장바구니 | Refresh 회전·폐기, 클라이언트 단일 갱신, MySQL 병합 멱등성 | 기존 CI 및 테스트 코드 확인. 이번 프런트 Node 테스트 PASS |
| 데모 주문·재고·캐시·테스트 결제 | 잠금 및 조건부 전이, 커밋 후 캐시 무효화, DB 결제 클레임 구현 | 기존 MySQL·브라우저 검증 기록 확인. 실 Toss 운영 장애 재검증은 NOT RUN |
| Flyway·구매 분석 | 기존 V1–V11 및 격리 검증한 AX 가산 V12, prod·verify 설정, DEMO 경계와 SQL 집계 | 기존 MySQL 테스트 및 로컬 측정 확인. 운영 Flyway baseline 0 및 V1–V11 모두 성공 |
| AI 오류 검색·운영 Chat | TECH·정형 DB·GitHub 근거와 Responses API 호출 구현 | 오류 식별자 뒤 조사 검색 누락을 `5f0f7be`로 수정·배포했다. 백엔드 전체 회귀와 격리 실제 모델 재평가를 완료했다. 결과·비교 한계는 [VERIFICATION](VERIFICATION.md)의 전체 회귀·재평가 절을 따른다. 실제 청구 금액과 운영 TECH 목록은 미확인. |
| Redis AI 대화 | 관리자별 저장·삭제·복원, TTL·임대 구현 | 기존 격리 Compose의 재시작·교차 인스턴스 성공 확인. 운영 `/data`에 영속 볼륨 연결. AOF 복원, 키 5 → 5 및 관리자 대화 조회 확인 |
| Vector DB / 모델 Tool Calling | verify 전용 E5·Qdrant 경로와 공통 TECH 검색 코드가 `acfb170`에 포함됨. 운영 keyword, 모델 Tool Calling 미구현 | 공개 HTTP 순위 26/26 재검증. 독립 60문항 및 혼합 동시성 1·4의 10,800회 부하 PASS. 오출처·비정답 후보 잔존, 운영 하이브리드 미활성. [검증 기록](VERIFICATION.md#2026-12-04-독립-질문반복-부하-검증) |
| 배포·복구 | 백엔드 Blue-Green, 프런트 교체, 실패 복구 및 이미지 보존 구현 | `acfb170`의 CI/CD 5개 작업 성공. 프런트·Green 이미지, Nginx 8082, Redis 컨테이너·볼륨 보존과 공개·관리자 헬스체크 PASS. [배포 기록](DEPLOYMENT.md#2026-12-04-cms-랜딩-개편-운영-배포) |

랜딩 성과·트러블슈팅·LLM·캐시 콘텐츠는 관리자 UI로 작성했다. 새 배치·편집기는 `255322d`로 커밋하고 `acfb170`으로 운영 배포했다. 실제 홈의 섹션 순서·제목·내부 링크와 1440/768/390/360px 표시 및 관리자 위치 선택을 확인했다. 기존 자기소개와 새 랜딩 콘텐츠는 분리 표시된다. [검증 기록](VERIFICATION.md#2026-12-04-cms-기반-랜딩-개편)

2026-12-07에는 `1ea9360` 위 작업 트리에서 격리 평가 API에 후보 진단을 추가하고 실제 E5·Qdrant에서 의미·음성 질문 36건을 검증했다. 음성 오출처 3건은 모두 키워드에서 유입됐다. 의미 질문의 비정답은 키워드·벡터 양쪽에서 확인했다. [출처 유입 검증](tech-vector-search-design.md#2026-12-07-실제-벡터-후보-유입-검증) · [다음 작업](ROADMAP.md#ai-assistant-후속-계획)

## 개발 환경

2026-12-07 문서 기준 `cf13f85` 위 작업 트리에서 개발·운영 Codex 오케스트레이션을 추가했다. 5역할·기존 접두어·독립 실행/검수·상태/재개·제한 fallback을 구성하고 offline 29건과 실제 5역할 모델·도구를 검증했다. 최종 fixture 경계 독립 검수 PASS. OmniRoute 실연동은 BLOCKED, IDE 전체 입력 등 미검증은 별도다. 전역 설정·App Studio·기존 Combo·애플리케이션 소스와 운영은 변경하지 않았으며 미커밋이다. [범위별 판정](orchestration/VALIDATION.md)

같은 작업 트리의 2차 고도화는 [PHASE2](orchestration/PHASE2.md)와 [작업 상태](orchestration/tasks/SETUP_V2.md)를 따른다. 분석 접두어·난이도 프로필·실제 sandbox 권한·프로세스 중단 복구·JSONL 사용량·최소 A/B/C 실측을 추가한다. 비교 3조건의 품질은 통과했으나 토큰/호출 절감은 관측되지 않았으며 실제 JSON 이벤트의 model/effort는 미노출이다. 서비스 상태와 구분하고 독립 검수 판정을 별도 기록한다.

## 미확인 정보

- 과거 ChatGPT Work 대화와 비공개 메모. 저장소, 과거 커밋에 남은 TECH 자료 및 조회 가능한 CI 기록을 기반으로 정리했다.
- 운영 Redis의 볼륨 전환 후 별도 재생성 반복과 업무 데이터의 실시간 정합성은 미확인이다. 내부 점검 결과는 [배포 기록](DEPLOYMENT.md)에 있다.
- Vector DB는 격리 실험 단계이며 운영에 적용하지 않았다. 독립 데이터 일반화 성능과 운영 도입 판단은 미확인이다. 모델 Tool Calling의 저장소 외 과거 검토 여부도 미확인이다.
- 로컬 CLI에서 세 종류의 자연어 요청이 해당 스킬과 문서를 선택했다. 일반 읽기 전용 세션의 프런트 리뷰어 호출과 SessionStart 시작 훅 실행을 확인했다. 세션 재개 훅은 [VERIFICATION](VERIFICATION.md)의 미실행 범위에 있다.

업무 진입점은 [PROJECT_CONTEXT](PROJECT_CONTEXT.md), 남은 확인은 [ROADMAP](ROADMAP.md), 배포 기록과 운영 확인 범위는 [DEPLOYMENT](DEPLOYMENT.md)에 있다.

Codex 업무별 실행 옵션과 리뷰어 설정을 후속 작업으로 추가했다. 일반 CLI 시작은 Medium 기본값을 사용하며 업무별 스크립트는 명시한 인수에 따라 모델과 수준을 선택한다. [모델·추론 정책](PROJECT_CONTEXT.md#codex-모델과-추론-수준)

기존 Codex 설정은 PR #14로 main에 반영됐고 후속 보완은 `b5c626e`에 커밋됐다. 명령 승인 범위, 자동 배포 승인 조건, AI 후속 로드맵과 실사용 근거를 정리했다. [PR #14](https://github.com/KimSunWooo/portfolio/pull/14)
