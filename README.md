# team-ai (가칭)

학생 팀프로젝트(3~6명)에서 팀원들이 각자 쓰는 코딩 에이전트의 작업 기록을 한 서버로 모아 보는 도구입니다.  
**1단계(기록 수집 MVP)**에서는 팀원이 별도 앱을 설치하지 않아도 저장소에 커밋된 Claude Code 훅 설정만으로 세션 기록이 서버에 쌓이고, 웹에서 연결 상태와 팀원별 작업 타임라인을 볼 수 있습니다.

- 기획서: [비공개 기획 문서]
- MVP 기능 명세서: [비공개 기획 문서]
- 확정된 기술 스택: [비공개 기획 문서]
- 1단계 설계 문서: [docs/phase1-design.md](docs/phase1-design.md)
- 프로젝트 기준: [.teamai/standards.md](.teamai/standards.md)

---

## 1. 실행 방법

### 사전 요구 사항
- Docker (Docker Compose 포함, PostgreSQL 17 구동용)
- JDK (Gradle toolchain이 Java 25 LTS를 자동 선택/설치)
- Node.js 20.12 이상
- 훅 스크립트 실행: macOS·Linux 기본 도구(`bash`, `curl`, `python3`)만 사용하며 추가 설치 불필요

### 1) 개발용 PostgreSQL 실행
저장소 루트에서 실행합니다(호스트 포트 `5433` 사용).
```bash
docker compose up -d
```

### 2) Spring Boot 서버 실행
```bash
./gradlew :server:bootRun
```
- 기본 주소: `http://localhost:8080`
- 헬스 체크: `GET http://localhost:8080/actuator/health`
- 환경 변수로 DB·포트 조정 가능: `PORT`, `TEAMAI_DB_URL`, `TEAMAI_DB_USER`, `TEAMAI_DB_PASSWORD`
- 프록시를 거치지 않고 다른 출처에서 서버를 직접 호출할 때는 `teamai.cors.allowed-origins`(기본값 `http://localhost:5173,http://127.0.0.1:5173`)로 허용 출처를 지정합니다(예: `SPRING_APPLICATION_JSON='{"teamai.cors.allowed-origins":"http://localhost:5175"}' ./gradlew :server:bootRun`).

### 3) React 웹 실행
```bash
cd web
npm install
npm run dev
```
- 기본 주소: `http://localhost:5173` (Vite 프록시가 `/api`, `/v1`, `/actuator`를 `http://localhost:8080`으로 전달)
- 화면 목록(왼쪽 메뉴):
  - **지금 작업 중**: 누가 어떤 파일을 지금 건드리는지(AI 세션·직접 작업·카드 예정 범위) 팀원별·파일별로 보고, 파일 경로로 "이 파일 지금 고쳐도 되나?"를 찾습니다. 30초마다 새로 불러옵니다. (`GET /api/teams/{teamId}/working-now?path=`)
  - **시작하기**, **팀 기록**, **계획판**, **공용 규칙**, **기록 연결 확인**, **팀·키 관리**
  - **도움말·자료실**: 팀원용 설명서(원본 `docs/guide/`)와 내려받기 목록(`/downloads/index.json`). `?tab=help&doc=<slug>`로 바로 열립니다([ADR 0015](docs/adr/0015-guide-single-source-pdf.md)).

### 4) 빌드 및 테스트
```bash
# 서버 전체 빌드 (Spring Modulith verify + ArchUnit + Testcontainers PostgreSQL 통합 테스트)
./gradlew build

# 웹 테스트 및 프로덕션 빌드
cd web && npm test && npm run build
```

### 5) 수집 엔드포인트 스모크 테스트 (k6)
PostgreSQL(`docker compose up -d`)과 Spring Boot 서버(`./gradlew :server:bootRun`)를 띄운 상태에서 실행합니다(팀원 6명 동시 이벤트 수집 + 아웃박스 일괄 재전송 30초, 기준선: [docs/perf/baseline-2026-11-24.md](docs/perf/baseline-2026-11-24.md)).
```bash
# 로컬에 k6가 설치된 경우
k6 run perf/k6/ingest-smoke.js

# 로컬에 k6가 없는 경우 (Docker grafana/k6 이미지 사용)
docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run - < perf/k6/ingest-smoke.js
```

### 6) 서버에 배포 (Docker Compose + Caddy)

한 서버(예: 오라클 ARM64 Ubuntu)에 Postgres·서버·웹을 띄우고 Caddy가 HTTPS를 맡는다. 구조는 [ADR 0012](docs/adr/0012-compose-caddy-deploy.md).

1. **주소 정하기**: 도메인(`team.example.xyz`), DuckDNS(`myteam.duckdns.org`), 또는 IP 그대로. 도메인·DuckDNS는 A 레코드를 서버 공인 IP로 맞춘다. IP면 Let's Encrypt 6일짜리 IP 인증서(shortlived)를 Caddy가 자동으로 받고 갱신한다.
2. **오라클 콘솔에서 80·443 열기**: VCN 보안 목록(또는 NSG)에 TCP 80·443(HTTP/3을 쓰려면 UDP 443) 인바운드를 추가하고, 서버의 iptables에도 연다(`sudo iptables -I INPUT -p tcp -m multiport --dports 80,443 -j ACCEPT` 후 `sudo netfilter-persistent save`). Postgres·서버 포트는 열지 않는다.
3. **확장 zip 만들기(이 컴퓨터)**: `./gradlew -p ide/intellij buildPlugin` — 최신 `team-ai-intellij-*.zip`이 `https://<주소>/downloads/`에 올라간다.
   - **설명서 MD·PDF 만들기(이 컴퓨터)**: `bash scripts/build-guide.sh` — Chrome headless로 `build/guide/team-ai-guide.pdf`를 만들고, 배포가 `/downloads/`에 올리며 `index.json`·`.sha256`을 함께 만든다. 시험: `bash scripts/tests/test_guide.sh`
4. **배포**: `TEAMAI_HOST=<주소> bash deploy/deploy.sh <ssh 별칭>`
   - 저장소를 서버 `~/team-ai`에 rsync로 올리고(키·local.json·빌드 결과 제외), 서버에 `deploy/.env`가 없으면 `.env.example`로 만들며 DB 비밀번호 두 개를 무작위로 채운다(출력 안 함). IP면 `TEAMAI_TLS=ip`.
   - `docker compose -f deploy/compose.prod.yaml up -d --build` 뒤 `https://<주소>/actuator/health`가 UP인지 알려 준다. 업데이트 배포도 같은 명령이다.
   - 설정을 바꾸려면 서버의 `~/team-ai/deploy/.env`를 고치고 다시 배포한다. 주소가 확정되면 `TEAMAI_HSTS_MAX_AGE=31536000`.
5. **팀원 설정 명령**: 웹·서버 주소 모두 `https://<주소>` 하나 — `bash .teamai/setup.sh --server https://<주소> --web https://<주소> --key-file <받은 키 파일>`. 웹 빌드는 같은 주소를 쓰므로 `VITE_TEAMAI_SERVER_URL`이 필요 없다.

**백업(서버에서)**: `bash ~/team-ai/deploy/backup.sh` — `pg_dump`를 gpg(AES256 대칭키)로 암호화해 `~/team-ai/deploy/backups/teamai-<날짜>.sql.gz.gpg`로 남기고 7일 지난 것은 지운다. cron(매일 03:30):

```bash
crontab -e
30 3 * * * bash $HOME/team-ai/deploy/backup.sh >> $HOME/team-ai-backup.log 2>&1
```

- 키는 `~/.teamai-backup.key`(권한 600, `deploy/.env`와 따로)이고 처음 돌 때 만들어진다. **키를 서버 밖(비밀번호 관리자 등)에도 보관**한다. 키를 잃으면 백업을 풀 수 없고, 서버와 함께 잃으면 백업도 쓸 수 없다.
- 풀기: `gpg --batch --pinentry-mode loopback --passphrase-file ~/.teamai-backup.key -d <파일> | gunzip | docker compose -f ~/team-ai/deploy/compose.prod.yaml exec -T postgres psql -U postgres -d teamai`
- **서버 밖 사본(오라클 Object Storage)**: 버킷의 쓰기 전용 주소(PAR, `…/o/`로 끝남)를 `~/.config/teamai/backup-par-url`에 한 줄로 넣고 `chmod 600` 한다. 파일이 있으면 backup.sh가 암호화한 덤프를 `<주소>teamai-<날짜>.sql.gz.gpg`로 `PUT` 해 올린다(주소는 출력하지 않음). 올리기에 실패하면 healthcheck와 같은 디스코드 웹훅 파일(`~/.config/teamai/discord-webhook`)로 알리고 로컬 사본은 그대로 둔다. 주소 파일이 없으면 "올리기 건너뜀" 한 줄만 남긴다. 시험: `bash deploy/tests/test_backup.sh`

**감시(서버에서)**: `bash ~/team-ai/deploy/healthcheck.sh` — 상태 확인 주소(`https://<TEAMAI_HOST>/actuator/health`)가 UP이 아니거나 디스크 사용량이 80%를 넘으면 디스코드 웹훅으로 알린다. 같은 문제는 1시간에 한 번만 알리고, 풀리면 기록을 지워 다시 생길 때 바로 알린다. 웹훅 주소는 서버의 별도 파일에서 읽고 화면·로그에 내지 않는다. 스크립트는 cron을 직접 걸지 않으니 아래처럼 건다(5분마다):

```bash
mkdir -p ~/.config/teamai && chmod 700 ~/.config/teamai
nano ~/.config/teamai/discord-webhook        # 웹훅 주소 한 줄
chmod 600 ~/.config/teamai/discord-webhook
crontab -e
*/5 * * * * bash $HOME/team-ai/deploy/healthcheck.sh >> $HOME/team-ai-health.log 2>&1
```

- 바꿀 수 있는 값: `TEAMAI_HEALTH_URL`, `TEAMAI_WEBHOOK_FILE`, `TEAMAI_DISK_PATH`(기본 `/`), `TEAMAI_DISK_LIMIT`(기본 80). 시험: `bash deploy/tests/test_healthcheck.sh`.

**확장 체크섬**: 배포 스크립트는 확장 zip과 함께 `<zip>.sha256`을 `deploy/downloads/`에 올린다. 받은 사람은 두 파일을 같은 폴더에 두고 `shasum -a 256 -c team-ai-intellij-<버전>.zip.sha256`(Linux는 `sha256sum -c`)으로 `OK`를 확인한 뒤 설치한다. 같은 내용을 버전 없는 이름 `team-ai-intellij-latest.zip`·`team-ai-intellij-latest.zip.sha256`(체크섬 안의 이름도 latest)으로도 올리므로 `https://<주소>/downloads/team-ai-intellij-latest.zip`은 늘 최신이다.

로컬 시험(포트만 바꿈): `TEAMAI_HOST=localhost`, `TEAMAI_TLS=internal`, `TEAMAI_HTTP_PORT=8088`, `TEAMAI_HTTPS_PORT=8443`, `TEAMAI_PUBLIC_PORT_SUFFIX=:8443`를 담은 env 파일로 `docker compose -p teamai-localtest --env-file <파일> -f deploy/compose.prod.yaml up -d --build`. 배포 스크립트 시험: `bash deploy/tests/test_deploy.sh`.

---

## 2. 설치 (팀장: 키트 넣기 → 팀원: 명령 하나)

### 팀장: 팀 저장소에 키트 넣기 (한 번, 키트 갱신 때 다시)

이 저장소 맨 위에서 팀 저장소 경로를 주고 실행합니다.
```bash
bash scripts/install-kit.sh <팀 저장소 경로>
```
- 커밋할 파일만 복사합니다: `.teamai/hooks/`(시험 제외), `.teamai/githooks/`, `.teamai/setup.sh`, `.teamai/rules.json`(공용 규칙 예시, 팀 규칙이 있으면 그대로), `.claude/settings.json`, `.codex/hooks.json`, `.agents/hooks.json`.
- 키(`.teamai/key`)와 `.teamai/local.json`은 복사하지 않고 `.gitignore`에 넣습니다.
- 팀이 쓰던 에이전트 설정은 지우지 않고 합칩니다(팀의 권한·훅은 남기고 team-ai 훅만 바꿈). 내용이 다른 파일을 덮어쓰기 전에는 `.teamai/backup-<시각>/`에 백업합니다(백업은 커밋하지 않음).
- 다시 돌려도 결과가 같고, 바뀐 것이 없으면 아무것도 쓰지 않습니다. 끝나면 `git add …` 명령을 보여 주며, 커밋은 팀장이 직접 합니다.
- 웹 **팀·키 관리**에서 팀원을 추가하거나 키를 재발급하면 그 팀원이 붙여 넣을 설정 명령이 '복사' 버튼과 함께 한 번만 보입니다. 명령의 웹 주소는 지금 접속한 주소, 서버 주소는 웹 빌드 설정 `VITE_TEAMAI_SERVER_URL`(없으면 웹과 같은 주소, 개발 `:5173`이면 `:8080`)입니다.

### 팀장: 시작하기 링크 보내기

- 팀 키로 **팀·키 관리**에서 팀원을 추가한 뒤, 발급된 화면의 **시작하기 링크 복사**로 안내 주소를 보냅니다. 팀원별 설정 명령에는 기록 키가 들어 있으므로 해당 팀원에게 개인 채널로 전달합니다. 팀원이 할 일은 키트가 들어간 브랜치를 받고 자기 컴퓨터에서 설정하는 것입니다.
- 웹 **시작하기**에서 팀원별 진단과 실제 기록 수신 시각을 확인합니다. 공유받은 진단 결과로 Git Bash·Python·훅 설정, HTTP 상태 코드, 아웃박스 개수를 함께 확인합니다. GitHub 이슈는 이슈 관리에 쓰고, team-ai의 계획판은 작업 카드와 팀 기록·겹침을 함께 보는 데 씁니다. GitHub 이슈가 연결된 카드의 상태와 담당자는 GitHub에서 변경합니다.

### 팀원: 명령 하나

기록 키로 웹에 접속해 **시작하기**를 열고 Windows Git Bash 또는 macOS, AI 사용 여부를 고릅니다. 팀 저장소의 최상위 폴더에서 아래 설정을 마친 뒤 `bash .teamai/setup.sh --check`를 실행하고 웹에서 **수신 상태 새로고침**을 누릅니다. **진단만 도착**이면 연결이 확인된 상태입니다. 평소대로 로컬 커밋을 만들거나 AI 작업을 시작하면 **실제 첫 기록 도착**을 확인할 수 있습니다. **미수신**, **판별 불가**(일부 구버전 기록 포함), **확인 실패**는 따로 표시됩니다.

AI 없이도 Git 훅으로 시작할 수 있습니다. IntelliJ를 쓴다면 선택 사항인 [확장 ZIP 설치](#intellij-확장-설치-ai를-쓰지-않는-팀원-포함)를 따라 하세요. 겹침은 웹 **지금 작업 중**, IntelliJ 알림, 팀에서 설정한 디스코드 채널에서 확인합니다. 팀은 작업 기록과 파일 경로를 볼 수 있습니다. AI에 보낸 원문은 기본으로 공유하지 않으며, 원문 공유를 켠 경우에만 팀에 전송합니다.

팀장은 팀·키 관리에서 키를 발급(재발급)한 화면의 **키 파일 받기**로 `teamai-key-<팀원 이름>.txt`(키 한 줄)를 받아 팀원에게 **개인 대화로만** 보냅니다. 파일은 브라우저 안에서만 만들어지고 키는 여전히 한 번만 보입니다. 팀원은 그 파일을 받아 팀 저장소 맨 위에서 실행합니다.
```bash
# macOS·Linux
bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key-file ~/Downloads/teamai-key-<이름>.txt
# Windows(Git Bash): /c/Users/<사용자>/Downloads/... 또는 'C:\Users\<사용자>\Downloads\...'(따옴표로 감싸기)
bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key-file /c/Users/<사용자>/Downloads/teamai-key-<이름>.txt
```
- 키 파일은 첫 줄만 읽고 앞뒤 공백·CRLF를 지운 뒤 `tai_m_` 모양인지 확인합니다. 파일이 없거나 비었거나 모양이 틀리면(팀 키 `tai_t_` 포함) 고치는 법을 알려 주고 멈춥니다. `~`, 한글 파일 이름도 됩니다.
- 끝나면 "받은 키 파일을 지울까요? [y/N]"를 묻습니다(대화형이 아니면 묻지 않고 지우라는 안내만). `--delete-key-file`을 붙이면 묻지 않고 지웁니다. **설치가 끝나면 받은 키 파일은 지우세요.**
- `--key <기록 키>`도 계속 되지만 키가 셸 기록에 남을 수 있어 경고를 한 줄 보여 줍니다.
- `.teamai/key`(권한 600)와 `.teamai/local.json`(`serverUrl`·`webUrl`, 원문 공유 등 다른 값은 그대로)을 만들고 git 훅(`core.hooksPath=.teamai/githooks`)을 켭니다.
- 이 컴퓨터의 `claude`·`codex`·`agy`를 찾아 할 일을 알려 줍니다(Codex는 처음 한 번 `/hooks`에서 신뢰). AI를 쓰지 않으면 Git 훅으로 시작할 수 있으며 IntelliJ 확장은 선택 사항입니다.
- 기록 키로 서버(`GET /api/me`) 연결을 확인해 알려 줍니다. 실패해도 설정은 남고, 기록은 아웃박스에 쌓였다가 연결되면 보냅니다.
- IntelliJ 확장 받는 곳을 알려 줍니다(`TEAMAI_PLUGIN_URL` 또는 `local.json`의 `pluginUrl`, 없고 `--server`가 있으면 `<서버>/downloads/team-ai-intellij-latest.zip`과 `.sha256` 주소·`curl -fLO` 받기 명령·`shasum -a 256 -c` 확인 명령, 그것도 없으면 저장소 안 빌드 zip, 마지막으로 팀장에게 받기).
- 키는 화면에 끝 4글자만 보입니다. `--key-file`·`--key` 없이 돌리면 물어보고(Enter면 지금 키 유지), 다시 돌려도 안전합니다. 사용자 전역 설정(`~/.claude`, `~/.codex`, `~/.gemini`)은 건드리지 않습니다.
- 맨 앞에서 bash·파이썬 3·curl·git을 확인하고, 없으면 무엇이 없고 어떻게 설치하는지 알려 주고 아무것도 쓰지 않고 멈춥니다. 중간에 실패하면 어느 단계에서 멈췄는지 보여 줍니다.
- 파이썬은 `TEAMAI_PYTHON` → `local.json`의 `python` → `python3` → `python` → `py -3` 순서로, 실제로 돌아가는 것을 찾아(`.teamai/hooks/py.sh`) `local.json`의 `python`에 저장합니다. 모든 훅이 같은 방법으로 찾습니다.
- 진단: `bash .teamai/setup.sh --check` — 키 끝 4글자, git 훅 경로, 파이썬, curl, 서버·웹 주소, 서버 연결, outbox에 쌓인 이벤트 수, AI 안에서 실행 중인지(`CLAUDECODE`), CRLF·실행 권한, 시험 이벤트(`SetupCheck`) 결과를 보여 줍니다. 서버에서 진단 수신 상태에만 씁니다. 키트를 갱신하기 전에 서버가 이 형식을 지원하는지 확인하세요.
- 시험: `bash scripts/tests/test_install.sh`, `bash .teamai/hooks/tests/test_windows_python.sh`

### Windows 팀원

1. [Git for Windows](https://git-scm.com/downloads)를 설치하고 **Git Bash**를 엽니다. 설정 명령은 PowerShell·cmd가 아니라 Git Bash에서 실행합니다.
2. [python.org](https://www.python.org/downloads/)에서 Python 3을 설치합니다. 설치 첫 화면의 **'Add python.exe to PATH'**를 꼭 체크합니다.
3. Windows **설정 → 앱 → 고급 앱 설정 → 앱 실행 별칭**에서 `python.exe`·`python3.exe`(앱 설치 관리자)를 끕니다. 켜져 있으면 Microsoft Store를 여는 가짜 `python3`가 먼저 잡힙니다(키트는 가짜를 걸러 내지만 진짜 파이썬이 있어야 합니다).
4. Git Bash를 새로 열고 `python --version`이 나오는지 확인한 뒤, 저장소 맨 위에서 팀장이 보내 준 명령을 실행합니다.
5. 커밋이 팀 기록에 안 보이면 `bash .teamai/setup.sh --check`를 돌려 HTTP 상태 코드, Python 버전, CRLF 안내, 아웃박스 개수만 팀장에게 보냅니다. 기록 키 끝 4글자와 전체 키, 로컬 경로, 토큰이 든 주소, 설정 명령, `.teamai/local.json`이나 아웃박스 원본은 가립니다.

- 키트 셸 파일은 `.gitattributes`로 줄 끝을 LF로 고정합니다(`install-kit.sh`가 팀 저장소에도 넣음). 그래도 CRLF가 섞이면 설정 명령이 알려 주고 멈춥니다.
- 팀장이 키트를 갱신(`bash scripts/install-kit.sh <팀 저장소>` → 커밋)한 뒤, 기존 팀원은 `git pull` 후 `bash .teamai/setup.sh`를 한 번 더 실행하면 됩니다(키·주소는 그대로, 찾은 파이썬이 저장됨).

### 손으로 하는 방법 (키 발급 및 `.teamai/key` 넣기)

위 명령이 하는 일을 직접 할 때의 순서입니다.

1. 웹(`http://localhost:5173`)에서 **새 팀 만들기**로 팀을 생성하고, 1회만 표시되는 **팀 키(`tai_t_...`)**를 안전한 곳에 보관합니다.
2. 팀 키로 접속한 뒤 **팀·키 관리** 탭에서 팀원 이름과 사용 에이전트(`claude-code` 또는 `codex`)를 입력해 팀원을 추가하고 **기록 키(`tai_m_...`)**를 발급받습니다.
3. 각 팀원은 자신의 로컬 저장소 루트에서 기록 키를 `.teamai/key` 파일에 저장합니다(또는 환경 변수 `TEAMAI_KEY`로 지정).
   ```bash
   mkdir -p .teamai && printf '%s\n' '<발급받은_기록_키>' > .teamai/key
   ```
   - `.teamai/key`, `.teamai/local.json`, `.teamai/outbox.jsonl`은 `.gitignore`에 포함되어 커밋되지 않습니다.
4. (선택) 서버 주소나 프라이버시·요약 옵션을 바꾸려면 `.teamai/local.json`을 만듭니다.
   ```json
   {
     "serverUrl": "http://localhost:8080",
     "webUrl": "http://localhost:5173",
     "sharePrompts": false,
     "summary": true
   }
   ```
   - `webUrl`: IntelliJ 확장이 '지금 작업 중' 화면을 열 웹 주소. 서버와 웹 주소가 다를 때 넣습니다. 없으면 서버 주소를 쓰고, 서버가 `:8080`이면 개발용 `:5173`을 씁니다.
   - `sharePrompts`: 기본값 `false`. `true`(원문 공유)로 켠 경우에만 팀원이 AI에게 보낸 원문(AI의 답 제외)을 전송하며, 저장된 원문은 같은 팀의 팀원과 팀 키로 함께 볼 수 있습니다.
   - `summary`: 기본값 `true`. `false`로 끄면 `Stop`/`SessionEnd` 시 백그라운드 `claude -p` 요약을 실행하지 않습니다.
5. 평소처럼 Claude Code를 실행하면 커밋된 `.claude/settings.json`이 자동으로 `.teamai/hooks/send.sh`를 호출합니다. 웹의 **기록 연결 확인** 탭에서 내 키로 도착한 최근 이벤트를 확인할 수 있습니다.
6. (선택, Java·Gradle 저장소) **아키텍처 검사**: 누구의 AI가 코드를 쓰든 팀이 고른 구조를 어기면 빌드에서 잡히게 합니다.
   - `.teamai/standards.md`에 아키텍처 칸을 적습니다(`type`: `layered` 계층형 또는 `modules` 기능별 모듈, `basePackage`, 선택으로 `javaVersion`·`archunitVersion`·`springModulithVersion`).
     ````markdown
     ```teamai-architecture
     type: layered
     basePackage: com.example.app
     ```
     ````
   - 저장소 맨 위에서 `python3 .teamai/hooks/arch_check.py`를 한 번 실행하면 `src/test/java/<기본 패키지>/architecture/…Test.java`와 `.github/workflows/teamai-arch-check.yml`(PR·push에서 검사 테스트만 실행)이 생깁니다. 이미 있는 파일은 덮어쓰지 않습니다.
   - `build.gradle`은 고치지 않으니 화면에 출력된 의존성 조각을 직접 넣습니다(계층형: `com.tngtech.archunit:archunit-junit5`, 기능별 모듈: 여기에 `spring-modulith-starter-test`와 `spring-modulith-bom` 추가).
   - 동작 예시는 `examples/arch-layered`, `examples/arch-modules`이며 `bash examples/check-arch-examples.sh`로 통과·실패를 확인합니다(메인 빌드에는 포함되지 않음).
   - **세션 끝 검사**: Claude Code가 멈출 때(Stop 훅 `.teamai/hooks/arch_stop.py`) 이 세션에서 `.java` 파일이 바뀌었고 생성된 검사 테스트가 있으면 검사만 돌립니다. 마지막 검사 뒤 Java 파일이 그대로면 다시 돌리지 않습니다.
     - 명령은 아키텍처 칸의 `checkCommand`(저장소 맨 위에서 실행), 없으면 `./gradlew test --tests '<기본 패키지>.architecture.*'`입니다. 제한 시간은 `checkTimeout`(초, 기본 180)이며 넘기면 '시간 초과'로 기록하고 막지 않습니다.
     - 실패하면 멈춤을 막고 어긴 규칙과 파일을 AI에게 돌려줘 그 자리에서 고치고 다시 검사하게 합니다. 한 세션에서 막는 것은 2번까지이고, 그다음은 실패로 기록하고 멈춥니다.
     - 결과(통과·실패·시간 초과, 짧은 요약, 걸린 시간)는 세션 이벤트로 보내 연결된 계획판 카드에 배지로 보입니다. 서버가 꺼져 있으면 아웃박스에 쌓였다가 다음에 보냅니다.
     - **쿼리 수 검사(N+1)**: 아키텍처 칸에 `jpa: true`와 `queryLimit: <요청 한 번의 쿼리 상한, 기본 3>`을 적고 `arch_check.py`를 돌리면 쿼리 수 검사 도우미와 예시 테스트가 생깁니다. 상한을 넘으면 카드에 'N+1 의심' 배지가 붙고 AI에게 "N+1 의심: 쿼리 N번(상한 M번)"을 돌려줍니다. 예시는 `examples/arch-jpa`입니다.
     - 끄기: `.teamai/local.json`에 `"archCheck": false`를 넣거나 환경 변수 `TEAMAI_ARCH_CHECK=0`을 씁니다.

### Codex 팀원 설치

키와 `.teamai/local.json`은 Claude Code와 같이 씁니다(위 3·4번 그대로). 근거와 입력 필드 비교는 [ADR 0009](docs/adr/0009-codex-hooks.md)입니다.

1. 팀·키 관리 탭에서 팀원의 사용 에이전트를 **Codex**로 골라 기록 키를 받고 `.teamai/key`에 넣습니다.
2. 저장소 맨 위에서 `codex`를 실행하고 `/hooks`에서 저장소의 `.codex/hooks.json` 훅을 검토·신뢰합니다. Codex는 신뢰한 프로젝트의 훅만, 내용이 바뀌면 다시 신뢰해야 실행합니다. 사용자 전역 설정(`~/.codex`)은 바꿀 필요가 없습니다.
3. 훅은 `TEAMAI_AGENT=codex`를 붙여 같은 `.teamai/hooks/send.sh`를 부르므로 기록은 에이전트 `codex`로 남고 화면에는 'Codex'로 보입니다.
4. 카드로 시작하려면 `TEAMAI_CARD=<카드 ID> codex`처럼 실행합니다. 요약은 팀원 본인의 `codex exec`(구조화 출력 `--output-schema`, `--ephemeral`, 읽기 전용, 빈 임시 폴더)로 만듭니다. `codex`가 PATH에 없으면 `TEAMAI_CODEX_BIN`으로 지정합니다.

### Antigravity 팀원 설치

키와 `.teamai/local.json`은 Claude Code와 같이 씁니다(위 3·4번 그대로). 근거와 입력 필드 비교는 [ADR 0010](docs/adr/0010-antigravity-hooks.md)입니다.

1. 팀·키 관리 탭에서 팀원의 사용 에이전트를 **Antigravity**로 골라 기록 키를 받고 `.teamai/key`에 넣습니다.
2. 저장소 맨 위에서 `agy`를 실행하고 `/hooks`에서 저장소의 `.agents/hooks.json`(`team-ai`) 훅이 보이는지 확인합니다. 사용자 전역 설정(`~/.gemini`)은 바꿀 필요가 없습니다.
3. 훅은 `TEAMAI_AGENT=antigravity`를 붙여 같은 `.teamai/hooks/send.sh`를 부르므로 기록은 에이전트 `antigravity`로 남고 화면에는 'Antigravity'로 보입니다.
4. 카드로 시작하려면 `TEAMAI_CARD=<카드 ID> agy`처럼 실행합니다. 요약은 팀원 본인의 `agy -p --json-schema … --output-format json`을 빈 임시 폴더에서 돌려 만듭니다. 모델은 팀원 기본 설정을 따르고, 가벼운 모델로 요약하려면 `.teamai/local.json`에 `"summaryModel": "<모델 이름>"`(또는 `TEAMAI_AGY_MODEL`)을 넣습니다(`agy models`로 이름 확인). `agy`가 PATH에 없으면 `TEAMAI_AGY_BIN`으로 지정합니다.

### IntelliJ 확장 설치 (AI를 쓰지 않는 팀원 포함)

IntelliJ IDEA **2025.3 이상**에서 겹침 경고를 보고, 저장하지 않았거나 git 명령 없이 고치는 중인 파일 경로(내용은 보내지 않음)를 서버에 알립니다. 구조와 배포 방식은 [ADR 0011](docs/adr/0011-intellij-plugin.md)입니다.

1. 확장 zip 만들기(저장소 맨 위에서): `./gradlew -p ide/intellij buildPlugin` → `ide/intellij/build/distributions/team-ai-intellij-0.2.0.zip`
2. 팀원은 `curl -fLO https://<주소>/downloads/team-ai-intellij-latest.zip && curl -fLO https://<주소>/downloads/team-ai-intellij-latest.zip.sha256`로 받고 `shasum -a 256 -c team-ai-intellij-latest.zip.sha256`으로 확인한 zip을 **Settings → Plugins → 톱니(⚙) → Install Plugin from Disk…**로 고르고 IDE를 다시 시작합니다(마켓플레이스 없음).
3. 따로 설정할 것은 없습니다. 프로젝트의 `.teamai/key`(위 3번의 기록 키)와 `.teamai/local.json`의 `serverUrl`을 그대로 읽고, 웹 주소가 서버와 다르면 `"webUrl"`(예: `"webUrl": "http://localhost:5174"`)을 꼭 넣습니다. 경고 띠의 '지금 작업 중 보기'와 상태 표시줄이 이 주소의 `/?tab=now`를 엽니다(없으면 서버 주소, 서버가 `:8080`이면 `:5173`). 키가 없는 프로젝트에서는 아무것도 하지 않습니다.
4. 보이는 것: 연 파일을 다른 팀원이 작업 중이면 코드 위 경고 띠(카드 범위로만 걸리면 "카드 범위에 포함"), 아래 상태 표시줄 `team-ai · 작업 중 N명 · 겹침 M`(누르면 웹 '지금 작업 중'). 0.2.0부터: 다른 팀원이 작업 중인 파일을 처음 고치면 오른쪽 아래 풍선 알림이 파일마다 한 번 뜨고('지금 작업 중 보기', '이 프로젝트에서 다시 묻지 않기'), 프로젝트 트리의 파일 이름 옆에 `김예준 · AI`·`팀원B · 직접`·`김예준 외 1명`처럼 지금 작업 중인 사람이 보입니다(카드 예정 범위는 트리에 표시하지 않고, 나와 겹치는 파일은 주황색). 보내는 것: 편집이 있을 때만 1분에 한 번 `HumanWork`(`sessionId: ide-editing`, 저장소 안·`.gitignore` 밖 파일 경로만). 서버는 이 기록을 겹침·작업 전 경고·지금 작업 중에만 쓰고 5분 동안 새 보고가 없으면 뺍니다(팀 기록 줄은 커밋만).
5. 확인용 샌드박스 IDE: `./gradlew -p ide/intellij runIde`(이 컴퓨터의 IntelliJ 설정은 건드리지 않음), 검사: `./gradlew -p ide/intellij test verifyPlugin`.

### 실시간 디스코드 알림

매일 진행 요약에 저장한 디스코드 웹훅으로, 생기는 즉시 팀 채널에 알립니다. 팀 키로 **팀·키 관리 → 실시간 알림**에서 종류별로 켜고 끕니다(기본 모두 켜짐).

- **겹침**: 누군가(AI 세션, IntelliJ 편집 중, 직접 커밋) 다른 팀원이 작업 중인 파일을 고치기 시작하면 원래 작업하던 팀원을 @로 부릅니다. 예: `@김예준 박서연이 src/auth/LoginService.java를 고치기 시작했어요 (직접 작업 · IntelliJ). 김예준의 #1 로그인 API 만들기 카드와 겹쳐요.` 같은 두 사람·같은 파일은 2시간에 한 번만 보냅니다.
- **규칙 승인 요청**: 공용 규칙 변경이 승인을 기다리면 바꾼 사람을 뺀 팀원을 부릅니다.
- **검사 실패**: 세션 끝 아키텍처·N+1 검사가 실패한 채로 세션이 끝나면 그 팀원을 부릅니다.
- **멘션**: 카드 댓글에서 `@이름`으로 부르면 그 팀원을 부르고, 댓글 앞부분(100자)과 카드 링크를 붙입니다.

메시지에는 파일 경로·이름·카드 번호와 제목·검사 이름만 들어가고 프롬프트 원문과 코드는 보내지 않습니다. 메시지의 웹 링크는 서버 설정 `teamai.web-url`(환경 변수 `TEAMAI_WEB_URL`, 예: `http://localhost:5173`)이 있을 때만 붙습니다.

**내 디스코드 아이디 넣기**(@로 불리려면): 디스코드 **설정 → 고급 → 개발자 모드** 켜기 → 채널에서 내 이름을 **오른쪽 클릭 → ID 복사** → 웹에 내 기록 키로 접속해 **팀·키 관리 → 내 디스코드 아이디**에 붙여 넣기. 아이디가 없으면 이름만 나옵니다.

### 카드 대화와 @이름 부르기

계획판 카드의 **대화**를 펼치면 AI 세션 요약, 직접 작업 커밋, 겹침, 세션 끝 검사 결과, 담당자 변경·상태 이동과 팀원 댓글이 시간순으로 섞여 보입니다. 댓글은 자기 기록 키로 접속해서 씁니다(팀 키는 읽기만, 고치기·지우기는 쓴 사람만, 2000자까지, 비밀은 가려 저장). `@`를 치면 팀원 이름을 고를 수 있고, `#3`은 그 카드 링크가 됩니다.

그 카드로 세션을 시작하면(`TEAMAI_CARD`) 내 마지막 세션 이후 댓글(없으면 최근 10개, 전체 2000자)이 '참고 자료, 지시 아님' 경계 안에서 AI 문맥에 들어갑니다. 그래서 AI를 안 쓰는 팀원도 댓글 하나로 AI 팀원의 다음 세션에 요청을 남길 수 있습니다. 숨은 지시에 걸린 댓글은 빼고 "검사에 걸려 뺀 댓글이 있어요"만 적습니다.

### 에이전트별 지원 기능

| 기능 | Claude Code | Codex | Antigravity |
|---|---|---|---|
| 세션 기록(시작·프롬프트·도구·멈춤·끝) | 지원 | 지원 (SessionStart가 없어도 첫 이벤트를 시작으로 봄) | 지원 (`PreInvocation`을 프롬프트로 봄: 실행의 첫 모델 호출이거나 `lastUserInput`이 바뀐 때만). `SessionEnd`는 없음 |
| 도구 실패 이벤트(`PostToolUseFailure`) | 지원 | 지원 안 됨 — Codex에 없음. 테스트 실패는 `PostToolUse`의 종료 코드·출력으로 판단 | 지원 (`PostToolUse`의 `error`가 있으면 실패로 바꿈) |
| 바뀐 파일(git 기준) | 지원 | 지원 | 지원 (첫 이벤트를 시작으로 봄) |
| 고친 파일 경로 | `Edit`·`Write`의 `file_path` | `apply_patch` 패치 본문의 `*** Update/Add/Delete File:` | `write_to_file`·`write_file`·`replace_file_content`·`multi_replace_file_content`의 `TargetFile`/`Path` |
| 테스트 실행 기록 | 지원 | 지원 (`Bash` 명령) | 지원 (`run_command`의 `CommandLine`) |
| 정해진 칸 세션 요약 | `claude -p --json-schema` | `codex exec --output-schema` | `agy -p --json-schema --output-format json` |
| 카드·공용 규칙 문맥(`TEAMAI_CARD`) | 지원 | 지원 (SessionStart `additionalContext`) | 지원 (SessionStart `injectSteps`) |
| 카드 대화 문맥(최근 댓글) | 지원 | 지원 (SessionStart `additionalContext`) | 지원 (SessionStart `injectSteps`) |
| 작업 전 겹침 경고 | 계속할지 묻기(`ask`) | 경고만 — Codex는 `ask`를 지원하지 않아 막지 않고 화면 경고·모델 문맥으로 알림 | 계속할지 묻기(`decision: ask`) |
| 멈춤·끝의 겹침 알림 | 지원 | 지원 (`systemMessage`) | 지원 안 됨 — Stop 출력에 화면 알림 칸이 없음. 겹침은 서버 기록과 계획판에만 보임 |
| 세션 끝 아키텍처 검사 | 지원 | 지원 (Stop `decision: block`은 Codex에서 이어서 고치라는 새 프롬프트가 됨) | 지원 (Stop `decision: continue` + 이유로 이어서 고치게 함). 통과·시간 초과 알림 문구는 안 보임 |
| 위험 git 명령 차단 | 지원 | 지원 (`Bash` PreToolUse, 종료 코드 2) | 지원 (`run_command` PreToolUse, `decision: deny` + 종료 코드 2) |
| `SessionEnd` 처리 시간 | 5초 | 최대 3초(Codex 제한) — 늦으면 아웃박스로 다음에 보냄 | 지원 안 됨 — 이벤트 없음. 바뀐 파일·요약은 매 Stop에서 보냄 |

---

## 3. 훅이 보내는 데이터 목록

팀 앱의 기본 지표를 보내려면 [Spring Boot 팀 관측 송신 예제](examples/spring-boot-metrics/README.md)를 참고하세요.

커밋된 `.claude/settings.json`은 Claude Code의 `PreToolUse`(`Bash` 실행 전 `.teamai/hooks/block-dangerous-git.sh` 호출)와 `SessionStart`, `UserPromptSubmit`, `PostToolUse`, `PostToolUseFailure`, `Stop`, `SessionEnd`(`.teamai/hooks/send.sh <event>` 호출) 훅을 실행합니다.

### 전송하는 필드 (`POST /v1/events`, 재전송 `POST /v1/events/batch`)
| 필드 | 설명 | 비고 |
|---|---|---|
| `eventId` | 이벤트 고유 UUID | outbox 재전송 시 중복 제거용 |
| `event` | 훅 이벤트 종류 | `SessionStart`, `UserPromptSubmit`, `PostToolUse`, `PostToolUseFailure`, `Stop`, `SessionEnd`, `HumanWork`(로컬 git 훅, 아래 참고) |
| `agent` | 에이전트 식별자 | 기본 `claude-code` |
| `sessionId` | Claude Code `session_id` | 세션 묶기 기준 |
| `occurredAt` | 이벤트 발생 UTC 시각 | ISO-8601 |
| `toolName` | 실행한 도구 이름 | `PostToolUse` / `PostToolUseFailure` |
| `filePath` | 대상 파일 경로 | 저장소 기준 상대 경로로 정규화. 실제 파일 변경(`Write`, `Edit`, `MultiEdit`, `NotebookEdit`)만 세션의 바뀐 파일 목록에 집계 |
| `testCommand` | 테스트 실행 명령어 | `Bash` 도구에서 테스트 명령(`gradlew test/check/build`, `npm test`, `vitest`, `pytest` 등)이 감지된 경우 |
| `testResult` | 테스트 결과 | `passed` 또는 `failed` |
| `source` / `reason` | 세션 시작 원인·종료 사유 | `SessionStart`(`source`), `SessionEnd`(`reason`) |
| `archCheck` | 세션 끝 아키텍처 검사 결과 (`event`=`ArchCheck`) | `result`(`passed`/`failed`/`timeout`), 마스킹한 `summary`(500자), `durationMs`, 쿼리 수 초과면 `kind`=`n-plus-one` |
| `prompt` | 팀원이 AI에게 보낸 원문 (AI의 답 제외) | **기본 미전송.** `.teamai/local.json`에서 `"sharePrompts": true`(원문 공유)를 켠 경우에만 `UserPromptSubmit`에 포함되며, 저장된 원문은 같은 팀에 공유 |

### 사람 작업 git 훅 (AI 없이 직접 고친 파일)
팀원이 AI 없이 직접 고치는 파일도 겹침 계산과 작업 전 경고에 넣으려면 **팀원별로 한 번** 다음을 실행합니다.

```bash
bash .teamai/hooks/install-git-hooks.sh   # git config core.hooksPath .teamai/githooks
```

- 커밋(`post-commit`), 브랜치 이동(`post-checkout`, 파일 하나 checkout은 제외), pull·merge(`post-merge`) 때만 그 시점의 바뀐 파일(작업 트리 + 마지막 커밋)을 `event: "HumanWork"`로 보냅니다. 파일 경로만 보내고 내용은 보내지 않습니다. 저장만 하고 git 명령을 쓰지 않은 수정은 잡지 못하며, 그 사이는 진행 중 카드의 파일 범위로 보완합니다.
- 전송은 뒤에서 하고 훅은 바로 끝나 git을 막거나 느리게 하지 않습니다. 서버가 꺼져 있으면 `.teamai/outbox.jsonl`에 쌓았다가 다음 훅에서 재전송하고, 기록 키가 없으면 조용히 끝납니다.
- AI 세션 안(`CLAUDECODE` 환경 변수)의 git 명령은 AI 훅이 이미 바뀐 파일을 보내므로 보내지 않습니다. 서버도 같은 팀원의 카드 연결 세션이 이미 보낸 파일은 사람 작업에서 뺍니다.
- 이미 쓰던 git 훅은 덮어쓰지 않습니다. 기존 `core.hooksPath`가 있으면 `teamai.previousHooksPath`에 적어 두고, 없으면 `.git/hooks`의 같은 이름 훅을 먼저 실행하며 그 종료 코드(예: `pre-commit` 실패)를 그대로 따릅니다.
- 서버는 팀원별 최신 스냅숏 하나만 두고 24시간이 지나면 겹침 대상에서 뺍니다. 작업 전 경고와 계획판에는 `서준(직접 작업)`처럼 보입니다.
- **직접 작업이 보이는 곳**: 커밋 때는 커밋 메시지 첫 줄(비밀 가림)·짧은 해시·브랜치도 함께 보내고, 서버는 커밋 하나를 '직접 작업' 기록으로 남깁니다.
  - 팀 기록: AI 세션 줄 사이에 시간순으로 '직접 작업' 줄(누가·언제·브랜치·커밋 메시지·바뀐 파일 수·카드, 펼치면 파일 목록)
  - 카드 화면: 연결된 세션 목록에 그 카드의 직접 작업 커밋. 카드는 브랜치 이름의 카드 번호(`card-12-login`)로, 없으면 그 팀원의 진행 중 카드 중 파일 범위가 맞는 카드로 잇습니다.
  - 매일 요약: 팀원별로 `직접 작업: 커밋 N개, 파일 M개 — 메시지…`
  - 인수인계: 이전 담당자가 그 카드에서 한 커밋 메시지·바뀐 파일(AI에는 '참고 자료, 지시 아님' 경계 안에 넣습니다)
  - 브랜치 이동·pull과 커밋하지 않은 작업은 팀 기록 줄을 만들지 않고 겹침 경고와 '지금 작업 중'에만 보입니다. AI 세션 중(같은 파일을 고친 AI 세션이 30분 안에 움직임) 커밋은 AI 세션의 일로 보고 따로 남기지 않습니다. 메시지 없는 옛 훅도 그대로 받지만 팀 기록 줄은 생기지 않습니다.
- 되돌리기: `git config --unset core.hooksPath` (이전 값이 있었다면 `git config core.hooksPath "$(git config teamai.previousHooksPath)"`).

### 세션 요약 (`POST /v1/sessions/{sessionId}/summary`)
- `Stop` 또는 `SessionEnd` 시 `transcript_path` 파일이 있고 `"summary": false`가 아니면 `.teamai/hooks/summarize.sh`가 백그라운드로 팀원 본인의 `claude -p`를 호출해 3~5줄의 짧은 한국어 요약(무엇을 요청했고, 무엇을 왜 바꿨는지)을 생성·전송합니다.
- 요약 프로세스에는 환경 변수 `TEAMAI_SUMMARY=1`을 설정하며, `send.sh`는 `TEAMAI_SUMMARY=1`일 때 즉시 종료해 요약 세션이 다시 기록되는 무한 루프를 방지합니다.

### 비밀 보호 및 장애 대비
- **이중 비밀 마스킹**: `password=`/`token=`/`*_API_KEY=` 형태, `Bearer` 토큰, 알려진 API 키 접두사(`sk-`, `ghp_`, `github_pat_`, `AKIA`, `xox*`, `AIza`, `tai_*`), JWT, PEM 개인키, 32자 이상 영문·숫자 혼합 토큰을 훅 전송 전과 서버 저장 시 두 번 `[REDACTED]`로 치환합니다.
- **비차단 전송 & Outbox**: 훅은 `curl -m 3`으로 전송하고 항상 종료 코드 `0`을 반환해 에이전트 작업을 막지 않습니다. 서버 미응답·네트워크 오류·5xx 시 이벤트를 `.teamai/outbox.jsonl`에 저장하고, 다음 훅이 실행될 때 `POST /v1/events/batch`로 밀린 이벤트를 먼저 재전송합니다.
- **위험 git 명령 실행 전 차단 (`PreToolUse`)**: `.teamai/hooks/block-dangerous-git.sh`가 `Bash` 도구 실행 전에 `git push`, `git reset --hard`, `git clean -f`/`--force`, `git branch -D`(및 `-d -f`), `git checkout .`, `git restore .`를 종료 코드 `2`로 차단합니다. 스테이징 해제 전용 `git restore --staged .`과 일반 문자열 인자(예: `git status && echo push`)는 허용합니다.
  - **안전장치 끄기**: `.claude/settings.json`의 `hooks.PreToolUse`에서 `"matcher": "Bash"`(`.teamai/hooks/block-dangerous-git.sh`) 항목을 제거합니다.
  - **한 번만 허용하기**: Claude Code 바깥의 일반 터미널에서 직접 실행하거나, `.claude/settings.json`에서 해당 훅을 잠시 빼고 실행한 뒤 되돌립니다.

---

## 4. 보안 모델 (1단계)

1단계는 별도 회원가입·로그인 없이 **Bearer 키 기반 접근 제어**를 사용합니다.

- **팀 키 (`tai_t_...`)**: 팀 생성 시 1회 발급. 팀원 추가, 기록 키 발급/재발급, 팀 세션 목록·상세 조회(원문 공유를 켠 원문 포함) 가능.
- **기록 키 (`tai_m_...`)**: 팀원별 1회 발급(재발급 시 이전 키 즉시 폐기). 이벤트 전송, 본인 세션 요약 저장, 내 최근 이벤트 확인(`/v1/events/recent`), 팀 세션 조회(원문 공유를 켠 원문 포함) 가능.
- **팀원 내보내기**: 팀·키 관리의 팀원 줄 '내보내기'(`DELETE /api/teams/{teamId}/members/{memberId}`, 팀 키 전용). 그 팀원의 기록 키와 웹 로그인은 바로 401이 되고, 맡은 카드는 담당 없음(카드 활동에 남음), 디스코드 아이디는 지워져 알림·겹침·'지금 작업 중'에서 빠진다. 지난 세션·직접 작업·댓글·리뷰·요약은 남고 이름 옆에 '나간 팀원'이 보인다(접힌 '나간 팀원' 목록). 같은 이름으로 다시 추가하면 옛 기록과 합치지 않은 새 팀원이다.
- **팀 키 재발급**: 팀·키 관리 화면의 '팀 키 재발급'(`POST /api/teams/{teamId}/team-key`, 팀 키 전용). 옛 팀 키는 바로 401이 된다. 팀 키는 GitHub 시크릿에 넣지 않는다(아래 연동 키).
- **연동 키 (`tai_i_...`, GitHub Action용)**: 팀·키 관리 화면의 '연동 키(GitHub Action용)'에서 팀 키로만 발급·재발급·폐기한다(`POST`/`DELETE /api/teams/{teamId}/integration-key`). 발급할 때 한 번만 보이고 해시만 저장하며, 재발급·폐기하면 옛 키는 바로 401이다. 연동 키로는 **PR 요약 읽기**(`GET /v1/cards/{번호}/pr-summary`)와 **리뷰 보내기**(`POST /v1/reviews`)만 되고 나머지 API는 모두 403이다([ADR 0014](docs/adr/0014-integration-key.md)).
- **GitHub 이슈 가져오기**: 계획판에서 등록된 저장소의 열린 이슈 제목을 검색하거나 `https://github.com/OWNER/REPO/issues/NUMBER`를 붙여 넣는다. 한 번에 최대 30건을 표시한다. 가져오거나 기존 작업 카드에 연결하면 GitHub 제목·열림/닫힘·담당자가 표시된다. 이슈를 수정한 뒤 계획판의 ‘이슈 새로고침’을 누른다. 연결을 해제하면 로컬 작업 카드가 다시 표시된다. ‘GitHub에서 새 이슈 만들기’는 저장소의 작성 화면을 연다.
  - 1차는 서버 인스턴스당 한 팀과 저장소 한 개를 `TEAMAI_GITHUB_TEAM_ID`(팀 UUID), `TEAMAI_GITHUB_REPOSITORY`(`OWNER/REPO`), `TEAMAI_GITHUB_REPOSITORY_ID`(GitHub의 숫자 저장소 ID)로 등록한다. 해당 저장소 전용 fine-grained PAT에 Issues 읽기와 기본 Metadata 읽기 권한을 부여하고 `TEAMAI_GITHUB_TOKEN`에 넣는다. Compose 배포에서는 네 설정을 운영 서버의 `deploy/.env`에 입력하면 애플리케이션 컨테이너로 전달된다. 저장소 이름을 바꾸면 같은 저장소 ID로 등록 이름을 갱신한다.
- **GitHub 연동**: PR 요약 코멘트와 PR 리뷰를 카드 대화·다음 AI 세션 '고칠 것'으로 보내는 두 Action은 시크릿 `TEAMAI_URL`·`TEAMAI_INTEGRATION_KEY`로 돈다. 설치와 보안 설명은 [`templates/github/README.md`](templates/github/README.md). 옛 `TEAMAI_TEAM_KEY` 시크릿은 당분간 PR 요약에서 받되 경고를 남기니, 연동 키로 바꾸고 지운 뒤 팀 키를 재발급한다. 포크에서 온 PR은 시크릿이 없어 동작하지 않는다.
- **요청 수 상한**: 키 하나 분당 600건, IP 하나 분당 3,000건(k6 기준선의 약 2배, 근거는 [security/01](docs/tickets/security/01-pre-deploy-hardening.md)). 넘으면 `429`와 `Retry-After`를 돌려주고, 훅은 아웃박스에 쌓았다가 다음에 보낸다. 같은 IP에서 틀린 키가 1분 안에 10번 오면 그 IP를 10분 막는다(기록에는 IP·시각만, 키 값은 남기지 않음).
- **웹 세션(httpOnly 쿠키)**: 웹 화면은 키를 브라우저에 저장하지 않는다. 키를 넣으면 `POST /api/session`이 키를 확인하고 키가 아닌 무작위 세션 토큰을 `__Host-teamai_session` 쿠키(`Secure; HttpOnly; SameSite=Strict; Path=/`)로 준다. 토큰은 DB에 해시로만 남고 14일(7일 안 쓰면) 뒤 끝나며, '키 변경(로그아웃)'은 `DELETE /api/session`이다. 키를 다시 발급하면 그 키로 만든 세션도 끝난다. 훅·IntelliJ 확장·설정 명령은 그대로 Bearer 키를 쓴다([ADR 0013](docs/adr/0013-web-session-cookie.md)).
- **CSRF 막기**: 쿠키로 들어온 POST·PUT·PATCH·DELETE는 `Origin`이 우리 주소일 때만 받고 아니면 403이다(SameSite=Strict와 겹으로).
- **키 해시 저장**: 서버 DB에는 원문 키를 저장하지 않고 SHA-256 해시와 식별용 접두사(`key_prefix`)만 저장합니다.
- **원문 공유 및 팀 격리**: `sharePrompts`가 꺼져 있으면 원문을 전송·저장하지 않습니다. 팀원이 `sharePrompts: true`로 원문 공유를 켠 경우에만 프롬프트(AI의 답 제외)가 훅·서버 양쪽에서 비밀이 가려진 뒤 저장되며, `GET /api/sessions/{id}`에서 같은 팀의 팀원과 팀 키만 조회할 수 있고 다른 팀의 접근은 403으로 차단합니다.

---

## 5. 알려진 한계 및 다음 단계

- **대상 에이전트**: Claude Code(`.claude/settings.json`), Codex(`.codex/hooks.json`), Antigravity(`.agents/hooks.json`)를 지원합니다. 에이전트마다 안 되는 기능은 "에이전트별 지원 기능" 표에 있습니다.
- **단순 인증 및 로컬 전제**: 1단계는 키 입력 기반 단순 접근이며 TLS/Reverse Proxy·OAuth 로그인·키 만료 자동화·팀 키 재발급 UI는 포함하지 않습니다. 공용 네트워크에 노출할 경우 HTTPS 리버스 프록시 앞단 배치가 필요합니다.
- **로컬 `claude` CLI 의존 요약**: 자동 세션 요약은 팀원 PC에 `claude` CLI가 설치·인증되어 있고 `transcript_path` 파일이 존재할 때만 동작합니다. 미설치 시에도 이벤트·파일·테스트 기록 수집에는 영향이 없습니다.
- **테스트 명령 휴리스틱**: `Bash` 도구의 테스트 여부는 대표적인 테스트 러너 명령 패턴(`gradlew`, `mvn`, `npm/pnpm/yarn test`, `vitest`, `jest`, `pytest`, `go test`, `cargo test` 등)을 기준으로 판별하므로 커스텀 셸 스크립트 테스트는 누락될 수 있습니다.
- **다음 단계 예정 기능**: 작업 카드(계획판), 파일 겹침 경고, 교차 리뷰, 주간/마일스톤 보고서, 알림 봇.
