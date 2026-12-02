---
name: verify
description: 단위 테스트, 통합 테스트, 브라우저 E2E,
  API 및 서비스 동작을 검증한다.
---

# Verification Workflow

## Preflight

- VERIFICATION에서 관련 명령과 기존 결과의 기준 커밋 및 환경을 확인한다.
- 현재 Git 상태를 확인한다.
- 실제 빌드 및 테스트 명령어를 확인한다.
- 운영 환경과 테스트 환경을 구분한다.

## Backend

- 컴파일 및 빌드
- 단위 테스트
- API 통합 테스트
- DB 제약조건 및 트랜잭션 검증
- 인증 및 인가 검증
- Redis 연결 및 데이터 검증

## Frontend

- TypeScript 타입 검증
- Lint
- Production Build
- 사용자 및 관리자 기능 테스트

## Integration

- Docker 컨테이너 상태
- DB 및 Redis 연결
- API 응답
- 브라우저 E2E
- 예외 및 실패 시나리오
- 동시 요청 및 데이터 정합성

## AI Assistant

- 정상 및 비정상 질문
- RAG 검색 정확도
- 근거가 없는 질문의 처리
- Tool Calling 권한 검증
- 대화 저장 및 복구
- 사용자별 세션 격리

## Result

각 테스트를 PASS, FAIL, NOT RUN으로 구분한다.
실행 명령, 성공 및 실패 수, 실패 원인을 기록한다.
주요 결과는 VERIFICATION 또는 연결된 원본에 기록한다. 관련 기능의 확인 상태가 바뀌면 CURRENT_STATE에 반영한다.

모든 필수 테스트가 성공해야 배포 가능으로 판단한다.
