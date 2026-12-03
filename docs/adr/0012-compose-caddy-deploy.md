# 0012: 배포는 한 서버의 Docker Compose + Caddy, 주소는 `TEAMAI_HOST` 하나

## 상황
팀이 계속 쓸 서버가 필요하다. 오너의 오라클 서버(ARM64, 2코어, 11GB)에 Docker 29·Compose 2.40이 있다. 주소는 내 도메인, DuckDNS 같은 무료 주소, IP 그대로 중 아직 안 정했다.

## 결정
- `deploy/compose.prod.yaml` 하나로 postgres 17, server(Spring Boot jar), caddy(웹 정적 파일 + 프록시)를 띄운다. 이미지는 서버에서 직접 빌드한다(공식 멀티 아키텍처 이미지: `eclipse-temurin:25-jdk/jre`, `node:20`, `caddy:2.10`).
- 운영의 containerd 이미지 저장소에서는 빌드마다 기본 attestation이 바뀌면 같은 PostgreSQL 실행 이미지에도 새 인덱스 ID가 붙어 Compose가 컨테이너를 교체한다. 운영 시험에서는 Buildx 플러그인 없이 Compose의 `provenance: false`를 써도 attestation이 붙었고, `BUILDX_NO_DEFAULT_ATTESTATIONS=1`로 빌드하니 같은 입력의 이미지 ID가 유지됐다. 배포 스크립트는 이 환경 변수를 `compose build`에 적용한다. [작업 카드 04](../tickets/deploy/04-keep-postgres.md)
- 이 설정으로 server와 caddy 이미지에도 기본 빌드 증명이 붙지 않는다. 배포 이미지는 서버에서 직접 사용하며 레지스트리에 게시하지 않는다.
- 밖으로 여는 포트는 Caddy 80·443뿐. 웹과 API가 같은 주소(`https://TEAMAI_HOST`)라 CORS는 그 주소 하나만 허용한다.
- 주소 종류는 `TEAMAI_TLS`로 고른다: `auto`(도메인, Caddy 자동 HTTPS), `ip`(Let's Encrypt `shortlived` 프로필 IP 인증서), `internal`(로컬 시험). `deploy.sh`가 `.env`를 처음 만들 때 IP면 `ip`로 채운다.
- 확장 zip은 개발 컴퓨터에서 만든 것을 올려 `/downloads/`로 내보낸다. 서버에서 IntelliJ 빌드는 하지 않는다.

## IP 인증서 출처
- Caddy `tls` 지시어 문서(https://caddyserver.com/docs/caddyfile/directives/tls): `issuer acme { profile <name> }` — "profile is the name of the ACME profile to apply when ordering certificates", 실험 기능으로 표시.
- Caddy 자동 HTTPS 문서(https://caddyserver.com/docs/automatic-https): IP 주소는 "you can get certificates for them, but only from some CAs" — 기본은 내부(자체 서명) 인증서라 IP일 때는 위처럼 ACME 발급자를 직접 적어야 한다.
- 프로필 지원은 Caddy 2.10.0 릴리스에서 들어왔다(문서 본문에는 버전이 없어 릴리스 노트 기준). 그래서 `caddy:2.10` 이상을 쓴다. Let's Encrypt IP 인증서는 `shortlived`(약 6일) 프로필에서만 나오고 HTTP-01·TLS-ALPN-01 검증이라 80·443이 밖에서 열려 있어야 한다.

## 보안 설정
- HTTP는 Caddy 자동 HTTPS가 HTTPS로 넘긴다. 응답 헤더: CSP(`default-src 'self'`, 외부 출처 없음, `frame-ancestors 'none'`), `X-Content-Type-Options nosniff`, `Referrer-Policy strict-origin-when-cross-origin`, 최소 `Permissions-Policy`, `Server` 제거. HSTS는 `TEAMAI_HSTS_MAX_AGE`(기본 300초, 주소 확정 뒤 1년). 요청 본문 상한 2MB(`request_body max_size`).
- 접근 로그: Caddy `log` 지시어 문서(https://caddyserver.com/docs/caddyfile/directives/log) — "headers with potentially sensitive information (`Cookie`, `Set-Cookie`, `Authorization` and `Proxy-Authorization`) will be logged as `REDACTED` in access logs. This behaviour can be disabled with the `log_credentials` global server option." 이 옵션은 켜지 않는다(로컬 시험에서 로그에 `REDACTED`로 남는 것을 확인). 로그는 `/data/logs/access.log`, 20MiB씩 10개·14일(`roll_keep_for 336h`). 컨테이너 로그는 json-file 10MB×5.
- 서버는 root가 아닌 사용자(uid 10001)로 실행, 서비스마다 `mem_limit`(postgres 1g, server 1.5g, caddy 256m), Docker 소켓은 어디에도 넣지 않음, 기본 이미지는 태그 고정(`postgres:17.6`, `eclipse-temurin:25.0.1_8-*-noble`, `node:20.19.5-bookworm-slim`, `caddy:2.10.2`).
- Postgres: 슈퍼유저 `postgres`는 초기화·백업 전용. 앱은 초기화 스크립트(`deploy/postgres-init/01-app-user.sh`, `deploy/postgres.Dockerfile`로 이미지에 넣음 — 바인드 마운트는 실행 권한 문제가 있었다)가 만든 `teamai`(슈퍼유저 아님, `teamai` DB 주인)로 접속한다. 스크립트는 데이터 볼륨이 처음 만들어질 때만 돈다.
- 백업은 gpg 대칭키(AES256)로 암호화하고 키는 `.env` 밖의 `~/.teamai-backup.key`(600)에 둔다. 서버 밖 사본 위치는 오너가 정한다.

## 결과
- 서버 하나라 장애 시 전부 멈춘다. 백업은 `deploy/backup.sh`(pg_dump, 7일 보관)를 cron으로.
- IP 인증서는 6일마다 갱신되므로 Caddy가 계속 떠 있어야 한다. 주소를 바꾸면 팀원 설정 명령을 다시 돌려야 한다.
