#!/usr/bin/env bash
# 백업 올리기 시험: bash deploy/tests/test_backup.sh
# 가짜 docker·gpg와 가짜 Object Storage·웹훅 서버로 올리기(PUT, 날짜 이름), 주소 미출력, 실패 시 알림·로컬 사본 유지, 주소 파일 없으면 건너뜀을 본다.
set -u
repo="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
fail=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; sed 's/^/     | /' "$tmp/out" 2>/dev/null; fail=1; fi; }

# 가짜 docker(pg_dump 대신 SQL 한 줄)와 가짜 gpg(입력을 -o 파일로 그대로).
mkdir -p "$tmp/bin"
cat > "$tmp/bin/docker" <<'SH'
#!/usr/bin/env bash
echo "-- fake dump"
SH
cat > "$tmp/bin/gpg" <<'SH'
#!/usr/bin/env bash
out=""
while [ $# -gt 0 ]; do [ "$1" = "-o" ] && out="$2"; shift; done
cat > "$out"
SH
chmod +x "$tmp/bin/docker" "$tmp/bin/gpg"

log="$tmp/requests.log"; : > "$log"
mode="$tmp/mode"; printf 'ok' > "$mode"
cat > "$tmp/server.py" <<'PY'
import http.server, sys
log, mode = sys.argv[1], sys.argv[2]
class H(http.server.BaseHTTPRequestHandler):
    def _body(self):
        return self.rfile.read(int(self.headers.get("Content-Length") or 0))
    def do_PUT(self):
        body = self._body()
        with open(log, "a") as f:
            f.write("PUT " + self.path + " " + str(len(body)) + "\n")
        ok = open(mode).read().strip() == "ok"
        self.send_response(200 if ok else 500); self.end_headers()
    def do_POST(self):
        body = self._body().decode()
        with open(log, "a") as f:
            f.write("POST " + self.path + " " + body + "\n")
        self.send_response(204); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
python3 "$tmp/server.py" "$log" "$mode" > "$tmp/port" &
pid=$!
trap 'kill $pid 2>/dev/null; rm -rf "$tmp"' EXIT
for _ in $(seq 50); do [ -s "$tmp/port" ] && break; sleep 0.1; done
port="$(cat "$tmp/port")"

par_secret="/p/PAR-SECRET-should-not-print/n/ns/b/teamai-backup/o/"
printf 'http://127.0.0.1:%s%s\n' "$port" "$par_secret" > "$tmp/par"
chmod 600 "$tmp/par"
printf 'http://127.0.0.1:%s/api/webhooks/1/HOOK-SECRET\n' "$port" > "$tmp/webhook"
chmod 600 "$tmp/webhook"
printf 'k' > "$tmp/key"; chmod 600 "$tmp/key"

run() { # $1 = 주소 파일 경로
  PATH="$tmp/bin:$PATH" TEAMAI_BACKUP_DIR="$tmp/backups" TEAMAI_BACKUP_KEY_FILE="$tmp/key" \
    TEAMAI_BACKUP_PAR_FILE="$1" TEAMAI_WEBHOOK_FILE="$tmp/webhook" \
    bash "$repo/deploy/backup.sh" > "$tmp/out" 2>&1
  echo $? > "$tmp/code"
}
puts() { grep -c '^PUT ' "$log" | tr -d ' '; }
alerts() { grep -c '^POST /api/webhooks' "$log" | tr -d ' '; }

run "$tmp/par"
check "올리기 성공 → 종료 0, PUT 1건" "[ \"\$(cat $tmp/code)\" = 0 ] && [ \"\$(puts)\" = 1 ]"
check "PAR 주소 뒤에 날짜 든 파일 이름으로 올림" "grep -Eq '^PUT ${par_secret}teamai-[0-9]{8}-[0-9]{6}\\.sql\\.gz\\.gpg [1-9]' '$log'"
check "주소 화면 미출력" "! grep -q 'PAR-SECRET' '$tmp/out' && grep -q '올림: teamai-' '$tmp/out'"

sleep 1
printf 'fail' > "$mode"
run "$tmp/par"
check "올리기 실패 → 종료 1, 디스코드 알림 1건" "[ \"\$(cat $tmp/code)\" = 1 ] && [ \"\$(alerts)\" = 1 ]"
check "실패해도 로컬 사본 2개 남음" "[ \"\$(ls $tmp/backups/teamai-*.sql.gz.gpg | wc -l | tr -d ' ')\" = 2 ]"
check "실패 때도 주소 미출력" "! grep -q 'PAR-SECRET' '$tmp/out' && ! grep -q 'HOOK-SECRET' '$tmp/out'"

: > "$log"
run "$tmp/no-such-file"
check "주소 파일 없으면 건너뜀 한 줄, 종료 0, 요청 없음" "[ \"\$(cat $tmp/code)\" = 0 ] && grep -q '올리기 건너뜀' '$tmp/out' && [ ! -s '$log' ]"

chmod 644 "$tmp/par"
run "$tmp/par"
check "주소 파일 권한 600 아니면 올리지 않고 알림" "[ \"\$(cat $tmp/code)\" = 1 ] && [ \"\$(puts)\" = 0 ] && [ \"\$(alerts)\" = 1 ]"

exit $fail
