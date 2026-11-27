#!/usr/bin/env bash
# morca가 실행하는 배포 스크립트. 다시 돌려도 안전하다(업데이트 배포에도 쓴다).
# 사용: TEAMAI_HOST=<주소> bash deploy/deploy.sh <ssh 별칭>
#   TEAMAI_HOST는 서버에 deploy/.env가 처음 만들어질 때만 쓰인다. 그 뒤로는 서버 .env가 기준이다.
set -euo pipefail

alias_name="${1:?사용: deploy/deploy.sh <ssh 별칭>}"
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
  server/build.gradle server/src/main web deploy/.env.example deploy/Caddyfile \
  deploy/compose.prod.yaml deploy/deploy.sh deploy/ensure-env.sh deploy/healthcheck.sh deploy/backup.sh \
  deploy/server.Dockerfile deploy/web.Dockerfile deploy/postgres.Dockerfile deploy/postgres-init \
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

echo "1/4 저장소 올리기 → $dest"
rsync -az --delete --include=/deploy/.env.example --exclude=/deploy/.env --exclude='/deploy/.env.*' \
  --exclude=/deploy/downloads/ --exclude=/deploy/backups/ \
  --filter='P /*' "$tmp/source/" "$dest/"

echo "2/4 IntelliJ 확장 zip 올리기"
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
  rsync -az "$tmp/downloads/"* "$dest/deploy/downloads/"
  echo "  $zip_name + $zip_name.sha256 + team-ai-intellij-latest.zip(.sha256)"
else
  echo "  확장 zip이 없어요(./gradlew -p ide/intellij buildPlugin으로 먼저 만드세요). 건너뜀."
fi

if [ -n "${TEAMAI_RSYNC_DEST:-}" ]; then
  bash "${TEAMAI_RSYNC_DEST}/deploy/ensure-env.sh" "$TEAMAI_RSYNC_DEST" "$host"
  echo "시험 모드: 원격 명령은 건너뜁니다."
  exit 0
fi

echo "3/4 서버에서 .env 확인과 compose 올리기"
ssh "$alias_name" "cd ~/$remote_dir && bash deploy/ensure-env.sh ~/$remote_dir '$host' && docker compose -f deploy/compose.prod.yaml up -d --build --remove-orphans && docker compose -f deploy/compose.prod.yaml ps"

echo "4/4 상태 확인"
public_host="$(ssh "$alias_name" "grep -E '^TEAMAI_HOST=' ~/$remote_dir/deploy/.env | cut -d= -f2-")"
url="https://$public_host/actuator/health"
for i in $(seq 1 30); do
  if curl -fsS --max-time 5 "$url" | grep -q '"UP"'; then
    echo "성공: $url → UP"
    echo "팀원 설정 명령의 서버·웹 주소: https://$public_host"
    exit 0
  fi
  sleep 5
done
echo "실패: $url 이 150초 안에 UP이 아니에요. ssh $alias_name 'cd ~/$remote_dir && docker compose -f deploy/compose.prod.yaml logs --tail 50'로 보세요." >&2
exit 1
