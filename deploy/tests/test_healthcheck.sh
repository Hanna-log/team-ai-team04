#!/usr/bin/env bash
# 감시 스크립트 시험: bash deploy/tests/test_healthcheck.sh
# 가짜 상태 확인·웹훅 서버로 정상, 상태 확인 실패, 디스크 80% 넘음, 1시간 중복 막기, 웹훅 주소 미출력을 본다.
set -u
repo="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
fail=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; sed 's/^/     | /' "$tmp/out" 2>/dev/null; fail=1; fi; }

log="$tmp/hooks.log"; : > "$log"
health="$tmp/health"; printf 'UP' > "$health"
cat > "$tmp/server.py" <<'PY'
import http.server, sys
log, health = sys.argv[1], sys.argv[2]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        up = open(health).read().strip() == "UP"
        self.send_response(200 if up else 503); self.end_headers()
        self.wfile.write(b'{"status":"UP"}' if up else b'{"status":"DOWN"}')
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        with open(log, "a") as f:
            f.write(self.path + " " + body + "\n")
        self.send_response(204); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
python3 "$tmp/server.py" "$log" "$health" > "$tmp/port" &
pid=$!
trap 'kill $pid 2>/dev/null; rm -rf "$tmp"' EXIT
for _ in $(seq 50); do [ -s "$tmp/port" ] && break; sleep 0.1; done
port="$(cat "$tmp/port")"

secret_path="/api/webhooks/123/SECRET-TOKEN-should-not-print"
printf 'http://127.0.0.1:%s%s\n' "$port" "$secret_path" > "$tmp/webhook"
chmod 600 "$tmp/webhook"

run() { # $1 = 시각(초), $2 = 디스크 사용률
  TEAMAI_HEALTH_URL="http://127.0.0.1:$port/actuator/health" TEAMAI_WEBHOOK_FILE="$tmp/webhook" \
    TEAMAI_STATE_DIR="$tmp/state" TEAMAI_NOW="$1" TEAMAI_DISK_USAGE="$2" \
    bash "$repo/deploy/healthcheck.sh" > "$tmp/out" 2>&1
  echo $? > "$tmp/code"
}
posts() { grep -c "$secret_path" "$log" | tr -d ' '; }

run 1000 40
check "정상 → 종료 0, 알림 없음" "[ \"\$(cat $tmp/code)\" = 0 ] && [ \"\$(posts)\" = 0 ]"

printf 'DOWN' > "$health"
run 2000 40
check "상태 확인 실패 → 종료 1, 디스코드 알림 1건" "[ \"\$(cat $tmp/code)\" = 1 ] && [ \"\$(posts)\" = 1 ]"
check "알림 내용에 상태 확인 실패" "grep -q '상태 확인 실패' '$log'"
check "웹훅 주소 화면 미출력" "! grep -q 'SECRET-TOKEN' '$tmp/out'"

run 3000 40
check "같은 문제 1시간 안 → 다시 안 알림" "[ \"\$(posts)\" = 1 ] && grep -q '이미 알림' '$tmp/out'"
run 5601 40
check "1시간 지나면 다시 알림" "[ \"\$(posts)\" = 2 ]"

run 5700 85
check "디스크 85% → 따로 알림" "[ \"\$(posts)\" = 3 ] && grep -q '디스크 사용량 85%' '$log'"
check "디스크 알림도 주소 미출력" "! grep -q 'SECRET-TOKEN' '$tmp/out'"

printf 'UP' > "$health"
run 5800 40
check "풀리면 종료 0" "[ \"\$(cat $tmp/code)\" = 0 ]"
printf 'DOWN' > "$health"
run 5900 40
check "풀린 뒤 다시 생기면 바로 알림" "[ \"\$(posts)\" = 4 ]"

check "스크립트가 cron을 직접 걸지 않음" "! grep -q 'crontab' '$repo/deploy/healthcheck.sh'"

exit $fail
