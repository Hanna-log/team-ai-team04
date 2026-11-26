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
