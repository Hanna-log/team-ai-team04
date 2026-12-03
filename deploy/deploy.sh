#!/usr/bin/env bash
# 운영자가 실행하는 배포 스크립트. 다시 돌려도 안전하다(업데이트 배포에도 쓴다).
# 사용: TEAMAI_HOST=<주소> bash deploy/deploy.sh <ssh 별칭> [--with-observability]
#   TEAMAI_HOST는 서버에 deploy/.env가 처음 만들어질 때만 쓰인다. 그 뒤로는 서버 .env가 기준이다.
set -euo pipefail

usage="사용: deploy/deploy.sh <ssh 별칭> [--with-observability]"
alias_name="${1:?$usage}"
observability="${2:-}"
if [[ "$alias_name" == -* || $# -gt 2 || ( $# -eq 2 && "$observability" != --with-observability ) ]]; then
  echo "$usage" >&2
  exit 2
fi
repo="$(cd "$(dirname "$0")/.." && pwd -P)"
remote_dir="${TEAMAI_REMOTE_DIR:-team-ai}"
host="${TEAMAI_HOST:-}"
# 시험용: rsync 대상 바꾸기(예: 임시 폴더). 비우면 <별칭>:~/team-ai
dest="${TEAMAI_RSYNC_DEST:-$alias_name:$remote_dir}"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/source" "$tmp/downloads"

# 빌드와 서버 관리에 쓰는 추적 파일만 현재 작업 트리에서 가져온다.
git -C "$repo" ls-files -z -- .dockerignore gradlew settings.gradle gradle/wrapper \
  server/build.gradle server/src/main web docs/guide docs/design/screenshots deploy/.env.example deploy/Caddyfile \
  deploy/compose.prod.yaml deploy/deploy.sh deploy/ensure-env.sh deploy/healthcheck.sh deploy/backup.sh \
  deploy/server.Dockerfile deploy/start-server.sh deploy/train-aot.sh \
  deploy/web.Dockerfile deploy/postgres.Dockerfile deploy/postgres-init \
  deploy/observability/README.md deploy/observability/compose.yaml deploy/observability/prometheus.yml \
  deploy/observability/https.compose.yaml deploy/observability/Grafana.Caddyfile \
  deploy/observability/loki.yaml deploy/observability/teamai.alloy \
  deploy/observability/grafana/dashboards/teamai.json \
  deploy/observability/grafana/provisioning/dashboards/teamai.yaml \
  deploy/observability/grafana/provisioning/datasources/loki.yaml \
  deploy/observability/grafana/provisioning/datasources/prometheus.yaml \
  > "$tmp/tracked"
while IFS= read -r -d '' path; do
  parent="$repo/${path%/*}"
  if [[ "$path" != */* ]]; then parent="$repo"; fi
  if [[ -f "$repo/$path" && ! -L "$repo/$path" ]] &&
    [[ "$(cd "$parent" && pwd -P)" == "$parent" ]]; then
    printf '%s\0' "$path"
  fi
done < "$tmp/tracked" > "$tmp/files"
rsync -a --no-links --from0 --files-from="$tmp/files" "$repo/" "$tmp/source/"
mkdir -p "$tmp/source/deploy/sites"

echo "1/4 저장소 올리기 → $dest"
rsync -az --delete --include=/deploy/.env.example --exclude=/deploy/.env --exclude='/deploy/.env.*' \
  --exclude=/deploy/downloads/ --exclude=/deploy/backups/ --exclude=/deploy/sites/local/ \
  --filter='P /*' "$tmp/source/" "$dest/"

echo "2/4 자료실 파일 올리기(키트 묶음, IntelliJ 확장, Action 템플릿, 설명서, index.json)"
if [[ -f "$repo/scripts/package-kit.sh" ]]; then
  kit_public_url="${TEAMAI_PUBLIC_URL:-${host:+https://$host}}"
  TEAMAI_PUBLIC_URL="$kit_public_url" bash "$repo/scripts/package-kit.sh" "$tmp/downloads"
  echo "  teamai-kit.tar.gz(.sha256) + install-kit.sh"
fi
kit_version="$(head -n 1 "$repo/.teamai/VERSION" 2>/dev/null || true)"
dist="$repo/ide/intellij/build/distributions"
zip=""
if [[ -d "$dist" && "$(cd "$dist" && pwd -P)" == "$dist" ]]; then
  for candidate in "$dist"/team-ai-intellij-*.zip; do
    if [[ -f "$candidate" && ! -L "$candidate" && "$candidate" != *-latest.zip &&
      ( -z "$zip" || "$candidate" -nt "$zip" ) ]]; then
      zip="$candidate"
    fi
  done
fi
if [ -n "$zip" ]; then
  # 받는 사람이 `shasum -a 256 -c <zip>.sha256`로 확인할 수 있게 파일 이름만 적은 체크섬을 함께 올린다.
  zip_name="$(basename "$zip")"
  cp "$zip" "$tmp/downloads/$zip_name"
  # 버전 없는 고정 이름(latest)도 함께 올려 설정 명령이 늘 같은 주소를 안내할 수 있게 한다.
  # 체크섬 파일 안의 이름도 latest로 맞춰야 `shasum -c`가 통과한다.
  cp "$tmp/downloads/$zip_name" "$tmp/downloads/team-ai-intellij-latest.zip"
  ( cd "$tmp/downloads" && shasum -a 256 -- "$zip_name" > "$zip_name.sha256" &&
    shasum -a 256 team-ai-intellij-latest.zip > team-ai-intellij-latest.zip.sha256 )
  echo "  $zip_name + $zip_name.sha256 + team-ai-intellij-latest.zip(.sha256)"
else
  echo "  확장 zip이 없어요(./gradlew -p ide/intellij buildPlugin으로 먼저 만드세요). 건너뜀."
fi
# GitHub Action 템플릿: 추적 파일만, 아키텍처 검사는 예시 패키지로 만든 파일
for t in teamai-pr-summary.yml teamai-review-sync.yml; do
  if [[ -f "$repo/templates/github/$t" && ! -L "$repo/templates/github/$t" ]]; then
    cp "$repo/templates/github/$t" "$tmp/downloads/$t"
  fi
done
if [[ -f "$repo/.teamai/hooks/arch_check.py" ]]; then
  PYTHONPATH="$repo/.teamai/hooks" python3 -c \
    'import arch_check, sys; sys.stdout.write(arch_check.WORKFLOW.format(javaVersion="25", base="com.example.app"))' \
    > "$tmp/downloads/teamai-arch-check.yml"
fi
templates_version="$(git -C "$repo" log -1 --format=%h -- templates/github .teamai/hooks/arch_check.py 2>/dev/null || true)"
# 설명서 MD·PDF: scripts/build-guide.sh가 만든 것(ADR 0015)
guide_dir="${TEAMAI_GUIDE_DIR:-$repo/build/guide}"
guide_version=""
for g in team-ai-guide.md team-ai-guide.pdf; do
  if [[ -s "$guide_dir/$g" && ! -L "$guide_dir/$g" ]]; then
    cp "$guide_dir/$g" "$tmp/downloads/$g"
    guide_version="$(head -n 1 "$guide_dir/VERSION" 2>/dev/null || true)"
  else
    echo "  $g가 없어요(bash scripts/build-guide.sh로 먼저 만드세요). 건너뜀."
  fi
done
python3 "$repo/deploy/downloads_index.py" "$tmp/downloads" \
  --kit-version "$kit_version" --guide-version "$guide_version" --templates-version "$templates_version"
rsync -az "$tmp/downloads/" "$dest/deploy/downloads/"

if [ -n "${TEAMAI_RSYNC_DEST:-}" ]; then
  bash "${TEAMAI_RSYNC_DEST}/deploy/ensure-env.sh" "$TEAMAI_RSYNC_DEST" "$host"
  echo "시험 모드: 원격 명령은 건너뜁니다."
  exit 0
fi

echo "3/4 서버에서 .env 확인과 compose 올리기"
remote_args="$(printf '%q ' "$remote_dir" "$host" "$observability")"
ssh "$alias_name" "bash -s -- $remote_args" <<'REMOTE'
set -euo pipefail
cd ~/"$1"
exec 9>.deploy.lock
flock 9
bash deploy/ensure-env.sh "$PWD" "$2"

compose=(docker compose --env-file deploy/.env -f deploy/compose.prod.yaml)
if grep -Eq '^TEAMAI_GRAFANA_HOST=[[:space:]]*[^[:space:]#]' deploy/.env; then
  compose+=(-f deploy/observability/compose.yaml -f deploy/observability/https.compose.yaml)
elif [[ "$3" == --with-observability ]]; then
  compose+=(-f deploy/observability/compose.yaml)
else
  if ! deployed_services="$("${compose[@]}" ps --all --services --orphans)"; then
    echo "기존 Compose 서비스를 확인하지 못해 배포를 중단합니다." >&2
    exit 1
  fi
  if grep -qxE 'prometheus|grafana|loki|alloy' <<<"$deployed_services"; then
    echo "기존 운영 관측 구성을 유지합니다."
    compose+=(-f deploy/observability/compose.yaml)
  fi
fi
shopt -s nullglob
extra_composes=(deploy/sites/local/*/compose.yaml)
shopt -u nullglob
if ((${#extra_composes[@]} > 0)); then
  while IFS= read -r extra_compose; do
    compose+=(-f "$extra_compose")
  done < <(printf '%s\n' "${extra_composes[@]}" | LC_ALL=C sort)
fi
"${compose[@]}" config --quiet
# 기본 attestation이 바뀔 때 containerd의 이미지 ID까지 바뀌는 일을 막는다.
BUILDX_NO_DEFAULT_ATTESTATIONS=1 "${compose[@]}" build
if aot_config="$("${compose[@]}" config --format json | python3 -c '
import json, sys

config = json.load(sys.stdin)
print(config.get("x-teamai-aot", "on"))
for name in ("server", "postgres"):
    print(config["services"][name]["image"])
for name in ("server", "postgres"):
    print(config["services"][name]["mem_limit"])
env = config["services"]["server"].get("environment", {})
for key in ("SPRING_PROFILES_ACTIVE", "SPRING_PROFILES_INCLUDE"):
    print(env.get(key) or "")
')"; then
  aot=()
  while IFS= read -r field; do aot+=("$field"); done <<< "$aot_config"
  if [[ "${aot[0]}" != off ]]; then
    echo "새 서버 이미지의 기동을 훈련합니다."
    if ! bash deploy/train-aot.sh "${aot[@]:1:6}"; then
      echo "경고: AOT 훈련에 실패했거나 제한 시간을 넘겼습니다. 캐시 없이 배포합니다." >&2
    fi
  fi
else
  echo "경고: AOT 훈련 설정을 읽지 못했습니다. 캐시 없이 배포합니다." >&2
fi
COMPOSE_REMOVE_ORPHANS=false "${compose[@]}" up -d --no-build
"${compose[@]}" ps

server_container="$("${compose[@]}" ps -q server)" || server_container=""
spring_time=""
if [[ -n "$server_container" ]] && started_at="$(docker inspect --format '{{.State.StartedAt}}' "$server_container")"; then
  deadline=$((SECONDS + 60))
  while (( SECONDS < deadline )); do
    spring_time="$(docker logs --since "$started_at" --tail 200 "$server_container" 2>&1 |
      sed -nE 's/.*Started TeamAiServerApplication in ([0-9.]+) seconds.*/\1/p' | tail -n 1)" || break
    [[ -z "$spring_time" ]] || break
    sleep 1
  done
fi
if [[ -z "$spring_time" ]]; then
  echo "AOT 캐시 확인 불가 · Spring 기동 시간 확인 불가"
else
  cache=미사용
  if docker exec "$server_container" awk '
    /Opened AOT cache \/app\/teamai[.]aot[.]/ {opened=1}
    /Using AOT-linked classes: true/ {linked=1}
    END {exit !(opened && linked)}
  ' /tmp/teamai-aot.log >/dev/null 2>&1; then
    cache=사용
  fi
  echo "AOT 캐시 $cache · Spring 기동 ${spring_time}초"
fi
REMOTE

echo "4/4 상태 확인"
remote_dir_arg="$(printf '%q' "$remote_dir")"
public_host="$(ssh "$alias_name" "cd ~/$remote_dir_arg && grep -E '^TEAMAI_HOST=' deploy/.env | cut -d= -f2-")"
url="https://$public_host/actuator/health"
for i in $(seq 1 30); do
  if curl -fsS --max-time 5 "$url" | grep -q '"UP"'; then
    echo "성공: $url → UP"
    echo "팀원 설정 명령의 서버·웹 주소: https://$public_host"
    exit 0
  fi
  sleep 5
done
echo "실패: $url 이 150초 안에 UP이 아니에요. ssh $alias_name 'cd ~/$remote_dir_arg && docker compose -f deploy/compose.prod.yaml logs --tail 50'로 보세요." >&2
exit 1
