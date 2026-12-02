---
name: develop
description: 신규 기능 구현, 기존 기능 개선,
  API 개발 및 리팩토링을 수행한다.
---

# Development Workflow

## Phase 1. Analysis

- AGENTS.md의 개발 참조 문서에서 관련 절을 확인한다.
- 요구사항과 완료 조건을 정의한다.
- 기존 구현 및 관련 의존성을 분석한다.
- Git 작업 상태를 확인한다.
- 영향받는 API, DB, UI를 식별한다.

## Phase 2. Design

- 구현 방식과 대안을 비교한다.
- 변경 대상 파일을 정의한다.
- 데이터 정합성과 보안을 검토한다.
- 기존 기능과의 호환성을 확인한다.
- 대규모 변경은 사용자 승인 후 진행한다.

## Phase 3. Implementation

- 기존 코드 스타일을 유지한다.
- 필요한 최소 범위의 코드를 수정한다.
- 입력값 검증과 예외 처리를 구현한다.
- 필요한 단위 및 통합 테스트를 작성한다.

## Phase 4. Verification

- 변경된 기능의 테스트를 실행한다.
- 기존 기능의 회귀 여부를 확인한다.
- git diff --check를 실행한다.
- 별도 코드 리뷰를 수행한다.

## Phase 5. Report

- 주요 기능은 CURRENT_STATE, DEVELOPMENT_HISTORY와 변경된 ARCHITECTURE 절에 반영한다.
- 주요 기술 결정은 DECISIONS에 기록한다. 실제 검증 결과는 VERIFICATION 또는 연결된 원본에 기록한다.
- 구현 내용
- 변경 파일
- 테스트 결과
- 요구사항 충족 여부
- 발견된 문제
- 남은 작업

승인 없이 commit, push, merge, 배포하지 않는다.
