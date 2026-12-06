# 작업별 workflow와 판정

| 요청 | 단계 | 제한 |
| --- | --- | --- |
| 빠른 점검/상세 분석 | check / Inspector | Luna/low 3줄 / 상세 분석, 기능 수정 금지 |
| 설계 | Architect, 필요할 때만 선행 Inspector | 구현으로 자동 확장 금지 |
| 일반 개발 | Developer → Reviewer | 독립 세션 |
| 오류 수정 | 필요하면 Inspector → Developer → Reviewer | 원인·회귀 근거 확보 시 `--type develop`으로 조사 생략 |
| 복잡한 개발 | Inspector → Architect → Developer → Reviewer | 필요한 경우에만 전체 흐름 |
| 독립 검수 | Reviewer | 기존 구현 읽기·검증, 직접 수정 금지 |
| 단순 콘텐츠 | Publisher | 문서·초안 또는 명시 승인된 CMS |
| 트러블슈팅 콘텐츠 | 필요하면 Inspector → Publisher | 충분한 실제 해결 근거에 `--evidence-complete`면 Publisher만 |

첫 단계를 선택하는 것은 PM의 책임이다. `plan`/`task init --workflow`는 선택된 단계 목록을 저장하고 무조건 다섯 역할을 호출하지 않는다. 상세 난이도와 현재 검증은 [PHASE2](PHASE2.md)를 따른다. 네이티브 AGENTS 흐름과 독립 CLI 상태 전이는 같은 책임 분리를 따른다.

## 상태 전이

`PENDING → IN_PROGRESS → REVIEW → PASS → 다음 단계/COMPLETED`

- 새 JSON CLI 성공에는 정상 turn.completed·세션·이벤트 완결성이 필요하고 REVIEW로만 이동한다. exit0·자가보고만으로 PASS가 아니다. HIGH/CRITICAL은 로컬 실행 전 APPROVAL_WAIT를 거친다.
- 실행 인증/권한/스코프 문제는 BLOCKED, 기타 실행 오류는 FAIL이다. PM은 확인 범위에 따라 NOT_TESTED를 기록할 수 있다.
- PASS는 실제 성공 세션·근거 파일 및 해시·입력/지정 파일/역할 지침·Git SHA의 일치가 필요하다. PM이 별도의 테스트 관측을 확인하고 명령·종료 코드·근거를 기록한다.
- 일반 명령/종료 코드 필드는 PM의 확인 기록이다. 파일이 있다는 이유만으로 테스트 내용이 참임을 보장하지 않는다. 임의 JSON 수정을 막는 암호학적 원장은 아니며 PM/로컬 운영자를 신뢰한다.
- Reviewer의 세션 ID는 Developer와 달라야 한다. 모델은 Developer Sol과 Reviewer Astra이며 2차의 기본 effort는 둘 다 medium, 고위험 검수는 high/xhigh다. 검수 PASS는 운영 배포 승인이 아니다.
- 검수 FAIL을 같은 상태에서 PASS로 덮어쓰지 못한다. `rework`는 Developer로 돌리고 후속 결과를 무효화하되 이력을 보존한다. 최대 2회 후 FAIL은 BLOCKED다.
- 사용자가 다시 진행을 명시한 경우 남은 블로커를 새 범위로 제한해 수정한다. 이전 FAIL/재작업 기록을 삭제하거나 같은 자동 루프를 무한 연장하지 않는다.

## 세션 복구와 외부 실행

중단된 실행은 잔존 그룹이 살아 있거나 종료 불명일 때 BLOCKED로 보존하고 종료 확인 뒤 NOT_TESTED로 전환한다. `resume`은 모델 실행·외부 게시·배포를 자동 반복하지 않는다. 별도 재시작 요청 전에 외부 반영 결과·승인·완료된 단계·SHA를 확인한다.

운영 CMS 등록·DB 변경·AWS·Git push·배포는 별도 사용자 요청/승인 범위다. 이번 검증에서는 실행하지 않는다. 기존 서비스/LLM Assistant의 코드와 운영 권한을 개발 오케스트레이션 설정에 섞지 않는다.

## 상태 소유권

메인 PM만 `tasks/*.json`을 갱신한다. 역할은 결과·근거를 반환하며 상태 파일을 직접 고치지 않는다. 동일 ID 잠금과 최대2세션/파일/Developer writer 잠금에 더해 task JSON과 별도인 durable active 점유를 admission 잠금으로 검사한다. 부모 사망이나 task 손상·삭제로 남은 실행의 자원을 새 작업이 탈취하지 못한다. unknown/spawning은 보수 차단한다. 원자적 저장이 다른 툴/수동 편집기까지 통제하는 것은 아니다.

각 작업에는 ID·요청·workflow·단계·담당 역할·요청/관측 모델·시각·파일·결과·블로커·후속 단계·Git·승인 기록이 연결된다. 실제 service CURRENT_STATE와 중복 상태를 만들지 않는다.
