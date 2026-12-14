# AX 개발 이슈 TECH 게시와 검색 코퍼스 보존

2026-12-14. 사용자 명시 요청에 따라 최근 개발 이슈 네 편을 운영 트러블슈팅 게시판에 등록했다. 기존 관리자 인증 게시 API를 사용했으며 직접 DB 수정, 애플리케이션 코드 변경, 서비스 배포, 유료 모델 호출은 하지 않았다. 인증 정보는 환경변수 이름 ADMIN_USER_ID/ADMIN_USER_PASSWORD로 읽어 실행 중에만 사용했고 문서·로그·증거에 값을 남기지 않았다. 게시 뒤 생성한 관리자 세션은 로그아웃 응답200으로 정리했다.

## 게시 결과

| ID | 게시물 | 상태 |
| --- | --- | --- |
| 45 | [Responses 응답 penalty metadata와 UNKNOWN 보류](https://swportfolioservices.com/community/45) | IN_PROGRESS. 수신 계약의 로컬 수정·검증 완료, 실제 provider 호환 재평가 남음 |
| 46 | [usage 미확정과 UNKNOWN 비용·후속 실행 차단](https://swportfolioservices.com/community/46) | IN_PROGRESS. 보수적 예약·잔여한도 설계와 실제 비용 대사를 구분 |
| 47 | [Flyway 테스트 클래스패스 입력 집합 누락](https://swportfolioservices.com/community/47) | RESOLVED. 격리 실행기의 실제 loader 입력 집합·중복 schema 검사 범위 |
| 48 | [키 인계 후 Gradle 재빌드와 검증 출력 불일치](https://swportfolioservices.com/community/48) | RESOLVED. 격리 실행기의 출력 digest 인계·재빌드 제외 범위 |

발행일은2026-12-14다. 발생일은 글45·46·47은12월13일, 글48은12월14일의 검수 이슈로 기록했다. 글47은 최초검수기록을추가대조해발생일만13일로정정했고해결커밋일14일및본문은유지했다. 관련 a1f4ca0·fc88023의 실제 커밋일은 모두12월14일KST이며 해결 확정 범위와 과거 코드 보존을 구분했다. 본문의 커밋 설명은 현재 확인된 코드 이력과 검증 범위에 맞췄다.

## 중복·형식·근거 검수

기존42개 TECH 본문과 신규4개를 원인 단위로 대조했다. 기존 브로커 자동 설정 제외 글의 클래스패스 언급은 Flyway 입력 검사 이슈와 다르다. 신규45는 응답 파서의 수신 계약,46은 불명 사용량의 회계·실행 한도,47은 검증할 입력 집합,48은 검증 뒤 실행 순서를 다룬다. 각 글은 기존 TECH의 발생일·상태·심각도·기술스택·ERROR LOG·CONTEXT 필드와 Markdown 적용 내용·검증 범위·원인·재발방지·한계·관련커밋 형식을 사용한다.

초도 초안의 근거 링크와 과거 시점의 커밋 설명, 해결 범위 등에 대한 필수 지적을 보완했고 별도 Reviewer가 최종 PASS를 판정했다. 본문 승인 초안 SHA-256은 `b209797f6e70b5f6f370e90b8243d0896c5ceb13b45de89abf806a5cd0019a02`다. GitHub 근거 링크16개는 실제 fullSHA Git 객체를 대조했다. 최종 게시 본문은 검수한 초안과 동일하다. 날짜 정정 후 전체payload SHA-256은 `7d7160efaeb2ef797ad47c8716ab6ff4ceedd810b9372b3f347da8646f157da7`이며, 해당 단일필드 변경도 독립 대조 후 인증PUT200/공개GET200으로확인했다.

## 실제 게시 검증

- 인증 POST 네 건 모두201. 반환 ID45–48을 기록하고 공개 상세 GET으로 제목·본문·TECH 필드·상태·발행일을 재대조했다.
- 전체 공개 목록42→46건, 기존42개의 제목·카테고리·발행시각·고정상태는 유지됐다. 기존 글을 수정하는 PUT/DELETE는 실행하지 않았다. 정상적인 상세 조회는 기존 서비스 동작상 조회수와 updatedAt을 갱신한다.
- 공개 페이지 네 주소 모두HTTP200. 실제 브라우저 렌더링/반응형 시각 검증은 실행하지 않았으며 페이지 응답과 공개 API 필드 검증으로 범위를 한정한다.
- 최초 실행기는 /api 상대 경로 로컬 검사 불일치로 인증·네트워크 전 exit1이었다. 경로 조합만 교정한 다음 동일 승인 초안으로 실행했고 최종 exit0이다. 실패 단계의 게시·키 읽기·로그인은0이었다.
- 신규 모델 호출0. 이전 UNKNOWN 실제비용·운영 검색 품질·h11 FAIL/운영 보류를 바꾸지 않았다. 기존 서버를 재기동하지 않았다.

## 검색 테스트 자료와 동결 규칙

신규4개 게시 원문은 [게시물 스냅샷](evidence/ax-troubleshooting-posts-2026-12-14.json), 기존42+신규4=46개 문서의ID·상태·본문 해시는 [코퍼스 매니페스트](evidence/ax-troubleshooting-corpus-2026-12-14.manifest.json)에 저장했다. 전체46개 본문 스냅샷과 원시 영수증·검수·재조회 결과는 `tmp/work-comparisons/2026-12-14-ax-troubleshooting-publication/`에 보존한다. 이 자료는 여러 시점의 공개 조회를 결합한 문서 스냅샷이며 DB의 원자적 시점 스냅샷이라고 주장하지 않는다.

코퍼스 버전은 `portfolio-tech-ax-2026-12-14-v1`, canonical JSON SHA-256은 `fb266d8751c2c8560b10ce6d94765353cfb1d3c6d4415c99ee545221a18749d1`다. 기존글과신규글의본문을동일UTF-8 canonical JSON으로고정하고조회수/updatedAt같은조회부수값은평가본문해시에서제외했다.

향후 keyword·vector·hybrid 비교는 같은 문서 버전과 전처리를 사용하고 embedding 모델·청킹·색인 버전도 별도로 기록해야 한다. 이 게시물들은 검색할 문서이며 독립 질문·정답셋 자체가 아니다. 게시/개발 중 노출된 질문은 회귀로 분류하고, 새 holdout 질문과 인수 기준은 모델 응답을 보기 전에 따로 동결한다. 현재 Qdrant/E5 색인 동기화, 검색 정확도·속도·부하 평가나 운영 hybrid 활성화는 실행하지 않았다.

[작업 기록](../orchestration/tasks/PUBLISH_AX_TROUBLESHOOTING.md)
