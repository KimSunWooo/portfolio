# 현재 프로젝트 상태

2026-12-03 기준 `main`의 운영 배포 SHA는 `f718225`다. Redis 영속 볼륨 설정을 저장소에 반영하고, 자동 배포 뒤 동일한 Redis 컨테이너와 볼륨 및 관리자 대화 조회를 확인했다. TECH 조사 검색 수정은 `5f0f7be`로 배포했다. Introduction 너비 수정은 `2b5b010`, Codex 보완은 `b5c626e`로 반영됐다.

| 영역 | 구현 확인 | 검증 상태 |
| --- | --- | --- |
| 웹·API·CMS·커뮤니티 | App Router, Spring Boot, 관리자 API, 프로젝트 설명 이력, 커뮤니티 게시일·표시번호 구현 | 기존 CI 요약 확인. 커뮤니티 게시일 변경의 해당 SHA 성공 여부는 [VERIFICATION](VERIFICATION.md) 참조 |
| 인증·장바구니 | Refresh 회전·폐기, 클라이언트 단일 갱신, MySQL 병합 멱등성 | 기존 CI 및 테스트 코드 확인. 이번 프런트 Node 테스트 PASS |
| 데모 주문·재고·캐시·테스트 결제 | 잠금 및 조건부 전이, 커밋 후 캐시 무효화, DB 결제 클레임 구현 | 기존 MySQL·브라우저 검증 기록 확인. 실 Toss 운영 장애 재검증은 NOT RUN |
| Flyway·구매 분석 | V1–V11, prod·verify 설정, DEMO 경계와 SQL 집계 | 기존 MySQL 테스트 및 로컬 측정 확인. 운영 Flyway baseline 0 및 V1–V11 모두 성공 |
| AI 오류 검색·운영 Chat | TECH·정형 DB·GitHub 근거와 Responses API 호출 구현 | 오류 식별자 뒤 조사 검색 누락을 `5f0f7be`로 수정·배포했다. 백엔드 전체 회귀와 격리 실제 모델 재평가를 완료했다. 결과·비교 한계는 [VERIFICATION](VERIFICATION.md)의 전체 회귀·재평가 절을 따른다. 실제 청구 금액과 운영 TECH 목록은 미확인. |
| Redis AI 대화 | 관리자별 저장·삭제·복원, TTL·임대 구현 | 기존 격리 Compose의 재시작·교차 인스턴스 성공 확인. 운영 `/data`에 영속 볼륨 연결. AOF 복원, 키 5 → 5 및 관리자 대화 조회 확인 |
| Vector DB / 모델 Tool Calling | `48435d2`에 verify 전용 E5·Qdrant 경로와 공통 TECH 검색 구현. 기본 keyword, 모델 Tool Calling 미구현 | 공개 HTTP 순위 26/26 재검증. 독립 60문항 비교 기준 및 혼합 동시성 1·4의 10,800회 부하 PASS. 오출처·비정답 후보 잔존, 운영 미배포. [검증 기록](VERIFICATION.md#2026-12-04-독립-질문반복-부하-검증) |
| 배포·복구 | 백엔드 Blue-Green, 프런트 교체, 실패 복구 및 이미지 보존 구현 | `2b5b010`의 운영 배포 job 성공과 공개 홈·상품 API·Introduction 반응형 너비를 확인했다. [배포 기록](DEPLOYMENT.md). `5f0f7be`의 재실행 배포와 공개 홈·상품 API HTTP 200을 확인했다. 최신 `f718225`의 실행 중인 프런트·Blue 이미지, Nginx 라우팅과 공개 헬스체크를 확인했다 |

랜딩 성과·트러블슈팅·LLM·캐시의 CMS 콘텐츠는 관리자 UI로 작성해 운영 저장을 확인했다. 새 배치·편집기 코드는 `48435d2` 위 미커밋 작업 트리로 로컬 검증 완료이며 운영 미배포다. 따라서 운영의 기존 자기소개 캐러셀에도 새 글이 표시될 수 있다. [검증 기록](VERIFICATION.md#2026-12-04-cms-기반-랜딩-개편)

## 미확인 정보

- 과거 ChatGPT Work 대화와 비공개 메모. 저장소, 과거 커밋에 남은 TECH 자료 및 조회 가능한 CI 기록을 기반으로 정리했다.
- 운영 Redis의 볼륨 전환 후 별도 재생성 반복과 업무 데이터의 실시간 정합성은 미확인이다. 내부 점검 결과는 [배포 기록](DEPLOYMENT.md)에 있다.
- Vector DB는 격리 실험 단계이며 운영에 적용하지 않았다. 독립 데이터 일반화 성능과 운영 도입 판단은 미확인이다. 모델 Tool Calling의 저장소 외 과거 검토 여부도 미확인이다.
- 로컬 CLI에서 세 종류의 자연어 요청이 해당 스킬과 문서를 선택했다. 일반 읽기 전용 세션의 프런트 리뷰어 호출과 SessionStart 시작 훅 실행을 확인했다. 세션 재개 훅은 [VERIFICATION](VERIFICATION.md)의 미실행 범위에 있다.

업무 진입점은 [PROJECT_CONTEXT](PROJECT_CONTEXT.md), 남은 확인은 [ROADMAP](ROADMAP.md), 배포 기록과 운영 확인 범위는 [DEPLOYMENT](DEPLOYMENT.md)에 있다.

Codex 업무별 실행 옵션과 리뷰어 설정을 후속 작업으로 추가했다. 일반 CLI 시작은 Medium 기본값을 사용하며 업무별 스크립트는 명시한 인수에 따라 모델과 수준을 선택한다. [모델·추론 정책](PROJECT_CONTEXT.md#codex-모델과-추론-수준)

기존 Codex 설정은 PR #14로 main에 반영됐고 후속 보완은 `b5c626e`에 커밋됐다. 명령 승인 범위, 자동 배포 승인 조건, AI 후속 로드맵과 실사용 근거를 정리했다. [PR #14](https://github.com/KimSunWooo/portfolio/pull/14)
