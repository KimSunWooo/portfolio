# 관리자 AI 채팅을 로컬 Compose로 실행

이미 연결해 둔 DB를 사용할 때의 로컬 테스트 절차입니다. compose.ai-local.yml은 MySQL을 새로 띄우지 않습니다. 로컬 Docker 컨테이너에서 기존 DB에 접근할 수 있어야 하고, 저장소 루트의 개인 .env에 백엔드 실행에 필요한 값(DB_PASSWORD, JWT_SECRET, AWS/메일/결제 설정 등)이 있어야 합니다. 운영 서버에서 DB를 쓰고 있다는 사실만으로 로컬 컨테이너에 DB 접속 경로가 생기지는 않습니다.

## 로컬 main에 반영

기존 저장소의 변경 사항을 먼저 확인합니다. 변경 사항이 있다면 커밋하거나 따로 보관한 뒤 병합합니다.

```bash
cd ~/workspace/portfolio
git status --short
git fetch origin
git switch main
git pull --ff-only origin main
git merge --no-ff --no-edit origin/feat/admin-ai-chat
```

이 명령은 로컬 main만 바꿉니다. 테스트 중 git push origin main은 실행하지 않습니다. 원격 main에 푸시하면 자동 배포가 시작됩니다.

## 한 번에 실행

키는 Git에 저장하지 않습니다. 이미 .env에 키가 있으면 입력 단계는 생략해도 됩니다. 기존 백엔드용 .env를 프런트 컨테이너로 전달하지 않습니다.

```bash
cd ~/workspace/portfolio
read -rsp 'OpenAI API key: ' OPENAI_API_KEY
printf '\n'
export OPENAI_API_KEY
docker compose -f compose.ai-local.yml up --build
```

로컬 백엔드는 prod DB 접속 설정을 사용하지만 Flyway 스키마 마이그레이션을 비활성화하고 JPA 스키마 검증만 수행합니다. Redis는 Compose 내부에서 시작합니다. 로그인과 다른 일반 API 요청은 기존 DB에 데이터를 기록할 수 있습니다.

로그에 백엔드 기동이 보이면 http://localhost:3000/login 에서 기존 관리자 계정으로 로그인하고 http://localhost:3000/admin/ai-chat 에 질문을 보냅니다. 브라우저는 로컬 :8080으로 요청하고, OpenAI 키는 백엔드 컨테이너에만 전달됩니다. 종료할 때는 터미널에서 Ctrl+C를 누른 뒤 아래 명령을 실행합니다.

```bash
docker compose -f compose.ai-local.yml down
```

DB 연결 오류가 나면 운영 서버의 DB 연결 상태와 별도로 로컬 Docker에서 RDS에 접근할 수 있는지 확인해야 합니다.
