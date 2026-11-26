#!/usr/bin/env bash
# 운영 서버 감시: 상태 확인 주소와 디스크 사용량을 보고, 문제가 있으면 디스코드 웹훅으로 알린다.
# cron에 거는 방법은 README '배포 → 감시'를 본다. 이 스크립트는 cron을 직접 걸지 않는다.
#
# 설정(환경 변수, 모두 선택):
#   TEAMAI_HEALTH_URL    상태 확인 주소. 비우면 deploy/.env의 TEAMAI_HOST로 https://<주소>/actuator/health
#   TEAMAI_WEBHOOK_FILE  디스코드 웹훅 주소가 한 줄 든 파일(권한 600). 기본 ~/.config/teamai/discord-webhook
#   TEAMAI_DISK_PATH     디스크 사용량을 볼 경로. 기본 /
#   TEAMAI_DISK_LIMIT    알릴 사용률(%) 기준. 기본 80 (넘으면 알림)
#   TEAMAI_STATE_DIR     같은 문제를 1시간에 한 번만 알리려고 마지막 알림 시각을 두는 곳. 기본 ~/.cache/teamai-healthcheck
# 웹훅 주소는 화면·로그·프로세스 목록에 나오지 않는다(curl 설정을 표준 입력으로 넘긴다).
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
webhook_file="${TEAMAI_WEBHOOK_FILE:-$HOME/.config/teamai/discord-webhook}"
disk_path="${TEAMAI_DISK_PATH:-/}"
disk_limit="${TEAMAI_DISK_LIMIT:-80}"
state_dir="${TEAMAI_STATE_DIR:-$HOME/.cache/teamai-healthcheck}"
now="${TEAMAI_NOW:-$(date +%s)}"
repeat_seconds=3600

health_url="${TEAMAI_HEALTH_URL:-}"
if [ -z "$health_url" ] && [ -f "$here/.env" ]; then
  host="$(grep -E '^TEAMAI_HOST=' "$here/.env" | cut -d= -f2-)"
  [ -n "$host" ] && health_url="https://$host/actuator/health"
fi

mkdir -p "$state_dir"
problems=()

# 1) 상태 확인
if [ -z "$health_url" ]; then
  problems+=("health|상태 확인 주소를 모르겠어요(TEAMAI_HEALTH_URL 또는 deploy/.env의 TEAMAI_HOST).")
elif ! curl -fsS --max-time 10 "$health_url" 2>/dev/null | grep -q '"UP"'; then
  problems+=("health|상태 확인 실패: $health_url 이 UP이 아니에요.")
fi

# 2) 디스크 사용량(%)
usage="${TEAMAI_DISK_USAGE:-$(df -P "$disk_path" 2>/dev/null | awk 'NR==2 {gsub("%","",$5); print $5}')}"
if [ -z "$usage" ]; then
  problems+=("disk|디스크 사용량을 읽지 못했어요: $disk_path")
elif [ "$usage" -gt "$disk_limit" ]; then
  problems+=("disk|디스크 사용량 ${usage}% (기준 ${disk_limit}%): $disk_path")
fi

send_discord() { # $1 = 메시지
  if [ ! -r "$webhook_file" ]; then
    echo "웹훅 파일이 없어 알리지 못했어요: $webhook_file" >&2
    return 1
  fi
  local url payload
  url="$(head -n1 "$webhook_file" | tr -d '[:space:]')"
  payload="$(python3 -c 'import json,sys; print(json.dumps({"content": sys.argv[1]}, ensure_ascii=False))' "$1")"
  # 주소를 명령줄 인자로 넘기지 않는다(ps에 보이지 않게).
  printf 'url = "%s"\n' "$url" | curl -sS -f --max-time 10 -o /dev/null -K - \
    -H 'Content-Type: application/json' -X POST --data-binary "$payload" 2>/dev/null
}

active=" "
status=0
for p in ${problems[@]+"${problems[@]}"}; do
  id="${p%%|*}"
  msg="${p#*|}"
  active="$active$id "
  status=1
  last="$(cat "$state_dir/$id" 2>/dev/null || true)"
  if [ -n "$last" ] && [ $((now - last)) -lt $repeat_seconds ]; then
    echo "문제(1시간 안에 이미 알림): $msg"
    continue
  fi
  if send_discord "⚠️ team-ai 서버 $(hostname): $msg"; then
    printf '%s\n' "$now" > "$state_dir/$id"
    echo "문제(디스코드로 알림): $msg"
  else
    echo "문제(알림 실패): $msg"
  fi
done

# 풀린 문제는 기록을 지워, 다시 생기면 바로 알린다.
for id in health disk; do
  case "$active" in *" $id "*) ;; *) rm -f "$state_dir/$id" ;; esac
done

[ $status = 0 ] && echo "정상: 상태 확인 UP, 디스크 ${usage}%"
exit $status
