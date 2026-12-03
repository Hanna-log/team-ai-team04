#!/usr/bin/env bash
# 사용: bash deploy/tests/test_postgres_recreate.sh <docker-context>
set -euo pipefail
docker_cli=(docker --context "${1:?Docker 컨텍스트를 지정해 주세요}")
repo="$(cd "$(dirname "$0")/../.." && pwd -P)"
tmp="$(mktemp -d)"
project="teamai-pgkeep-$(basename "$tmp" | tr '[:upper:]' '[:lower:]' | tr -cd '[:alnum:]')"
image="$project:postgres"
compose=("${docker_cli[@]}" compose -p "$project" -f "$tmp/compose.json")

cleanup() {
  if [[ -s "$tmp/compose.json" ]]; then
    "${compose[@]}" down -v
    if "${docker_cli[@]}" image inspect "$image" >/dev/null 2>&1; then
      "${docker_cli[@]}" image rm "$image" >/dev/null
    fi
    while IFS= read -r image_id; do
      "${docker_cli[@]}" image rm "$image_id" >/dev/null
    done < <("${docker_cli[@]}" image ls -q --filter "label=dev.teamai.test=$project" --filter dangling=true)
  fi
  find "$tmp" -depth -delete
}
trap cleanup EXIT

mkdir -p "$tmp/deploy"
cp "$repo/deploy/postgres.Dockerfile" "$tmp/deploy/"
cp -R "$repo/deploy/postgres-init" "$tmp/deploy/"
cd "$tmp"
TEAMAI_HOST=pgkeep.example.test POSTGRES_PASSWORD=fixture-admin TEAMAI_APP_DB_PASSWORD=fixture-app \
  "${docker_cli[@]}" compose -p "$project" -f "$repo/deploy/compose.prod.yaml" config --format json postgres |
  python3 -c '
import json, sys

config = json.load(sys.stdin)
postgres = config["services"]["postgres"]
build = postgres["build"]
if build.get("provenance") not in (False, "false"):
    sys.exit("PostgreSQL 빌드에서 provenance를 꺼야 합니다.")
build["context"], project, postgres["image"] = sys.argv[1:]
build.setdefault("labels", {})["dev.teamai.test"] = project
json.dump(config, sys.stdout)
' "$tmp" "$project" "$image" > "$tmp/compose.json"

deploy() {
  "${compose[@]}" build >&2 || return
  COMPOSE_REMOVE_ORPHANS=false "${compose[@]}" up -d --no-build --wait >&2 || return
  "${compose[@]}" ps -q postgres
}

initial="$(deploy)"
unchanged="$(deploy)"
[[ -n "$initial" && "$unchanged" == "$initial" ]]
echo "ok   입력이 같으면 PostgreSQL 컨테이너 유지"

printf '\nLABEL dev.teamai.pgkeep-fixture=changed\n' >> "$tmp/deploy/postgres.Dockerfile"
dockerfile_changed="$(deploy)"
[[ -n "$dockerfile_changed" && "$dockerfile_changed" != "$initial" ]]
echo "ok   Dockerfile이 바뀌면 PostgreSQL 컨테이너 재생성"

printf '\n# pgkeep fixture\n' >> "$tmp/deploy/postgres-init/01-app-user.sh"
init_changed="$(deploy)"
[[ -n "$init_changed" && "$init_changed" != "$dockerfile_changed" ]]
echo "ok   초기화 스크립트가 바뀌면 PostgreSQL 컨테이너 재생성"

python3 - "$tmp/compose.json" <<'PY'
import json, sys
from pathlib import Path

path = Path(sys.argv[1])
config = json.loads(path.read_text())
config["services"]["postgres"]["environment"]["PGKEEP_FIXTURE"] = "changed"
path.write_text(json.dumps(config))
PY
config_changed="$(deploy)"
[[ -n "$config_changed" && "$config_changed" != "$init_changed" ]]
echo "ok   Compose 실행 설정이 바뀌면 PostgreSQL 컨테이너 재생성"
