# 커머스 운영 플랫폼과 AI 업무 자동화

상품 주문·결제부터 구매 분석과 매출 보고까지 구현한 1인 프로젝트입니다. Java 21과 Spring Boot로 API를 개발하고 Next.js로 사용자·관리자 화면을 구성해 AWS에 배포했습니다.

[서비스 열기](https://swportfolioservices.com) · [관리자 로그인](https://swportfolioservices.com/login) · [AI Assistant](https://swportfolioservices.com/admin/ai-chat) · [매출 보고 업무](https://swportfolioservices.com/admin/ax)

- **시연용 관리자 아이디** `test@test.com` (비밀번호 test147@) ***향후 시연용아이디로 교체 예정***
- **개발 기간** 2026.08 ~ 진행 중 · **문서 업데이트** 2026.12.18

## 관리자 기능 시연

로그인 후 확인하려는 업무에 따라 화면을 선택합니다. 매출 보고 시연에는 **시연용 구매 기록(DEMO)** 을 사용합니다.

| 화면 | 확인할 내용 |
|---|---|
| AI Assistant | “배포 및 인프라 차원에서 발생했던 문제에 대해서 간략하게 정리해줘.”라고 입력하고 답변에 인용된 기술 기록을 확인합니다. |
| 매출 보고 업무 | 아래 문장을 입력하고 **접수 후보 확인**을 누릅니다. 기간과 출처를 검토하고 업무를 시작한 뒤, 업무 상세에서 집계 결과와 실행 이력을 확인합니다. |

```text
지난주 시연용 구매 기록의 매출을 알려줘
```

지난주는 서울 기준 직전 월요일부터 일요일까지입니다. 해당 기간에 주문이 없으면 매출이 0원으로 표시될 수 있습니다. 거래가 있는 예시를 보려면 **보고서 등록**에서 2026-11-01 ~ 2026-11-30과 DEMO를 직접 선택하세요. 2026-12-18 시연 당시 결제 완료 주문 19건, 판매 수량 105개, 판매 금액 2,194,082원이었습니다. 데이터 변경에 따라 결과가 달라질 수 있습니다.

자연어 접수는 현재 매출 보고에 한해 정해진 기간·출처 표현을 인식합니다. 접수가 비활성화되거나 문장이 인식되지 않으면 기간과 출처를 직접 선택할 수 있습니다.

---

## 목차

- [1. 프로젝트 핵심 성과](#1-프로젝트-핵심-성과)
- [2. 기술 스택](#2-기술-스택)
- [3. 시스템 아키텍처](#3-시스템-아키텍처)
- [4. 주요 서비스 기능](#4-주요-서비스-기능)
- [5. LLM 기반 AI Assistant](#5-llm-기반-ai-assistant)
  - [매출 보고 실행과 검증](#ax-report)
- [6. RAG 및 검색 품질 개선](#6-rag-및-검색-품질-개선)
- [7. 구매 분석 및 발주 의사결정 지원](#7-구매-분석-및-발주-의사결정-지원)
- [8. 백엔드 핵심 문제 해결](#8-백엔드-핵심-문제-해결)
- [9. 성능 최적화](#9-성능-최적화)
- [10. CI/CD 및 인프라 운영](#10-cicd-및-인프라-운영)
- [11. 테스트 및 검증](#11-테스트-및-검증)
- [12. 프로젝트 구조](#12-프로젝트-구조)
- [13. 로컬 실행](#13-로컬-실행)
- [14. 주요 개발 이력](#14-주요-개발-이력)
- [15. 향후 개선 방향](#15-향후-개선-방향)
- [16. 기술 문서](#16-기술-문서)

---

## 1. 프로젝트 핵심 성과

| 개선 영역 | 주요 성과 |
|---|---|
| Redis 캐싱 | 상품 목록 p50 응답시간 5.54ms → 3.20ms, 약 **42.3% 감소** |
| 데이터베이스 접근 최적화 | 600요청 기준 상품 목록 SELECT 관측값 591~595회 → 캐시 워밍 후 **0회** |
| 구매 분석 SQL 최적화 | 10만 건 주문의 선택 필터 집계 p50 396ms → 105ms, 약 **73.5% 감소** |
| 장바구니 데이터 정합성 | 동일 요청 재전송 및 동시 요청에 따른 중복 수량 합산 방지 |
| 주문·재고 정합성 | 동시 주문 취소 시 중복 재고 복구 방지 |
| 인증 및 세션 관리 | 동시 토큰 갱신, 로그아웃 경쟁 상태 및 세션 불일치 개선 |
| LLM 업무 자동화 | 서비스 내부 데이터, 장애 기록 및 GitHub 코드 기반 자연어 질의응답 구현 |
| 매출 보고 자동화 | 자연어 요청 또는 직접 입력 → 조건 확인 → 구매 집계 → 보고서 생성 및 검증 |
| AI 대화 영속화 | Redis 기반 관리자별 대화 저장 및 백엔드 다중 인스턴스 간 대화 공유 |
| LLM 응답 검증 | 격리 환경의 실제 모델 평가 10회 중 10회 검토 기준 충족 |
| Hybrid Search 실험 | 고정 평가 데이터 기준 Hit@3 86.4% → 95.5% |
| 테스트 자동화 | 2026-12-18 CI 백엔드 356건 중 346건 통과, 10건 건너뜀, 실패 0건 |
| 배포 안정성 | Blue-Green 기반 백엔드 배포, 상태 검사 및 실패 시 이전 버전 복구 |

> 성능 수치는 격리된 테스트 환경에서 측정한 결과입니다.
> 실제 운영 환경의 최대 처리량이나 대규모 사용자 트래픽 성과를 의미하지 않습니다.
> Vector DB 및 Hybrid Search 성과는 격리 실험 결과이며, 운영 서비스에 통합된 상태는 아닙니다.

---

## 2. 기술 스택

### Frontend

![Next.js](https://img.shields.io/badge/Next.js-000000?style=flat-square&logo=nextdotjs&logoColor=white)
![React](https://img.shields.io/badge/React-61DAFB?style=flat-square&logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)

- Next.js 16.3.0 App Router
- React 19.2.8
- TypeScript
- Zustand
- Server-Side Rendering
- Markdown 기반 AI 응답 렌더링

### Backend

![Java](https://img.shields.io/badge/Java%2021-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white)

- Java 21
- Spring Boot 4.1.0
- Flyway (MySQL 스키마 마이그레이션)
- Spring Security
- Spring Data JPA
- JdbcTemplate
- REST API
- JWT 기반 인증 및 인가
- Transaction Management

### Database & Cache

![MySQL](https://img.shields.io/badge/MySQL-4479A1?style=flat-square&logo=mysql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white)

- MySQL
- AWS RDS
- Redis
- Redis Lua Script
- Redis AOF Persistence
- Flyway

### AI & LLM

![OpenAI](https://img.shields.io/badge/OpenAI%20API-412991?style=flat-square&logo=openai&logoColor=white)

- OpenAI Responses API
- Keyword-based RAG
- Context Retrieval
- Prompt Engineering
- Source Citation
- Read-only Data Retrieval
- Sensitive Data Filtering
- Redis Conversation Memory
- LLM Response Evaluation

### AI Retrieval Research

- Vector Database 설계
- Qdrant
- Multilingual Embedding
- multilingual-e5-small
- Semantic Search
- Hybrid Search
- Reciprocal Rank Fusion (RRF)
- Hit@K 및 MRR 기반 검색 평가

> Vector DB 및 Hybrid Search는 설계와 격리 실험 단계로, 운영 애플리케이션의 검색 경로와 구분합니다.

### Messaging

![Kafka](https://img.shields.io/badge/Apache%20Kafka-231F20?style=flat-square&logo=apachekafka&logoColor=white)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ-FF6600?style=flat-square&logo=rabbitmq&logoColor=white)

- Kafka
- RabbitMQ
- Outbox Pattern
- 이벤트 중복 소비 방지
- 메시지 재시도 처리

> Kafka와 RabbitMQ는 선택적으로 활성화하는 학습·검증용 구성입니다. 기본 운영 설정에서는 비활성화되어 있습니다.

### Infrastructure & DevOps

![AWS](https://img.shields.io/badge/AWS-232F3E?style=flat-square&logo=amazonwebservices&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white)
![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)

- AWS EC2
- AWS RDS
- AWS S3
- Docker / Docker Compose
- Nginx Reverse Proxy
- HTTPS / TLS
- GitHub Actions
- Blue-Green Deployment
- Health Check
- Deployment Rollback

### Test & Development Tools

- JUnit 5
- Testcontainers
- Playwright
- k6
- Node.js Test Runner
- Shell Script
- Git / GitHub
- Codex
- 프로젝트 컨텍스트 및 작업별 리뷰 에이전트

---

## 3. 시스템 아키텍처

### 3.1 전체 서비스 아키텍처

```mermaid
flowchart TD
    USER["일반 사용자"]
    ADMIN["관리자"]

    USER --> HTTPS["HTTPS / TLS"]
    ADMIN --> HTTPS

    subgraph EC2["AWS EC2"]
        NGINX["Nginx Reverse Proxy"]

        subgraph FRONTEND["Frontend"]
            NEXT["Next.js / React / TypeScript"]
            SSR["Server-Side Rendering"]
            STATE["Zustand / Client State"]
        end

        subgraph BACKEND["Spring Boot Backend"]
            SECURITY["Spring Security / JWT"]

            CMS["CMS / Community"]
            SHOP["Product / Cart"]
            ORDER["Order / Payment"]
            ANALYTICS["Purchase Analytics"]
            RESTOCK["Order Recommendation"]
            AI["Admin AI Assistant"]
        end

        subgraph CACHE["Redis"]
            PRODUCT_CACHE["상품 목록 캐시"]
            SESSION["Refresh Session"]
            CHAT_MEMORY["AI Conversation"]
            AOF["AOF / Persistent Volume"]
        end
    end

    subgraph AWS["AWS Managed Services"]
        MYSQL[("MySQL / RDS")]
        S3[("AWS S3")]
    end

    subgraph EXTERNAL["External Services"]
        OPENAI["OpenAI Responses API"]
        GITHUB["GitHub Public Repository"]
        PAYMENT["Toss Payments"]
    end

    HTTPS --> NGINX
    NGINX -->|"Web Request"| NEXT
    NGINX -->|"/api"| SECURITY

    NEXT --> SSR
    NEXT --> STATE
    SSR --> SECURITY

    SECURITY --> CMS
    SECURITY --> SHOP
    SECURITY --> ORDER
    SECURITY --> ANALYTICS
    SECURITY --> RESTOCK
    SECURITY --> AI

    CMS --> MYSQL
    CMS --> S3
    SHOP --> MYSQL
    SHOP --> PRODUCT_CACHE
    ORDER --> MYSQL
    ORDER --> PAYMENT
    ANALYTICS --> MYSQL
    RESTOCK --> MYSQL

    SECURITY --> SESSION
    AI --> MYSQL
    AI --> CHAT_MEMORY
    AI --> OPENAI
    AI --> GITHUB

    PRODUCT_CACHE --> AOF
    SESSION --> AOF
    CHAT_MEMORY --> AOF
```

### 3.2 서비스 구성 및 역할

| 구성 요소 | 주요 역할 |
|---|---|
| Next.js | 사용자 화면, 관리자 CMS, SSR 및 상태 관리 |
| Spring Boot | 비즈니스 로직, REST API, 트랜잭션 및 외부 API 연동 |
| Spring Security | JWT 인증, 역할 기반 접근 제어, API 보호 |
| MySQL | 회원, 상품, 주문, 구매 분석, 콘텐츠 및 장애 기록 저장 |
| Redis | 상품 목록 캐시, Refresh 세션, AI 대화 저장 |
| Nginx | HTTPS 처리, 프런트엔드 및 백엔드 요청 라우팅 |
| AWS S3 | 이미지 및 파일 저장 |
| OpenAI API | 내부 데이터 기반 자연어 질의응답 및 분석 해설 |
| GitHub | 코드 관리, CI/CD 및 공개 소스코드 검색 |
| Docker | 서비스 실행 환경 일관성 확보 |
| GitHub Actions | 테스트, 이미지 빌드 및 운영 배포 자동화 |

---

## 4. 주요 서비스 기능

### 4.1 사용자 기능

- 이력 및 프로젝트 조회
- 커뮤니티 게시판 조회
- 상품 목록 및 상세 조회
- 카테고리·검색어 기반 상품 검색
- 비회원 장바구니
- 로그인 및 회원가입
- 비회원·회원 장바구니 병합
- 상품 수량 및 색상 관리
- 데모 주문 확정 및 취소
- 100원 테스트 결제 및 자동 취소
- 마이페이지 및 주문 내역 조회

### 4.2 관리자 기능

| 메뉴 | 주요 기능 |
|---|---|
| Introduction | 자기소개 및 경력 정보 관리 |
| Projects | 프로젝트 등록, 수정 및 콘텐츠 관리 |
| Community | 공지사항, FAQ, 이벤트, Q&A, 트러블슈팅 관리 |
| Shop | 상품 등록, 수정, 재고 및 상품 정보 관리 |
| Purchases | 기간별 구매 집계, 상품별 판매 분석 및 상세 구매 내역 |
| Order | 판매 이력 기반 발주 필요 수량 산출 및 검토 |
| AI Chat | 자연어 기반 오류 검색, 운영 데이터 조회 및 코드 분석 |
| 매출 보고 업무 | 보고서 등록, 자연어 접수 후보 확인, 업무별 상태 및 집계 결과 조회 |

### 4.3 서비스 화면

| Home | Shop |
|---|---|
| ![홈 화면](career-portfolio/assets/screenshots/home.png) | ![상품 목록](career-portfolio/assets/screenshots/shop.png) |

| Product Detail | Cart |
|---|---|
| ![상품 상세](career-portfolio/assets/screenshots/product.png) | ![장바구니](career-portfolio/assets/screenshots/cart.png) |

---

## 5. LLM 기반 AI Assistant

### 5.1 개발 목적

서비스 운영 과정에서 발생하는 오류의 원인을 확인하거나 구매·재고 데이터를 조회하기 위해 관리자가 여러 페이지와 데이터 소스를 직접 확인해야 하는 문제를 개선하고자 개발했습니다.

단순한 LLM API 연동이 아니라 서비스 내부 데이터베이스, 트러블슈팅 기록 및 GitHub 공개 소스코드를 검색하여 근거 기반 답변을 생성하는 운영 지원 기능을 구현했습니다.

### 5.2 주요 기능

| 기능 | 설명 |
|---|---|
| 자연어 오류 검색 | TECH 게시판에 저장된 오류 및 해결 기록 검색 |
| 트러블슈팅 지원 | 실제 적용된 해결 방법과 관련 게시물 출처 제공 |
| 구매 데이터 조회 | 기간별 판매량, 구매 금액 및 주문 현황 조회 |
| 재고 분석 | 저재고 상품 및 재고 현황 조회 |
| 회원 데이터 조회 | 허용된 회원 정보 및 회원 집계 조회 |
| 소스코드 검색 | GitHub 공개 저장소의 관련 소스코드 검색 |
| 발주 해설 | 계산된 발주 제안의 근거와 검토 사항 설명 |
| 대화 기록 관리 | 관리자 계정별 대화 저장, 복원 및 초기화 |
| 민감정보 보호 | 입력 및 응답 필터링, 조회 가능 데이터 제한 |

### 5.3 AI Assistant 처리 아키텍처

```mermaid
flowchart TD
    A["관리자 자연어 질문"]
    B["Spring Security / ROLE_ADMIN"]
    C["입력 검증 및 민감정보 필터링"]
    D["AdminAiChatService"]
    E["질문 기반 검색 및 조회"]

    A --> B
    B --> C
    C --> D
    D --> E

    E --> F["TECH 트러블슈팅 검색"]
    E --> G["허용된 운영 데이터 조회"]
    E --> H["GitHub 공개 코드 검색"]

    F --> MYSQL1[("MySQL / TECH Posts")]
    G --> MYSQL2[("MySQL / Business Data")]
    H --> GH["GitHub Repository"]

    F --> I["검색 근거 및 출처 구성"]
    G --> I
    H --> I

    REDIS[("Redis Conversation Store")] --> D
    D --> J["대화 컨텍스트"]
    J --> K["Prompt / Context Assembly"]
    I --> K

    K --> L["OpenAI Responses API"]
    L --> M["응답 및 민감정보 검사"]
    M --> N["TECH 및 GitHub 출처 구성"]

    N --> O["Markdown 기반 응답 출력"]
    N --> P["관리자별 대화 저장"]
    P --> REDIS
```

### 5.4 AI 데이터 접근 및 보안

LLM이 데이터베이스에 직접 접근하거나 임의의 SQL을 실행하지 않도록 서버 측에서 허용된 조회 경로를 정의했습니다.

- 관리자 권한 확인 후 AI API 접근 허용
- 질문 유형에 따른 사전 정의된 조회 쿼리 실행
- 필요한 데이터와 허용 필드만 LLM에 전달
- 조회 결과의 개수 및 문자열 길이 제한
- 비밀번호, 토큰, API Key 등 민감정보 형태 검사
- 이메일, 전화번호, 주민등록번호, 결제 키 등의 조회 제한
- AI API Key를 백엔드 환경변수로 관리
- TECH 게시물 및 GitHub 코드 출처 제공
- 근거가 부족한 경우 확인 가능한 정보의 한계 명시

현재 AI 기능은 기본적으로 조회 및 분석을 지원하며, 상품 수정, 결제 실행, 실제 발주와 같은 업무를 모델이 자율적으로 수행하지 않습니다.

외부 API로 전송되는 데이터에는 허용된 운영 정보가 포함될 수 있으므로, 실제 고객 데이터를 사용하는 환경에서는 별도의 개인정보 처리 및 전송 정책 검토가 필요합니다.

### 5.5 관리자별 대화 영속화

#### 문제

기존에는 관리자 대화 내역을 JVM 메모리에 저장하여 다음과 같은 문제가 발생할 수 있었습니다.

- 백엔드 재시작 시 대화 기록 유실
- 배포 과정에서 새로운 인스턴스로 전환될 때 대화 복원 불가
- 여러 백엔드 인스턴스 간 대화 상태 불일치
- 동시 질문 및 대화 초기화 과정의 상태 충돌

#### 개선

관리자별 대화 기록을 Redis에 저장하는 방식으로 변경했습니다.

- 관리자 계정별 독립적인 대화 저장
- 최근 40개 메시지 보관
- 기본 7일 TTL 적용
- Redis Lua 기반 요청 임대 및 저장 처리
- 동시 요청 간 대화 기록 충돌 방지
- 대화 초기화 이후 늦게 도착한 응답의 재저장 방지
- GET / DELETE API를 통한 대화 조회 및 초기화
- Redis AOF 및 Docker 영속 볼륨 적용

#### 대화 저장 구조

```mermaid
flowchart LR
    ADMIN["관리자"]

    subgraph BACKENDS["Backend Instances"]
        BLUE["Backend Blue"]
        GREEN["Backend Green"]
    end

    subgraph REDIS["Shared Redis"]
        ACCOUNT["관리자별 대화 Snapshot"]
        LEASE["Request Lease / Lua"]
        TTL["TTL / 7 Days"]
        AOF["AOF Persistence"]
    end

    VOLUME[("Docker Persistent Volume")]

    ADMIN --> BLUE
    ADMIN --> GREEN

    BLUE <-->|"Read / Write"| ACCOUNT
    GREEN <-->|"Read / Write"| ACCOUNT

    BLUE --> LEASE
    GREEN --> LEASE

    ACCOUNT --> TTL
    ACCOUNT --> AOF
    AOF --> VOLUME
```

#### 검증

- 백엔드 재시작 후 대화 기록 복원
- 서로 다른 백엔드 인스턴스에서 동일 관리자 대화 조회
- 관리자별 대화 데이터 격리
- 동시 요청 및 대화 삭제 경쟁 상태 검증
- Redis 연결 장애 및 복구 검증
- Redis TTL 만료 검증
- 격리 환경의 Redis 컨테이너 재시작·재생성 검증
- 운영 Redis 영속 볼륨 적용 및 AOF 데이터 복원 확인

### 5.6 AI Assistant API

| Method | Endpoint | 설명 |
|---|---|---|
| POST | `/api/admin/ai-chat` | AI 질의응답 |
| GET | `/api/admin/ai-chat` | 관리자별 대화 기록 조회 |
| DELETE | `/api/admin/ai-chat` | 관리자별 대화 기록 초기화 |

### 5.7 주요 구현 코드

- [AdminAiChatController](backend/src/main/java/com/project/backend_api/controller/AdminAiChatController.java)
- [AdminAiChatService](backend/src/main/java/com/project/backend_api/service/AdminAiChatService.java)
- [AdminAiKnowledgeService](backend/src/main/java/com/project/backend_api/service/AdminAiKnowledgeService.java)
- [AdminAiConversationStore](backend/src/main/java/com/project/backend_api/service/AdminAiConversationStore.java)
- [TechPostSearchService](backend/src/main/java/com/project/backend_api/service/TechPostSearchService.java)
- [AiInputRedactor](backend/src/main/java/com/project/backend_api/service/AiInputRedactor.java)
- [Redis 대화 저장 설계 및 검증](docs/ai/redis-conversation-store.md)

---

<a id="ax-report"></a>

### 5.8 매출 보고 실행과 검증

AI Assistant는 질의응답을 담당하고, 매출 보고는 별도 업무로 등록해 결과와 이력을 보관합니다. 자연어 입력은 서버가 정해진 문법으로 해석합니다. 후보를 확인하는 단계에서는 구매 집계를 실행하거나 모델을 호출하지 않습니다.

1. **접수** — 기간과 출처를 추출합니다. 조건이 부족하면 보완을 요청하고, 사용자가 확인한 후보로 업무를 생성합니다. 조회 기간은 서울 기준 양끝 날짜를 포함해 최대 31일입니다.
2. **실행** — 작업자가 구매 데이터를 집계하고 기준 시점의 스냅샷을 저장합니다. 보고서를 생성한 뒤 검증 결과와 상태 변경 이력을 남깁니다.
3. **재시도** — 응답이 유실되면 같은 요청 키로 재시도합니다. 후보가 변경된 경우 최신 조건을 다시 확인합니다.

[업무 화면](frontend/src/app/admin/ax/page.tsx) · [자연어 접수 화면](frontend/src/app/admin/ax/AxIntakeForm.tsx) · [입력 문법](backend/src/main/java/com/project/backend_api/ax/intake/AxIntakeSyntax.java) · [접수 및 검증 기록](docs/ai/autonomous-ax/M2_IMPLEMENTATION.md)

---

## 6. RAG 및 검색 품질 개선

### 6.1 Keyword-based RAG

LLM이 학습 데이터에만 의존하여 답변하는 방식이 아니라, 질문과 관련된 서비스 내부 자료를 검색한 후 검색 결과를 모델의 입력 컨텍스트로 전달하는 RAG 구조를 구현했습니다.

현재 운영 검색은 TECH 게시판에 대한 키워드 가중치 검색을 사용합니다.

```mermaid
flowchart LR
    A["사용자 질문"] --> B["검색어 추출 및 정규화"]
    B --> C["TECH 게시물 검색"]
    C --> D["필드별 가중치 점수 계산"]
    D --> E["관련 문서 최대 3건"]
    E --> F["Prompt Context 구성"]
    F --> G["OpenAI API"]
    G --> H["근거 기반 답변"]
    H --> I["게시물 출처 제공"]
```

### 6.2 검색 가중치

| 검색 대상 | 가중치 |
|---|---:|
| 게시물 제목 | 5 |
| 오류 메시지 | 5 |
| 발생 상황 | 3 |
| 기술 스택 | 2 |
| 게시물 본문 | 1 |

검색 점수가 일정 기준 이상인 게시물을 대상으로 최대 3건의 관련 문서를 선택합니다.

검색된 문서의 제목, 오류 메시지, 발생 상황 및 실제 해결 기록을 LLM에 전달하여 서비스에서 확인된 사례를 기반으로 답변하도록 구성했습니다.

### 6.3 한국어 오류 식별자 검색 개선

#### 문제

한국어 자연어 질문에서 오류 코드 또는 코드 식별자 뒤에 조사가 붙는 경우 기존 검색 로직이 정확한 식별자를 찾지 못하는 문제가 발생했습니다.

예시:

- `403으로 응답하는 이유가 무엇인가요?`
- `QuartzLatch-317에 관련된 오류를 찾아줘`

#### 해결

오류 코드 및 영문·숫자 식별자 뒤에 붙는 한국어 조사를 분리하고 검색어를 정규화하도록 개선했습니다.

#### 검증

- 식별자와 한국어 조사가 결합된 검색 조건 검증
- 숫자 및 영문 식별자 검색 검증
- 존재하지 않는 오류 코드의 오검색 방지 검증
- 관련 AI 서비스 회귀 테스트 수행
- 실제 OpenAI API 기반 격리 환경 재평가 수행

관련 커밋: [5f0f7be](https://github.com/KimSunWooo/portfolio/commit/5f0f7be)

### 6.4 Vector DB 도입 검토

키워드 기반 검색은 정확한 오류 코드나 기술 용어가 포함된 질문에는 효과적이지만, 동일한 장애 상황을 다른 표현으로 설명하는 질문에서는 관련 문서를 놓칠 수 있습니다.

이를 개선하기 위해 다국어 임베딩 모델과 Vector DB를 활용한 의미 기반 검색 구조를 설계했습니다.

| 항목 | 설계 내용 |
|---|---|
| Vector Database | Qdrant |
| Embedding Model | multilingual-e5-small |
| Embedding Dimension | 384 |
| Similarity | Cosine Similarity |
| 원본 데이터 | MySQL TECH 게시물 |
| 검색 방식 | Semantic Search |
| 검색 결과 결합 | Reciprocal Rank Fusion |
| 출처 검증 | 게시물 ID 및 원본 데이터 검증 |
| 평가 지표 | Hit@3, MRR@3, 오출처 발생 여부 |

### 6.5 Hybrid Search 확장 아키텍처

> 아래 아키텍처는 설계 및 격리 실험을 기반으로 한 확장 구조입니다. 현재 운영 서비스의 실시간 검색 경로에는 통합되어 있지 않습니다.

```mermaid
flowchart TD
    subgraph INDEXING["Vector Indexing"]
        MYSQL[("MySQL / TECH Posts")]
        PRE["문서 전처리 및 정규화"]
        EMB["Embedding Model"]
        VECTOR[("Qdrant Vector DB")]

        MYSQL --> PRE
        PRE --> EMB
        EMB --> VECTOR
    end

    subgraph RETRIEVAL["Hybrid Retrieval"]
        Q["사용자 자연어 질문"]
        NORMAL["질문 정규화"]
        KEYWORD["Keyword Search"]
        QUERY_EMB["Query Embedding"]
        SEMANTIC["Vector Similarity Search"]
        FUSION["RRF / 식별자 검증"]
        TOPK["Top-K 관련 문서"]

        Q --> NORMAL
        NORMAL --> KEYWORD
        NORMAL --> QUERY_EMB
        QUERY_EMB --> SEMANTIC

        MYSQL --> KEYWORD
        VECTOR --> SEMANTIC

        KEYWORD --> FUSION
        SEMANTIC --> FUSION
        FUSION --> TOPK
    end

    subgraph GENERATION["Grounded Generation"]
        VERIFY["MySQL 원본 및 출처 검증"]
        CONTEXT["Prompt Context Assembly"]
        LLM["OpenAI Responses API"]
        ANSWER["근거 기반 답변 및 출처"]

        TOPK --> VERIFY
        MYSQL --> VERIFY
        VERIFY --> CONTEXT
        CONTEXT --> LLM
        LLM --> ANSWER
    end
```

### 6.6 검색 품질 비교 실험

합성 TECH 게시물 8건과 고정 질문 26건을 사용하여 키워드 검색, 벡터 단독 검색 및 하이브리드 검색 결과를 비교했습니다.

| 평가 항목 | Keyword | Vector | Hybrid 재현 |
|---|---:|---:|---:|
| 전체 Hit@3 | 19/22 | 17/22 | 21/22 |
| 전체 적중률 | 86.4% | 77.3% | 95.5% |
| 오류 식별자 검색 | 14/14 | 10/14 | 14/14 |
| 증상 재서술 검색 | 5/8 | 7/8 | 7/8 |
| 근거 없는 질문의 오출처 | 0/4 | 1/4 | 0/4 |

#### 실험 결과

- 벡터 단독 검색은 증상을 다르게 표현한 자연어 질문에서 검색 적중률을 개선했습니다.
- 정확한 오류 식별자가 포함된 질문에서는 기존 키워드 검색이 더 안정적이었습니다.
- 저장된 후보 순위에 식별자 검증과 RRF를 적용한 하이브리드 재현에서는 두 검색 방식의 장점을 함께 확보했습니다.
- 전체 Hit@3가 86.4%에서 95.5%로 약 9.1%p 향상되었습니다.
- 초기 평가에서 근거가 없는 질문 4건에는 잘못된 출처를 반환하지 않았습니다.

#### 후속 독립 평가와 운영 결정

별도 평가에서 증상을 자연어로 설명한 질문의 Hit@3는 키워드 검색 11/24(45.8%), 하이브리드 검색 21/24(87.5%)였습니다. 격리된 검색 API에 10,800회 요청해 모델 생성 시간을 제외한 응답시간도 측정했습니다.

이후 추가 독립 평가에서는 증상 질문 24건 모두 상위 3개 결과에 정답이 있었지만, **근거가 없는 질문 12건 중 6건에서 잘못된 출처**를 제시했습니다. 오출처 허용 기준인 0건을 충족하지 못해 하이브리드 검색의 운영 적용을 보류하고 기존 키워드 검색을 유지했습니다.

#### 현재 검증 범위

- 고정 평가 데이터 기반 키워드 검색 실측
- 격리 벡터 검색 비교
- 저장된 후보 순위 기반 Hybrid Search 재현
- 식별자 검증 및 순위 결합 비용 측정

#### 추가 검증 필요

- 운영 애플리케이션에 Qdrant 검색 경로 통합
- 실시간 색인 갱신 및 원본 정합성 검증
- 근거 없는 질문에 대한 출처 제시 차단 및 독립 평가 재검증
- 운영 환경의 리소스 사용량 및 비용 측정

관련 문서:

- [Vector DB 및 Hybrid Search 설계](docs/ai/tech-vector-search-design.md)
- [검색 품질 및 AI 응답 검증 기록](docs/ai/VERIFICATION.md)

---

## 7. 구매 분석 및 발주 의사결정 지원

### 7.1 구매 분석 대시보드

관리자가 서비스 내 판매 현황과 구매 데이터를 확인할 수 있도록 구매 분석 기능을 구현했습니다.

- 최근 7일, 30일, 90일, 365일 구매 분석
- 월별 구매 추이 및 판매 금액 집계
- 상품별 판매량 분석
- 카테고리별 구매 분석
- 연령대별 구매 분석
- 상세 주문 및 구매 내역 조회
- 상품 및 기간별 필터링
- DEMO / LIVE 구매 데이터 구분
- SHOP 및 PURCHASES 간 상세 구매 조회 API 공유

### 7.2 구매 데이터 재구축

연간 구매 추이 및 발주 추천 기능을 검증하기 위해 기존 시연 구매 데이터를 최근 365일에 분배하도록 구현했습니다.

- 기존 DEMO 구매 데이터의 날짜 재배치
- 신규 구매 데이터 중복 생성 방지
- 사용자 데모 주문 및 LIVE 구매일 유지
- 판매 이력을 반영한 상품 재고 재산출
- 동일 기능 재실행 시 판매량 중복 차감 방지

시연용 재고 재구축은 실제 운영 재고 관리 시스템과 구분됩니다. 재구축 과정은 상품 재고를 다시 계산하며, 수동 재고 수정 이력을 보존하는 입출고 원장은 아닙니다.

### 7.3 발주 추천 기능

상품별 판매량과 현재 DB 재고를 기반으로 잠정적인 발주 필요 수량을 계산합니다.

주요 입력 데이터:

- 최근 판매 수량
- 분석 기간
- 현재 상품 재고
- 검토 재고
- 조달 기간
- 안전 재고일
- 입고 예정 수량
- 최소 주문 수량
- 포장 단위

발주 제안 계산 방식:

```text
일평균 판매량 = 판매 수량 / 분석 기간

목표 재고 = 올림(
    일평균 판매량 × (조달 기간 + 안전 재고일)
)

부족 수량 = MAX(
    0,
    목표 재고 - 검토 재고 - 입고 예정 수량
)

최종 제안 수량 =
    부족 수량이 존재하는 경우
    최소 주문 수량 및 포장 단위를 고려하여 올림
```

### 7.4 발주 의사결정 지원 구조

```mermaid
flowchart TD
    A[("MySQL 구매 데이터")]
    B[("MySQL 상품 재고")]

    A --> C["기간별 판매량 집계"]
    B --> D["현재 재고 조회"]

    C --> E["일평균 판매량 계산"]
    D --> F["발주 조건 입력"]

    E --> G["목표 재고 및 부족 수량 계산"]
    F --> G

    G --> H["품목별 발주 추천"]

    H --> I["관리자 검토"]
    H --> J["OpenAI 기반 추천 근거 해설"]

    J --> I
    I --> K["품목 선택 및 수량 검토"]
    K --> L["발주 초안 저장"]
    L --> M["CSV Export"]
```

발주 수량 계산은 서버와 프런트엔드의 정해진 계산 로직을 기반으로 수행하며, LLM은 계산 결과의 해설을 담당합니다.

AI가 임의로 수치를 생성하여 실제 발주를 진행하지 않도록 계산과 자연어 분석의 역할을 분리했습니다.

현재 발주 초안은 브라우저 localStorage에 저장하며 CSV 다운로드를 지원합니다. 서버 기반 결재, 공급업체 연동 및 실제 발주 실행은 구현 범위에 포함되지 않습니다.

관련 구현:

- [OrderRecommendationController](backend/src/main/java/com/project/backend_api/order/OrderRecommendationController.java)
- [PurchaseAnalyticsService](backend/src/main/java/com/project/backend_api/purchase/PurchaseAnalyticsService.java)
- [PurchaseOrderDetailController](backend/src/main/java/com/project/backend_api/purchase/PurchaseOrderDetailController.java)
- [DemoPurchaseDateService](backend/src/main/java/com/project/backend_api/purchase/DemoPurchaseDateService.java)
- [Order Recommendation Page](frontend/src/app/admin/order/page.tsx)

---

## 8. 백엔드 핵심 문제 해결

### 8.1 장바구니 병합 중복 요청 방지

#### 문제

로그인 후 비회원 장바구니를 회원 장바구니에 병합하는 과정에서 네트워크 오류 및 요청 재전송으로 인해 동일 상품의 수량이 중복 합산될 가능성이 있었습니다.

#### 해결

- DB UNIQUE 제약 기반 요청 식별
- Idempotency-Key를 통한 동일 요청 구분
- 요청 본문 정규화 및 SHA-256 비교
- 요청 기록과 장바구니 변경을 단일 트랜잭션으로 처리
- 동일 요청 재전송 시 중복 합산 방지
- 같은 요청 키에 다른 본문 전달 시 409 Conflict 반환
- 합산 수량이 99개를 초과할 경우 전체 롤백

#### 검증

MySQL 통합 테스트 및 브라우저 테스트를 통해 동시 요청, 동일 요청 재전송, 본문 충돌 및 롤백을 확인했습니다.

- [CartService](backend/src/main/java/com/project/backend_api/service/CartService.java)
- [CartSyncMySqlTest](backend/src/test/java/com/project/backend_api/service/CartSyncMySqlTest.java)

### 8.2 JWT 인증 및 세션 정합성 개선

#### 문제

Access Token 만료 후 여러 API 요청이 동시에 Refresh를 수행하거나, 로그아웃 이후 이전 Refresh 응답이 도착하여 인증 상태가 복원되는 문제가 발생할 수 있었습니다.

#### 해결

- Access Token 메모리 저장
- Refresh Token HttpOnly 쿠키 저장
- 동시에 발생하는 Refresh 요청 통합
- 인증 세대 관리를 통한 이전 응답 무효화
- Redis 기반 Refresh 세션 관리
- Redis Lua를 활용한 세션 원자적 회전
- DB session_epoch 기반 기존 Refresh 세션 폐기

#### 처리 범위

이미 발급된 Access Token은 만료 전까지 유효할 수 있습니다. Refresh 폐기와 Access Token의 즉시 무효화는 구분합니다.

- [Frontend Authentication API](frontend/src/lib/api.ts)
- [RefreshSessionService](backend/src/main/java/com/project/backend_api/security/RefreshSessionService.java)
- [SessionLifecycleMySqlTest](backend/src/test/java/com/project/backend_api/security/SessionLifecycleMySqlTest.java)

### 8.3 동시 주문 취소 및 재고 정합성

#### 문제

동일 주문에 대한 취소 요청이 동시에 처리될 경우 상품 재고가 여러 번 복구될 가능성이 있었습니다.

#### 해결

- 주문 및 주문 라인에 대한 DB 잠금
- 조건부 주문 상태 변경
- 재고 복구 완료 여부 관리
- 주문 상태 변경과 재고 복구를 트랜잭션 단위로 처리

#### 검증

초기 재고 10개, 주문 수량 3개에 대해 8개의 동시 취소 요청을 수행한 후 최종 재고가 10개로 유지되는 것을 확인했습니다.

- [DemoOrderService](backend/src/main/java/com/project/backend_api/order/DemoOrderService.java)
- [DemoOrderMySqlTest](backend/src/test/java/com/project/backend_api/order/DemoOrderMySqlTest.java)

### 8.4 Redis 상품 목록 캐시 정합성

#### 문제

상품 변경 또는 주문 처리 이후 기존 캐시가 유지되면 변경 이전의 재고와 상품 정보를 사용자에게 반환할 수 있었습니다.

또한 캐시 무효화 이전에 시작된 조회가 늦게 종료되면서 이전 데이터를 다시 저장할 수 있었습니다.

#### 해결

- 상품 변경 및 주문 트랜잭션 커밋 이후 캐시 무효화
- 캐시 generation 관리
- 이전 세대에서 시작된 캐시 저장 요청 차단
- 롤백된 주문에서 불필요한 캐시 무효화 방지

- [ProductListCache](backend/src/main/java/com/project/backend_api/service/ProductListCache.java)
- [DemoOrderProductListCacheMySqlTest](backend/src/test/java/com/project/backend_api/order/DemoOrderProductListCacheMySqlTest.java)

### 8.5 결제 다중 인스턴스 처리 및 복구

#### 문제

JVM 내부 잠금만으로는 여러 백엔드 인스턴스에서 동일한 결제 요청이 처리되는 것을 방지하기 어려웠습니다.

#### 해결

- 데이터베이스 기반 결제 요청 점유
- 동일 결제 승인 요청 중복 처리 방지
- 불확실한 결제 상태 관리
- 결제사 조회 결과를 기반으로 상태 복구
- 복구 과정의 불필요한 재승인 방지

격리 MySQL 환경과 모의 결제사 응답을 사용하여 동시 승인 및 상태 복구를 검증했습니다.

- [PaymentService](backend/src/main/java/com/project/backend_api/service/PaymentService.java)
- [PaymentRecoveryMySqlTest](backend/src/test/java/com/project/backend_api/service/PaymentRecoveryMySqlTest.java)

### 8.6 SSR 장애 격리

#### 문제

홈 화면에서 이력 및 프로젝트 API 중 하나가 지연되거나 실패할 경우 전체 페이지 렌더링에 영향을 줄 수 있었습니다.

#### 해결

- 이력 및 프로젝트 API 병렬 호출
- 요청별 4초 타임아웃 적용
- 검증된 공개 데이터 기반 Fallback
- 내부 오류 메시지 노출 방지

- [Home Data Loader](frontend/src/lib/homeData.mts)
- [Home Data Test](frontend/src/lib/homeData.test.mts)

### 8.7 구매 분석 SQL 집계 개선

#### 문제

구매 데이터를 조회한 후 Java에서 집계하는 방식은 데이터 증가에 따라 애플리케이션 메모리 사용량과 데이터 전송 비용이 증가했습니다.

#### 해결

- MySQL CTE 기반 집계 처리
- 기간 및 상품별 필터링을 데이터베이스에서 수행
- 데이터베이스와 애플리케이션 간 불필요한 데이터 전송 감소
- 기존 Java 집계 방식과 응답 결과 비교
- 데이터 규모 및 조회 조건별 성능 검증

선택도가 높은 조회 조건에서는 성능 개선을 확인했으며, 1년 전체 데이터를 대상으로 한 조회에서는 개선되지 않는 조건도 확인했습니다.

---

## 9. 성능 최적화

### 9.1 Redis 상품 목록 캐싱

상품 목록 조회 API의 반복적인 데이터베이스 접근을 줄이기 위해 Redis 캐시를 적용했습니다.

```mermaid
flowchart TD
    A["상품 목록 조회 요청"]
    B["Spring Boot API"]
    C{"Redis Cache Hit?"}
    D["Redis 캐시 응답"]
    E[("MySQL 상품 조회")]
    F["조회 결과 캐시 저장"]
    G["API 응답"]

    A --> B
    B --> C

    C -->|"Hit"| D
    C -->|"Miss"| E

    E --> F
    F --> G
    D --> G

    H["상품 변경 / 주문 확정 / 주문 취소"]
    I["DB Transaction Commit"]
    J["Cache Invalidation"]

    H --> I
    I --> J
    J -.-> C
```

### 9.2 성능 측정 환경

| 항목 | 조건 |
|---|---|
| 측정 도구 | k6 |
| 동시 사용자 | 10 VU |
| 측정 시간 | 30초 |
| 요청 간 대기 | 0.5초 |
| 반복 측정 | 조건별 3회 |
| 측정 대상 | GET /api/products |
| 상품 데이터 | SALE 상품 54개 |
| 캐시 TTL | 10분 |
| 실행 환경 | 격리된 MySQL 및 Redis |
| 측정 일자 | 2026.10.29 |

### 9.3 Redis 캐시 적용 결과

| 측정 지표 | Cache OFF | Cache Warm |
|---|---:|---:|
| p50 범위 | 5.47~5.63ms | 3.05~3.30ms |
| p95 범위 | 7.99~11.12ms | 5.26~6.78ms |
| 회차별 p50 평균 | 5.54ms | 3.20ms |
| HTTP 오류율 | 0% | 0% |
| 상품 목록 SELECT | 591~595회 | 0회 |

**상품 목록 p50 응답시간 약 42.3% 감소**

600요청 기준 상품 목록 SELECT 관측값을 캐시 워밍 이후 0회로 줄였으며, 캐시 비활성·미스·히트 상태의 응답 내용이 동일한지 SHA-256 비교를 통해 검증했습니다.

이는 전체 데이터베이스 쿼리가 0회라는 의미가 아니라, 측정 대상인 상품 목록 SELECT 쿼리의 관측 결과입니다.

관련 자료:

- [성능 측정 원본](ops/perf/2026-10-29-cache-ab/summary.json)
- [성능 측정 스크립트](ops/perf/run_cache_ab.py)
- [SQL 관측 차이 분석](ops/perf/2026-10-30-sql-gap/probe.json)

### 9.4 구매 분석 SQL 성능 비교

로컬 Testcontainers MySQL 8.4 환경에서 기존 Java 집계 방식과 SQL 집계 방식을 비교했습니다.

| 데이터 규모 및 조건 | 기존 p50 | 개선 p50 | 결과 |
|---|---:|---:|---|
| 10,000건 / 선택 필터 S3 | 52.4ms | 22.1ms | 57.8% 감소 |
| 100,000건 / 선택 필터 S3 | 396.0ms | 105.0ms | 73.5% 감소 |
| 100,000건 / 365일 전체 S1 | 2145.9ms | 2297.9ms | 7.1% 증가 |

선택 필터 조건에서 유의미한 개선을 확인했으며, 전체 연간 데이터 조회는 추가적인 최적화 대상으로 관리하고 있습니다.

- [구매 분석 성능 측정 원본](ops/perf/2026-11-13-purchase-analytics/)

---

## 10. CI/CD 및 인프라 운영

### 10.1 CI/CD Pipeline

```mermaid
flowchart TD
    DEV["개발 및 코드 수정"]
    GIT["GitHub Repository"]
    PR["Pull Request"]

    DEV --> GIT
    GIT --> PR

    PR --> CI["GitHub Actions / PR Checks"]

    CI --> BACK["Backend Tests"]
    CI --> FRONT["Frontend Lint / Type Check / Tests"]
    CI --> BUILD["Build Verification"]
    CI --> E2E["Playwright E2E"]
    CI --> DEPLOY_TEST["Deployment Script Tests"]

    BACK --> GATE{"검증 통과"}
    FRONT --> GATE
    BUILD --> GATE
    E2E --> GATE
    DEPLOY_TEST --> GATE

    GATE -->|"Fail"| FIX["코드 수정"]
    FIX --> DEV

    GATE -->|"Pass"| MAIN["Merge to Main"]

    MAIN --> IMAGE["Docker Image Build"]
    IMAGE --> TAG["Commit SHA Tag"]
    TAG --> EC2["AWS EC2 Deployment"]

    EC2 --> HEALTH{"Readiness Check"}
    HEALTH -->|"Pass"| SWITCH["Nginx Upstream Switch"]
    HEALTH -->|"Fail"| ROLLBACK["Restore Previous Version"]

    SWITCH --> PUBLIC{"Public Health Check"}
    PUBLIC -->|"Pass"| DONE["Deployment Complete"]
    PUBLIC -->|"Fail"| ROLLBACK
```

### 10.2 Blue-Green Deployment

```mermaid
flowchart LR
    USER["User Request"]
    NGINX["Nginx"]

    USER --> NGINX

    subgraph EC2["AWS EC2"]
        FRONT["Next.js Frontend"]
        BLUE["Spring Boot Blue"]
        GREEN["Spring Boot Green"]
        REDIS[("Shared Redis")]
    end

    DB[("MySQL / RDS")]

    NGINX --> FRONT
    NGINX -->|"Active Upstream 예시"| BLUE
    NGINX -.->|"Standby / New Version"| GREEN

    BLUE --> DB
    GREEN --> DB

    BLUE --> REDIS
    GREEN --> REDIS
```

### 10.3 배포 안정성 개선

- GitHub Actions 기반 자동 검증 및 배포
- 커밋 SHA 기반 Docker 이미지 버전 관리
- 새로운 백엔드 컨테이너 기동 후 준비 상태 검사
- 검증 성공 이후 Nginx upstream 전환
- 공개 서비스 응답 검사
- 배포 실패 시 기존 컨테이너 및 설정 복구
- 실패 컨테이너 보존을 통한 원인 분석
- 현재 및 직전 배포 이미지 보존
- 중복 배포 방지를 위한 실행 잠금
- Redis 데이터 영속 볼륨 적용

백엔드 전환은 Blue-Green 방식을 사용합니다. 프런트엔드 컨테이너 교체 과정에서는 짧은 중단이 발생할 수 있으며, 애플리케이션 배포 복구가 DB 마이그레이션까지 자동으로 되돌리는 것은 아닙니다.

관련 자료:

- [PR 검증 워크플로](.github/workflows/pr-checks.yml)
- [운영 배포 워크플로](.github/workflows/deploy.yml)
- [배포 스크립트](deploy.sh)
- [배포 실패 검증](ops/tests/run-deploy-checks.sh)
- [배포 및 운영 기록](docs/ai/DEPLOYMENT.md)

### 10.4 이벤트 및 메시징 처리

Kafka와 RabbitMQ를 선택적으로 활성화할 수 있는 이벤트 기반 처리 구성을 구현했습니다.

| 기술 | 적용 범위 |
|---|---|
| Kafka | 상품 상세 조회 이벤트 발행 및 소비 |
| RabbitMQ | 비밀번호 변경 알림 메시지 처리 |
| Outbox Pattern | 알림 이벤트 기록 및 재시도 지원 |
| Duplicate Handling | 중복 이벤트 소비 방지 |

현재 메시징 기능은 학습 및 검증 목적으로 구현되어 있으며, 기본 운영 설정에서는 비활성화되어 있습니다.

---

## 11. 테스트 및 검증

### 11.1 테스트 전략

| 테스트 | 검증 범위 |
|---|---|
| Backend Unit Test | 서비스 로직, 데이터 검증 및 예외 처리 |
| MySQL Integration Test | 트랜잭션, 동시 요청 및 데이터 정합성 |
| Redis Integration Test | 캐시, 세션 및 AI 대화 저장 |
| Frontend Unit Test | 인증 상태 및 클라이언트 비즈니스 로직 |
| Playwright | 실제 브라우저 기반 서비스 시나리오 |
| k6 | API 응답시간 및 캐시 적용 전후 비교 |
| Shell Mock Test | 배포 실패 및 복구 시나리오 |
| LLM Evaluation | 검색 근거 및 자연어 응답 정확성 검토 |

### 11.2 주요 검증 결과

2026년 12월 18일 [GitHub Actions 실행 기록](https://github.com/KimSunWooo/portfolio/actions/runs/50207256930) 기준입니다. [배포 검증 기록](docs/ai/autonomous-ax/MAIN_CICD_REPAIR.md)에 실패 원인과 수정 후 검증 범위를 정리했습니다.

| 백엔드 테스트 | 건수 |
|---|---:|
| 전체 | 356 |
| 통과 | 346 |
| 실패 | 0 |
| 건너뜀 | 10 |

Redis 기반 관리자 대화 기능 검증 당시 GitHub Actions 브라우저 테스트 11건도 통과했습니다.

### 11.3 실제 LLM 응답 검증

격리된 MySQL 및 Redis 환경에서 합성 데이터를 구성하고 실제 OpenAI API를 호출하여 응답 결과를 검토했습니다.

| 평가 유형 | 검토 기준 충족 |
|---|---:|
| TECH 트러블슈팅 검색 | 3/3 |
| 구매 데이터 조회 | 3/3 |
| 재고 데이터 조회 | 3/3 |
| 근거 없는 질문 처리 | 1/1 |
| 합계 | 10/10 |

기존 평가에서는 10회 중 7회가 검토 기준을 충족했으며, TECH 식별자 검색 개선 후 재평가에서는 10회 모두 기준을 충족했습니다.

다만 기존 합성 TECH 데이터의 일부를 재구성했으므로 엄밀한 단일 변수 A/B 테스트로 해석하지 않습니다. 평가 결과는 제한된 표본의 기능 검증이며 일반적인 LLM 응답 정확도를 의미하지 않습니다.

### 11.4 주요 테스트 코드

- [CartSyncMySqlTest](backend/src/test/java/com/project/backend_api/service/CartSyncMySqlTest.java)
- [SessionLifecycleMySqlTest](backend/src/test/java/com/project/backend_api/security/SessionLifecycleMySqlTest.java)
- [PaymentRecoveryMySqlTest](backend/src/test/java/com/project/backend_api/service/PaymentRecoveryMySqlTest.java)
- [DemoOrderMySqlTest](backend/src/test/java/com/project/backend_api/order/DemoOrderMySqlTest.java)
- [ProductListCacheTest](backend/src/test/java/com/project/backend_api/service/ProductListCacheTest.java)
- [AdminAiChatServiceTest](backend/src/test/java/com/project/backend_api/service/AdminAiChatServiceTest.java)
- [AdminAiConversationRedisTest](backend/src/test/java/com/project/backend_api/service/AdminAiConversationRedisTest.java)
- [AdminAiKnowledgeServiceMySqlTest](backend/src/test/java/com/project/backend_api/service/AdminAiKnowledgeServiceMySqlTest.java)
- [TechPostSearchServiceTest](backend/src/test/java/com/project/backend_api/service/TechPostSearchServiceTest.java)
- [OrderRecommendationControllerMySqlTest](backend/src/test/java/com/project/backend_api/order/OrderRecommendationControllerMySqlTest.java)
- [AI Chat E2E Test](frontend/e2e/admin-ai-chat.spec.ts)

상세 검증 기록: [VERIFICATION.md](docs/ai/VERIFICATION.md)

---

## 12. 프로젝트 구조

주요 디렉터리 및 파일 구조입니다.

```text
portfolio/
├── frontend/
│   ├── src/
│   │   ├── app/
│   │   │   ├── admin/
│   │   │   │   ├── ai-chat/
│   │   │   │   ├── ax/
│   │   │   │   ├── order/
│   │   │   │   └── purchases/
│   │   ├── components/
│   │   └── lib/
│   ├── e2e/
│   └── package.json
│
├── backend/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/project/backend_api/
│   │   │   │   ├── ax/
│   │   │   │   ├── controller/
│   │   │   │   ├── service/
│   │   │   │   ├── repository/
│   │   │   │   ├── security/
│   │   │   │   ├── order/
│   │   │   │   ├── purchase/
│   │   │   │   ├── analytics/
│   │   │   │   └── notification/
│   │   │   └── resources/
│   │   └── test/
│   └── scripts/
│
├── docs/
│   ├── ai/
│   │   ├── ARCHITECTURE.md
│   │   ├── CURRENT_STATE.md
│   │   ├── DECISIONS.md
│   │   ├── DEPLOYMENT.md
│   │   ├── DEVELOPMENT_HISTORY.md
│   │   ├── PROJECT_CONTEXT.md
│   │   ├── ROADMAP.md
│   │   ├── TROUBLESHOOTING.md
│   │   ├── VERIFICATION.md
│   │   ├── redis-conversation-store.md
│   │   └── tech-vector-search-design.md
│   ├── incidents/
│   └── ops/
│
├── ops/
│   ├── perf/
│   └── tests/
│
├── .github/
│   └── workflows/
│
├── docker-compose.yml
├── compose.verify.yml
├── compose.ai-local.yml
├── compose.messaging.yml
├── deploy.sh
├── .env.example
└── README.md
```

---

## 13. 로컬 실행

### 13.1 필요 환경

- Java 21
- Node.js 22
- Docker
- Docker Compose
- Git

### 13.2 저장소 다운로드

```bash
git clone https://github.com/KimSunWooo/portfolio.git

cd portfolio
```

### 13.3 격리된 MySQL 및 Redis 실행

```bash
docker compose -f compose.verify.yml up -d
```

### 13.4 Backend 실행

`verify` 프로필은 Flyway로 마이그레이션을 적용한 후 JPA로 스키마를 검증합니다. 아래 명령은 격리된 검증용 DB를 대상으로 합니다.

```bash
cd backend

./gradlew bootRun --args='--spring.profiles.active=verify --spring.datasource.url=jdbc:mysql://127.0.0.1:3307/portfolio_verify?serverTimezone=Asia/Seoul&characterEncoding=UTF-8 --spring.data.redis.port=6380'
```

### 13.5 Frontend 실행

별도 터미널에서 실행합니다.

```bash
cd frontend

npm ci

npm run dev
```

### 13.6 접속 주소

| 서비스 | 주소 |
|---|---|
| Frontend | http://localhost:3000 |
| Backend | http://localhost:8080 |
| MySQL Verify | localhost:3307 |
| Redis Verify | localhost:6380 |

### 13.7 AI Assistant 로컬 실행

별도의 Compose 구성을 사용하여 프런트엔드, 백엔드 및 Redis를 실행할 수 있습니다.

```bash
docker compose -f compose.ai-local.yml up --build
```

저장소 루트의 `.env` 파일에 필요한 설정을 입력합니다.

```dotenv
OPENAI_API_KEY=your_api_key
```

그 외 데이터베이스, JWT 및 외부 서비스 설정은 `.env.example`을 참고합니다.

OpenAI API Key는 백엔드에서만 사용하며 Git 저장소에 커밋하지 않습니다.

관리자 로그인 후 아래 주소에 접속합니다.

```text
http://localhost:3000/admin/ai-chat
```

> compose.ai-local.yml은 MySQL 컨테이너를 별도로 생성하지 않습니다.
> 기존 데이터베이스에 대한 접근 설정이 필요합니다.
> 운영 DB에 연결할 경우 일반 API 및 재고 재구축 기능이 실제 데이터를 변경할 수 있으므로, 개발 및 검증에는 별도의 테스트 DB 사용을 권장합니다.

상세 설정: [AI Chat 로컬 실행 가이드](docs/ops/ai-chat-local.md)

### 13.8 테스트 실행

Backend:

```bash
cd backend

./gradlew test --no-daemon
```

Frontend:

```bash
cd frontend

npm ci
npm run lint
npm run typecheck
npm test
npm run build
```

Browser E2E:

```bash
cd frontend

npx playwright install chromium
npm run test:browser
```

Deployment Script:

```bash
bash ops/tests/run-deploy-checks.sh
```

Testcontainers 기반 통합 테스트는 Docker 실행 환경이 필요합니다.

---

## 14. 주요 개발 이력

| 날짜 | 개발 내용 | 관련 커밋 |
|---|---|---|
| 2026.10.29 | Redis 상품 목록 캐시 성능 측정 및 배포 검증 | [83eaae3](https://github.com/KimSunWooo/portfolio/commit/83eaae3) |
| 2026.11 | 구매 분석 SQL 집계 및 주문·결제 정합성 개선 | [성능 측정 기록](ops/perf/2026-11-13-purchase-analytics/) |
| 2026.12.01 | 관리자 전용 OpenAI Chat 구현 | [eb0bb63](https://github.com/KimSunWooo/portfolio/commit/eb0bb63) |
| 2026.12.01 | TECH 게시물 기반 RAG 검색 구현 | [7f1556e](https://github.com/KimSunWooo/portfolio/commit/7f1556e) |
| 2026.12.01 | 연간 구매 추이 및 발주 초안 기능 구현 | [4fb68de](https://github.com/KimSunWooo/portfolio/commit/4fb68de) |
| 2026.12.01 | 구매 상세 조회, 재고 동기화 및 AI 데이터 접근 개선 | [7bcfcf6](https://github.com/KimSunWooo/portfolio/commit/7bcfcf6) |
| 2026.12.02 | Redis 기반 AI 대화 저장 및 다중 인스턴스 대응 | [f69ea77](https://github.com/KimSunWooo/portfolio/commit/f69ea77) |
| 2026.12.02 | AI 구매 기간 및 트러블슈팅 출처 개선 | [8d9020f](https://github.com/KimSunWooo/portfolio/commit/8d9020f) |
| 2026.12.02 | 게시일 기반 커뮤니티 정렬 개선 | [fa8e853](https://github.com/KimSunWooo/portfolio/commit/fa8e853) |
| 2026.12.02 | Codex 작업별 설정 및 프로젝트 컨텍스트 구성 | [9476465](https://github.com/KimSunWooo/portfolio/commit/9476465) |
| 2026.12.03 | 한국어 조사 결합 오류 식별자 검색 개선 | [5f0f7be](https://github.com/KimSunWooo/portfolio/commit/5f0f7be) |
| 2026.12.03 | Redis AOF 영속 볼륨 적용 | [f718225](https://github.com/KimSunWooo/portfolio/commit/f718225) |
| 2026.12.18 | AX 매출 보고·자연어 접수 코드 배포 및 Flyway V14 확인 | [CI/CD 검증](docs/ai/autonomous-ax/MAIN_CICD_REPAIR.md) |
| 2026.12.03 | Vector DB 설계 및 Hybrid Search 비교 실험 문서화 | [e6f9749](https://github.com/KimSunWooo/portfolio/commit/e6f9749) |

전체 변경 이력: [GitHub Commits](https://github.com/KimSunWooo/portfolio/commits/main/)

---

## 15. 향후 개선 방향

### 매출 보고 업무

- [x] 기간·출처 직접 입력과 자연어 접수 후보 확인
- [x] 매출 집계, 보고서 생성 및 실행 이력 조회
- [ ] 기간 및 출처를 지정하는 자연어 표현 범위 확대

### AI Assistant 고도화

- [x] OpenAI Responses API 연동
- [x] 관리자 전용 AI Chat 구현
- [x] TECH 게시물 기반 Keyword RAG
- [x] 서비스 내부 데이터 조회 연동
- [x] GitHub 공개 소스코드 검색
- [x] 검색 출처 제공
- [x] 민감정보 필터링
- [x] Redis 기반 관리자별 대화 저장
- [x] 다중 백엔드 인스턴스 간 대화 공유
- [x] Redis AOF 영속 볼륨 적용
- [x] 한국어 오류 식별자 검색 개선
- [x] 실제 LLM 기반 응답 평가
- [x] 검색 품질 기준선 측정
- [x] Vector DB 아키텍처 설계
- [x] 격리 벡터 검색 비교 실험
- [x] Hybrid Search 후보 순위 재현 실험
- [ ] Qdrant 운영 애플리케이션 통합
- [ ] Embedding 색인 생성 및 자동 갱신 파이프라인
- [ ] 실시간 Hybrid Search 구현
- [x] 독립 평가 데이터 기반 검색 품질 검증 수행 (운영 기준 미달)
- [x] 격리 검색 API 종단간 응답시간 측정
- [ ] 근거 없는 질문의 오출처 개선 및 재평가
- [ ] 모델 주도 Tool Calling 도입
- [ ] Tool Calling 권한 및 입력 검증
- [ ] AI 응답 비용 및 사용량 모니터링
- [ ] LLM 평가 자동화

### 이커머스 기능 확장

- [x] 구매 데이터 분석
- [x] 연간 구매 추이 분석
- [x] 판매 데이터 기반 재고 재구축
- [x] 발주 필요 수량 계산
- [x] 품목별 발주 조건 설정
- [x] 발주 검토 초안 및 CSV 출력
- [ ] 색상별 재고 분석 확장
- [ ] 입고 및 출고 원장 구축
- [ ] 공급업체 관리
- [ ] 서버 기반 발주 초안 저장
- [ ] 발주 승인 프로세스
- [ ] 수요 예측 모델 비교 검증

### 인프라 및 성능 개선

- [x] Docker 기반 배포 환경 구성
- [x] GitHub Actions 자동 배포
- [x] Blue-Green 백엔드 배포
- [x] 배포 실패 복구
- [x] Redis 캐시 최적화
- [x] Redis 데이터 영속화
- [ ] 운영 환경 기반 성능 재측정
- [ ] 애플리케이션 지표 모니터링 고도화
- [ ] 성능 회귀 검증 CI 통합
- [ ] 실제 운영 장애 조건에 대한 복구 검증 확대

---

## 16. 기술 문서

프로젝트의 구현 과정, 기술 선택 근거, 장애 해결 및 검증 결과를 별도 문서로 관리합니다.

| 문서 | 설명 |
|---|---|
| [PROJECT_CONTEXT.md](docs/ai/PROJECT_CONTEXT.md) | 프로젝트 전체 개발 컨텍스트 |
| [CURRENT_STATE.md](docs/ai/CURRENT_STATE.md) | 현재 구현 및 운영 상태 |
| [ARCHITECTURE.md](docs/ai/ARCHITECTURE.md) | 시스템 구조 및 기술 구성 |
| [DECISIONS.md](docs/ai/DECISIONS.md) | 주요 기술 선택 및 설계 결정 |
| [DEVELOPMENT_HISTORY.md](docs/ai/DEVELOPMENT_HISTORY.md) | 개발 과정 및 변경 이력 |
| [TROUBLESHOOTING.md](docs/ai/TROUBLESHOOTING.md) | 발생 오류 및 해결 기록 |
| [VERIFICATION.md](docs/ai/VERIFICATION.md) | 테스트 및 기능 검증 결과 |
| [DEPLOYMENT.md](docs/ai/DEPLOYMENT.md) | 배포 및 운영 기록 |
| [ROADMAP.md](docs/ai/ROADMAP.md) | 향후 개발 및 개선 계획 |
| [Redis Conversation Store](docs/ai/redis-conversation-store.md) | AI 대화 저장 아키텍처 및 검증 |
| [Vector Search Design](docs/ai/tech-vector-search-design.md) | Vector DB 및 Hybrid Search 설계 |
| [Implementation Scope](docs/implementation-scope.md) | 구현 범위 및 설명 검증 |
| [Deployment Incident](docs/incidents/2026-10-13-backend-readiness.md) | 백엔드 배포 장애 원인 및 해결 기록 |

---

## 프로젝트 개발 방향

본 프로젝트는 단순한 기능 구현을 넘어 실제 서비스 운영에 필요한 데이터 정합성, 성능 최적화, 장애 대응 및 자동화 역량을 확보하는 것을 목표로 합니다.

기존 웹 서비스에 LLM 기술을 연계하여 자연어 기반 운영 데이터 조회와 트러블슈팅 검색, 분석 및 의사결정 지원 기능으로 확장하고 있습니다.

앞으로도 실제 측정과 검증 결과를 기반으로 서비스 안정성을 개선하고, 검색 품질 및 AI 기반 업무 자동화 기능을 단계적으로 고도화할 계획입니다.

---

**Service:** https://swportfolioservices.com

**Repository:** https://github.com/KimSunWooo/portfolio
