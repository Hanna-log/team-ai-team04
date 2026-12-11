#!/usr/bin/env bash
# 작업 모델·요약 모델 분리 시험(가짜 서버·가짜 claude/codex/agy, 실제 AI를 부르지 않음): bash .teamai/hooks/tests/test_models.sh
# 웹 모델 값을 작업 설정 파일에 쓰지 않기, 웹 'AI별 요약 모델' 값이 요약 모델이 되기, 기본값(Claude haiku)·바꾸기 명령,
# 요약에 노력치를 쓰지 않기, 웹과 대화 중 명령 중 마지막에 바꾼 값이 남기를 본다.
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
  printf '.teamai/models.json\n.teamai/local.json\n' > "$1/.gitignore"  # 키트가 넣는 .gitignore 줄
  git -C "$1" add .gitignore
  git -C "$1" -c user.email=t@t -c user.name=t commit -q -m init
}
save() { printf '%s' "$2" | python3 "$LIB" save-models "$1"; }
SETTINGS=.claude/settings.local.json
CODEX=.codex/config.toml

# ---- 웹 모델 값을 작업 설정 파일에 쓰지 않는다 ----
R="$TMP/work"; new_repo "$R"; mkdir -p "$R/.claude" "$R/.codex"
printf '{"permissions":{"allow":["Read"]},"model":"opus"}\n' > "$R/$SETTINGS"
printf 'approval_policy = "never"\n' > "$R/$CODEX"
cp "$R/$SETTINGS" "$TMP/s-orig"; cp "$R/$CODEX" "$TMP/c-orig"
save "$R" '{"claudeCode":"sonnet","claudeCodeEffort":"high","codex":"gpt-test-1","codexEffort":"xhigh","antigravity":"gemini-test-low"}'
check "settings.local.json 그대로(내가 고른 작업 모델 유지)" "$(cmp -s "$R/$SETTINGS" "$TMP/s-orig" && echo 1)"
check ".codex/config.toml 그대로" "$(cmp -s "$R/$CODEX" "$TMP/c-orig" && echo 1)"
check "받은 값은 models.json에만" "$(jq_ 'd["values"]["claude"]=="sonnet"' "$R/.teamai/models.json")"
R="$TMP/fresh"; new_repo "$R"
save "$R" '{"claudeCode":"sonnet","codex":"gpt-test-1"}'
check "설정 파일이 없으면 만들지 않음" "$([ ! -e "$R/.claude" ] && [ ! -e "$R/.codex" ] && echo 1)"
check "git status 깨끗" "$([ -z "$(git -C "$R" status --porcelain)" ] && echo 1)"
cp "$R/.teamai/models.json" "$TMP/models-before.json"
save "$R" 'not json'; save "$R" '[1,2]'
check "틀린 응답 → models.json 그대로" "$(cmp -s "$R/.teamai/models.json" "$TMP/models-before.json" && echo 1)"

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
# 웹 값이 비어 있으면 가벼운 기본 모델로 요약한다.
save "$R" '{"claudeCode":null,"codex":null,"antigravity":null}'
OUT="$(python3 "$LIB" summarize "$TMP/fake" "$TMP/t.jsonl" "$R")"
check "Claude 요약: 기본 --model haiku" "$(has_pair --model haiku)"
check "Claude 요약: 결과는 그대로" "$(printf '%s' "$OUT" | grep -q '로그인 고침' && echo 1)"
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex 요약: 기본 -m gpt-6-luna" "$(has_pair -m gpt-6-luna)"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 기본 gemini-4-hydrogen-low" "$(has_pair --model gemini-4-hydrogen-low)"
# 웹 'AI별 요약 모델'에서 고른 값이 요약 모델이 된다. 노력치 칸은 요약에 쓰지 않는다.
save "$R" '{"claudeCode":"opus","claudeCodeEffort":"high","codex":"gpt-test-4","codexEffort":"xhigh","antigravity":"gemini-test-low"}'
python3 "$LIB" summarize "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Claude 요약: 웹 값 --model opus" "$(has_pair --model opus)"
check "Claude 요약: --effort 없음" "$(grep -qx -- '--effort' "$FAKE_ARGS" || echo 1)"
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex 요약: 웹 값 -m gpt-test-4" "$(has_pair -m gpt-test-4)"
check "Codex 요약: 노력치 low(웹 xhigh 안 씀)" "$(has_pair -c 'model_reasoning_effort="low"')"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약: 웹 값 gemini-test-low" "$(has_pair --model gemini-test-low)"
check "작업 설정 파일은 여전히 안 만듦" "$([ ! -e "$R/.claude" ] && [ ! -e "$R/.codex" ] && echo 1)"

# ---- 요약 모델 바꾸기(대화 중 /teamai-summary-model) ----
SM() { python3 "$LIB" summary-model "$R" "$@"; }
printf '{"serverUrl":"http://x","summary":true}' > "$R/.teamai/local.json"
check "보기: 기본 haiku" "$(SM claude "" | grep -qx 'team-ai Claude Code 요약 모델: haiku' && echo 1)"
SM claude sonnet >/dev/null
python3 "$LIB" summarize "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "바꾸면 다음 요약부터 --model sonnet" "$(has_pair --model sonnet)"
check "local.json 다른 칸 보존" "$(jq_ 'd["serverUrl"]=="http://x" and d["summary"] is True and d["summaryModels"]=={"claude":"sonnet"}' "$R/.teamai/local.json")"
check "작업 설정 파일은 안 만듦" "$([ ! -e "$R/.claude" ] && echo 1)"
SM codex gpt-mini-test >/dev/null
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex 요약 모델 -m" "$(has_pair -m gpt-mini-test)"
SM agy gemini-local >/dev/null
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy 요약 모델 --model" "$(has_pair --model gemini-local)"
TEAMAI_AGY_MODEL=gemini-env python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy: TEAMAI_AGY_MODEL이 가장 먼저" "$(has_pair --model gemini-env)"
OUT="$(SM claude 'bad;rm -rf /')"; RC=$?
check "모양이 틀린 이름은 거절, 값 그대로" "$([ "$RC" = 2 ] && jq_ 'd["summaryModels"]["claude"]=="sonnet"' "$R/.teamai/local.json")"
SM claude default >/dev/null; SM codex 기본 >/dev/null
python3 "$LIB" summarize-codex "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "Codex default → 다시 gpt-6-luna" "$(has_pair -m gpt-6-luna)"
check "default → 기본값으로(칸 지움)" "$(jq_ 'd["summaryModels"]=={"antigravity":"gemini-local"}' "$R/.teamai/local.json")"
SM agy default >/dev/null
check "모두 기본값이면 summaryModels 칸 없음" "$(jq_ '"summaryModels" not in d and d["serverUrl"]=="http://x"' "$R/.teamai/local.json")"
printf '{"summaryModel":"gemini-old"}' > "$R/.teamai/local.json"
python3 "$LIB" summarize-agy "$TMP/fake" "$TMP/t.jsonl" "$R" >/dev/null
check "agy: 옛 summaryModel도 읽음" "$(has_pair --model gemini-old)"
OUT="$(SM gemini x)"; RC=$?
check "모르는 AI 이름 → 안내" "$([ "$RC" = 2 ] && printf '%s' "$OUT" | grep -q 'claude·codex·agy' && echo 1)"
check "setup 안내 문구" "$(python3 "$LIB" models-report "$R" | grep -qx 'Claude Code haiku, Codex gpt-6-luna, Antigravity gemini-old' && echo 1)"
# 래퍼 스크립트(슬래시 명령이 부르는 것)
W="$TMP/wrap"; new_repo "$W"; mkdir -p "$W/.teamai"; cp -R "$HOOKS" "$W/.teamai/"
check "summary-model.sh: AI 생략 → Claude" "$(bash "$W/.teamai/hooks/summary-model.sh" opus | grep -q '^team-ai Claude Code 요약 모델: opus' && jq_ 'd["summaryModels"]=={"claude":"opus"}' "$W/.teamai/local.json")"
check "summary-model.sh: 하위 폴더에서도 저장소 맨 위" "$(mkdir -p "$W/sub" && cd "$W/sub" && bash ../.teamai/hooks/summary-model.sh | grep -q 'opus' && echo 1)"

# ---- 요약 횟수 바꾸기(대화 중 /teamai-summary-frequency) ----
check "summary-frequency.sh: 기본은 답변마다" "$(bash "$W/.teamai/hooks/summary-frequency.sh" | grep -qx 'team-ai 요약 횟수: 답변마다·세션 끝(기본)' && echo 1)"
check "summary-frequency.sh: minimal 저장, 모델 칸 보존" "$(cd "$W/sub" && bash ../.teamai/hooks/summary-frequency.sh minimal | grep -q '^team-ai 요약 횟수: 최소' && jq_ 'd["summaryFrequency"]=="minimal" and d["summaryModels"]=={"claude":"opus"}' "$W/.teamai/local.json")"
check "우리말 줄이기도 받음" "$(bash "$W/.teamai/hooks/summary-frequency.sh" 줄이기 >/dev/null && jq_ 'd["summaryFrequency"]=="reduced"' "$W/.teamai/local.json")"
OUT="$(bash "$W/.teamai/hooks/summary-frequency.sh" sometimes)"; RC=$?
check "모르는 값 → 안내, 값 그대로" "$([ "$RC" = 2 ] && printf '%s' "$OUT" | grep -q 'every(답변마다)' && jq_ 'd["summaryFrequency"]=="reduced"' "$W/.teamai/local.json")"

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
    def do_PUT(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if self.path == "/api/me/models" and self.headers.get("Authorization") == "Bearer tai_m_test":
            open(models, "wb").write(body)
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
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
check "send.sh SessionStart → 작업 설정 파일 그대로" "$(sleep 1; jq_ 'd=={"permissions":{"allow":["Read"]}}' "$R/$SETTINGS")"
check "send.sh SessionStart → 받은 값은 models.json에" "$(wait_for 'd["values"]["claude"]=="sonnet"' "$R/.teamai/models.json")"
check "웹 요약 모델을 이 컴퓨터 요약 모델로" "$(wait_for 'd["summaryModels"]=={"claude":"sonnet"}' "$R/.teamai/local.json")"

# 대화 중 명령으로 바꾸면 웹(서버)에도 올린다.
OUT="$(python3 "$LIB" summary-model "$R" claude opus)"
check "명령 → 웹에도 반영" "$(printf '%s' "$OUT" | grep -q '웹 내 설정에도 반영' && jq_ 'd["claudeCode"]=="opus"' "$TMP/models-resp.json")"
# 웹에서 다시 바꾸면 다음 기록 때 받아 온다(마지막에 바꾼 값).
printf '%s' '{"claudeCode":"haiku","codex":null,"antigravity":null}' > "$TMP/models-resp.json"
start
check "웹에서 바꾼 값 받아 옴" "$(wait_for 'd["summaryModels"]=={"claude":"haiku"}' "$R/.teamai/local.json")"
# 서버에 못 올린 명령 값(웹은 그 뒤로 안 바뀜)은 다음 기록 때 올린다.
python3 - "$R/.teamai/local.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["summaryModels"] = {"claude": "sonnet"}; json.dump(d, open(sys.argv[1], "w"))
PY
start
check "못 올린 명령 값은 다음 기록 때 올림" "$(wait_for 'd["claudeCode"]=="sonnet"' "$TMP/models-resp.json")"
check "올린 뒤에도 이 컴퓨터 값 유지" "$(jq_ 'd["summaryModels"]=={"claude":"sonnet"}' "$R/.teamai/local.json")"

# 요약 횟수도 마지막에 바꾼 값: 웹 값 받기 → 명령으로 바꾸면 웹에 올림 → 웹에서 다시 바꾸면 받아 옴.
printf '%s' '{"claudeCode":"sonnet","codex":null,"antigravity":null,"summaryFrequency":"reduced"}' > "$TMP/models-resp.json"
start
check "웹 요약 횟수 받아 옴" "$(wait_for 'd["summaryFrequency"]=="reduced"' "$R/.teamai/local.json")"
OUT="$(python3 "$LIB" summary-frequency "$R" minimal)"
check "횟수 명령 → 웹에도 반영(모델 칸 그대로)" "$(printf '%s' "$OUT" | grep -q '웹 내 설정에도 반영' && jq_ 'd["summaryFrequency"]=="minimal" and d["claudeCode"]=="sonnet"' "$TMP/models-resp.json")"
start
check "올린 뒤 다음 기록에도 minimal 유지" "$(sleep 1; jq_ 'd["summaryFrequency"]=="minimal"' "$R/.teamai/local.json")"
printf '%s' '{"claudeCode":"sonnet","codex":null,"antigravity":null,"summaryFrequency":"every"}' > "$TMP/models-resp.json"
start
check "웹에서 바꾼 횟수 받아 옴" "$(wait_for 'd["summaryFrequency"]=="every"' "$R/.teamai/local.json")"

kill $SERVER_PID 2>/dev/null; wait $SERVER_PID 2>/dev/null
start
sleep 1
check "서버 꺼짐 → 세션 안 막고 설정 그대로" "$(jq_ 'd=={"permissions":{"allow":["Read"]}}' "$R/$SETTINGS")"

exit $FAIL
