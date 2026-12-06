# 모델·fallback 정책

현재 주 세션의 기존 모델 설정은 유지한다. 프로젝트 기본 medium, 기존 전역 모델·설정과 `scripts/codex/run.sh`는 변경하지 않는다. 아래 모델은 프로젝트 역할 파일과 독립 실행기 정책에 적용한다.

| 전문 역할 | Primary | Effort | Fallback | Effort |
| --- | --- | --- | --- | --- |
| Architect | gpt-6.2-astra | high | gpt-6.2-sol | high |
| Inspector | gpt-6.2-sol | medium | gpt-6.1-sol | high |
| Developer | gpt-6.2-sol | medium | gpt-6.1-sol | medium |
| Reviewer | gpt-6.2-astra | medium | gpt-6.2-sol | xhigh |
| Publisher | gpt-6-luna | low | gpt-5.6-luna | low |
| CLI General/Orchestrator | gpt-6.2-sol | low | gpt-6.1-sol | low |

기존 `[점검] → check`는 gpt-6-luna/low·3줄을 보존한다. 상세 조사는 `[분석] → inspector`다. 2차 기본은 Inspector·Reviewer medium이고 고난도는 [PHASE2 난이도 표](PHASE2.md)에 따라 CLI effort를 높인다. 위 Fallback effort는 레거시/고정 프로필 값이며 새 작업은 난이도의 effort를 양쪽에 적용한다. Fallback 모델 ID는 보존한다. 네이티브 plan/code/review는 각 역할 기본 설정을 사용하며 기존 도메인 reviewer 세 파일도 보존했다.

모델은 2026-12-05 계정 카탈로그와 지원 effort를 먼저 확인했다. 다섯 Primary의 실제 model/provider/effort/session 헤더와 도구 검증은 [VALIDATION](VALIDATION.md)에 있다. 모델 자기소개나 텍스트 응답만으로 사용 모델·도구 지원을 확인하지 않는다. General과 Fallback 모두를 실호출했다고 주장하지 않는다.

## 두 종류의 fallback 구분

- 네이티브 custom agent TOML에는 fallback 모델 필드를 만들지 않았다. 공식 지원되지 않는 설정으로 자동 전환을 주장하지 않는다. 네이티브 세션은 설정·부모·도구가 결정한 모델을 사용한다.
- 독립 wrapper의 `--fallback`만 실제 제한 전환 코드다. 명시적으로 요청한 경우에만 primary 오류를 분류하고 최대 한 번 실행한다. 인증·권한 거부를 먼저 처리하고 unknown/config 일반 오류는 재시도하지 않는다. Developer 변경·스코프 위반은 보존·차단한다.

Rate Limit·네트워크·타임아웃·미지원 모델의 전환 분기는 가짜 Codex fixture로 검증했다. 실제 provider 장애를 강제로 유발한 재시도 및 각 Fallback의 도구 사용은 NOT_TESTED다. 이 차이를 운영 장애 대응 보장으로 확대하지 않는다.

## Provider와 비용

독립 실행기는 `codex login status`가 기존 ChatGPT 로그인일 때만 진행하고 OpenAI provider를 명시한다. API key 로그인, 새로운 유료 API, Gemini/OpenRouter 등의 외부 provider를 자동 사용하지 않는다. 모델 사용은 기존 계정 한도에 영향을 주며 금액은 측정하지 않았다.

OmniRoute 저장 구성에 `studio-auto`와 후보 6개가 있지만 서버 미기동 상태이므로 현재 사용 가능 모델/도구/역할 Combo로 간주하지 않는다. Combo 생성·수정·시작은 별도 외부 변경 승인과 데이터 전송 범위 확인 후에만 가능하다. 이번 로컬 fallback은 OmniRoute Combo fallback이 아니다.

초기 짧은 Luna probe가 반환한 실제 usage는 input 18,602/output 11 tokens였다. 이는 해당 단일 호출의 값이다. CLI 다른 실행의 입력·출력 전체 usage나 청구 데이터가 없으므로 비용 절감률·추정 비용을 계산하지 않았다. 앞으로 작업별 usage 이벤트와 비용 원본이 제공될 때만 기록한다.

## 변경 방법

1. 현재 계정의 모델·effort 지원과 도구 사용을 다시 확인한다.
2. `.codex/agents/<role>.toml`과 `scripts/orchestration/policy.json`의 해당 역할을 함께 수정한다. check 같은 기존 호환 의미를 유지한다.
3. `doctor`, offline unit test, CLI strict 설정 검사 후 필요한 역할만 fixture로 실검증한다.
4. provider를 바꾸는 경우 소스 전송·인증·과금·도구 지원을 별도 검토한다. 전역 설정·기존 OmniRoute Combo를 임의로 변경하지 않는다.

정책 근거: [Subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents), [Configuration Reference](https://learn.chatgpt.com/docs/config-file/config-reference). 환경별 실제 지원은 저장된 실행 근거를 우선한다.
