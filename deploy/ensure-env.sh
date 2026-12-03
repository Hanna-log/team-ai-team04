#!/usr/bin/env bash
# deploy/.env가 없으면 .env.example로 만들고 DB 비밀번호를 무작위로 채운다.
# 사용: bash deploy/ensure-env.sh [저장소 폴더] [TEAMAI_HOST]
# 비밀번호는 화면에 출력하지 않는다.
set -euo pipefail

root="${1:-$(cd "$(dirname "$0")/.." && pwd)}"
host="${2:-}"
env_file="$root/deploy/.env"
example="$root/deploy/.env.example"

if [ -f "$env_file" ]; then
  if ! grep -Eq '^[[:space:]]*(export[[:space:]]+)?TEAMAI_AOT[[:space:]]*=' "$env_file"; then
    printf '\n# 배포 때 서버 기동을 훈련한다. 끄려면 off.\nTEAMAI_AOT=on\n' >> "$env_file"
  fi
  echo "deploy/.env 확인 완료."
  exit 0
fi

random_password() {
  local p
  p="$(LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 32 || true)"
  if [ "${#p}" -lt 32 ]; then
    echo "무작위 비밀번호를 만들지 못했어요." >&2
    exit 1
  fi
  printf '%s' "$p"
}

umask 077
tmp="$env_file.tmp.$$"
while IFS= read -r line || [ -n "$line" ]; do
  case "$line" in
    POSTGRES_PASSWORD=*) line="POSTGRES_PASSWORD=$(random_password)" ;;
    TEAMAI_APP_DB_PASSWORD=*) line="TEAMAI_APP_DB_PASSWORD=$(random_password)" ;;
    TEAMAI_HOST=*) [ -n "$host" ] && line="TEAMAI_HOST=$host" ;;
    TEAMAI_TLS=*)
      if [[ "$host" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ || "$host" == *:* ]]; then
        line="TEAMAI_TLS=ip"
      fi
      ;;
  esac
  printf '%s\n' "$line" >> "$tmp"
done < "$example"
mv "$tmp" "$env_file"
chmod 600 "$env_file"
echo "deploy/.env를 만들었어요(DB 비밀번호는 무작위, 출력하지 않음)."
if [ -z "$host" ]; then
  echo "TEAMAI_HOST가 예시 값이에요. deploy/.env에서 고친 뒤 다시 실행하세요." >&2
  exit 3
fi
