#!/usr/bin/env bash
# 요청 수 상한 시험: bash .teamai/hooks/tests/test_rate_limit_outbox.sh
# 서버가 429(Retry-After)를 돌려주면 훅은 작업을 막지 않고 이벤트를 아웃박스에 쌓고, 풀린 뒤 다음 훅에서 일괄 재전송한다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL
SRC="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }

LOG="$TMP/requests.log"; : > "$LOG"
MODE="$TMP/mode"; printf '429' > "$MODE"
cat > "$TMP/server.py" <<'PY'
import http.server, sys
log, mode = sys.argv[1], sys.argv[2]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        code = int(open(mode).read().strip())
        with open(log, "a") as f:
            f.write("%s %d\n" % (self.path, code))
        self.send_response(code)
        if code == 429:
            self.send_header("Retry-After", "30")
        self.send_header("Content-Type", "application/json"); self.end_headers()
        self.wfile.write(b'{"accepted":1,"duplicates":0}')
    def do_GET(self):
        self.send_response(404); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
python3 "$TMP/server.py" "$LOG" "$MODE" > "$TMP/port" &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null; rm -rf "$TMP"' EXIT
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"

R="$TMP/repo"
mkdir -p "$R/.teamai" && cd "$R" && git init -q -b main
cp -R "$SRC/hooks" .teamai/
printf 'tai_m_test\n' > .teamai/key
printf '{"serverUrl":"http://127.0.0.1:%s","summary":false}' "$PORT" > .teamai/local.json

send() { printf '{"session_id":"s1","hook_event_name":"%s"}' "$1" \
  | CLAUDE_PROJECT_DIR="$R" bash .teamai/hooks/send.sh "$1" >/dev/null 2>&1; echo $?; }

# 1) 429 → 작업은 막지 않고(종료 0) 아웃박스에 쌓임
check "429 → 훅 종료 0" "$([ "$(send SessionStart)" = "0" ] && echo 1)"
check "429 → 아웃박스에 1건" "$([ "$(wc -l < .teamai/outbox.jsonl | tr -d ' ')" = "1" ] && echo 1)"
check "429 → 두 번째 이벤트도 쌓임" "$([ "$(send Stop)" = "0" ] && [ "$(wc -l < .teamai/outbox.jsonl | tr -d ' ')" = "2" ] && echo 1)"

# 2) 풀린 뒤 → 밀린 것 일괄 재전송, 아웃박스 비움
printf '202' > "$MODE"
send Stop >/dev/null
check "풀린 뒤 → /v1/events/batch로 재전송" "$(grep -q '^/v1/events/batch 202' "$LOG" && echo 1)"
check "풀린 뒤 → 아웃박스 비움" "$([ ! -s .teamai/outbox.jsonl ] && echo 1)"

exit $FAIL
