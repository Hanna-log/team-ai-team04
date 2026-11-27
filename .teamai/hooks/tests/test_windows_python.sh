#!/usr/bin/env bash
# Windows처럼 python3가 없는(또는 가짜인) 환경 시험: bash .teamai/hooks/tests/test_windows_python.sh
# PATH에서 python3를 빼고 가짜 python·py·Store 별칭(항상 실패하는 python3)을 둔 임시 환경에서
# py.sh 찾기 순서와, python3 없이도 직접 커밋(HumanWork)이 가짜 서버로 보내지는지 본다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL TEAMAI_PYTHON
SRC="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
REALPY="$(python3 -c 'import sys; print(sys.executable)')"

# 시스템 도구는 그대로, python 이름만 뺀 PATH 폴더
SYS="$TMP/sys"; mkdir -p "$SYS"
for d in /bin /usr/bin /usr/sbin /sbin; do
  [ -d "$d" ] || continue
  for f in "$d"/*; do
    n="${f##*/}"
    case "$n" in python*|py|pydoc*) continue ;; esac
    [ -e "$SYS/$n" ] || ln -s "$f" "$SYS/$n" 2>/dev/null
  done
done
mkbin() { mkdir -p "$TMP/$1"; printf '%s\n' "$3" > "$TMP/$1/$2"; chmod +x "$TMP/$1/$2"; }
STORE='#!/bin/sh
echo "Python was not found; run without arguments to install from the Microsoft Store" >&2
exit 9009'
mkbin store python3 "$STORE"
mkbin onlypython python "#!/bin/sh
exec \"$REALPY\" \"\$@\""
mkbin onlypy py "#!/bin/sh
[ \"\$1\" = \"-3\" ] || { echo 'need -3' >&2; exit 1; }
shift
exec \"$REALPY\" \"\$@\""
mkbin py2 python '#!/bin/sh
exit 1'

find_in() { # $1 = PATH 앞부분 → 찾은 설명 또는 NONE
  PATH="$1:$SYS" bash -c '. "$0/hooks/py.sh"; if teamai_find_python /nonexistent; then printf "%s" "$TEAMAI_PY_DESC"; else printf NONE; fi' "$SRC"
}
R="$(find_in "$TMP/store:$TMP/onlypython")"
check "가짜 python3(Store 별칭) → python으로" "$([ "$R" = "$TMP/onlypython/python" ] && echo 1)"
R="$(find_in "$TMP/store:$TMP/py2:$TMP/onlypy")"
check "python3 가짜·python 실패 → py -3" "$([ "$R" = "$TMP/onlypy/py -3" ] && echo 1)"
R="$(find_in "$TMP/store:$TMP/py2")"
check "쓸 수 있는 파이썬 없음 → 실패" "$([ "$R" = NONE ] && echo 1)"
R="$(TEAMAI_PYTHON="$TMP/onlypython/python" find_in "$TMP/store:$TMP/onlypy")"
check "TEAMAI_PYTHON이 먼저" "$([ "$R" = "$TMP/onlypython/python" ] && echo 1)"
mkdir -p "$TMP/cfg/.teamai"
printf '{"python": "%s"}\n' "$TMP/onlypython/python" > "$TMP/cfg/.teamai/local.json"
R="$(PATH="$TMP/store:$TMP/onlypy:$SYS" bash -c '. "$0/hooks/py.sh"; teamai_find_python "$1"; printf "%s" "$TEAMAI_PY_DESC"' "$SRC" "$TMP/cfg")"
check "local.json python이 PATH보다 먼저" "$([ "$R" = "$TMP/onlypython/python" ] && echo 1)"
printf '{"python": "%s"}\n' "$TMP/store/python3" > "$TMP/cfg/.teamai/local.json"
R="$(PATH="$TMP/store:$TMP/onlypy:$SYS" bash -c '. "$0/hooks/py.sh"; teamai_find_python "$1"; printf "%s" "$TEAMAI_PY_DESC"' "$SRC" "$TMP/cfg")"
check "local.json python이 가짜면 다음 후보" "$([ "$R" = "$TMP/onlypy/py -3" ] && echo 1)"

# 가짜 서버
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

# python3 없이(가짜 Store 별칭 + py -3만) 직접 커밋 → HumanWork 전송
REPO="$TMP/repo"; mkdir -p "$REPO"; cd "$REPO" || exit 1
git init -q -b main && git config user.email t@example.com && git config user.name t
mkdir -p .teamai && cp -R "$SRC/hooks" "$SRC/githooks" .teamai/
printf '.teamai/key\n.teamai/local.json\n.teamai/outbox.jsonl\n.teamai/.outbox.lock/\n' > .gitignore
echo base > a.txt && git add -A && git commit -qm base
bash .teamai/hooks/install-git-hooks.sh >/dev/null
printf 'tai_m_test\n' > .teamai/key
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > .teamai/local.json
echo x > b.txt && git add b.txt
PATH="$TMP/store:$TMP/onlypy:$SYS" TEAMAI_GIT_HOOK_SYNC=1 git commit -qm "add b"
LINE="$(grep '/v1/events ' "$LOG" | tail -1)"
check "python3 없는 환경 커밋 → HumanWork 보냄" "$(printf '%s' "${LINE#* }" | python3 -c '
import json,sys
try: p=json.load(sys.stdin)
except Exception: print(0); sys.exit()
print(1 if p.get("event")=="HumanWork" and "b.txt" in p.get("changedFiles",[]) else 0)')"

# 파이썬이 전혀 없으면 훅은 조용히 지나가고 커밋은 성공
echo y > c.txt && git add c.txt
N="$(grep -c '/v1/events ' "$LOG")"
PATH="$TMP/store:$TMP/py2:$SYS" TEAMAI_GIT_HOOK_SYNC=1 git commit -qm "add c"; RC=$?
check "파이썬 없음 → 커밋 막지 않음, 보내지 않음" "$([ $RC = 0 ] && [ "$(grep -c '/v1/events ' "$LOG")" = "$N" ] && echo 1)"

# 위험 git 명령 차단도 python3 없이 동작
OUT="$(printf '{"tool_input":{"command":"git push origin main"}}' | PATH="$TMP/store:$TMP/onlypy:$SYS" bash "$SRC/hooks/block-dangerous-git.sh" 2>&1)"; RC=$?
check "python3 없이도 git push 차단" "$([ $RC = 2 ] && echo 1)"

[ "$FAIL" = 0 ] && echo "windows-python: ALL PASSED"
exit "$FAIL"
