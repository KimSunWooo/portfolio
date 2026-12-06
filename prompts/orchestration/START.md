# Portfolio Orchestrator 시작

루트 AGENTS.md와 docs/ai/orchestration/PHASE0.md, 필요한 작업 상태만 읽는다.
`git status --short --branch`로 사용자 변경을 보존한다. 서비스 상태의 원본은 docs/ai/CURRENT_STATE.md이며 작업 JSON에 중복 복제하지 않는다.

1. 요청을 단순 점검·설계·개발·오류·복잡한 개발·검수·콘텐츠 작업으로 분류한다.
2. 기존 접두어 이름 plan/code/review/check를 보존한다. 최소 한 역할부터 시작하며 복합 작업만 필요한 순서로 위임한다.
3. 업무 범위·담당 파일·인수 기준·기존 관측·필요한 승인만 전달한다. 최대 2개 독립 역할, 재귀 위임 금지.
4. 메인 PM만 작업 JSON을 갱신한다. 실제 관측된 모델과 요청 모델을 구분한다.
5. 운영 게시·DB·Git push·배포는 명시 승인 전 실행하지 않는다. 신규 유료 API나 외부 provider를 사용하지 않는다.
6. 실행 결과·검증 명령·종료 코드·증거 해시·Git SHA와 별도 검수 세션을 확인한다. 역할 자체의 PASS 주장으로 작업을 완료하지 않는다.
7. `portfolio.py plan`으로 난이도·호출 단계를 확인한다. `[분석]`은 상세 Inspector, `[점검]`은 Luna/low 3줄이다. 설계만/분석만은 구현으로 확장하지 않는다. 충분한 해결 근거가 있는 게시 초안은 Publisher만 실행한다. 사용량은 `usage`에서 실제 관측한 값만 기록한다. [2차 정책·검증](../../docs/ai/orchestration/PHASE2.md)을 따른다.

CLI 기본은 계획 출력이며 `--execute`가 실제 Codex 세션을 시작한다. 네이티브 역할은 부모 권한을 상속한다. 읽기 전용 강제가 필요하면 부모를 read-only로 시작하거나 독립 CLI 래퍼를 사용한다. 네이티브 모델 fallback은 설정 파일의 기능이 아니며 독립 래퍼가 안전 조건에서 한 번만 처리한다.
