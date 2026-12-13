# M2 누적 예산 연속 실행 및 실제 재평가

- ID: autonomous-ax-m2-continuation
- 상태: BLOCKED · 로컬/독립 안전성 PASS, 실제 스모크 응답 호환성 FAIL
- 시작: 2026-12-13T05:05:17.256691+00:00
- 사용자 요청: `졔속진행` — 이전 호환성 후보의 실제 재평가를 위한 후속 절차를 진행한다.
- 기준: feat/autonomous-ax-m1 / 1b163d8 + 이전 로컬 호환성 수정/문서 미커밋. 신규 사용자 .codex/config.toml 변경은 보존하며 편집하지 않는다.
- 승인: 기존 명시 USD0.50 누적 한도를 유지한다. 기존16/24회·600microUSD·hold/debt0을 차감하고 최대8회 후속 실행만 허용한다. 새 USD0.50 예산을 발급하지 않는다. 운영/Git push/배포 승인 없음.
- 범위: 만료 parent 승인·원장 증빙을 보존하는 단일 후속 claim, 잔여 cap·전송 게이트 검증, 신규 typed 목표8개 fixture·로컬/독립 검수·조건부 실평가. M3/운영/자연어 Chat·RAG 변경 없음.
- 역할: Architect `budget_continuation_plan` 설계 완료; Developer `continuation_evaluation` 신규 합성 평가/실행기; Developer `budget_continuation_backend` 원장/전송 게이트 구현. 독립 Reviewer는 구현 후보 동결 후 지정. PM만 상태 파일 갱신.
- 기존 증거: tmp/work-comparisons/2026-12-13-ax-budget-continuation/before.json에 기존 증거6개·사용자 config·이전 후보 manifest 해시를 고정했다. 실제 provider 추가 POST0.
- 계획: parent6파일 변경 없이 parent lock 아래 CREATE_NEW 단일 claim + 잔여 cap의 successor 원장을 결속한다. 불완전 발급·UNKNOWN·동시 중복은 fail closed. 구현 확정은 Architect 원본을 따른다.
- 완료 기준: 로컬 반례/회귀 실제 PASS + 별도 Reviewer PASS 이후만 유료 송신. first smoke1 성공/정산 확정/집계 일치 때만 최대 나머지7. 실패 즉시 중단·전체8행 분모/NOT_TESTED 보존. 결과를 구현 성공·실연동·소규모 품질·운영 적용으로 분리.
- 검수 재작업: 초도 독립 FAIL4건 → 1차 source 원본 경계 잔여FAIL → 마지막2차87건/독립LOCAL_SAFETY PASS. 코드 재작업2/2 종료, 이후 실제 스모크FAIL로추가수정/송신중단. HIGH: 부모 잠금 조기 해제, 자식원장+witness 일관 과거쌍 복원 수용, 후속 동의/gate의 실행중 철회 미검사. MEDIUM: Gradle실패/summaryPASS일때 보존판정PASS 가능. 실제gate/후속claim0·추가POST0유지. [독립 원본](../../autonomous-ax/M2_CONTINUATION_REVIEW.md).
- 초도 로컬 검증: 기존60+신규backend11+harness6=77/77·실패/오류/스킵0, Gradle0. source manifest cc1f9b2b0ebe981772ec64d71255b9d19ad9ee638b3821e4c948809e0932f349. 독립Reviewer가raw77건/parent6/configSHA를대조했으나안전반례4건으로FAIL,유료진입조건불충족. 증거 backend/{verification.json,junit,source.sha256}.
- 증거: tmp/work-comparisons/2026-12-13-ax-budget-continuation/ — 명령/종료 코드/원시XML/해시/비용/8개행/TXT.
- 다음: 계획 확정 → 두 독립 소유 범위 구현/로컬 검증 → 독립 검수 → 단가/manifest/승인 계보 동결 → smoke 및 제한된 후속 평가 → 문서.
- 미확정: 실제 provider 응답 필드, 수정 후 호환성/업무 품질·성공 시간은 실행 전 NOT_TESTED. h11 음성 오출처 품질 FAIL·운영 보류 유지.

- 설계 확정: [M2_CONTINUATION_PLAN](../../autonomous-ax/M2_CONTINUATION_PLAN.md). 원본6파일 그대로 + 부모의 단일 후속 claim + 후속별도mode/시작표식, 부분상태는 자동복구 없이차단.
- 입력 동결: 신규 typed 목표8개, 과거20tuple과중복0을검증예정. 최종 manifest SHA `071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1`. 합성주문데이터를재사용하므로폭넓은일반화품질로확대하지않는다.
- 가격 확인: 2026-12-13 공식 gpt-6-luna Standard/default 단가·low 지원을확인했고 price-check.json에기록했다. API청구서금액은NULL.

- 개발중 실패/보완: 초기8개 중 LIVE 2025-05-13 단일 목표가 과거 blocked-04와 중복돼 manifest 단위2건이 실패했다. 외부호출0/발급전 holdout-06을 LIVE 2025-05-11~13(3주문·9수량·10580원)으로 변경했다. fixture-preflight-correction.json에 초기/최종hash·근거를 보존한다.

- 1차 재작업 소유: budget_continuation_backend R1/R2/R4(model); continuation_evaluation R3(wrapper) 및 R4증거묶음/ENV연결. 원장전체리셋·시간우회·권한확대없음. bundle SHA는 frozen spec rawSHA와분리해해시순환을피한다.

- 1차 결과: 지정10suite84/84(실패/오류/skip0), wrapper12모의반례PASS. R1/R2/R3 및 동의/gate철회는 독립수용. R4잔여는목록SHA만대조해wrapper사전검증과Gradle컴파일사이원본변경검출누락. `review-rework1.md` 및 rework1/backend/, rework-1/ 증거보존.
- 마지막2차범위: LiveContinuationEvidence가 manifest101개 실제원본을raw바이트로검사하고발급/시작/최종송신전원본변경을거부. binarywrapper포함,경로정규화. 마지막독립FAIL이면BLOCKED중단.

- 최종 로컬: 10 named suite87/87·실패/오류/skip0·Gradle0. Python모의12건PASS. source101manifest SHA3641ca0614ab1e30787d9d0350edcf59fb8ca22c042191a79902e4d53208e5a4, reviewer문서SHAd42a40c63f422bd9c5272035f5aa8239dfdfb2513a987891122c2b2c0dab1093. 원시rework2/backend/와pm-local-rework2.json직접대조.
- 실제발급: prepare exit0/targetJUnitPASS, sameapproval888bf04e-2588-401b-aa4a-d36cf1aab638/새run64a6d36d-de8b-41fc-a0d9-a112cc9fbb31/issuancef4abd8ea-e9f4-44cb-93d0-0a1306c187ca. cap8/499400micro, parent6불변/child초기0확인후원격run한번.
- 실제결과: run exit1/targetJUnitFAIL. 첫baseline1개 qty1/700PASS, 모델MODEL_RESPONSE_FIELDS/UNKNOWN/projection0. API1/도구read0/result0/추가집계0. 나머지7NOT_TESTED, 총8행보존. 광범위품질/성공성능NOT_TESTED.
- 지출/예약: 부모16회의기지출추정600micro + 신규1회UNKNOWN예약230884micro = 예산노출231484micro(USD0.231484)<=500000. 총실POST17. 새실제토큰/정산액/청구서는NULL, 예약을실청구로보고하지않는다. child1entry/generation2/proof있음/usageBinding·actualNULL, hold유지/debt확인0.
- 원인진단: JUnit구조로그NUMBER 지문1d960da63cffa014/c5e68f01ab8b81a9가 frequency_penalty/presence_penalty후보명SHA와각각일치. rawkey/value미보관,후보오프라인대조·진단API0. 이전16도같은원인이었다고단정하지않는다.
- 실행차단: 원PASS gate는 evaluation-gate-before-paid.json보존/currentgateBLOCKED. bundle/spec/부모6/child승인·원장·witness·progress·claim·start보존. 닫힌helper예상exit2로키읽기/재송신전차단. 최초1회뒤추가유료0.
- 독립실평가대조: actual-evaluation-review.md(기존frozenreview파일수정0). run/JUnit/8행/금액/부모6/config/source101/marker직접대조,불일치0.
- 종료검증: Docker조회0/Testcontainers잔존0; commit/push/merge/운영배포0. .codex/config.toml기존사용자편집불변. 최종문서/TXT와최종diff확인후종료.
- 다음작업: 메타데이터후보의공식계약/자료형/비실행분류를새호환작업으로확정하고,UNKNOWN비용의신뢰가능한대사또는보수적노출처리조건부터검토. 기존원장/시작표식을지우거나새500000micro승인으로리셋하지않는다. 운영/M3/h11보류유지.
- 기준모델: Architect gpt-6.2-astra/high, Developer gpt-6.2-sol/medium, 독립security_reviewer gpt-6.2-astra/high(역할설정). 실제Codex토큰/비용telemetry NOT_AVAILABLE. 서비스API는servedgpt-6-luna/default관측이나신규usageNULL.
- 산출물: [구현·실제결과](../../autonomous-ax/M2_CONTINUATION_IMPLEMENTATION.md), [독립코드검수](../../autonomous-ax/M2_CONTINUATION_REVIEW.md), tmp/work-comparisons/2026-12-13-ax-budget-continuation/implementation-and-verification.txt.

- 종료: 2026-12-13T05:53:01.514850+00:00 · source101/부모6/config/동결설계·migration불변·diffcheck0·gate閉鎖/TXT/원본링크검증기준.
