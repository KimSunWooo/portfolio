# Autonomous AX M2 실제 어댑터·합성 DB 평가

- ID: autonomous-ax-m2-live
- 상태: BLOCKED · 실제 응답 호환성 FAIL (로컬 안전성 PASS 유지)
- 기준: feat/autonomous-ax-m1 / 사용자 커밋 a9b9dc7 (m2 independent). 착수 작업트리 clean. 기존 M1/M2 검증은 변경 영향이 없는 한 재사용한다.
- 사용자 요청: '커밋은 내가 했고, 다음단계 진행.' 프로젝트 로컬 실제 어댑터·M1 snapshot 연결·평가 준비 구현으로 분류했다. 이 에이전트가 commit/push/merge/배포할 권한은 없다.
- 범위: M2_LIVE_PLAN.md. 실제 Responses 계약·엄격 제안 검증/회계와 같은 합성 MySQL checkpoint의 고정/모델 경로 비교, read-only oracle·전송 경계·승인별 내구 예산. M3/운영/실데이터 전송 없음.
- 외부 승인: 기존 정책상 유료 호출/데이터 전송의 명시 범위가 필요해 async 질문으로 '기존 OpenAI Responses·합성만·총USD1 이내' 또는 '외부콜 없이 로컬만'을 제시했다. 현재 답변 미수신. elapsed time·기본 선택은 승인이 아니다. 승인 전 실제 API POST 0.
- 후보 설정: 기존 Chat 기본 모델 gpt-6-luna. 공식 문서에서 function calling/low 및 Standard 단가·cache write/usage 계약 확인. 모델 계정 접근·실제 서빙 모델·실측 품질과 별도다. 가격/모델명 추측 안 함.
- 역할/소유: Architect M2_LIVE_PLAN.md 작성 완료. Developer A는 ax/model/·모델 테스트·approval journal, Developer B는 ax 직속 신규브리지·MySQL fixture/평가. 동일 파일 동시 소유 없음. PM만 이 상태 파일 갱신. 독립Reviewer 별도 세션, 재작업 최대2회.
- 핵심 안전성: 실제 vendor response/call ID 별도결속·서버ID치환금지, 원문/DB행/소스/집계 외부전송0, 목표당model1/tool1 및 결과2ndPOST0. 운영VERIFIED빈목록·평가UNVERIFIED분리. Testcontainers재생성에도승인총량유지하는filelock/fsync/atomic journal, UNKNOWN hold보존·재시작자동전송0.
- 스키마: V12–V14는 커밋된 원본 보존. 현계획에서 신규migration미요구, 내구결속/유일성불가능 반례가 나오면 최소가산변경을PM에 보고한다.
- 증거: tmp/work-comparisons/2026-12-13-autonomous-ax-m2-live-evaluation/. 실제명령/exit/count·source/fixture hash·차단/미실행/가격사용량NULL을구분한다.
- 현재 완료: Git/계획/기존의도 확인, 공식Responses/model/pricing 계약 확인. local개발2역할 시작.
- 현재 미완료: 중립계약·HTTP어댑터·내구원장·실MySQL브리지·로컬시험·독립검수·(승인조건충족시)실제예비평가·중앙문서/TXT.
- 검수 재작업: 0/2.
- 후속 게이트: 명시승인·계정접근·가격/상한·합성localPASS·독립fixture동결 전 실모델평가BLOCKED. 소규모평가를운영VERIFIED/품질·비용절감확정으로승격하지 않는다.
- h11 품질FAIL·운영보류 유지.

- 사용자승인수신: '+0.5달러 한도로 진행'. 기존질문의범위(기존OpenAI Responses·합성목표/공개schema만)에서이번task전체누적USD0.50로확정한다. 최초USD1제안은상향승인아니며500000microUSD가상한이다. model/입출력/call한도는더작은정책을적용한다. 사용자비용질문들은승인으로치환하지않았고이명시메시지부터승인기록한다.
- 실제송신전local통합PASS/독립검수/fixture·가격·승인manifest동결필요. 실제endpoint global표준api.openai.com이며특정processingresidency를보장한다고기록하지않는다. .env값/키는PM전용실행프로세스에서만읽고출력·문서화하지않는다. 원문/실데이터·DB집계외부송신0·배포없음.
- 계정접근검증: .env값을출력하지않는PM전용GET /v1/models/gpt-6-luna HTTP200/id일치. paidPOST0. 초기sandbox네트워크실패후정상승인실행으로조회했으며model-access.txt에metadata만기록.
- B 초기local실행: AxPairedSalesMySqlTest4/4·합성20/20baseline/loopback, 실제외부POST0·loopback16요청/16읽기·사전차단4는0. broad필터에opt-in2skip이있었으며PASS분모에합산안함. source작은집계보완후최종exact검증예정.
- 독립fixture: backend/src/test/resources/ax/m2-live/SHA256SUMS hash ca8f40ffaef2c9a1393f6ced4d033f8ff0e0a05a4342e89c59db8db49a44f094; 실행전동결·실모델노출전. 전송후튜닝하지않고전체20분모보존.
- 최초검수에서유료gateFAIL발견,POST0유지: 실제send직전기한/권한재검사누락·DB/file정산중단대사·정상과거journal복원검출·공식vendor부가metadata/추가청구/0usage모순처리·B준비/정리실패시20분모보존반례. 정식첫배치작성중이며현재A최종local실행원시근거보존후최대2재작업정책으로수정한다.
- 최초독립FAIL확정: A R1–R4 HIGH(송신직전승인·정상과거journal복원·공식metadata호환·별도청구/0usage), A R5 MEDIUM(DB/file대사), B R6 MEDIUM(준비/정리실패시20분모보존). local71예정69PASS2optin제외는실행증거이며품질PASS아님. 보고서 M2_LIVE_REVIEW.md.
- 1차재작업1/2 승인: A R1–5·B R6. B는실제checkpoint완료거부·cleanupcontrol거부2반례와행별단계/관측치보존·후속NOT_TESTED를동결했고runtime은A최종통합대기. A는두원장대사·durablewitness·최종sendgate·metadata/billing안전보완중. 실제유료POST0.
- 실제평가PMwrapper를tmp의run-approved-evaluation.py에작성했고py_compile종료0. 명시승인0.5/fixture/source hash·독립검수PASS gate없으면실행불가. 아직approval초기화도하지않았다.
- 1차통합78/78(8suite)실행PASS·fail/error/skip0. 독립재검수는R2/R3/R4/R6수용·R1 HIGH(DB마지막잠금대기중manifest철회)·R5 MEDIUM(DB기지출후승인/업무권한종료시cost-only대사불가)잔여FAIL. A에마지막2차재작업2/2승인,최종FAIL이면BLOCKED중단한다. B추가소견없음.
- PM보조실행기사전지적수정: 승인/가격기한동일1h, gate의immutableidentity+consentSHA검증, credential은wrapperENV전용/별도PM공급기로.env의OPENAI_API_KEY만주입(키출력/argv저장없음). py_compile0·ID/cap/path변조digest차이확인·실제prepare는PASSgate없어BLOCKED(exit2)로파일/송신0. Reviewer소스수용확인.
- 아직paid승인파일초기화안함/실POST0, GET모델접근200은별도non-generating증거다.
- 최종로컬진입PASS: 독립ReviewerR1–R6잔여0, 최종54/54와M1/접수26동일소스재사용·fixture/A19/B7·V12~14 불변·전용cleanup0을확인. 실제품질PASS아님.
- source-before-paid.sha256 및 immutableidentity/consent/fixture/review hash를evaluation-gate.json에고정. 승인USD0.50/max24/예정16로one-time prepare→run을진행한다. 이시점아직실승인발급/유료POST0.

## 실제 평가 결과 — 2026-12-13

- 고정approval/run identity와source291파일/fixture/가격/consent hash로one-time prepare Gradle0(유료0),run Gradle0(실제16송신)수행. source변경없음. JUnitexit0은fixture안전조건검증이며모델품질PASS아님.
- 고정baseline20/20. 모델유효16개모두MODEL_RESPONSE_FIELDS, 도구읽기/결과0·재집계0. 통과4개는사전차단사례뿐이며LLM정확도4/20으로보고하지않는다. endtoend호환성FAIL, 실제인자/업무정확도·성공성능NOT_TESTED.
- 실제usage input2928/output600·cache/write/reasoning0. 단가계산원값USD0.0005928, 요청별microUSD올림원장600(USD0.000600). provider청구서금액미확인(NULL), hold/debt/unknown0·16개증빙/witness세대48일치·승인0.50이내. 추가송신0.
- 원인은ResponsesHttp.onlyCall의최상위ROOT_FIELDS검사거부. 어떤미지원필드였는지는원문미보관으로미확정. 실제model내용오답으로단정하지않는다. exposed fixture는후속회귀자료이며새독립품질근거로재사용금지.
- 독립Reviewer도실행/20행/예산/291해시를대조하고실연동FAIL·최종BLOCKED로판정했다. 로컬PASS와분리, 최초/1차/2차검수기록보존. 최대2회수정후실필수FAIL이므로이번task추가코드수정/유료호출중단.
- evaluation-gate.json을BLOCKED로닫고이전PASS발급gate/consent는*-before-paid.json으로보존. live-approval/journal/witness/고정ID는초기화·삭제·재발급하지않음.
- 최종cleanup: 모든org.testcontainers=true조회exit0/출력0, source291파일불변. 운영DB/AWS/배포/commit/push/merge미실행.
- 다음: 미지원필드명/타입만값없이남기는진단,공식metadata와strict행동검증분리·새호환후보/로컬회귀·독립검수후재평가범위별도확정. 이번입력집합은이미노출되어신규독립정확도에재사용하지않는다. M3/운영승격금지·h11FAIL/보류유지.
- PM 최종대조: 실제20개고유case/16정산합계600micro/홀드0·54원시XML/291실행파일불변·문서로컬링크누락0·git diff --check0. cleanup전체Testcontainers출력0. 최종JSON/TXT저장,추가유료시도는planned16회완료후0이다.
- 관측시각은final JSON의verifiedAt, 시작/사용모델토큰의개발세션실측/비용은NOT_AVAILABLE이며서비스API실측usage와구분한다. 현재BLOCKED해제를위해기존gate/승인ID/원장을재발급하거나삭제하지않는다.
