# 관리자 AI 채팅을 로컬 Compose로 실행

이미 연결해 둔 DB를 사용할 때의 로컬 테스트 절차입니다. compose.ai-local.yml은 MySQL을 새로 띄우지 않습니다. 로컬 Docker 컨테이너에서 기존 DB에 접근할 수 있어야 하고, 저장소 루트의 개인 .env에 백엔드 실행에 필요한 값(DB_PASSWORD, JWT_SECRET, AWS/메일/결제 설정 등)이 있어야 합니다. 운영 서버에서 DB를 쓰고 있다는 사실만으로 로컬 컨테이너에 DB 접속 경로가 생기지는 않습니다.

## 로컬 main에 반영

기존 저장소의 변경 사항을 먼저 확인합니다. 변경 사항이 있다면 커밋하거나 따로 보관한 뒤 병합합니다.

```bash
cd ~/DevSpace/portfolio
git status --short
git fetch origin
git switch main
git pull --ff-only origin main
git merge --no-ff --no-edit origin/feat/admin-ai-chat
```

이 명령은 로컬 main만 바꿉니다. 테스트 중 git push origin main은 실행하지 않습니다. 원격 main에 푸시하면 자동 배포가 시작됩니다.

## 한 번에 실행

키는 Git에 저장하지 않습니다. 저장소 루트의 .env에 OPENAI_API_KEY를 설정합니다. 기존 백엔드용 .env를 프런트 컨테이너로 전달하지 않습니다.

```bash
cd ~/DevSpace/portfolio
unset OPENAI_API_KEY # 이전 터미널 환경변수가 .env의 키를 덮지 않도록
docker compose -f compose.ai-local.yml up --build
```

로컬 백엔드는 prod DB 접속 설정을 사용하지만 Flyway 스키마 마이그레이션을 비활성화하고 JPA 스키마 검증만 수행합니다. Redis는 Compose 내부에서 시작합니다. 로그인과 다른 일반 API 요청은 기존 DB에 데이터를 기록할 수 있습니다.

로그에 백엔드 기동이 보이면 http://localhost:3000/login 에서 기존 관리자 계정으로 로그인하고 http://localhost:3000/admin/ai-chat 에 질문을 보냅니다. 브라우저는 로컬 :8080으로 요청하고, OpenAI 키는 백엔드 컨테이너에만 전달됩니다. 종료할 때는 터미널에서 Ctrl+C를 누른 뒤 아래 명령을 실행합니다.

```bash
docker compose -f compose.ai-local.yml down
```

DB 연결 오류가 나면 운영 서버의 DB 연결 상태와 별도로 로컬 Docker에서 RDS에 접근할 수 있는지 확인해야 합니다.

## TECH 게시글 근거 확인

관리자 AI 채팅은 마지막 질문을 사용해 기존 TECH 게시글을 읽기 전용으로 검색합니다. 관련 글이 있으면 최대 3건의 제목, 상태, 오류, 상황, 해결 과정을 길이 제한 후 OpenAI에 전달합니다. 답변이 `[TECH:게시글번호]`를 인용한 경우 오른쪽 패널에 실제 게시글 링크가 표시됩니다. 관련 글이 없으면 기존 채팅처럼 질문만 전달합니다. 운영문서 검색은 아직 연결되지 않았습니다.

예시 질문: `로그인 후 장바구니가 403 오류를 반환합니다. 원인 후보와 확인할 명령어는?` 답변의 출처 링크가 실제 TECH 글을 가리키는지 확인하고, 관계없는 질문에는 출처가 나타나지 않는지 확인합니다. 키, 세션 쿠키, 비밀번호 등은 입력 전에 제거하세요. 백엔드가 일반적인 키와 토큰 형태를 추가로 가리지만 모든 비밀정보를 탐지할 수는 없습니다.
