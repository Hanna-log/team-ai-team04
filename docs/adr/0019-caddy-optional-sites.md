# 0019. 선택 사이트는 공용 Caddy 설정에서 불러온다

ADR 0012의 team-ai 주소와 포트를 유지하면서 같은 Caddy가 별도 호스트의 Grafana와 jobfitmatch 소개 페이지를 제공한다.

Caddy의 기본 진입점은 `/etc/caddy/Caddyfile`이며 마지막에 `/etc/caddy/sites/*.Caddyfile`을 불러온다. 선택 사이트마다 Compose 파일이 해당 사이트 블록을 고유한 경로에 읽기 전용으로 마운트한다. 활성화한 사이트 수에 상관없이 Caddy 실행 명령을 공유하고, 추가 파일이 없는 경우 빈 glob을 허용한다.

호스트와 마운트 구성이 바뀌면 Compose가 Caddy를 재생성한다. jobfitmatch의 정적 파일은 별도 읽기 전용 마운트로 제공한다.
