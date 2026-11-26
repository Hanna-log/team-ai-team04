# 01: 오라클 서버 배포 묶음 (Docker Compose + Caddy)

**무엇을 만드나:** 오너의 오라클 서버(ARM64 Ubuntu 24.04)에 Postgres·서버·웹을 Docker Compose로 계속 띄우고, Caddy가 `TEAMAI_HOST` 하나로 HTTPS·`/api`·`/v1`·웹·`/downloads/`를 맡는다. 저장소에는 배포 파일(`deploy/`)까지만 넣고 실제 배포는 morca가 `deploy/deploy.sh <ssh 별칭>`으로 한다.

**막힘 관계:** `install/01-easy-install` 뒤 — 팀원 설정 명령의 서버·웹 주소가 `https://TEAMAI_HOST` 하나가 된다

**상태:** `done`

## 완료 기준
- [x] 서버 이미지: 여러 단계 Dockerfile(JDK 25로 `./gradlew :server:bootJar -x test`, JRE 25로 실행), arm64·amd64 모두 되는 공식 이미지
- [x] 웹 + Caddy 이미지: Node로 `web` 빌드 후 Caddy 이미지에 넣는다. 웹은 같은 주소의 `/api`, `/v1`을 부른다
- [x] `deploy/compose.prod.yaml`: postgres 17(데이터 볼륨), server, caddy. 밖으로 여는 포트는 80·443뿐, `unless-stopped`, Postgres 상태 확인 뒤 서버 시작, Caddy 인증서 볼륨
- [x] `deploy/Caddyfile`: `{$TEAMAI_HOST}` 하나, `/api/*`·`/v1/*`는 서버로, 나머지는 SPA(없는 경로는 index.html), `/downloads/`에 IntelliJ 확장 zip
- [x] IP 주소면 Let's Encrypt `shortlived` 프로필로 IP 인증서(`TEAMAI_TLS=ip`, deploy.sh가 자동으로 고름)
- [x] `deploy/.env.example`, 실제 `deploy/.env`는 `.gitignore`. 웹 주소·CORS는 `TEAMAI_HOST`에서 채운다
- [x] `deploy/deploy.sh <ssh 별칭>`: rsync(제외 목록), 최신 확장 zip 올리기, `.env` 없으면 만들고 비밀번호 무작위(출력 안 함), `up -d --build`, 상태 확인. 다시 돌려도 안전
- [x] `deploy/backup.sh`: `pg_dump` 날짜별 파일, 7일 지난 것 지우기. cron 거는 법은 README
- [x] README 배포 절차, ADR 0012
- [x] 시험: 로컬 Docker(8088·8443, `TEAMAI_HOST=localhost`)로 웹·`/api`·`/v1/events`·SPA 새로고침·`/downloads/`·Postgres 재시작 뒤 데이터 유지, `deploy/tests/test_deploy.sh`(rsync 제외·`.env` 만들기)
