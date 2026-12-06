# 작업 기록

`portfolio.py task init`이 만드는 JSON을 메인 PM만 갱신한다. 실제 실행 근거는 Git 제외 경로 `tmp/orchestration-runs/`에 있다. JSON만 Git에 복사해도 해당 근거가 다른 PC에서 자동 복구되지는 않는다. 근거가 없으면 종전 PASS를 재검증한 것으로 보고하지 않는다.

이번 구축 중 `live-*`는 서비스 개발 작업이 아니라 합성 fixture의 실제 모델·도구 smoke 기록이다. 실패·NOT_TESTED 기록은 보존한다. 일부 모델 실행의 초기 도구 읽기 생략/PATH 문제는 성공으로 덮어쓰지 않았으며 후속 별도 작업의 성공과 구분한다.

구축 전체의 완료 범위·외부 BLOCKED·NOT_TESTED와 QA 이력은 [VALIDATION](../VALIDATION.md)의 단일 원본에서 확인한다. 서비스의 남은 검색 품질/운영 도입 과제는 기존 CURRENT_STATE/ROADMAP을 따른다.
