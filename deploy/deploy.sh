#!/usr/bin/env bash
# morca가 실행하는 배포 스크립트. 다시 돌려도 안전하다(업데이트 배포에도 쓴다).
# 사용: TEAMAI_HOST=<주소> bash deploy/deploy.sh <ssh 별칭>
#   TEAMAI_HOST는 서버에 deploy/.env가 처음 만들어질 때만 쓰인다. 그 뒤로는 서버 .env가 기준이다.
set -euo pipefail

alias_name="${1:?사용: deploy/deploy.sh <ssh 별칭>}"
repo="$(cd "$(dirname "$0")/.." && pwd)"
remote_dir="${TEAMAI_REMOTE_DIR:-team-ai}"
host="${TEAMAI_HOST:-}"
# 시험용: rsync 대상 바꾸기(예: 임시 폴더). 비우면 <별칭>:~/team-ai
dest="${TEAMAI_RSYNC_DEST:-$alias_name:$remote_dir}"

excludes=(
  --exclude=build/ --exclude=node_modules/ --exclude=.gradle/ --exclude=.git
  --exclude=.idea/ --exclude=web/dist/
  --exclude=.teamai/key --exclude=.teamai/local.json --exclude=.teamai/outbox.jsonl
  --exclude=ide/intellij/.intellijPlatform/ --exclude=ide/intellij/build/
  --exclude=deploy/.env --exclude=deploy/downloads/ --exclude=deploy/backups/
  --exclude=.DS_Store
)

echo "1/4 저장소 올리기 → $dest"
rsync -az --delete "${excludes[@]}" "$repo/" "$dest/"

echo "2/4 IntelliJ 확장 zip 올리기"
zip="$(ls -t "$repo"/ide/intellij/build/distributions/team-ai-intellij-*.zip 2>/dev/null | grep -v -- '-latest\.zip$' | head -1 || true)"
if [ -n "$zip" ]; then
  # 받는 사람이 `shasum -a 256 -c <zip>.sha256`로 확인할 수 있게 파일 이름만 적은 체크섬을 함께 올린다.
  sum_file="$zip.sha256"
  ( cd "$(dirname "$zip")" && shasum -a 256 "$(basename "$zip")" > "$(basename "$sum_file")" )
  # 버전 없는 고정 이름(latest)도 함께 올려 설정 명령이 늘 같은 주소를 안내할 수 있게 한다.
  # 체크섬 파일 안의 이름도 latest로 맞춰야 `shasum -c`가 통과한다.
  dist="$(dirname "$zip")"
  cp "$zip" "$dist/team-ai-intellij-latest.zip"
  ( cd "$dist" && shasum -a 256 team-ai-intellij-latest.zip > team-ai-intellij-latest.zip.sha256 )
  rsync -az "$zip" "$sum_file" "$dist/team-ai-intellij-latest.zip" "$dist/team-ai-intellij-latest.zip.sha256" "$dest/deploy/downloads/"
  echo "  $(basename "$zip") + $(basename "$sum_file") + team-ai-intellij-latest.zip(.sha256)"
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
