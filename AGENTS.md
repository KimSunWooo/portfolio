# Project Overview

이 프로젝트는 관리자 CMS, 커뮤니티,
이커머스 및 AI 운영 Assistant를 포함하는
풀스택 웹 서비스이다.

## Technology Stack

- Java 21 / Spring Boot / Spring Security / JPA
- Next.js / React / TypeScript / Zustand
- MySQL / Redis / Flyway
- Docker / Nginx / AWS EC2
- OpenAI Responses API / 서버 주도 근거 검색

실제 의존성 버전과 구현 상태는
현재 소스코드를 기준으로 판단한다.

## General Rules

- 모든 설명과 작업 보고는 한국어로 작성한다.
- 기존 아키텍처 및 코드 컨벤션을 유지한다.
- 수정 전 관련 코드와 의존성을 분석한다.
- 작업 목적에 필요한 최소한의 변경을 수행한다.
- 기존 기능의 호환성을 유지한다.
- 불필요한 의존성 추가와 리팩토링을 금지한다.
- 추측으로 구현 상태를 단정하지 않는다.

## Task Routing

| 작업 | Skill | 먼저 확인할 문서 |
| --- | --- | --- |
| 점검 | inspect | [CURRENT_STATE](docs/ai/CURRENT_STATE.md), [ROADMAP](docs/ai/ROADMAP.md), [VERIFICATION](docs/ai/VERIFICATION.md) |
| 개발 | develop | [PROJECT_CONTEXT](docs/ai/PROJECT_CONTEXT.md), [ARCHITECTURE](docs/ai/ARCHITECTURE.md), [DECISIONS](docs/ai/DECISIONS.md) |
| 오류 수정 | troubleshoot | [TROUBLESHOOTING](docs/ai/TROUBLESHOOTING.md), [DEVELOPMENT_HISTORY](docs/ai/DEVELOPMENT_HISTORY.md) |
| 검증 | verify | [VERIFICATION](docs/ai/VERIFICATION.md) |
| 배포 | deploy | [DEPLOYMENT](docs/ai/DEPLOYMENT.md), [CURRENT_STATE](docs/ai/CURRENT_STATE.md) |
| 코드 검토 | review | 변경 경로에 해당하는 [ARCHITECTURE](docs/ai/ARCHITECTURE.md), [VERIFICATION](docs/ai/VERIFICATION.md) 절 |
| 문서 관리 | document | [PROJECT_CONTEXT](docs/ai/PROJECT_CONTEXT.md)의 문서 안내와 대상 원본 |

현재 작업과 관련된 문서와 절만 읽는다. 상태가 바뀌었을 수 있으므로 기준 커밋과 현재 브랜치·작업 트리를 대조한 뒤 관련 코드, 설정 및 실제 검증 결과를 확인한다. 파일 경로는 저장소 루트 기준이다.

## Codex 모델과 추론 수준

- 작업 난이도에 맞는 [모델·추론 정책](docs/ai/PROJECT_CONTEXT.md#codex-모델과-추론-수준)을 참고한다. CLI에서 실제 설정을 선택하려면 `scripts/codex/run.sh`에 업무 또는 수준을 지정한다.
- 일반 `codex`의 자연어 요청은 업무와 스킬을 선택하는 데 사용된다. 세션의 모델·추론은 시작 옵션 또는 사용자의 `/model` 선택으로 변경한다. 단순 점검은 Luna/Low, 일반 개발은 Sol/Medium, 복잡한 설계·리팩토링·원인 분석은 Astra/High를 기준으로 삼는다.
- 복합 실패, 반복 오류, 근본 원인 미확인, 여러 계층 변경, 보안·데이터 손실 위험이 보이면 상향 근거를 보고한다. 상호작용 세션에서는 사용자가 모델 선택기로 변경할 수 있다.
- 단순 업무는 단일 에이전트로 처리한다. 복잡한 분석이나 독립 검증에 필요한 리뷰어만 호출하고, 역할별로 겹치지 않는 경로와 질문을 전달한다.
- Git diff, 관련 문서·코드와 기존 검증 결과부터 확인한다. 로그는 오류 전후와 필요한 집계만 읽는다. 모델과 추론 수준에 관계없이 보안·데이터 정합성과 필수 검증 기준을 적용한다.

## Before Work

1. Git 브랜치와 작업 트리 상태를 확인한다.
2. 기존 미커밋 변경사항을 파악하고 보존한다.
3. 관련 문서와 소스코드를 확인한다.
4. 작업 범위 및 완료 조건을 정의한다.
5. 복잡한 작업은 단계별 계획을 작성한다.

## Backend Rules

- Controller에 비즈니스 로직을 집중시키지 않는다.
- Service 계층의 트랜잭션 범위를 검토한다.
- JPA 쿼리와 N+1 문제를 확인한다.
- 동시성 및 데이터 정합성을 검토한다.
- Redis 캐시와 DB 간 일관성을 유지한다.
- 기존 예외 처리 및 API 응답 구조를 유지한다.
- 스키마 변경은 Flyway Migration으로 관리한다.

## Frontend Rules

- TypeScript 타입 안정성을 유지한다.
- 기존 API Client와 Zustand 구조를 활용한다.
- 로딩, 오류, 빈 데이터 상태를 처리한다.
- 사용자 및 관리자 접근 권한을 검증한다.
- 기존 화면 디자인의 일관성을 유지한다.

## AI Assistant Rules

- LLM 답변의 근거와 출처를 확인한다.
- 실제 서비스 데이터와 추론을 구분한다.
- Tool Calling의 입력과 권한을 검증한다.
- RAG 검색 결과의 신뢰성을 검토한다.
- 모델 호출 실패와 타임아웃을 처리한다.
- 대화 세션의 사용자별 격리를 유지한다.
- LLM 호출 비용과 토큰 사용량을 고려한다.
- DB 변경은 사용자 승인 및 서버 검증을 요구한다.

## Security Rules

- API Key, JWT Secret, DB 비밀번호를
  출력하거나 문서 및 Git에 저장하지 않는다.
- 사용자별 데이터 접근 권한을 검증한다.
- 운영 DB를 임의로 수정하지 않는다.
- 운영 환경의 비밀정보를 모델에 전달하지 않는다.
- 인증 및 인가 로직 변경 시 보안 테스트를 수행한다.
- [명령 승인·검토 권한의 적용 범위](docs/ai/PROJECT_CONTEXT.md#명령-승인과-리뷰-권한)를 따른다. 위험 명령은 표현 방식과 관계없이 같은 승인·금지 기준을 적용한다.
- 강제 push와 직접적인 Docker 볼륨 삭제를 금지한다. Git 미추적 파일 정리와 배포 실행은 승인 범위에서 수행한다.

## Git Rules

- 기존 사용자 변경사항을 삭제하지 않는다.
- 작업 범위를 벗어난 파일을 수정하지 않는다.
- git reset --hard 및 강제 push를 금지한다.
- 승인 없이 commit, push, merge하지 않는다.
- 승인 없이 main 브랜치에 반영하지 않는다.
- 작업 종료 전 git diff를 검토한다.

## Testing Rules

- 기존 테스트 및 실행 명령을 먼저 확인한다.
- 변경 사항에 맞는 회귀 테스트를 추가한다.
- 테스트 결과를 PASS, FAIL, NOT RUN으로 구분한다.
- 실제 실행하지 않은 테스트를 성공으로 보고하지 않는다.
- 테스트 실패를 숨기기 위해 검증 조건을 약화하지 않는다.

## Deployment Rules

- 배포 전 기존 deploy.sh 및 인프라 설정을 분석한다.
- 빌드 및 관련 테스트 성공 여부를 확인한다.
- 운영 설정 및 마이그레이션 위험을 확인한다.
- 배포 대상과 Git 커밋을 명확하게 식별한다.
- 롤백 방법을 확보한다.
- 실제 운영 배포 전 사용자 승인을 받는다.
- GitHub에서 `main` 반영 전 `.github/workflows/deploy.yml`의 push·경로 조건을 확인한다. 자동 배포를 발생시키는 push 또는 PR 병합 직전에 대상 브랜치·SHA, 트리거 경로, 예상 영향과 롤백을 안내하고 운영 배포에 대한 명시적 승인을 받는다.
- 배포 후 서비스 헬스체크를 수행한다.

## Documentation Rules

- 주요 구현 및 기술 결정 사항을 기록한다.
- 해결된 오류는 트러블슈팅 기록을 확인한다.
- 중복 기록을 작성하지 않는다.
- 해결 커밋과 실제 검증 결과를 근거로 작성한다.
- 주요 기능 개발은 CURRENT_STATE, DEVELOPMENT_HISTORY 및 변경된 ARCHITECTURE 절을 갱신한다.
- 오류 수정은 기존 원본 또는 TROUBLESHOOTING에 남기고, 주요 해결 이력을 DEVELOPMENT_HISTORY에 연결한다.
- 주요 기술 결정은 DECISIONS에 근거와 적용 범위를 기록한다. 실제 검증 결과는 VERIFICATION 또는 연결된 원본에 한 번 기록한다.
- 승인된 배포와 헬스체크 결과는 DEPLOYMENT와 CURRENT_STATE에 반영한다. 남은 작업이나 우선순위가 바뀌면 ROADMAP을 갱신한다.
- 미커밋 작업은 기준 커밋과 작업 트리를 구분해 기록한다. 접근할 수 없는 대화나 운영 상태는 미확인으로 남긴다.

## Completion Report

작업 종료 시 다음 항목을 보고한다.

1. 작업 목적
2. 변경 내용
3. 변경 파일
4. 테스트 결과
5. 해결되지 않은 문제
6. Git 상태
7. 배포 상태
8. 다음 권장 작업
