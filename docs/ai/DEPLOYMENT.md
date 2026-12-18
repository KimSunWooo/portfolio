# 배포와 복구

## 2026-12-18 PR #15 병합 후 자동 배포 복구

2026-12-18 11:23:27 KST `2a3e9a96019eef5e97f640d0863fde06633f3546` 배포가 성공했다. 활성 Green 8082에서 Blue 8081로 전환했고 프런트·백엔드 이미지 SHA 일치, Flyway V12~V14 적용, 내부·공개 헬스체크 및 Redis 컨테이너 보존을 확인했다. AX 기능 플래그는 기본 비활성이다. [운영 검증](autonomous-ax/MAIN_CICD_REPAIR.md#github-actions-및-운영-확인) · [GitHub Actions](https://github.com/KimSunWooo/portfolio/actions/runs/50207256930)

## www 접속 시 로그인·게시판 CORS 차단 복구

`2026-12-14T12:11:13+09:00` 운영 확인. `www.swportfolioservices.com` 페이지가 `swportfolioservices.com` API를 호출했다. 로그인 OPTIONS는 `www` Origin에서 HTTP 403 및 허용 헤더 누락, 대표 Origin에서 HTTP 200이었다. 백엔드 재시작은 0이고 대표 주소의 상품·게시판·이력 API는 HTTP 200이었다.

`frontend/next.config.ts`에 정확한 `www` 호스트를 대표 HTTPS 주소로 보내는 임시 307 규칙을 추가했다. 경로·쿼리를 보존하는 규칙이다. 운영 Dockerfile 빌드, 독립 검수, 로컬 컨테이너의 3개 경로 × 3개 Host 비교를 통과했다. 카드 패치를 포함한 최종 diff SHA-256은 `414458615a70fe5bfcd1ad1446dfb6fce1f1fbe89c0d3d36afb6119a5baaad8c`이다.

프런트 `88af63366ca5`를 이미지 `sha256:56deb97ca9d757899a4f4557d1e08a929124d3e4b5489ff2596b85c9ec2af586`으로 단독 교체했다. 직전 프런트는 `portfolio-frontend-before-canonical-www`으로 보존했다. 기존 Green 백엔드와 Redis의 ID가 유지됐다. 운영 Chromium에서 www 로그인 경로·next 쿼리, 게시판 HTTP 200 및 글 표시, 홈 해시·카드 2개, API 네트워크 오류 0을 확인했다. 빈 로그인 요청 400과 토큰 없는 갱신 요청 401은 서버 응답 확인용이며 실제 계정 로그인은 테스트하지 않았다. 소스는 기존 프런트 교체 작업 트리 및 `tmp/work-comparisons/selected-work-frontend-release/cards-and-www.patch`에 보존한다.

## Selected Work 카드 복원 · 운영 프런트 단독 교체

- 확인 시각 `2026-12-14T12:02:01+09:00`. 사용자 요청으로 [운영 홈](https://swportfolioservices.com/#projects)의 `Trouble Shooting`과 `E-Commerce Demo` 카드를 복원했다. 이전 프런트의 기준 `05b2a25230da2449968e5c68261182541900caee`에 `frontend/src/app/page.tsx` 패치만 적용했다. 패치 SHA-256 `2a78888382168d2c83ea2b00b8764b4ad6ffd1d733b525a1fb76f6f0a8c9daf2`. CMS 프로젝트 목록은 기존 조회 경로를 사용한다.
- 배포 이미지 `portfolio-frontend:05b2a25-selected-work-2a78888`, ID `sha256:b63772a30a1c1b255c0c27b46e2cd0c8d4dbe79cd3afaef4e46d4caaed14f70c`, 프런트 컨테이너 `f48a259e2e1b`. 기존 배포 잠금 아래 포트 3000의 프런트만 교체했다. Green 백엔드 `458be7814f5b`, Redis `fbd82922ee3a`의 컨테이너 ID를 전후 대조했다. Nginx와 DB에는 변경을 가하지 않았다.
- 검증 PASS. 운영 Dockerfile 빌드와 홈 단위 2/2, 로컬과 운영 Chromium의 1440px 2열·390px 1열·카드 링크·키보드 포커스, HTTPS 홈 및 공개 상품 API를 확인했다. 독립 정적 검수에서 제안된 서비스 데모 탐색 랜드마크를 복원했다.
- 기존 프런트 컨테이너는 `portfolio-frontend-before-selected-work-2a78888` 이름으로 보존했다. 런타임 공개·내부 API 변수는 기존 값을 사용했고, 프런트 소스에서 참조하지 않는 서버용 설정은 새 컨테이너에 전달하지 않았다.
- 소스와 배포 근거는 `tmp/selected-work-hotfix` 및 `tmp/work-comparisons/selected-work-frontend-release/`에 보존한다. 이번 배포는 기존 main에 반영되지 않은 프런트 단독 교체다. 같은 main으로 일반 CI/CD 재배포 시 카드 패치가 빠질 수 있다.

## 2026-12-04 CMS 랜딩 개편 운영 배포

- 승인: 사용자의 ‘커밋 및 배포’ 요청에 따라 대상 main SHA·자동 배포 경로·서비스 영향·복구 기준을 안내한 뒤 실행했다.
- 커밋: 구현 `255322d`, 원격 README 변경을 보존 병합한 배포 SHA `acfb17037a3819b639705740253d7f22ad522cac`. main과 작업 브랜치 푸시 완료. `backend/**`, `frontend/**`, `ops/**` 변경으로 자동 배포했다.
- 결과: [Actions #86](https://github.com/KimSunWooo/portfolio/actions/runs/47310554331)의 backend-tests·frontend-checks·verify-deploy·build-and-push·deploy 5개 작업 모두 성공.
- 운영 확인: 프런트 컨테이너 `7865b2459e58`과 Green 백엔드 `db080d5ff18e`의 이미지 태그가 모두 배포 SHA와 일치한다. Nginx는 `127.0.0.1:8082`로 라우팅한다. 기존 릴리스 `f718225`의 Blue 슬롯에서 전환했다.
- 보존 확인: Redis ID `fbd82922ee3a` 및 `portfolio_redis-data:/data` 마운트가 배포 전후 동일하고 `PONG`을 반환했다. 운영 DB 마이그레이션 추가·스키마 변경·운영 벡터 활성화는 없다. 운영 검색은 keyword다.
- 공개·관리자 검증: 홈·상품 API HTTP 200, CMS 성과·트러블슈팅·LLM·캐시 섹션과 기존 자기소개 분리, 내부 링크 같은 탭 이동, 1440/768/390/360px 표시 PASS. 실제 관리자 로그인으로 새 위치 선택 편집기를 확인하고 로그아웃 HTTP 200을 확인했다. 해당 검증에서 콘텐츠는 수정하지 않았다.
- 롤백: 실행 없음. 기존 배포 스크립트의 이전 이미지·슬롯·Nginx manifest 복구가 준비돼 있으며 DB/CMS 콘텐츠 복구는 별도다.
- 근거: [검증 기록](VERIFICATION.md#2026-12-04-cms-기반-랜딩-개편), 로컬 `tmp/work-comparisons/2026-12-04-landing-production-deployment/`의 `deployment.json`, `live-checks.json`, 익명 화면 캡처. 확인 시각 KST 2026-12-04 19:05경.

## 경로와 환경

- [deploy.yml](../../.github/workflows/deploy.yml)은 수동 실행 또는 경로 필터를 충족하는 main push에서 검증 후 같은 커밋 SHA로 백엔드·프런트 이미지를 만들어 배포한다. 스크립트와 관련 운영 파일을 EC2에 전달한다.
- 자동 배포 경로는 `backend/**`, `frontend/**`, `deploy.sh`, `ops/**`, 루트 `docker-compose.yml`, 배포 워크플로다. 앞의 백엔드·프런트 경로에서 Markdown은 제외된다. `.codex/`, `.agents/`, 루트 AGENTS.md, `docs/`, `scripts/codex/` 변경만 포함된 병합은 경로 조건을 충족하지 않는다. PR #14의 main 병합 커밋 `1b4cfda`에는 Actions 실행 기록이 없었다. [PR #14](https://github.com/KimSunWooo/portfolio/pull/14)
- [deploy.sh](../../deploy.sh)와 [슬롯 함수](../../ops/lib/slots.sh)는 Nginx 설정에서 활성 포트 8081/8082를 확인하고 반대 백엔드를 기동한다. API 준비 검사를 통과한 뒤 프런트를 교체해 SSR 내부 주소와 준비 상태를 확인하고, Nginx upstream 전환 후 공개 홈·상품 API를 점검한다. 프런트 단일 컨테이너 교체에는 짧은 중단이 가능하다.
- 운영 이미지는 [백엔드 Dockerfile](../../backend/Dockerfile)의 prod 프로파일을 사용한다. MySQL/RDS와 Redis 연결의 현재 운영 값 및 마이그레이션 이력은 배포 전에 별도로 확인한다. [루트 Compose](../../docker-compose.yml), [격리 검증 Compose](../../compose.verify.yml), [AI 로컬 Compose](../../compose.ai-local.yml)는 목적이 다르다. AI 로컬 Compose는 기존 DB에 연결하므로 격리 검증은 별도 verify 구성에서 수행한다.
- 두 슬롯의 Redis 호스트·포트·DB가 같으면 대화 복구용 키를 공유한다. 루트 Compose의 AOF 설정과 현재 운영 Redis 마운트·보존은 각각 확인한다. [대화 저장 설계](redis-conversation-store.md)

## 배포 전후 확인

1. 대상 SHA 및 브랜치, 백엔드·프런트 이미지의 동일 SHA 태그, 검증·빌드 결과, DB 마이그레이션 호환성, 이전 이미지·복구 manifest를 확인한다.
2. 자동 배포 대상 경로를 포함하면 main push 또는 GitHub PR 병합 전에 트리거 경로와 실제 서비스 영향을 알리고 해당 배포에 대한 명시적 승인을 받는다. 변경 파일 목록이 잘렸거나 흐름을 확정할 수 없으면 GitHub 비교와 경로 조건을 다시 확인한다. [GitHub Actions 경로 필터](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#onpushpull_requestpull_request_targetpathspaths-ignore)
3. 승인된 범위에서 `deploy.sh --backend-image <이미지:SHA> --frontend-image <이미지:SHA>`를 실행한다.
4. 실제 SHA와 활성 슬롯, Nginx와 HTTPS, 프런트 SSR, 공개 및 승인된 주요 API의 상태와 오류 로그를 확인한다. 기록에는 환경과 결과만 남긴다.

## 실패 경계

- 준비 검사 실패는 새 백엔드를 중지하고 로그 조사용으로 보존한다. 전환 이후 실패는 이전 백엔드·프런트·Nginx 상태를 백업과 manifest로 복구한다. 복구 실패 시 조사 자료를 보존한다.
- [recover-service.sh](../../ops/nginx/recover-service.sh)는 `--backup <디렉터리>`로 계획을 확인한다. 실제 복구는 승인 후 `--apply`를 사용한다. 공개 서비스가 정상 응답하면 기본적으로 적용을 거부한다.
- 앱 롤백은 Flyway 변경을 되돌리지 않는다. 실행 중단이나 호스트 재기동은 스크립트 복구 트랩 밖의 조건이다. 오래된 SHA 이미지 정리는 공개 검사 성공 뒤에 진행하고 현재·직전 버전을 보존한다.

## 확인 기록

| 근거 | 확인 범위 |
| --- | --- |
| [2026-10-13 장애 분석](../incidents/2026-10-13-backend-readiness.md) | 당시 기동 실패, 롤백 후 공개 응답과 최초 Flyway 도입 조건. |
| [Actions run 40907382291](https://github.com/KimSunWooo/portfolio/actions/runs/40907382291), `83eaae3` | README가 연결한 과거 배포다. GitHub 조회에서 검증·빌드·배포 5개 job 성공을 확인했다. |
| [VERIFICATION](VERIFICATION.md) | 이번 배포·복구 모의 회귀 PASS. 운영 배포·서버 접속·서비스 헬스체크는 NOT RUN이며 현재 배포 SHA·슬롯은 미확인이다. |

## 2026-12-02 후속 공개 응답 확인

`b5c626e` 기준 후속 작업에서 공개 홈·상품 API를 읽기 전용으로 확인했다. 결과는 [VERIFICATION](VERIFICATION.md#2026-12-02-후속-점검tech-조사-검색-수정)에 있다. 현재 배포 SHA·슬롯·Redis·Flyway 상태는 SSH 접속 경로가 없어 미확인이다. 배포·슬롯 전환·DB 변경은 수행하지 않았다.

## 2026-12-02 Introduction 너비 수정 배포

- 승인: 사용자에게 커밋·트리거 경로·서비스 영향·복구 방법을 안내한 뒤 운영 자동 배포 승인을 받았다.
- 대상: `main`, `2b5b0101f92b6d813535f8caa2e0cfb4d656c047`. `git push origin main` 완료. 변경은 Introduction CSS와 해당 문서 3개 파일이며 프런트 CSS가 자동 배포를 유발했다. 기존 AI 검색 변경은 미커밋으로 보존했다.
- 결과: [Actions 46905315942](https://github.com/KimSunWooo/portfolio/actions/runs/46905315942)의 5개 job 성공. KST 2026-12-02 배포 완료, 2026-12-03 공개 반영 검증 완료. 상세 실행·응답·반응형 너비는 [VERIFICATION](VERIFICATION.md#2026-12-02-메인-introduction-너비-수정)을 따른다.
- 롤백: 실행 없음. 운영 내부 슬롯·Redis AOF·Flyway 이력은 직접 조회하지 않았다. 이 배포 결과 기록은 후속 미커밋 문서다.

## 2026-12-03 TECH 오류 식별자 검색 수정 배포

- 대상은 `main`의 `5f0f7becdd9f993366d85b758e552988599a176b`이다.
- 첫 실행은 백엔드 Docker 빌드의 Gradle 의존성 조회에서 Maven Central HTTP 429를 받아 실패했다. EC2 배포 단계는 건너뛰었다.
- 같은 SHA의 실패 작업을 재실행해 백엔드·프런트 이미지 빌드와 푸시, EC2 배포 스크립트 실행에 성공했다. Nginx 설정 검사 성공과 배포 후 공개 홈·상품 API HTTP 200을 확인했다. [Actions 실행](https://github.com/KimSunWooo/portfolio/actions/runs/47007120743)
- 롤백은 실행하지 않았다.

후속 공개 검증에서 인증 정보 없이 HTTPS GET을 실행했다. 홈과 `/api/products`는 각각 HTTP 200, 관리자 전용 `/api/admin/ai-chat`은 HTTP 403을 반환했다. 후속 관리자 검증에서 로그인 HTTP 200, `remember=false`로 보낸 `403으로` TECH 질의 HTTP 200, 출처 ID 33·7과 답변 내 `[TECH:33]`, 로그아웃 HTTP 200을 확인했다.

### 2026-12-03 운영 내부 확인

- PASS · 실행 중인 프런트 및 Green 백엔드 이미지 태그는 모두 `5f0f7becdd9f993366d85b758e552988599a176b`이다. Nginx 설정의 백엔드 주소는 Green 포트 `127.0.0.1:8082`다.
- PASS · Redis의 AOF 설정은 활성화 상태이며 마지막 쓰기와 재작성 상태는 `ok`다.
- FAIL · Redis의 데이터 경로는 `/data`이며 Docker 컨테이너 마운트가 없다. 현재 구성은 컨테이너 삭제·재생성 시 AOF 보존을 충족하지 못한다. 컨테이너 재생성 검증은 NOT RUN이다.
- PASS · 운영 DB의 Flyway 이력을 읽기 전용으로 조회했다. baseline 0과 V1–V11이 모두 성공으로 기록되어 있다.

### 2026-12-03 운영 Redis 영속 볼륨 전환

- 승인된 EC2의 운영 Compose와 저장소 작업 트리에 `redis-data:/data`를 추가했다. 같은 Redis 8.10.1 이미지로 Redis 컨테이너만 재생성했다.
- 첫 시도는 `redis-check-aof`가 읽기 전용 마운트에서 AOF를 열지 못해 중단됐다. 기존 컨테이너를 다시 시작하고 `PONG`을 확인했다. 재시도에서는 쓰기 가능한 준비용 볼륨에 검사 도구를 연결하고 수정 옵션 없이 검사했다.
- 정상 종료 이후 백업한 AOF 아카이브의 SHA-256과 복원된 multipart AOF를 검사했다. 전환 후 `portfolio_redis-data`의 `/data` 마운트, `PONG`, AOF 로딩 완료 및 쓰기 상태 `ok`, DB 0의 키 개수 5 → 5를 확인했다. 마지막 전환의 백업은 EC2의 `~/redis-aof-backup-20261203T022709Z-qKGMhZ`에 보존했다.
- 전환 후 공개 홈·상품 API, 관리자 로그인·AI 대화 조회·로그아웃은 모두 HTTP 200을 반환했다. 애플리케이션 재배포와 DB 변경은 수행하지 않았다.

### 2026-12-03 Redis 설정 커밋의 자동 배포

- `main`의 `f7182250a09f69361b80ca197008a24a6f167520`을 푸시했다. `docker-compose.yml` 변경으로 자동 배포가 시작됐고, 검증·이미지·EC2 배포 5개 작업이 모두 성공했다. [Actions 실행](https://github.com/KimSunWooo/portfolio/actions/runs/47020628222)
- 운영 프런트와 Blue 백엔드에서 대상 SHA 이미지 실행 및 Nginx의 `127.0.0.1:8081` 라우팅을 확인했다. 배포 전후 Redis 컨테이너 ID가 같았으며 `portfolio_redis-data:/data`, `PONG`, AOF 활성화 및 마지막 쓰기 상태 `ok`를 확인했다.
- 공개 홈·상품 API, 관리자 로그인·AI 대화 조회·로그아웃은 모두 HTTP 200을 반환했다. 롤백은 실행하지 않았다.
