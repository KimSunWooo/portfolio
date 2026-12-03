# 배포와 복구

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
