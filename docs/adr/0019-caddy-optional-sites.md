# 0019. 선택 사이트는 공용 Caddy 설정에서 불러온다

ADR 0012의 team-ai 주소와 포트를 유지하면서 같은 Caddy가 별도 호스트의 Grafana와 운영자가 서버 로컬에 두는 추가 사이트를 제공한다.

Caddy의 기본 진입점은 `/etc/caddy/Caddyfile`이며 마지막에 `/etc/caddy/sites/*.Caddyfile`을 불러온다. 운영자가 서버의 `deploy/sites/local/<site-name>/` 아래에 사이트별 `compose.yaml`과 Caddyfile(`extra.example.com` 등)을 두면, 배포 스크립트가 `rsync --delete`에서 `deploy/sites/local/`을 보존하고 `deploy/sites/local/*/compose.yaml`을 정렬된 순서로 자동 포함한다. 활성화한 사이트 수에 상관없이 Caddy 실행 명령을 공유하고, 추가 파일이 없는 경우 빈 glob을 허용한다.

호스트와 마운트 구성이 바뀌면 Compose가 Caddy를 재생성한다. 각 추가 사이트의 정적 파일이나 설정은 해당 로컬 디렉터리에서 읽기 전용으로 마운트한다.
