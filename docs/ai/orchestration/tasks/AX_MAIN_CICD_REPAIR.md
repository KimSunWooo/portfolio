# AX main CI/CD 복구

- 상태 IN_PROGRESS. 기준 `f686386dce5d1e6a8665da9070f109194b3d4bec`, PR #15 병합 직후 `main`과 `origin/main` 일치, 시작 작업 트리 깨끗함.
- 요청은 CI/CD 복구, 검증 후 Git 커밋·main 푸시와 기존 자동 운영 배포, 읽기 위주의 운영 검증이다.
- [실패 실행](https://github.com/KimSunWooo/portfolio/actions/runs/50201412930). 백엔드 355건 중 315 PASS, 31 FAIL, 9 SKIP. 원본 백엔드 로그에서 AX 파일 부재 28건과 Flyway V11 기대값 불일치 세 건을 확인했다. verify-deploy·frontend-checks 성공, 이미지 빌드·배포 건너뜀.
- 담당은 메인 PM의 CI·프런트·검증·배포, Flyway Developer, AX Fixture Developer 및 별도 Reviewer다. 중단 후 AX 담당을 재배정했다.
- 기존 운영 프런트의 카드 및 www 교정(8e75db4)을 후보에 보존한다. 운영 AX 활성화 설정은 현재 슬롯에서 발견되지 않았다. 로컬 증빙은 보존하며 유료 호출과 실제 업무 실행을 실행하지 않는다.
- 근거 디렉터리 `tmp/work-comparisons/ax-main-cicd-repair/`. 푸시·배포·검증 결과는 실제 결과 수신 후 기록한다.
- 로컬 검증 완료. 집중 36 PASS·3 SKIP, AX 152 PASS·10 SKIP, 백엔드 전체 346 PASS·10 SKIP, 필수 XML 검사, 독립 검수, 원본 과거 증빙, 빌드, 단위 24건·브라우저 34건과 배포 복구 스크립트 검사 PASS. [검증 원본](../../autonomous-ax/MAIN_CICD_REPAIR.md)
