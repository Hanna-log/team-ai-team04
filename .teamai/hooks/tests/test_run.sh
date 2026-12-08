#!/usr/bin/env bash
# 세션 시작 도우미(.teamai/run.sh) 시험(가짜 claude/codex/agy·가짜 서버, 실제 AI를 부르지 않음): bash .teamai/hooks/tests/test_run.sh
# 옵션 조립, 빈 값, 카드, 이어하기, 넘김 인자, 에이전트 고르기, 서버 꺼짐(마지막 값)을 본다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL TEAMAI_AGENT TEAMAI_CARD TEAMAI_CLAUDE_BIN TEAMAI_CODEX_BIN TEAMAI_AGY_BIN
SRC="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
: > "$TMP/gitconfig"
export GIT_CONFIG_GLOBAL="$TMP/gitconfig" GIT_CONFIG_NOSYSTEM=1
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }

# 가짜 AI: 받은 인자를 한 줄에 하나씩, 그리고 TEAMAI_CARD·현재 폴더를 적는다.
BIN="$TMP/bin"; mkdir -p "$BIN"
for a in claude codex agy; do
  cat > "$BIN/$a" <<SH
#!/usr/bin/env bash
{ printf '%s\n' "\$@"; printf 'CARD=%s\n' "\${TEAMAI_CARD:-}"; printf 'PWD=%s\n' "\$PWD"; } > "$TMP/args-$a"
SH
  chmod +x "$BIN/$a"
done
# 진짜 claude·codex·agy가 섞이지 않게: 필요한 도구만 링크한 폴더 + 빈 HOME
TOOLS="$TMP/tools"; mkdir -p "$TOOLS" "$TMP/home"
for t in python3 git curl; do ln -s "$(command -v "$t")" "$TOOLS/$t"; done
SYS_PATH="$TOOLS:/usr/bin:/bin"
export HOME="$TMP/home"
args() { cat "$TMP/args-$1" 2>/dev/null | grep -v '^CARD=\|^PWD='; }
argline() { args "$1" | tr '\n' ' ' | sed 's/ $//'; }

# 가짜 서버: /api/me/models는 models-resp.json, /api/me는 me-resp.json
cat > "$TMP/server.py" <<'PY'
import http.server, sys
d = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        files = {"/api/me/models": "models-resp.json", "/api/me": "me-resp.json"}
        if self.headers.get("Authorization") != "Bearer tai_m_test" or self.path not in files:
            self.send_response(404); self.end_headers(); return
        body = open(f"{d}/{files[self.path]}", "rb").read()
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
        self.wfile.write(body)
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
resp() { printf '%s' "$1" > "$TMP/models-resp.json"; }
printf '{"kind":"MEMBER","member":{"agent":"codex"}}' > "$TMP/me-resp.json"
resp '{"claudeCode":"sonnet","claudeCodeEffort":"high","codex":"gpt-6.2-sol","codexEffort":"xhigh","antigravity":"gemini-4-hydrogen-high"}'
python3 "$TMP/server.py" "$TMP" > "$TMP/port" &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null; rm -rf "$TMP"' EXIT
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"

R="$TMP/repo"
mkdir -p "$R/.teamai" "$R/sub"
git -C "$R" init -q -b main
cp -R "$SRC/hooks" "$R/.teamai/"
cp "$SRC/run.sh" "$R/.teamai/run.sh"
printf '.teamai/models.json\n.teamai/key\n.teamai/local.json\n' > "$R/.gitignore"
printf 'tai_m_test\n' > "$R/.teamai/key"
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > "$R/.teamai/local.json"
run() { (cd "$R/sub" && PATH="$BIN:$SYS_PATH" bash "$R/.teamai/run.sh" "$@" 2>&1); }

# ---- Claude: 옵션 조립 ----
OUT="$(run claude)"
check "claude: --model sonnet --effort high" "$([ "$(argline claude)" = "--model sonnet --effort high" ] && echo 1)"
check "실행 전 붙인 옵션 한 줄" "$(printf '%s' "$OUT" | grep -q '^team-ai: claude --model sonnet --effort high · 서버에서 방금 받은 값$' && echo 1)"
check "저장소 맨 위에서 실행" "$(grep -qx "PWD=$(cd "$R" && pwd -P)" "$TMP/args-claude" || grep -qx "PWD=$R" "$TMP/args-claude"; [ $? = 0 ] && echo 1)"
check "받은 값은 프로젝트 설정에도 반영" "$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(1 if d=={"model":"sonnet","effortLevel":"high"} else 0)' "$R/.claude/settings.local.json")"
run claude --continue >/dev/null
check "claude 이어하기: --continue + 옵션" "$([ "$(argline claude)" = "--continue --model sonnet --effort high" ] && echo 1)"
run claude --resume abc-123 >/dev/null
check "claude --resume <id> + 옵션" "$([ "$(argline claude)" = "--resume abc-123 --model sonnet --effort high" ] && echo 1)"
run claude --card card-42 -- -p "안녕 hi there" >/dev/null
check "카드: TEAMAI_CARD 설정" "$(grep -qx 'CARD=card-42' "$TMP/args-claude" && echo 1)"
check "-- 뒤 인자는 그대로(빈칸·한글 포함)" "$([ "$(args claude | tail -n 2 | head -n 1)" = "-p" ] && [ "$(args claude | tail -n 1)" = "안녕 hi there" ] && echo 1)"
run claude --verbose >/dev/null
check "모르는 인자도 그대로 넘김" "$([ "$(argline claude)" = "--model sonnet --effort high --verbose" ] && echo 1)"
OUT="$(run claude --card)"; RC=$?
check "--card 뒤 ID 없음 → 안내" "$(printf '%s' "$OUT" | grep -q 'card 뒤에 카드 ID' && echo 1)"

# ---- Codex ----
run codex >/dev/null
check "codex: -m · -c model_reasoning_effort" "$([ "$(argline codex)" = '-m gpt-6.2-sol -c model_reasoning_effort="xhigh"' ] && echo 1)"
run codex --continue >/dev/null
check "codex 이어하기: resume 옵션 --last" "$([ "$(argline codex)" = 'resume -m gpt-6.2-sol -c model_reasoning_effort="xhigh" --last' ] && echo 1)"
run codex --resume 0199-abc >/dev/null
check "codex --resume <id>: resume 옵션 id" "$([ "$(argline codex)" = 'resume -m gpt-6.2-sol -c model_reasoning_effort="xhigh" 0199-abc' ] && echo 1)"
run codex --card c9 >/dev/null
check "codex 카드" "$(grep -qx 'CARD=c9' "$TMP/args-codex" && echo 1)"

# ---- Antigravity: --model <노력치 붙은 ID>만, --effort는 붙이지 않음 ----
run agy >/dev/null
check "agy: --model 노력치 붙은 ID" "$([ "$(argline agy)" = "--model gemini-4-hydrogen-high" ] && echo 1)"
check "agy: --effort 안 붙임" "$(args agy | grep -qx -- '--effort' || echo 1)"
run agy --continue >/dev/null
check "agy 이어하기: --continue + --model" "$([ "$(argline agy)" = "--continue --model gemini-4-hydrogen-high" ] && echo 1)"
run antigravity --resume conv-7 >/dev/null
check "agy --resume <id> → --conversation" "$([ "$(argline agy)" = "--conversation conv-7 --model gemini-4-hydrogen-high" ] && echo 1)"

# ---- 빈 값: 옵션 없이 ----
resp '{"claudeCode":null,"claudeCodeEffort":null,"codex":null,"codexEffort":null,"antigravity":null}'
OUT="$(run claude)"
check "빈 값 → claude 옵션 없음" "$([ -z "$(argline claude)" ] && echo 1)"
check "빈 값 안내" "$(printf '%s' "$OUT" | grep -q '옵션 없음(모두 내 기본값)' && echo 1)"
run codex --continue >/dev/null
check "빈 값 → codex 이어하기는 resume --last만" "$([ "$(argline codex)" = "resume --last" ] && echo 1)"
run agy >/dev/null
check "빈 값 → agy 옵션 없음" "$([ -z "$(argline agy)" ] && echo 1)"
resp '{"claudeCode":"opus","claudeCodeEffort":null,"codex":null,"codexEffort":"low","antigravity":null}'
run claude >/dev/null; run codex >/dev/null
check "모델만 → --model만" "$([ "$(argline claude)" = "--model opus" ] && echo 1)"
check "노력치만 → -c만" "$([ "$(argline codex)" = '-c model_reasoning_effort="low"' ] && echo 1)"

# ---- 에이전트 고르기 ----
run >/dev/null
check "생략 → 웹에 등록된 내 에이전트(codex)" "$(grep -qx 'CARD=' "$TMP/args-codex" && [ "$(argline codex)" = '-c model_reasoning_effort="low"' ] && echo 1)"
check "내 에이전트를 models.json에 기억" "$(python3 -c 'import json,sys; print(1 if json.load(open(sys.argv[1])).get("agent")=="codex" else 0)' "$R/.teamai/models.json")"
printf '{"serverUrl":"http://127.0.0.1:%s","agent":"antigravity"}' "$PORT" > "$R/.teamai/local.json"
rm -f "$TMP/args-agy"; run >/dev/null
check "생략 → local.json agent 먼저" "$([ -f "$TMP/args-agy" ] && echo 1)"
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > "$R/.teamai/local.json"
rm -f "$TMP/args-claude"; (cd "$R" && TEAMAI_AGENT=claude PATH="$BIN:$SYS_PATH" bash .teamai/run.sh >/dev/null 2>&1)
check "생략 → TEAMAI_AGENT 먼저" "$([ -f "$TMP/args-claude" ] && echo 1)"

# 서버도 기억도 없으면 하나만 깔린 AI, 여럿이면 안내
R2="$TMP/repo2"; mkdir -p "$R2/.teamai"; git -C "$R2" init -q -b main
cp -R "$SRC/hooks" "$R2/.teamai/"; cp "$SRC/run.sh" "$R2/.teamai/run.sh"
ONLY="$TMP/only"; mkdir -p "$ONLY"; cp "$BIN/agy" "$ONLY/agy"
rm -f "$TMP/args-agy"; (cd "$R2" && PATH="$ONLY:$SYS_PATH" bash .teamai/run.sh >/dev/null 2>&1)
check "하나만 깔림 → 그것으로" "$([ -f "$TMP/args-agy" ] && echo 1)"
OUT="$(cd "$R2" && PATH="$BIN:$SYS_PATH" bash .teamai/run.sh 2>&1)"; RC=$?
check "여럿 깔림·모름 → 종료 2와 안내" "$([ "$RC" = 2 ] && printf '%s' "$OUT" | grep -q 'claude·codex·agy 중 하나' && echo 1)"
OUT="$(cd "$R2" && PATH="$ONLY:$SYS_PATH" bash .teamai/run.sh codex 2>&1)"; RC=$?
check "없는 AI → 종료 2와 안내" "$([ "$RC" = 2 ] && printf '%s' "$OUT" | grep -q 'codex 명령을 찾지 못했어요' && echo 1)"

# ---- 서버 꺼짐: 마지막으로 받은 값 ----
resp '{"claudeCode":"haiku","claudeCodeEffort":"medium"}'
run claude >/dev/null
kill $SERVER_PID 2>/dev/null; wait $SERVER_PID 2>/dev/null
START=$(date +%s)
OUT="$(run claude)"
END=$(date +%s)
check "서버 꺼짐 → 마지막 값으로 실행" "$([ "$(argline claude)" = "--model haiku --effort medium" ] && echo 1)"
check "서버 꺼짐 안내" "$(printf '%s' "$OUT" | grep -q '마지막으로 받은 값' && echo 1)"
check "서버 꺼짐 → 오래 기다리지 않음(5초 안)" "$([ $((END - START)) -le 5 ] && echo 1)"
rm -f "$R/.teamai/models.json"
run claude >/dev/null
check "받은 값도 없으면 옵션 없이" "$([ -z "$(argline claude)" ] && echo 1)"

exit $FAIL
