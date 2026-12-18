# M2 생성 metadata 계약과 UNKNOWN 노출 보존

- ID: autonomous-ax-m2-metadata-recovery
- 상태: BLOCKED
- 사용자 요청: 앞선 실제 스모크 FAIL 보고 후 `진행`. 별도 후속 계약·보수적 노출 처리 작업이며 이전 검수/실패/2회 재작업 이력은 보존한다.
- 기준: feat/autonomous-ax-m1 / 1b163d8 + 기존 다수 미커밋 변경. 사용자 .codex/config.toml 및 이전 작업을 보존한다. commit/push/운영 배포 없음.
- 목적: 지문이 일치한 frequency_penalty/presence_penalty를 한정된 비실행 metadata로 검증하고, 새 실제 사용량을 꾸미지 않은 상태에서 추가 검증 가능 조건을 확정한다.
- 범위: 파서/관련 회귀, UNKNOWN을 유지한 예산 보수 승계 설계, 조건이 충족될 경우 한정된 합성 호환 회귀. 정상 서비스/Chat/RAG/UI/migration/M3/운영 변경 없음.
- 역할/소유: metadata_contract_fix Developer는 ResponsesHttp/관련2테스트 및 strict codec의 opt-in decimal reader 최소 확장. unknown_exposure_plan Architect는 M2_METADATA_RECOVERY_PLAN.md만 작성. 금융 구현 및 독립 Reviewer는 계획 확정 후 배정. PM만 본 상태 기록 갱신.
- 기존 비용: 실제17POST, 과거16건 정산 추정600microUSD + 신규1건 UNKNOWN예약230884 = 노출231484. 미정산 actual/usageBinding/청구액은 NULL이며 0으로 바꾸지 않는다.
- 승인: 기존 누적500000microUSD·24회 상한을 유지한다. 숫자상 잔여268516microUSD·최대7회만 검토 가능하며 새500000 예산을 발급하지 않는다. UNKNOWN 코어 차단을 해제하거나 기존 marker/claim/원장을 삭제하지 않는다.
- 착수 증거: tmp/work-comparisons/2026-12-13-ax-metadata-recovery/before.json에 원본2세대/닫힌gate/시작표식 및 사용자 config SHA를 고정. 새 API0.
- 파서 계약 후보: 두 필드의 null 또는 유한 numeric[-2,2]만 허용, 실제 값0이라고 가정하지 않음. 요청에 새 parameter를 추가하지 않고 행동/인자/usage/billing 검증은 유지한다. 범위 경계의 소수 반올림을 피하도록 Responses 전용 strict decimal reader만 사용한다.
- 최종 검증: 로컬13suite116/116·실패/오류/skip0·Gradle0 및 모의래퍼16건 PASS. 독립금융검수필수HIGH1건으로BLOCKED. 실제provider재평가는NOT_TESTED, 이번paid/키읽기/prepare0. 명령/종료코드/raw/SHA/TXT를증거폴더에보존했다.
- 독립 검수/재작업: metadata LOCALPASS, 금융초도FAIL5→1차FAIL2→최종2/2후HIGH1잔존으로BLOCKED종료. 자동3차수정및유료실행없음.
- 다음: 별도후속범위에서 test클래스패스 전체 또는 불변실행산출물의 입력검증계약을 확정한다. 이번자동수정은종료한다. 후속검수전 유료smoke·최대6회추가는NOT_TESTED로유지하며 넓은 업무 품질로확대하지않는다.
- 제약: 이전17건 재채점/자동재전송/UNKNOWN0 정산 금지. 원본 실제응답 원문·usage가 없어 정확한 대사에는 별도 신뢰 가능한 근거가 필요하다. h11 품질FAIL/운영 보류 유지.

- 메타데이터 완료: 4파일source34caf07b5278fa6674d130bab4fea072554a4804c9b977fecc5f601b447bba5c, parser13+MySQL14=27/27·실패/오류/skip0·Gradle0. 별도Reviewer 실제파서재컴파일47단언PASS·필수지적0. PM원시XML/4SHA/기존2세대증거/config불변대조. 실제SDK결과는아직NOT_TESTED.
- 금융범위 확정: [계획](../../autonomous-ax/M2_METADATA_RECOVERY_PLAN.md)에따라UNKNOWN을전액유지한잔여cap7/6454000/3584/268516, trustedPM단일claim/start+최종dispatchpermit결합점과회계only경계. metadata_recovery_execution Developer가해당범위구현중,타소유parser4파일변경금지.

- 금융 개발중실행: 최초대상10건중2FAIL은비용조회신원/마지막journal대기검출조건의시험오류로교정,초기raw는교체되어관측기록만보존. 재실행10/10PASS. 전체1차102/102(기존89+신규13)·fail/error/skip0/Gradle0,실M1로컬경로wire7/read7/result7/추가집계0·8행08제외를관측. raw recovery/full-first-pass/. 최종직접replay/guard뒤기한경계2건포함실행진행중,전체독립QA미실행.

- 금융초도후보: 13suite104/104(기존89+신규15)·실패/오류/skip0/Gradle0, source109 SHA23871181dba176620d92a34155f8acc16ea617a24f0879a3816fa6aa4540d8f4. 독립Reviewer원본109/조상26/raw104직접대조했으나실실행경계5건으로FAIL. review-financial-initial.md 원본보존.
- 1차재작업지적: 실제공용evaluator의행덮어쓰기전유실검사(HIGH),마지막lockwait뒤신규approval/currentparentgate검사(HIGH),무키winner-start선확정뒤key전달(HIGH),prepare전에도동일lease로gate닫기(MEDIUM),가격배수정확Decimal검증(MEDIUM). 원소유금융Developer가한배치보완중/새paid0.

- 실행 인계 변경(1차): spec/gate/consent/price/bundle키유지. helper경로 `supply-key-and-run.py [--allow-local-key-fallback] --spec-sha256 ... --bundle-sha256 ... --gate-sha256 ...`만유료진입. 무작위handoff를무키JVM mode=start에전달해발급무결성/단일start와journalg0를검증하고그JUnitPASS승자만키를읽음. runJVM은handoffSHA+credential-joined표식을일회소비. prepare/close/preflight모드는무키. 이전만료파일연장X,새specissuedAt/expiry는전체QA후새1h창으로발급.
- 가격단위: inputNanoUsdPerToken100 / output500 / cachedInput10 / cacheWrite30m125, longContextInputMultiplier2 / output1.5 / threshold272000 / priceVersion openai-standard-2026-12-13. microUSD-per-million의100000/500000/10000/125000와혼동금지. 새pricevalidUntil=spec.priceExpiresAt.

- 재개 확인: 사용자 `재개` 후 rework1 대상20/20·실패/오류/skip0와 래퍼모의11/11을 원시자료로 확인했다. 후보109 SHA78512e184654c23270236af71cd1f13c839259a61dd46cea993544fa658a97f3·metadata4·조상26·사용자config 불변을 재대조했다(resume-pm-check.json). 이전 에이전트 세션은 남아 있지 않아 Developer 전체 영향 회귀와 별도 Reviewer 재검수를 새 세션으로 재개했다. 새 유료0·실제명세/발급/시작 미생성.

- 1차재검수 소스판정 FAIL: 새 MySQL fixture의 전체 Flyway 실행 입력 중 12개가 매니페스트에 빠짐(HIGH), 원시 파일 비교와 REPLACE_EXISTING 사이 유실/교체가 복원될 수 있음(MEDIUM). 이전 지적의 개선과 별개로 유료BLOCKED 유지. Developer의 sandbox캐시잠금 실패 후 PM이 동일범위 Gradle 전체회귀를 직접기동(session83943). 완료 시 raw보존 후 마지막재작업2/2로 두 지적을 한배치 처리하며, 이후 필수FAIL이면 종료한다. API0.

- 1차재작업 전체회귀: PM직접실행 Gradle0/1m59s,13suite113/113·실패/오류/skip0. 명령/종료코드/SHA rework1/full-result.json, raw13XML full-junit/ 보존. 완전stdout파일은실행당시리다이렉트하지않아대화tool출력에남으며XML을정본으로사용한다. 독립소스필수2건이남아최종재작업2/2에 최소Flyway입력결속·완료원본불변저장을배정했다. 실제API0유지.

- 최종재작업2/2 후보동결: source121 SHA f2772c198aa909240871aab1fef4eb5db86ce55fa6a5250a815dff0dec3193f3. Flyway14개+current-schema를양쪽정확목록으로검증하며 raw완료checkpoint CREATE_NEW/기존JSONL같은fd prefix검사후확장·다음송신전결속검사를추가했다. Python모의16PASS(기존11+입력추가/교체5), 실제API0. root최종전체회귀session98095 실행중;샌드박스캐시읽기전용실패exit1은별도로그보존하고승인prefix로재실행했다. 독립최종검수별도실행중. 임의동일UID의모든out-of-band파일조작을차단하는보장으로확대하지않는다.

- 최종독립정적판정: 재작업2/2후 필수실행입력경계1건 잔존으로BLOCKED. main의15개Flyway입력은결속했으나 Gradle test의classpath:db/migration에는 test Java/resources도포함되어 test경로의새migration/동명current-schema를추가검사하지못한다. 현재해당신규파일존재가발견된것은아니며 추가입력거절계약의미충족이다. 자동3차수정/재검수/실제prepare/키읽기/paid를중단하고최종로컬회귀원시결과및문서만보존한다. 기존0.50권한누적,17POST/600추정+230884UNKNOWN예약은변경없다. 다음은 별도후속범위에서 classpath입력또는불변실행산출물의검증계약을먼저확정하는것이며 자동착수하지않는다.

- 종료시각: 2026-12-13T14:34:37.405290+00:00. 최종13suite116/116·실패/오류/skip0·Gradle0(2m6s), 모의래퍼16/16. 별도Reviewer raw13XML/121source/조상26/metadata4 직접대조, 최종HIGH1건잔존 BLOCKED, 검수SHA 2c01fc8f3a5bae0dad230ba7d217a7a1c6b3b814e5bcd7f5c60ba06a2309c433. PM final-integrity.json에서원본·사용자config·설계/마이그레이션무변경확인. 이번API/키읽기/실제prepare0, 기존누적17POST·600추정+230884예약유지. 새로운spec/gate/동의/원장미발급. 테스트컨테이너잔존0(기존portfolio-verify-mysql유지). gitdiffcheck0·HEAD1b163d8/기존branch ahead1·우리commit/push/배포0. 모든진행/증거색인은 tmp/work-comparisons/2026-12-13-ax-metadata-recovery/implementation-and-verification.txt로통합. 미완료: test클래스패스추가입력거절, 실제provider호환·typed업무정확도/성공지연·청구서대사. 다음은별도범위의실행입력검증계약검토이며이번자동재작업은종료한다.
