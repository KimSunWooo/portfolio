# Project Overview

이 프로젝트는 관리자 CMS, 커뮤니티,
이커머스 및 AI 운영 Assistant를 포함하는
풀스택 웹 서비스이다.

## Technology Stack

- Java 21 / Spring Boot / Spring Security / JPA
- Next.js / React / TypeScript / Zustand
- MySQL / Redis / Flyway
- Docker / Nginx / AWS EC2
- OpenAI API / RAG / Tool Calling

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

- 점검 업무: inspect Skill
- 신규 기능 개발: develop Skill
- 오류 수정: troubleshoot Skill
- 코드 검토: review Skill
- 테스트 및 기능 검증: verify Skill
- 배포: deploy Skill
- 기술 문서 관리: document Skill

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
- 배포 후 서비스 헬스체크를 수행한다.

## Documentation Rules

- 주요 구현 및 기술 결정 사항을 기록한다.
- 해결된 오류는 트러블슈팅 기록을 확인한다.
- 중복 기록을 작성하지 않는다.
- 해결 커밋과 실제 검증 결과를 근거로 작성한다.
- CURRENT_STATE.md에 주요 진행 상황을 갱신한다.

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
