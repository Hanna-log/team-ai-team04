#!/usr/bin/env bash
# 서버에서 실행: Postgres를 pg_dump로 덤프해 gpg 대칭키(AES256)로 암호화해 날짜별로 남기고, 7일 지난 것은 지운다.
# 사용: bash ~/team-ai/deploy/backup.sh   (cron 거는 법·키 보관은 README)
# 키 파일: TEAMAI_BACKUP_KEY_FILE(기본 ~/.teamai-backup.key, 권한 600). deploy/.env와 따로 둔다.
#   없으면 새로 만들고 알린다(키 값은 출력하지 않음). 키를 잃으면 백업을 풀 수 없다.
set -euo pipefail
umask 077

dir="$(cd "$(dirname "$0")" && pwd)"
out="${TEAMAI_BACKUP_DIR:-$dir/backups}"
keep_days="${TEAMAI_BACKUP_KEEP_DAYS:-7}"
key_file="${TEAMAI_BACKUP_KEY_FILE:-$HOME/.teamai-backup.key}"

command -v gpg > /dev/null || { echo "gpg가 필요해요(sudo apt-get install -y gnupg)." >&2; exit 1; }

if [ ! -f "$key_file" ]; then
  LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 48 > "$key_file" || true
  chmod 600 "$key_file"
  echo "새 백업 키를 만들었어요: $key_file — 서버 밖 안전한 곳(비밀번호 관리자 등)에도 보관하세요."
fi
if [ "$(stat -c %a "$key_file" 2>/dev/null || stat -f %Lp "$key_file")" != 600 ]; then
  echo "키 파일 권한이 600이 아니에요: $key_file" >&2
  exit 1
fi

mkdir -p "$out"
chmod 700 "$out"

file="$out/teamai-$(date +%Y%m%d-%H%M%S).sql.gz.gpg"
docker compose -f "$dir/compose.prod.yaml" exec -T postgres pg_dump -U postgres -d teamai \
  | gzip \
  | gpg --batch --yes --quiet --symmetric --cipher-algo AES256 --pinentry-mode loopback \
        --passphrase-file "$key_file" -o "$file.tmp"
mv "$file.tmp" "$file"
echo "백업: $file"

find "$out" -name 'teamai-*.sql.gz.gpg' -type f -mtime +"$keep_days" -print -delete

# 서버 밖 사본: 오라클 Object Storage 쓰기 전용 주소(PAR)로 올린다. 주소는 출력하지 않는다(curl 설정을 표준 입력으로 넘김).
par_file="${TEAMAI_BACKUP_PAR_FILE:-$HOME/.config/teamai/backup-par-url}"
webhook_file="${TEAMAI_WEBHOOK_FILE:-$HOME/.config/teamai/discord-webhook}"

send_discord() { # $1 = 메시지 (healthcheck.sh와 같은 방식)
  if [ ! -r "$webhook_file" ]; then
    echo "웹훅 파일이 없어 알리지 못했어요: $webhook_file" >&2
    return 1
  fi
  local url payload
  url="$(head -n1 "$webhook_file" | tr -d '[:space:]')"
  payload="$(python3 -c 'import json,sys; print(json.dumps({"content": sys.argv[1]}, ensure_ascii=False))' "$1")"
  printf 'url = "%s"\n' "$url" | curl -sS -f --max-time 10 -o /dev/null -K - \
    -H 'Content-Type: application/json' -X POST --data-binary "$payload" 2>/dev/null
}

if [ ! -f "$par_file" ]; then
  echo "올리기 건너뜀: 쓰기 전용 주소 파일이 없어요($par_file)."
  exit 0
fi
if [ "$(stat -c %a "$par_file" 2>/dev/null || stat -f %Lp "$par_file")" != 600 ]; then
  echo "주소 파일 권한이 600이 아니에요: $par_file" >&2
  send_discord "⚠️ team-ai 백업 $(hostname): 올리기 주소 파일 권한이 600이 아니라 올리지 않았어요. 로컬 사본은 남아 있어요." || true
  exit 1
fi
par="$(head -n1 "$par_file" | tr -d '[:space:]')"
name="$(basename "$file")"
if printf 'url = "%s/%s"\n' "${par%/}" "$name" \
    | curl -sS -f --max-time 600 --retry 2 -o /dev/null -K - -X PUT --upload-file "$file" 2>/dev/null; then
  echo "올림: $name"
else
  echo "올리기 실패: $name (로컬 사본은 남겨 둠)" >&2
  send_discord "⚠️ team-ai 백업 $(hostname): Object Storage 올리기 실패 ($name). 로컬 사본은 남아 있어요." || true
  exit 1
fi
