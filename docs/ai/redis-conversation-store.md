# 관리자 AI Chat의 Redis 대화 저장

## 문제와 변경

기준 구현은 `main`의 `45fe112`다. AI Chat 화면은 열릴 때 `GET /api/admin/ai-chat`을 호출하고 마지막 응답 정보까지 복원했다. 저장소는 JVM의 `ConcurrentHashMap`을 사용했다. 같은 서버에 접근하는 동안에는 기록이 보였지만, 새 JVM에는 그 기록이 없었다. `synchronized`의 범위도 한 JVM 안의 대화 객체였다.

새 구조에서는 저장형 POST, GET, DELETE 모두 검증된 JWT의 관리자 주체를 DB의 활성 관리자 역할과 대조하고, 내부 계정 ID만 조회한다. 저장형 요청은 Redis에서 이전 기록을 읽고 저장 권한을 확보한 뒤 기존 TECH·커머스·코드 조회 및 Responses API 경로를 사용한다. GET은 기존 `{messages, lastCall}`을 반환하고 DELETE는 `204`를 유지한다. ORDER의 `remember: false` 호출은 대화 저장소를 사용하지 않는다.

## 키와 보관 기간

| 키 | 값 | 만료 |
| --- | --- | --- |
| `ai:conversation:v1:{accountId}:snapshot` | 최근 메시지와 마지막 응답을 담은 명시적 `Snapshot` JSON | 성공 저장마다 갱신. 기본 7일 |
| `ai:conversation:v1:{accountId}:lease` | 진행 중인 요청의 무작위 소유자 ID | 기본 120초. 저장 성공 또는 유효한 해제 시 삭제 |

환경변수 `AI_CONVERSATION_TTL`과 `AI_CONVERSATION_LEASE`로 기간을 바꿀 수 있다. 예를 들어 `7d`, `120s`, `500ms`를 지정할 수 있다. Redis 키에는 이메일, 인증 토큰, 세션 쿠키가 들어가지 않는다. 두 키의 해시 태그가 같아 하나의 슬롯에서 Lua와 다중 키 삭제를 처리할 수 있다.

- 메시지는 질문과 응답을 한 쌍으로 저장하며 최근 20쌍, 최대 40개를 유지한다. 마지막 응답의 모델, 응답 ID, 입출력 토큰, TECH 및 GitHub 출처도 같이 저장한다.
- 모델에는 현재 질문과 이전 완전한 쌍을 최신 순으로 골라 시간순으로 전달한다. 최대 메시지 수 10개와 합계 12,000자 제한을 적용한다. 쌍을 유지하므로 저장형 호출은 최대 9개다. 현재 사용자 질문은 최대 4,000자이며 기존 모델 출력 토큰 한도는 1,200이다.
- 짧은 간격으로 다시 조회하거나 모델 호출이 실패해도 보관 시간을 갱신하지 않는다. TTL 만료와 초기화는 모두 `messages: []`와 `lastCall: null`을 반환한다.
- `StringRedisTemplate`과 대화 저장 전용 Jackson `ObjectMapper`로 명시적인 DTO를 읽고 쓴다. Java 직렬화나 다형성 타입 메타데이터를 사용하지 않는다. 상품 캐시와 인증 세션의 직렬화는 기존 설정을 사용한다.
- 기존 입력 필터는 알려진 민감 값 형태가 포함된 사용자 질문을 거절한다. 저장 경계에서도 질문, 답변, 모델·응답 ID, 출처 문자열에 같은 필터를 적용한다.

## 동시 요청과 실패 처리

1. Lua가 UUID 소유자 ID로 `SET NX PX`를 실행하고 같은 연산에서 스냅샷을 반환한다. 기존 요청이 진행 중이면 새 요청에 `409`를 반환하고 모델을 호출하지 않는다.
2. 모델 응답을 받은 뒤 Lua가 소유자 ID와 읽었던 스냅샷의 만료 여부를 확인한다. 유효하면 질문·응답 쌍과 메타데이터를 한 번에 기록하고 저장 TTL을 갱신한 뒤 임대를 제거한다.
3. 초기화는 스냅샷과 임대를 단일 `DEL`로 삭제한다. 삭제 이후 이전 소유자의 결과는 `409`로 폐기한다. 예외 처리의 임대 해제도 소유자가 일치할 때만 가능하다.
4. Redis 연결·명령 실패 또는 JSON 처리 실패는 저장형 요청에서 `503`과 일반 오류 문구로 반환한다. 오류 응답에는 내부 정보를 넣지 않고, 저장소 로그에는 예외 유형만 기록한다. 장애를 감지한 선행 단계에서는 모델을 호출하지 않으며 저장을 재시도하거나 인메모리로 전환하지 않는다.

Redis 응답이 타임아웃되면 서버가 명령을 적용했는지 즉시 확인하지 못할 수 있다. 성공을 확인할 수 없으면 `503`을 반환하며, 사용자는 재전송 전에 기록을 다시 조회할 수 있다. 드물게 첫 Redis 명령이 타임아웃 뒤 적용된 경우 임대 TTL까지 후속 요청이 `409`를 받을 수 있다. 모델 처리 또는 프로세스 정지가 임대보다 길어지면 늦은 응답의 저장은 차단된다. 이미 시작한 외부 모델 요청의 비용은 취소할 수 없다.

## 배포와 복구

`deploy.sh`는 Blue/Green에 동일한 `ENV_FILE`과 Docker 네트워크를 전달한다. 두 슬롯이 동일한 Redis 호스트·포트·DB를 사용하면 애플리케이션과 독립적으로 같은 키를 읽는다. 슬롯 전환 시 앱이 종료되더라도 이미 성공한 턴은 Redis에서 복원한다. 응답 생성 중 앱이 종료된 턴은 저장 성공 시점에 따라 반영될 수 있고, 남은 임대는 TTL로 제거된다.

첫 배포 시 이전 JVM에만 있던 대화는 이관되지 않는다. 이전 버전으로 롤백하면 그 버전은 JVM 저장소를 사용한다. Redis 키는 TTL 정책대로 남으며 호환되는 버전을 다시 배포하면 아직 만료되지 않은 기록을 읽을 수 있다. 애플리케이션 롤백에는 DB 마이그레이션이나 Redis 키 삭제가 필요하지 않다.

루트 `docker-compose.yml`에는 Redis AOF가 켜져 있으나 명명 볼륨과 운영 호스트의 실제 마운트는 리포지토리에서 확인할 수 없다. 격리 검증 Compose에는 Redis의 `/data`에 명명 볼륨을 붙였다. Redis 재기동 시 저장소 보존 여부는 해당 프로세스가 동일한 AOF 데이터를 읽을 수 있는지에 달려 있다. 새 데이터 디렉터리, 볼륨 삭제, TTL 만료, Redis의 데이터 정책에 따른 삭제는 앱 교체와는 별개의 조건이다. 운영 Redis 볼륨 변경은 기존 인증 세션과 상품 캐시에도 영향을 주므로 운영 환경의 마운트와 백업 상태를 확인한 뒤 판단한다.

## 전후 비교

| 항목 | 기존 JVM 저장 | Redis 저장 |
| --- | --- | --- |
| 페이지 새로고침 | 동일 백엔드에서 복원 확인 | Playwright에서 복원 확인 |
| 이동 후 재접속·별도 브라우저 | 같은 JVM에서 두 시나리오 모두 확인 | Playwright에서 두 시나리오 모두 확인 |
| 백엔드 재시작 | 격리 HTTP 재현에서 JVM 교체 후 기록 소실 | 격리 HTTP 재현에서 JVM 교체 후 기록 유지 |
| 컨테이너 재생성 | 새 JVM에서 초기화. 기존 Docker 이미지 재생성은 `NOT TESTED` | 격리 Compose에서 새 백엔드 컨테이너 ID로 교체한 뒤 기록과 마지막 응답 복원 확인 |
| 다중 인스턴스 | 격리 HTTP 재현에서 교차 조회 시 빈 기록 | 두 백엔드 JVM에서 조회, 후속 질문, 역방향 조회 확인 |
| 초기화와 지연 응답 | 프로세스별 기록 삭제. 별도 JVM의 상태를 함께 삭제할 수 없음 | 실제 Redis에서 삭제 후 예전 응답과 예전 소유자의 해제를 차단 |
| 동일 계정 동시 요청 | 한 JVM에서는 직렬 대기. 다른 JVM의 요청은 독립 실행 | 실제 Redis에서 후속 요청 `409`, 후속 모델 호출 없음 확인 |
| TTL | 시간 만료 없음 | 실제 Redis에서 저장 시 갱신, 조회·실패 시 미갱신, 만료 후 빈 응답 확인 |
| Redis 자체 재시작·재생성 | 대화가 Redis를 사용하지 않음 | Redis 프로세스 재기동과 같은 AOF 볼륨을 연결한 컨테이너 재생성에서 보존 확인 |

## 실행 방법과 확인 결과

```bash
cd backend
./gradlew test --tests '*AdminAiConversation*Test' \
  --tests '*AdminAiChatServiceTest' --tests '*AdminAiKnowledgeServiceTest' \
  --tests '*TechPostSearchServiceTest' --tests '*DemoPurchaseAnalyticsAccessTest' \
  --tests '*RefreshSessionRedisTest' --tests '*ProductListCache*Test*'
cd ..
bash ops/tests/run-deploy-checks.sh
python3 ops/tests/run-ai-chat-compose-checks.py
```

격리 브라우저 테스트는 `compose.verify.yml`의 MySQL과 Redis, `python3 ops/tests/fixtures/mock-openai-responses.py`, verify 프로파일 서버를 먼저 시작한다. 서버에는 `--app.ai.responses-url=http://127.0.0.1:8079/v1/responses --OPENAI_API_KEY=verify-placeholder --OPENAI_MODEL=verify-model`을 전달한다. 프런트엔드를 로컬 API에 연결한 뒤 `cd frontend && npx playwright test e2e/admin-ai-chat.spec.ts`를 실행한다.

- `AdminAiConversationRedisTest`는 기본적으로 Testcontainers가 만든 Redis 7 컨테이너에 접속한다. Docker 없는 환경에서는 전용 루프백 Redis를 실행하고 `AI_TEST_REDIS_PORT=<port>`를 지정할 수 있다. 시험 중 Redis 명령을 일시 정지하므로 다른 용도의 Redis를 지정하지 않는다.
- 백엔드 JUnit 43건이 통과했다. 실제 Redis 7.4.11을 사용하는 대화 통합 테스트 8건과 기존 Refresh 회전·폐기 시나리오 4건이 포함된다. Refresh 테스트의 접속 설정만 별도 작업 공간에서 루프백 Redis로 바꿔 실행했다. 상품 목록 캐시와 프록시 7건, 결제 서비스 6건, AI·TECH 및 권한 검사도 실행했다.
- 프런트엔드 lint는 오류 0건과 기존 경고 20건, 타입 검사, Node 테스트 20건, 프로덕션 빌드는 통과했다. Playwright에서 기준 구현과 개선 구현 각각의 관리자 로그인, 새로고침, 관리자 화면 이동, 독립 브라우저 세션, 초기화를 확인했다.
- 배포 스크립트 격리 테스트는 통과했다. 이 검증은 Docker/Nginx 명령을 대체해 배포 및 복구 분기를 확인한다.
- 이 검증 환경에서는 리포지토리의 운영 DB 접속 설정과 운영 API를 사용하지 않았다. 격리 HTTP 검증에는 H2, 로컬 Redis, Responses API 스텁을 사용했다. Redis 7.4.11 프로세스를 새로 시작해 같은 AOF 디렉터리에서 앱이 생성한 대화와 응답 메타데이터를 다시 읽었다.
- [GitHub Actions 격리 Compose](https://github.com/KimSunWooo/portfolio/actions/runs/46792214027/job/143157347131)에서 MySQL 구매·재고 근거, 백엔드 컨테이너 재시작·재생성, Blue에서 Green으로 대화를 이어간 뒤 Blue에서 갱신 확인 및 Blue 종료, 동일 AOF 볼륨을 사용하는 Redis 컨테이너 재시작·재생성, 교차 인스턴스 초기화가 통과했다.
- [GitHub Actions 백엔드 전체 테스트](https://github.com/KimSunWooo/portfolio/actions/runs/46792214027/job/143157347214)가 통과했다. Redis Testcontainers 대화 통합 8건, Refresh 회전·폐기와 세션 수명 통합 9건, 상품 캐시 단위·프록시·MySQL 통합 10건, 결제 복구 MySQL 통합 13건을 포함한다. 구매 분석과 기존 주문 회귀도 같은 테스트 실행에서 검증했다.
- [GitHub Actions 브라우저 검증](https://github.com/KimSunWooo/portfolio/actions/runs/46792214027/job/143157347247)에서 관리자 AI Chat과 기존 브라우저 회귀 테스트 등 11건이 통과했다.
- 운영 Nginx 실제 전환, 운영 Redis 마운트와 영속성 실측, 기존 버전 Docker 이미지 재생성은 `NOT TESTED`로 둔다.
- 격리 DB에 TECH 기록을 만들고, 기존 검색과 Responses API 스텁을 거쳐 인용과 출처를 반환하는 것을 확인했다. 라이브 공개 GitHub 소스 검색에서 출처 링크 반환도 확인했다. 실제 OpenAI API 요청과 실결제는 `NOT TESTED`다.

후속 측정은 Redis AOF 볼륨과 백업 상태 점검, 그리고 `409`와 `503` 발생률 및 임대 설정의 검토다.

## 이력서와 면접

- **문제**　관리자 AI 대화가 JVM별 메모리에 저장되어 백엔드 교체 시 사라지고, 다른 인스턴스에서 후속 질문을 이어갈 수 없었다.
- **해결**　Redis에 계정별 대화와 마지막 응답을 저장하고 Lua 기반 요청 소유권 및 TTL을 적용했다.
- **검증 및 성과**　두 백엔드 JVM에서 같은 대화의 조회 및 후속 저장과 새 JVM의 기록 복원을 확인했다. 실제 Redis에서 동시 질문, 초기화와 지연 응답의 경합, TTL, 연결 복구를 검증했다.
- **기술**　Java 21, Spring Boot, Spring Data Redis, Redis Lua, Jackson, JUnit 5, Testcontainers.
- **면접 포인트**　메시지와 메타데이터를 한 JSON으로 묶어 저장과 만료 단위를 일치시켰다. 요청마다 UUID 임대를 사용해 초기화 이전의 요청과 TTL 만료 이후의 요청이 뒤늦게 기록을 덮어쓸 수 없게 했다.

**100자 이내**

Redis·Lua 기반 대화 저장으로 백엔드 재시작과 다중 인스턴스 간 대화 연속성을 확보하고, 초기화 후 지연 응답의 재저장을 차단했습니다.

**300자 이내**

관리자 AI Assistant의 JVM 메모리 대화를 Redis로 전환했습니다. 관리자별 메시지와 마지막 응답 정보를 하나의 JSON으로 저장하고 7일 TTL을 적용했습니다. Redis Lua로 동시 요청과 초기화 이후 지연 응답을 제어했습니다. 두 백엔드 JVM에서 기존 대화의 상호 조회, 후속 질문 및 백엔드 교체 후 복원을 확인하고 실제 Redis에서 경합·만료·장애 복구를 검증했습니다.
