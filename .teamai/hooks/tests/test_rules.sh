#!/usr/bin/env bash
# 공용 규칙 파일 변경 감지 시험: bash .teamai/hooks/tests/test_rules.sh
# 바뀌지 않음(안 보냄), 바뀜(그 파일만 보냄), 큰 파일 자르기, 비밀 가리기, 목록 설정, 서버 꺼짐(아웃박스)을 본다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL
SRC="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }

LOG="$TMP/requests.log"; : > "$LOG"
cat > "$TMP/server.py" <<'PY'
import http.server, sys
log = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        with open(log, "a") as f:
            f.write(self.path + " " + body + "\n")
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
        self.wfile.write(b'{"accepted":1}')
    def do_GET(self):
        self.send_response(404); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
python3 "$TMP/server.py" "$LOG" > "$TMP/port" &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null; rm -rf "$TMP"' EXIT
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"

R="$TMP/repo"
mkdir -p "$R/.teamai" && cd "$R" && git init -q -b main
cp -R "$SRC/hooks" .teamai/
printf '{"files":["AGENTS.md","CLAUDE.md","docs/"]}' > .teamai/rules.json
printf 'tai_m_test\n' > .teamai/key
printf '{"serverUrl":"http://127.0.0.1:%s","summary":false}' "$PORT" > .teamai/local.json
printf '# 규칙\n' > AGENTS.md
printf 'token=supersecretvalue1\n' > CLAUDE.md
mkdir -p docs && printf 'x\n' > docs/a.md
printf 'not a rule\n' > other.md
printf 'fixture outside the repository\n' > "$TMP/sample.md"
ln -s "$TMP/sample.md" docs/linked.md
mkfifo docs/pipe.md
ln "$TMP/sample.md" docs/hardlink.md

start() { printf '{"session_id":"s1","hook_event_name":"SessionStart","source":"startup"}' \
  | CLAUDE_PROJECT_DIR="$R" bash .teamai/hooks/send.sh SessionStart >/dev/null 2>&1; }
last_rules() { grep '/v1/events ' "$LOG" | tail -1 | cut -d' ' -f2- | python3 -c '
import json,sys; p=json.load(sys.stdin); print(json.dumps(p.get("ruleFiles", [])))'; }

# 1) 처음: 목록의 파일 전부(설정 목록만, other.md 제외), 비밀은 가림
start
FIRST="$(last_rules)"
check "처음 → 설정 목록의 규칙 파일 전부 보냄" "$(printf '%s' "$FIRST" | python3 -c '
import json,sys; r=json.load(sys.stdin); print(1 if sorted(f["path"] for f in r)==["AGENTS.md","CLAUDE.md","docs/a.md"] else 0)')"
check "내용의 비밀은 가림" "$(printf '%s' "$FIRST" | python3 -c '
import json,sys; r={f["path"]:f for f in json.load(sys.stdin)}; c=r["CLAUDE.md"]["content"]; print(1 if "[REDACTED]" in c and "supersecret" not in c else 0)')"

# 2) 바뀌지 않음 → ruleFiles 없음
start
check "바뀌지 않음 → 안 보냄" "$([ "$(last_rules)" = "[]" ] && echo 1)"

# 3) 하나 바뀜 → 그 파일만 (Stop에서도)
printf '# 규칙\npush 금지\n' > AGENTS.md
printf '{"session_id":"s1","hook_event_name":"Stop"}' | CLAUDE_PROJECT_DIR="$R" bash .teamai/hooks/send.sh Stop >/dev/null 2>&1
check "바뀜 → 그 파일만 보냄(Stop)" "$(last_rules | python3 -c '
import json,sys; r=json.load(sys.stdin); print(1 if [f["path"] for f in r]==["AGENTS.md"] and "push 금지" in r[0]["content"] else 0)')"

# 4) 큰 파일은 64KB로 자름
python3 -c 'print("가" * 40000)' > AGENTS.md
start
check "큰 파일 → 64KB로 자르고 truncated" "$(last_rules | python3 -c '
import json,sys; f=json.load(sys.stdin)[0]; print(1 if f["truncated"] and len(f["content"].encode())<=65536 else 0)')"

# 5) 서버 꺼짐 → 아웃박스에 규칙 변경이 쌓이고, 다음 훅에서 다시 보내지 않음(아웃박스가 보냄)
kill $SERVER_PID 2>/dev/null; wait $SERVER_PID 2>/dev/null
printf '# 서버 꺼짐 중 변경\n' > AGENTS.md
start
check "서버 꺼짐 → 아웃박스에 ruleFiles" "$(grep -c 'ruleFiles' .teamai/outbox.jsonl 2>/dev/null | grep -q '^1$' && echo 1)"
start
check "아웃박스 쌓인 뒤 같은 변경을 또 담지 않음" "$(grep -c 'ruleFiles' .teamai/outbox.jsonl | grep -q '^1$' && echo 1)"
check "규칙 상태 파일은 바뀐 파일로 보내지 않음" "$(! grep -q 'rules-state.json' .teamai/outbox.jsonl && echo 1)"

[ "$FAIL" = 0 ] && echo "ALL PASSED" || { echo "SOME FAILED"; exit 1; }
