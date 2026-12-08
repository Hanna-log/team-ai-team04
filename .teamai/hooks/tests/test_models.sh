#!/usr/bin/env bash
# 웹 내 설정의 AI별 작업 모델 시험(가짜 서버·가짜 claude/codex/agy, 실제 AI를 부르지 않음): bash .teamai/hooks/tests/test_models.sh
# 이 프로젝트 설정에만 넣기, 다른 키 보존, 비우면 아무것도 안 쓰기, team-ai가 넣은 값만 지우기, 커밋된 파일 건드리지 않기,
# 서버 꺼짐(지난 값 유지), 요약 --model/-m 붙이기를 본다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL TEAMAI_AGY_MODEL
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
LIB="$HOOKS/lib.py"
TMP="$(mktemp -d)"
# 이 컴퓨터의 전역 git 설정(전역 gitignore 등)과 떼어 놓는다.
: > "$TMP/gitconfig"
export GIT_CONFIG_GLOBAL="$TMP/gitconfig" GIT_CONFIG_NOSYSTEM=1
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
jq_() { python3 -c "import json,sys; d=json.load(open(sys.argv[2], encoding='utf-8')); print(1 if eval(sys.argv[1]) else 0)" "$1" "$2" 2>/dev/null || echo 0; }

new_repo() { # $1 = 폴더
  rm -rf "$1"; mkdir -p "$1"
  git -C "$1" init -q -b main
  printf '.teamai/models.json\n' > "$1/.gitignore"  # 키트가 넣는 .gitignore 줄
  git -C "$1" add .gitignore
  git -C "$1" -c user.email=t@t -c user.name=t commit -q -m init
}
save() { printf '%s' "$2" | python3 "$LIB" save-models "$1"; }
SETTINGS=.claude/settings.local.json
CODEX=.codex/config.toml

# ---- Claude Code: .claude/settings.local.json ----
R="$TMP/claude"; new_repo "$R"
mkdir -p "$R/.claude"
cat > "$R/$SETTINGS" <<'JSON'
{
  "permissions": {"allow": ["Bash(npm *)"]},
  "hooks": {"Stop": [{"hooks": [{"type": "command", "command": "echo hi"}]}]},
  "env": {"FOO": "1"}
}
JSON
save "$R" '{"claudeCode":"sonnet","codex":null,"antigravity":null}'
check "Claude: model만 넣음" "$(jq_ 'd["model"]=="sonnet"' "$R/$SETTINGS")"
check "Claude: 권한·훅·env 보존" "$(jq_ 'd["permissions"]=={"allow":["Bash(npm *)"]} and d["hooks"]["Stop"][0]["hooks"][0]["command"]=="echo hi" and d["env"]=={"FOO":"1"}' "$R/$SETTINGS")"
check "Codex 비움 → config.toml 안 만듦" "$([ ! -e "$R/$CODEX" ] && echo 1)"

save "$R" '{"claudeCode":"claude-opus-5-5[1m]"}'
check "Claude: 값 바꾸기(전체 ID)" "$(jq_ 'd["model"]=="claude-opus-5-5[1m]"' "$R/$SETTINGS")"

save "$R" '{"claudeCode":""}'
check "Claude: 비우면 team-ai가 넣은 model만 지움" "$(jq_ '"model" not in d and d["env"]=={"FOO":"1"} and "permissions" in d and "hooks" in d' "$R/$SETTINGS")"
check "기록 정리(applied 비움)" "$(jq_ '"claude" not in d["applied"]' "$R/.teamai/models.json")"

# 팀원이 직접 넣어 둔 값: 웹 값으로 바꿨다가 비우면 원래 값으로 되돌린다.
python3 - "$R/$SETTINGS" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["model"] = "haiku"; json.dump(d, open(p, "w"), indent=2)
PY
save "$R" '{"claudeCode":null}'
check "직접 넣은 값 + 웹 비움 → 그대로" "$(jq_ 'd["model"]=="haiku"' "$R/$SETTINGS")"
save "$R" '{"claudeCode":"opus"}'
check "직접 넣은 값 + 웹 값 → 웹 값" "$(jq_ 'd["model"]=="opus"' "$R/$SETTINGS")"
save "$R" '{"claudeCode":null}'
check "웹 비움 → 직접 넣었던 값으로 되돌림" "$(jq_ 'd["model"]=="haiku"' "$R/$SETTINGS")"

# team-ai가 넣은 뒤 손으로 바꾼 값은 팀원 것: 웹을 비워도 지우지 않는다.
save "$R" '{"claudeCode":"sonnet"}'
python3 - "$R/$SETTINGS" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["model"] = "opusplan"; json.dump(d, open(p, "w"), indent=2)
PY
save "$R" '{"claudeCode":null}'
check "넣은 뒤 손으로 바꾼 값 → 비워도 그대로" "$(jq_ 'd["model"]=="opusplan"' "$R/$SETTINGS")"

# 파일이 없을 때: 비우면 만들지 않고, 값이 있으면 만들고 커밋되지 않게 하며, 비우면 만든 파일을 지운다.
R="$TMP/fresh"; new_repo "$R"
save "$R" '{"claudeCode":null,"codex":null,"antigravity":null}'
check "모두 비움 → 아무 파일도 안 만듦" "$([ ! -e "$R/.claude" ] && [ ! -e "$R/.codex" ] && echo 1)"
check "모두 비움 → git status 깨끗" "$([ -z "$(git -C "$R" status --porcelain)" ] && echo 1)"
save "$R" '{"claudeCode":"sonnet","codex":"gpt-test-1"}'
check "새 settings.local.json에 model만" "$(jq_ 'd=={"model":"sonnet"}' "$R/$SETTINGS")"
check "새 config.toml에 model 한 줄" "$([ "$(cat "$R/$CODEX")" = 'model = "gpt-test-1"' ] && echo 1)"
check "만든 파일은 .git/info/exclude로 커밋 안 됨" "$([ -z "$(git -C "$R" status --porcelain)" ] && grep -qx '/.claude/settings.local.json' "$R/.git/info/exclude" && echo 1)"
save "$R" '{"claudeCode":"","codex":""}'
check "비우면 team-ai가 만든 파일 지움" "$([ ! -e "$R/$SETTINGS" ] && [ ! -e "$R/$CODEX" ] && echo 1)"

# 못 읽는 JSON·커밋된 파일은 건드리지 않는다.
R="$TMP/broken"; new_repo "$R"; mkdir -p "$R/.claude"
printf '{ broken' > "$R/$SETTINGS"
save "$R" '{"claudeCode":"sonnet"}'
check "깨진 settings.local.json 그대로" "$([ "$(cat "$R/$SETTINGS")" = '{ broken' ] && echo 1)"
check "깨짐 메모" "$(jq_ 'd["notes"]["claude"]=="broken"' "$R/.teamai/models.json")"

R="$TMP/tracked"; new_repo "$R"; mkdir -p "$R/.codex"
printf '[features]\nx = true\n' > "$R/$CODEX"
git -C "$R" add -f "$CODEX" && git -C "$R" -c user.email=t@t -c user.name=t commit -q -m codex
save "$R" '{"codex":"gpt-test-1"}'
check "커밋된 .codex/config.toml은 건드리지 않음" "$([ -z "$(git -C "$R" status --porcelain)" ] && echo 1)"
check "커밋됨 메모·요약용 값은 저장" "$(jq_ 'd["notes"]["codex"]=="tracked" and d["values"]["codex"]=="gpt-test-1"' "$R/.teamai/models.json")"
check "setup 안내 문구" "$(python3 "$LIB" models-report "$R" | grep -q 'Codex gpt-test-1·노력치 내 기본값(커밋된 파일이라 건드리지 않음)' && echo 1)"

# ---- Codex: .codex/config.toml ----
R="$TMP/codex"; new_repo "$R"; mkdir -p "$R/.codex"
cat > "$R/$CODEX" <<'TOML'
# 팀 설정
approval_policy = "on-request"

[profiles.fast]
model = "gpt-fast"

[mcp_servers.docs]
command = "docs-mcp"
TOML
cp "$R/$CODEX" "$TMP/codex-orig.toml"
save "$R" '{"codex":"gpt-test-2"}'
check "Codex: 맨 위에 model 한 줄 넣음" "$([ "$(head -n1 "$R/$CODEX")" = 'model = "gpt-test-2"' ] && echo 1)"
check "Codex: 다른 줄·표는 글자 그대로" "$([ "$(tail -n +2 "$R/$CODEX")" = "$(cat "$TMP/codex-orig.toml")" ] && echo 1)"
check "Codex: 표 안의 model은 안 건드림" "$(grep -qx 'model = "gpt-fast"' "$R/$CODEX" && echo 1)"
if python3 -c 'import tomllib' 2>/dev/null; then
  check "Codex: TOML로 읽힘" "$(python3 -c 'import tomllib,sys; d=tomllib.load(open(sys.argv[1],"rb")); print(1 if d["model"]=="gpt-test-2" and d["profiles"]["fast"]["model"]=="gpt-fast" else 0)' "$R/$CODEX")"
fi
save "$R" '{"codex":null}'
check "Codex: 비우면 원래 파일 그대로" "$(cmp -s "$R/$CODEX" "$TMP/codex-orig.toml" && echo 1)"

# 팀원이 직접 넣은 model 줄은 웹 값으로 바꿨다가 비우면 되돌린다.
printf "model = 'my-own' # 내 값\n[x]\ny = 1\n" > "$R/$CODEX"
save "$R" '{"codex":"gpt-test-3"}'
check "Codex: 직접 넣은 줄 → 웹 값" "$([ "$(head -n1 "$R/$CODEX")" = 'model = "gpt-test-3"' ] && echo 1)"
save "$R" '{"codex":""}'
check "Codex: 비우면 직접 넣었던 값" "$([ "$(head -n1 "$R/$CODEX")" = 'model = "my-own"' ] && [ "$(tail -n1 "$R/$CODEX")" = 'y = 1' ] && echo 1)"

# ---- 노력치: 모델과 같은 규칙(웹 우선, 비우면 아무것도 안 씀, team-ai 값만 지움) ----
R="$TMP/effort"; new_repo "$R"; mkdir -p "$R/.claude" "$R/.codex"
printf '{"permissions":{"allow":["Read"]},"effortLevel":"low"}\n' > "$R/$SETTINGS"
printf 'approval_policy = "never"\n[x]\ny = 1\n' > "$R/$CODEX"
cp "$R/$CODEX" "$TMP/effort-orig.toml"
save "$R" '{"claudeCode":null,"claudeCodeEffort":null,"codex":null,"codexEffort":null}'
check "노력치 비움 → 직접 넣은 effortLevel 그대로" "$(jq_ 'd["effortLevel"]=="low" and "model" not in d' "$R/$SETTINGS")"
check "노력치 비움 → config.toml 그대로" "$(cmp -s "$R/$CODEX" "$TMP/effort-orig.toml" && echo 1)"
save "$R" '{"claudeCode":"opus","claudeCodeEffort":"xhigh","codex":"gpt-6-luna","codexEffort":"max"}'
check "Claude effortLevel·model 함께, 다른 키 보존" "$(jq_ 'd=={"permissions":{"allow":["Read"]},"effortLevel":"xhigh","model":"opus"}' "$R/$SETTINGS")"
check "Codex 맨 위 model_reasoning_effort·model" "$(grep -qx 'model_reasoning_effort = "max"' "$R/$CODEX" && grep -qx 'model = "gpt-6-luna"' "$R/$CODEX" && [ "$(tail -n 3 "$R/$CODEX")" = "$(cat "$TMP/effort-orig.toml")" ] && echo 1)"
if python3 -c 'import tomllib' 2>/dev/null; then
  check "Codex: TOML로 읽힘(맨 위 키)" "$(python3 -c 'import tomllib,sys; d=tomllib.load(open(sys.argv[1],"rb")); print(1 if d["model_reasoning_effort"]=="max" and d["model"]=="gpt-6-luna" and d["x"]=={"y":1} else 0)' "$R/$CODEX")"
fi
# 손으로 바꿔도 웹 값이 있으면 다음 반영 때 웹 값으로 맞춘다(웹 우선).
python3 - "$R/$SETTINGS" <<'PY2'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["effortLevel"] = "medium"; json.dump(d, open(p, "w"), indent=2)
PY2
save "$R" '{"claudeCode":"opus","claudeCodeEffort":"xhigh","codex":"gpt-6-luna","codexEffort":"max"}'
check "웹 값이 있으면 손으로 바꾼 노력치를 덮어씀" "$(jq_ 'd["effortLevel"]=="xhigh"' "$R/$SETTINGS")"
save "$R" '{"claudeCode":"opus","claudeCodeEffort":null,"codex":"gpt-6-luna","codexEffort":null}'
# 덮어쓴 손 값(medium)이 팀원의 마지막 값이라 비우면 그 값으로 되돌린다.
check "노력치만 비우면 팀원의 마지막 effortLevel로 되돌리고 model은 그대로" "$(jq_ 'd["effortLevel"]=="medium" and d["model"]=="opus"' "$R/$SETTINGS")"
check "Codex 노력치만 비우면 그 줄만 지움" "$(! grep -q model_reasoning_effort "$R/$CODEX" && grep -qx 'model = "gpt-6-luna"' "$R/$CODEX" && echo 1)"
save "$R" '{}'
check "모두 비우면 team-ai 값만 빠짐" "$(cmp -s "$R/$CODEX" "$TMP/effort-orig.toml" && jq_ 'd=={"permissions":{"allow":["Read"]},"effortLevel":"medium"}' "$R/$SETTINGS")"

# 노력치만 골라 새 파일을 만들고, 모델을 더했다가 모두 비우면 만든 파일을 지운다.
R="$TMP/effort-fresh"; new_repo "$R"
save "$R" '{"claudeCodeEffort":"high","codexEffort":"low"}'
check "노력치만 → 새 파일에 그 키만" "$(jq_ 'd=={"effortLevel":"high"}' "$R/$SETTINGS")"
save "$R" '{"claudeCode":"sonnet","claudeCodeEffort":"high","codex":"gpt-6-sol","codexEffort":"low"}'
save "$R" '{}'
check "모두 비우면 team-ai가 만든 파일 지움" "$([ ! -e "$R/$SETTINGS" ] && [ ! -e "$R/$CODEX" ] && echo 1)"
check "git status 깨끗" "$([ -z "$(git -C "$R" status --porcelain)" ] && echo 1)"
save "$R" '{"claudeCodeEffort":"High; rm"}'
check "모양이 틀린 노력치는 비움으로 봄" "$([ ! -e "$R/$SETTINGS" ] && echo 1)"

# ---- 틀린 응답은 아무것도 바꾸지 않는다 ----
R="$TMP/bad"; new_repo "$R"
save "$R" '{"claudeCode":"sonnet"}'
cp "$R/.teamai/models.json" "$TMP/models-before.json"
save "$R" 'not json'
save "$R" '[1,2]'
check "틀린 응답 → models.json·설정 그대로" "$(cmp -s "$R/.teamai/models.json" "$TMP/models-before.json" && jq_ 'd["model"]=="sonnet"' "$R/$SETTINGS")"
save "$R" '{"claudeCode":"sonnet\"; rm -rf /"}'
check "모양이 틀린 값은 비움으로 봄(설정 파일을 깨뜨리지 않음)" "$( { [ ! -e "$R/$SETTINGS" ] || [ "$(jq_ '"model" not in d' "$R/$SETTINGS")" = 1 ]; } && ! grep -rq 'rm -rf' "$R/.claude" "$R/.teamai/models.json" 2>/dev/null && echo 1)"

# ---- 요약: 값이 있을 때만 --model / -m ----
printf '%s\n' '{"type":"user","message":{"role":"user","content":"로그인 고쳐 줘"}}' \
  '{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"고쳤습니다."}]}}' > "$TMP/t.jsonl"
cat > "$TMP/fake" <<'SH'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$FAKE_ARGS"
out=""; prev=""
for a in "$@"; do if [ "$prev" = "-o" ]; then out="$a"; fi; prev="$a"; done
if [ -n "$out" ]; then printf '%s' '{"headline":"로그인 고침","status":"done"}' > "$out"; fi
printf '%s' '{"type":"result","structured_output":{"headline":"로그인 고침","status":"done"}}'
SH
chmod +x "$TMP/fake"
export FAKE_ARGS="$TMP/args"
has_pair() { python3 -c 'import sys; a=open(sys.argv[1]).read().split("\n"); print(1 if any(a[i]==sys.argv[2] and a[i+1]==sys.argv[3] for i in range(len(a)-1)) else 0)' "$FAKE_ARGS" "$1" "$2"; }

R="$TMP/sum"; new_repo "$R"
python3 "$LIB" summarize "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Claude 요약: 비우면 --model·--effort 없음" "$( { grep -qx -- '--model' "$FAKE_ARGS" || grep -qx -- '--effort' "$FAKE_ARGS"; } || echo 1)"
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex 요약: 비우면 -m·-c 없음" "$( { grep -qx -- '-m' "$FAKE_ARGS" || grep -qx -- '-c' "$FAKE_ARGS"; } || echo 1)"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 비우면 --model 없음" "$(grep -qx -- '--model' "$FAKE_ARGS" || echo 1)"

save "$R" '{"claudeCode":"sonnet","claudeCodeEffort":"high","codex":"gpt-test-4","codexEffort":"xhigh","antigravity":"gemini-test-low"}'
OUT="$(python3 "$LIB" summarize "$TMP/fake" "$TMP/t.jsonl" "$R")"
check "Claude 요약: --model sonnet" "$(has_pair --model sonnet)"
check "Claude 요약: --effort high" "$(has_pair --effort high)"
check "Claude 요약: 결과는 그대로" "$(printf '%s' "$OUT" | grep -q '로그인 고침' && echo 1)"
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex 요약: -m gpt-test-4" "$(has_pair -m gpt-test-4)"
check "Codex 요약: -c model_reasoning_effort" "$(has_pair -c 'model_reasoning_effort="xhigh"')"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 웹 값 --model" "$(has_pair --model gemini-test-low)"
printf '{"summaryModel":"gemini-local"}' > "$R/.teamai/local.json"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 웹 값이 summaryModel보다 먼저" "$(has_pair --model gemini-test-low)"
TEAMAI_AGY_MODEL=gemini-env python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: TEAMAI_AGY_MODEL이 가장 먼저" "$(has_pair --model gemini-env)"
save "$R" '{"claudeCode":"sonnet","codex":"gpt-test-4","antigravity":null}'
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 웹 비우면 summaryModel" "$(has_pair --model gemini-local)"

# ---- parse 11번째 줄: 세션 시작·끝에만 모델 받기 ----
printf '{}' > "$TMP/local.json"
p11() { printf '%s' "$2" | python3 "$LIB" parse "$1" "$TMP/fresh" "$TMP/local.json" | sed -n 11p; }
check "SessionStart → 모델 받기" "$([ "$(p11 SessionStart '{"session_id":"s1","hook_event_name":"SessionStart"}')" = 1 ] && echo 1)"
check "Stop → 모델 받기" "$([ "$(p11 Stop '{"session_id":"s1","hook_event_name":"Stop"}')" = 1 ] && echo 1)"
check "PostToolUse → 안 받음" "$([ "$(p11 PostToolUse '{"session_id":"s1","hook_event_name":"PostToolUse","tool_name":"Read"}')" = 0 ] && echo 1)"

# ---- send.sh 끝까지: 가짜 서버에서 받아 반영, 서버가 꺼지면 그대로 ----
cat > "$TMP/server.py" <<'PY'
import http.server, sys, os
models = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
        self.wfile.write(b'{"accepted":1}')
    def do_GET(self):
        if self.path == "/api/me/models" and self.headers.get("Authorization") == "Bearer tai_m_test":
            body = open(models, "rb").read()
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
printf '%s' '{"claudeCode":"sonnet","codex":null,"antigravity":null}' > "$TMP/models-resp.json"
python3 "$TMP/server.py" "$TMP/models-resp.json" > "$TMP/port" &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null; rm -rf "$TMP"' EXIT
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"

R="$TMP/e2e"; new_repo "$R"
mkdir -p "$R/.teamai" "$R/.claude"
cp -R "$HOOKS" "$R/.teamai/"
printf 'tai_m_test\n' > "$R/.teamai/key"
printf '{"serverUrl":"http://127.0.0.1:%s","summary":false}' "$PORT" > "$R/.teamai/local.json"
printf '{"permissions":{"allow":["Read"]}}\n' > "$R/$SETTINGS"
start() { printf '{"session_id":"e1","hook_event_name":"SessionStart","source":"startup"}' \
  | CLAUDE_PROJECT_DIR="$R" bash "$R/.teamai/hooks/send.sh" SessionStart >/dev/null 2>&1; }
wait_for() { for _ in $(seq 50); do if [ "$(jq_ "$1" "$2")" = 1 ]; then echo 1; return; fi; sleep 0.1; done; echo 0; }
start
check "send.sh SessionStart → settings.local.json model 반영" "$(wait_for 'd.get("model")=="sonnet" and d["permissions"]=={"allow":["Read"]}' "$R/$SETTINGS")"

kill $SERVER_PID 2>/dev/null; wait $SERVER_PID 2>/dev/null
start
sleep 1
check "서버 꺼짐 → 지난 값 그대로(세션 안 막음)" "$(jq_ 'd.get("model")=="sonnet"' "$R/$SETTINGS")"

exit $FAIL
