---
name: deploy
description: 배포 준비 상태 점검, 빌드, 배포 계획,
  사용자 승인, 헬스체크 및 롤백을 관리한다.
---

# Deployment Workflow

기본 동작은 배포 준비 및 점검이다.
실제 운영 배포는 반드시 별도의 승인을 받는다.

## Phase 1. Preflight

- AGENTS.md의 배포 참조 문서에서 직전 확인 상태와 복구 절차를 확인한다.
- 대상 브랜치 및 커밋을 확인한다.
- Git 작업 트리가 깨끗한지 확인한다.
- 기존 deploy.sh를 분석한다.
- `.github/workflows/deploy.yml`의 `main` push·경로 필터를 확인한다. PR 병합과 직접 push 모두 대상이며, 해당 작업으로 main에 들어갈 변경 전체를 대조한다.
- Docker 및 Nginx 설정을 확인한다.
- 환경변수는 값 노출 없이 존재 여부만 검증한다.
- DB Migration 위험을 검토한다.

## Phase 2. Quality Gate

- 백엔드 테스트 및 빌드
- 프런트엔드 검증 및 빌드
- Docker 구성 검증
- 코드 리뷰
- 필수 테스트 성공 여부 확인

필수 검증 실패 시 배포를 중단한다.

## Phase 3. Deployment Plan

- 배포 대상 서버
- 배포할 Git 커밋
- 실행 예정 명령어
- 예상 서비스 영향
- 기존 버전 백업 여부
- DB 변경 여부
- 롤백 방법

위 내용을 보고하고 명시적인 사용자 승인을 받는다.
자동 배포가 예상되면 어떤 변경 경로가 트리거인지 명시하고, main push·PR 병합 전에 운영 배포 승인을 받는다. 일반 병합 승인과 운영 배포 승인 범위를 확인한다.

## Phase 4. Approved Deployment

승인된 서버, 커밋, 명령 범위에서만 수행한다.
기존 배포 스크립트를 우선 사용한다.
Blue-Green 구조가 있다면 기존 절차를 유지한다.

## Phase 5. Post-deployment

- 컨테이너 및 프로세스 상태
- 애플리케이션 헬스체크
- Nginx 라우팅
- HTTPS 연결
- 주요 API 응답
- 사용자 및 관리자 기능
- 오류 로그

## Phase 6. Rollback

배포 실패 시 추가 변경을 중단한다.
사전에 승인된 롤백 절차가 있다면 실행한다.
그 외에는 문제와 롤백 계획을 보고한다.
DB 롤백은 별도 안전성을 검토한다.

## Final Report

- 배포 시도 후 확인한 커밋, 헬스체크 결과, 롤백 여부를 DEPLOYMENT에 기록하고 CURRENT_STATE를 갱신한다.
- 배포 대상 커밋
- 배포 결과
- 서비스 접속 및 헬스체크 결과
- 주요 기능 검증 결과
- 장애 및 롤백 여부
