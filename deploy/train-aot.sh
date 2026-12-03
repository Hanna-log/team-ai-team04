#!/usr/bin/env bash
# 배포할 이미지의 읽기 전용 레이어를 그대로 사용해 기동을 훈련한다.
set -euo pipefail

server_tag="$1"
postgres_tag="$2"
server_memory="$3"
postgres_memory="$4"
active_profiles="${5:-}"
included_profiles="${6:-}"

umask 077
work="$(mktemp -d "${TMPDIR:-/tmp}/teamai-aot-XXXXXXXX")"
name="${work##*/}"
cleanup() {
  docker rm -fv "$name-server" "$name-db" "$name-image" >/dev/null 2>&1 || true
  docker volume rm "$name-data" >/dev/null 2>&1 || true
  docker network rm "$name" >/dev/null 2>&1 || true
  rm -f -- "$work/teamai.aot"
  rmdir -- "$work"
}
trap cleanup EXIT
trap 'exit 130' INT TERM HUP

server_id="$(docker image inspect --format '{{.Id}}' "$server_tag")"
postgres_id="$(docker image inspect --format '{{.Id}}' "$postgres_tag")"
password="$(od -An -N24 -tx1 /dev/urandom | tr -d '[:space:]')"
test "${#password}" -eq 48

docker network create --internal "$name" >/dev/null
docker volume create "$name-data" >/dev/null
docker run -d --name "$name-db" --network "$name" --network-alias postgres \
  --memory "$postgres_memory" --mount "type=volume,source=$name-data,target=/var/lib/postgresql/data" \
  -e POSTGRES_USER=postgres -e "POSTGRES_PASSWORD=$password" \
  -e "TEAMAI_APP_DB_PASSWORD=$password" "$postgres_id" >/dev/null

deadline=$((SECONDS + 45))
# 공식 이미지의 초기화용 임시 Postgres는 TCP를 열지 않는다.
until docker exec "$name-db" pg_isready -h 127.0.0.1 -t 1 -U teamai -d teamai >/dev/null 2>&1; do
  (( SECONDS < deadline )) || exit 1
  sleep 1
done

docker run -d --name "$name-server" --network "$name" --memory "$server_memory" \
  -e TEAMAI_DB_URL=jdbc:postgresql://postgres:5432/teamai -e TEAMAI_DB_USER=teamai \
  -e "TEAMAI_DB_PASSWORD=$password" -e "SPRING_PROFILES_ACTIVE=$active_profiles" \
  -e "SPRING_PROFILES_INCLUDE=$included_profiles" -e TEAMAI_APP_LOG_FILE=/var/log/teamai-status/app.log \
  -e SERVER_TOMCAT_MAX_HTTP_FORM_POST_SIZE=2MB -e SPRING_SERVLET_MULTIPART_MAX_REQUEST_SIZE=2MB \
  -e TEAMAI_GITHUB_TEAM_ID= -e TEAMAI_GITHUB_REPOSITORY= -e TEAMAI_GITHUB_REPOSITORY_ID=0 \
  -e TEAMAI_GITHUB_TOKEN= -e TEAMAI_DIGEST_WEBHOOK_PREFIXES= "$server_id" --train >/dev/null

deadline=$((SECONDS + 120))
while :; do
  (( SECONDS < deadline )) || exit 1
  state="$(docker inspect --format '{{if .State.Running}}running{{else}}{{.State.ExitCode}}{{end}}' "$name-server")"
  case "$state" in
    0) break ;;
    running) sleep 1 ;;
    *) exit 1 ;;
  esac
done

docker cp "$name-server:/tmp/teamai.aot" "$work/teamai.aot"
test -s "$work/teamai.aot"
chmod 0444 "$work/teamai.aot"
# 새 컨테이너에는 훈련 환경 변수나 훈련 중 작성된 파일이 없다.
docker create --name "$name-image" --network none "$server_id" >/dev/null
docker cp "$work/teamai.aot" "$name-image:/app/teamai.aot"
docker commit "$name-image" "$server_tag" >/dev/null
