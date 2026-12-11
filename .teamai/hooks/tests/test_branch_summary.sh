#!/usr/bin/env bash
# 한 대화창에서 브랜치를 오갈 때 브랜치별로 요약을 나누고, 돌아오면 이어 붙이고, 요약 횟수를 줄이는지 시험한다.
# 실제 AI·서버 대신 가짜 claude와 가짜 서버를 쓴다: bash .teamai/hooks/tests/test_branch_summary.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
SERVER_PID=""
trap '[ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }
line() { sed -n "${1}p"; }

R="$TMP/repo"
mkdir -p "$R"
git -C "$R" init -q -b main
git -C "$R" -c user.email=t@t -c user.name=t commit -q --allow-empty -m init
printf '{"agent": "claude-code"}\n' > "$TMP/local.json"
# 아래 시험은 요약 횟수 '줄이기'(reduced) 기준이다. 기본값 every(답변 끝마다)는 맨 끝에서 따로 본다.
mkdir -p "$R/.teamai"
printf '{"summaryFrequency": "reduced"}\n' > "$R/.teamai/local.json"
T="$TMP/t.jsonl"
: > "$T"
say() { # 팀원 말 한 줄과 에이전트 답 한 줄을 대화 기록에 붙인다.
  python3 - "$T" "$1" "$2" <<'PY'
import json, sys
with open(sys.argv[1], "a", encoding="utf-8") as f:
    f.write(json.dumps({"type": "user", "message": {"role": "user", "content": sys.argv[2]}}, ensure_ascii=False) + "\n")
    f.write(json.dumps({"type": "assistant", "message": {"role": "assistant", "content": [{"type": "text", "text": sys.argv[3]}]}}, ensure_ascii=False) + "\n")
PY
}
parse() { printf '{"session_id":"s1","transcript_path":"%s"%s}' "$T" "${2:-}" \
  | python3 "$HOOKS/lib.py" parse "$1" "$R" "$TMP/local.json"; }

# 1) main에서 시작: 원래 세션 ID, 첫 답변 끝(Stop)에 첫 요약
say "로그인 화면 손봐 줘" "로그인 화면을 고쳤습니다."
OUT="$(parse SessionStart)"
check "처음 브랜치는 원래 세션 ID" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["sessionId"]=="s1" and d["branch"]=="main" else 0')"
OUT="$(parse Stop)"
check "첫 Stop → main 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["main"]' ] && echo 1)"
say "버튼 색도" "버튼 색을 바꿨습니다."
OUT="$(parse Stop)"
check "30분 안의 다음 Stop → 요약 안 함" "$([ "$(printf '%s\n' "$OUT" | line 2)" = "0" ] && [ "$(printf '%s\n' "$OUT" | line 12)" = '[]' ] && echo 1)"

# 2) 165번 브랜치로 옮김(AI가 git checkout을 돌리면 바로 훅이 돈다): 새 세션 ID와 브랜치를 보내고, 떠난 main은 바로 요약
git -C "$R" checkout -q -b feat/auth-165-token
OUT="$(parse PostToolUse ',"tool_name":"Bash","tool_input":{"command":"git checkout -b feat/auth-165-token"}')"
check "옮긴 브랜치는 <ID>@<브랜치>, 브랜치도 보냄" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["sessionId"]=="s1@feat:auth-165-token" and d["branch"]=="feat/auth-165-token" else 0')"
check "떠난 main 바로 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["main"]' ] && echo 1)"
check "겹침 확인 주소도 브랜치 세션" "$(printf '%s\n' "$OUT" | line 8 | grep -qx 's1%40feat%3Aauth-165-token' && echo 1)"
say "토큰 재발급 만들어 줘" "재발급 API를 추가했습니다."
OUT="$(parse Stop)"
check "165 첫 Stop → 165 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["feat/auth-165-token"]' ] && echo 1)"

# 3) main으로 돌아옴: 원래 세션 ID로 이어 쓰고, 떠난 165 요약
git -C "$R" checkout -q main
OUT="$(parse PostToolUse ',"tool_name":"Bash","tool_input":{"command":"git checkout main"}')"
check "돌아오면 원래 세션 ID" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["sessionId"]=="s1" else 0')"
check "떠난 165 바로 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["feat/auth-165-token"]' ] && echo 1)"
say "로그인 문구 다듬어 줘" "문구를 다듬었습니다."
OUT="$(parse Stop)"
check "main은 30분 안 지나 Stop에 요약 안 함" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '[]' ] && echo 1)"
OUT="$(parse SessionEnd ',"reason":"exit"')"
check "SessionEnd → 지금 브랜치 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["main"]' ] && echo 1)"

# 4) 카드를 지정해 연 세션은 나누지 않는다
OUT="$(printf '{"session_id":"s2","transcript_path":"%s"}' "$T" | TEAMAI_CARD=c-1 python3 "$HOOKS/lib.py" parse SessionStart "$R" "$TMP/local.json")"
check "TEAMAI_CARD 세션은 나누지 않음" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["sessionId"]=="s2" and "branch" not in d and d["cardId"]=="c-1" else 0')"

# 5) 실제 요약: 가짜 서버에 브랜치별 세션으로 보내고, 두 번째부터는 이전 요약과 합친다
cat > "$TMP/server.py" <<'PY'
import json, sys, urllib.parse
from http.server import BaseHTTPRequestHandler, HTTPServer
store, log = {}, sys.argv[2]
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def _sid(self):
        return urllib.parse.unquote(self.path.split("/v1/sessions/")[1].rsplit("/summary", 1)[0])
    def do_GET(self):
        sid = self._sid()
        if sid in store:
            body = json.dumps({"sessionId": sid, **store[sid]}).encode()
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
    def do_POST(self):
        sid = self._sid(); n = int(self.headers["Content-Length"])
        store[sid] = json.loads(self.rfile.read(n))
        with open(log, "a", encoding="utf-8") as f:
            f.write(json.dumps({"sid": sid, "auth": self.headers.get("Authorization")}, ensure_ascii=False) + "\n")
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(b"{}")
s = HTTPServer(("127.0.0.1", 0), H)
open(sys.argv[1], "w").write(str(s.server_port))
s.serve_forever()
PY
python3 "$TMP/server.py" "$TMP/port" "$TMP/posts.jsonl" & SERVER_PID=$!
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
URL="http://127.0.0.1:$(cat "$TMP/port")"

# 가짜 claude: 받은 프롬프트를 남기고, 정해진 칸 요약을 돌려준다.
cat > "$TMP/claude" <<'SH'
#!/usr/bin/env bash
n=$(( $(ls "$PROMPTS" 2>/dev/null | wc -l) + 1 ))
for a in "$@"; do last="$a"; done
printf '%s' "$last" > "$PROMPTS/$n.txt"
printf '{"type":"result","result":"","structured_output":{"headline":"요약 %s","status":"in_progress","done":["한 일 %s"]}}' "$n" "$n"
SH
chmod +x "$TMP/claude"
mkdir -p "$TMP/prompts"
export PROMPTS="$TMP/prompts"
summ() { TEAMAI_KEY=tai_m_test python3 "$HOOKS/lib.py" summarize-segments claude-code "$TMP/claude" "$T" "$R" "$URL" s1 "$1"; }

summ '["feat/auth-165-token"]'
check "165 요약 → s1@feat:auth-165-token 세션으로 보냄" "$(tail -1 "$TMP/posts.jsonl" | field '1 if d["sid"]=="s1@feat:auth-165-token" and d["auth"]=="Bearer tai_m_test" else 0')"
check "165 요약엔 165 대화만" "$(grep -q '토큰 재발급 만들어' "$PROMPTS/1.txt" && ! grep -q '로그인 화면' "$PROMPTS/1.txt" && ! grep -q '이전 요약' "$PROMPTS/1.txt" && echo 1)"
summ '["main"]'
check "main 요약 → 원래 세션 ID로 보냄" "$(tail -1 "$TMP/posts.jsonl" | field '1 if d["sid"]=="s1" else 0')"
check "main 요약엔 main 두 구간(처음·돌아온 뒤)만" "$(grep -q '로그인 화면' "$PROMPTS/2.txt" && grep -q '로그인 문구' "$PROMPTS/2.txt" && ! grep -q '토큰 재발급 만들어' "$PROMPTS/2.txt" && echo 1)"
summ '["main"]'
check "새 대화 없으면 다시 요약 안 함" "$([ ! -f "$PROMPTS/3.txt" ] && echo 1)"

# 165로 다시 가서 이어서 작업 → 이전 요약(서버 값)과 새 구간만 합친다
git -C "$R" checkout -q feat/auth-165-token
OUT="$(parse PostToolUse ',"tool_name":"Bash","tool_input":{"command":"git checkout feat/auth-165-token"}')"
say "만료 알림도 추가" "만료 알림을 추가했습니다."
OUT="$(parse Stop)"
check "다시 온 165는 같은 세션 ID" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["sessionId"]=="s1@feat:auth-165-token" else 0')"
summ '["feat/auth-165-token"]'
check "이어 붙이기: 이전 요약 + 새 구간만" "$(grep -q '이전 요약' "$PROMPTS/3.txt" && grep -q '요약 1' "$PROMPTS/3.txt" && grep -q '만료 알림' "$PROMPTS/3.txt" && ! grep -q '토큰 재발급 만들어' "$PROMPTS/3.txt" && echo 1)"
check "합친 요약도 같은 165 세션으로" "$(tail -1 "$TMP/posts.jsonl" | field '1 if d["sid"]=="s1@feat:auth-165-token" else 0')"

# 서버가 꺼져 있으면 요약된 것으로 적지 않아 다음에 다시 시도한다
say "테스트 추가" "테스트를 추가했습니다."
TEAMAI_KEY=tai_m_test python3 "$HOOKS/lib.py" summarize-segments claude-code "$TMP/claude" "$T" "$R" "http://127.0.0.1:9" s1 '["feat/auth-165-token"]'
summ '["feat/auth-165-token"]'
N=$(ls "$PROMPTS" | wc -l | tr -d ' ')
check "보내기 실패한 구간은 다음 요약에 다시 들어감" "$(grep -q '테스트 추가' "$PROMPTS/$N.txt" && echo 1)"

# 6) 세션 끝 신호 없이 닫힌 세션(Antigravity·강제 종료): 다음 세션을 시작할 때 남은 구간을 요약한다
git -C "$R" checkout -q main
T9="$TMP/t9.jsonl"; : > "$T9"
parse9() { printf '{"session_id":"%s","transcript_path":"%s"}' "$2" "$3" | python3 "$HOOKS/lib.py" parse "$1" "$R" "$TMP/local.json"; }
say9() { python3 - "$T9" "$1" "$2" <<'PY'
import json, sys
with open(sys.argv[1], "a", encoding="utf-8") as f:
    f.write(json.dumps({"type": "user", "message": {"role": "user", "content": sys.argv[2]}}, ensure_ascii=False) + "\n")
    f.write(json.dumps({"type": "assistant", "message": {"role": "assistant", "content": [{"type": "text", "text": sys.argv[3]}]}}, ensure_ascii=False) + "\n")
PY
}
say9 "회원가입 화면" "회원가입 화면을 만들었습니다."
parse9 SessionStart s9 "$T9" >/dev/null
OUT="$(parse9 Stop s9 "$T9")"
check "s9 첫 Stop → 요약" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '["main"]' ] && echo 1)"
TEAMAI_KEY=tai_m_test python3 "$HOOKS/lib.py" summarize-segments claude-code "$TMP/claude" "$T9" "$R" "$URL" s9 '["main"]'
say9 "비밀번호 규칙 추가" "비밀번호 규칙을 추가했습니다."
OUT="$(parse9 Stop s9 "$T9")"
check "s9 두 번째 Stop은 30분 안이라 요약 안 함(여기서 창을 닫았다고 침)" "$([ "$(printf '%s\n' "$OUT" | line 12)" = '[]' ] && echo 1)"
OUT="$(parse9 SessionStart s10 "$T")"
check "새 세션 시작 → 남은 구간 요약하라고 알림" "$([ "$(printf '%s\n' "$OUT" | line 13)" = "1" ] && echo 1)"
check "Stop에는 남은 구간 요약 알림 없음" "$([ "$(parse9 Stop s10 "$T" | line 13)" = "0" ] && echo 1)"
check "방금까지 일한 세션은 건드리지 않음" "$(python3 -c "import sys; sys.path.insert(0, '$HOOKS'); import lib; print(0 if any(i['sessionId']=='s9' for i in lib.leftover_summaries('$R', 's10')) else 1)")"
mkdir -p "$TMP/bin"; cp "$TMP/claude" "$TMP/bin/claude"
BEFORE=$(ls "$PROMPTS" | wc -l | tr -d ' ')
PATH="$TMP/bin:$PATH" TEAMAI_LEFTOVER_IDLE=0 TEAMAI_KEY=tai_m_test python3 "$HOOKS/lib.py" flush-leftovers "$R" "$URL" s10
check "쉬던 s9의 남은 구간을 요약해 s9 세션으로 보냄" "$(grep -q '"sid": "s9"' "$TMP/posts.jsonl" && [ "$(grep -c '"sid": "s9"' "$TMP/posts.jsonl")" = "2" ] && echo 1)"
N=$(ls "$PROMPTS" | wc -l | tr -d ' ')
S9P="$(grep -l '비밀번호 규칙' "$PROMPTS"/*.txt | head -1)"
check "남은 구간 요약은 이전 요약 + 닫기 전 대화만" "$([ -n "$S9P" ] && grep -q '이전 요약' "$S9P" && ! grep -q '회원가입 화면을' "$S9P" && echo 1)"
PATH="$TMP/bin:$PATH" TEAMAI_LEFTOVER_IDLE=0 TEAMAI_KEY=tai_m_test python3 "$HOOKS/lib.py" flush-leftovers "$R" "$URL" s10
check "한 번 채운 구간은 다시 요약 안 함" "$([ "$(grep -c '"sid": "s9"' "$TMP/posts.jsonl")" = "2" ] && echo 1)"
check "줄이기: Antigravity는 답변 끝 요약 간격 10분, 그 밖은 30분" "$(python3 -c "import sys; sys.path.insert(0, '$HOOKS'); import lib; r='$R'; print(1 if lib.summary_interval('antigravity', r)==600 and lib.summary_interval('codex', r)==1800 and lib.summary_interval('claude-code', r)==1800 else 0)")"

# 7) 요약 횟수 기본값 every: 답변 끝(Stop)마다 요약한다(원래 방식). 웹에서 받은 값(summaryFrequency)을 따른다.
check "기본(값 없음): 모든 AI가 답변 끝마다(간격 0)" "$(python3 -c "import sys; sys.path.insert(0, '$HOOKS'); import lib; print(1 if lib.summary_interval('antigravity', '$TMP/none')==0 and lib.summary_interval('claude-code', '$TMP/none')==0 else 0)")"
printf '{"summaryFrequency": "every"}\n' > "$R/.teamai/local.json"
T="$TMP/every.jsonl"; : > "$T"
pe() { printf '{"session_id":"s-every","transcript_path":"%s"}' "$T" | python3 "$HOOKS/lib.py" parse "$1" "$R" "$TMP/local.json"; }
pe SessionStart >/dev/null
say "하나" "1"; OUT="$(pe Stop)"
say "둘" "2"; OUT2="$(pe Stop)"
check "every: 연달아 두 번째 Stop도 바로 요약" "$([ "$(printf '%s\n' "$OUT" | sed -n 2p)" = "1" ] && [ "$(printf '%s\n' "$OUT2" | sed -n 2p)" = "1" ] && echo 1)"
check "최소: Claude·Codex는 1시간, Antigravity는 30분" "$(python3 -c "
import sys, json; sys.path.insert(0, '$HOOKS'); import lib
json.dump({'summaryFrequency': 'minimal'}, open('$TMP/min-local.json', 'w'))
import os; os.makedirs('$TMP/minr/.teamai', exist_ok=True); os.replace('$TMP/min-local.json', '$TMP/minr/.teamai/local.json')
r = '$TMP/minr'
print(1 if lib.summary_interval('claude-code', r) == 3600 and lib.summary_interval('codex', r) == 3600 and lib.summary_interval('antigravity', r) == 1800 else 0)")"
printf '{"summaryFrequency": "minimal"}\n' > "$R/.teamai/local.json"
T="$TMP/minimal.jsonl"; : > "$T"
pm() { printf '{"session_id":"s-min","transcript_path":"%s"}' "$T" | python3 "$HOOKS/lib.py" parse "$1" "$R" "$TMP/local.json"; }
pm SessionStart >/dev/null
say "하나" "1"; OUT="$(pm Stop)"
say "둘" "2"; OUT2="$(pm Stop)"
say "셋" "3"; OUT3="$(pm SessionEnd)"
check "최소: 첫 답변 요약, 1시간 안의 답변은 안 함, 세션 끝은 요약" "$([ "$(printf '%s\n' "$OUT" | sed -n 2p)" = "1" ] && [ "$(printf '%s\n' "$OUT2" | sed -n 2p)" = "0" ] && [ "$(printf '%s\n' "$OUT3" | sed -n 2p)" = "1" ] && echo 1)"
printf '{"summaryFrequency": "every"}\n' > "$R/.teamai/local.json"
# 8) 이 세션 기록 끄기·켜기(/teamai-summary-off, /teamai-summary-on [all]). 명령을 실행한 도구 호출의 PostToolUse가 전환한다.
T="$TMP/off.jsonl"; : > "$T"
po() { printf '{"session_id":"s-off","transcript_path":"%s"%s}' "$T" "${2:-}" | python3 "$HOOKS/lib.py" parse "$1" "$R" "$TMP/local.json"; }
tool() { po PostToolUse ",\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"$1\"}" >/dev/null; }
pending() { python3 -c "
import sys; sys.path.insert(0, '$HOOKS'); import lib
up, text, last, home = lib.segment_excerpt('$R', 's-off', '$T', 'main')
print(text)"; }
po SessionStart >/dev/null
say "앞부분 작업" "A"
OFF_SELF="$(po PostToolUse ',"tool_name":"Bash","tool_input":{"command":"bash .teamai/hooks/summary-session.sh off"}')"
say "비밀 잡담" "B"; OUT1="$(po UserPromptSubmit)"; OUT3="$(po PostToolUse ',"tool_name":"Edit","tool_input":{"file_path":"src/A.java"}')"; OUT="$(po Stop)"; OUT2="$(po SessionEnd)"
check "끔: 끄는 명령부터 프롬프트·도구·Stop·세션 끝까지 어떤 이벤트도 안 보냄(요약도 안 함)" "$([ -z "$OFF_SELF" ] && [ -z "$OUT1" ] && [ -z "$OUT3" ] && [ -z "$OUT" ] && [ -z "$OUT2" ] && echo 1)"
check "끔: 남은 구간 채우기에서도 뺌" "$(python3 -c "
import sys; sys.path.insert(0, '$HOOKS'); import lib
print(1 if all(i['sessionId'] != 's-off' for i in lib.leftover_summaries('$R', 'other', now=9e12)) else 0)")"
check "관계없는 명령(grep)은 전환 안 함" "$(python3 -c "
import sys; sys.path.insert(0, '$HOOKS'); import lib
print(1 if lib.summary_switch_from_command('grep -n x summary-session.sh') is None and lib.summary_switch_from_command('cd sub && bash ../.teamai/hooks/summary-session.sh on all') == 'on-all' else 0)")"
ON_SELF="$(po PostToolUse ',"tool_name":"Bash","tool_input":{"command":"bash .teamai/hooks/summary-session.sh on"}')"
check "켬: 켜는 명령을 실행한 도구 호출부터 다시 보냄" "$([ -n "$(printf '%s\n' "$ON_SELF" | sed -n 5p)" ] && echo 1)"
say "다시 켠 뒤 작업" "C"; OUT="$(po Stop)"
P="$(pending)"
check "켬(켠 시점부터): 바로 요약, 끈 동안 대화는 빠지고 앞뒤는 남음" "$([ "$(printf '%s\n' "$OUT" | sed -n 2p)" = "1" ] && printf '%s' "$P" | grep -q '앞부분 작업' && printf '%s' "$P" | grep -q '다시 켠 뒤 작업' && ! printf '%s' "$P" | grep -q '비밀 잡담' && echo 1)"
tool "bash .teamai/hooks/summary-session.sh off"
say "깜빡한 작업" "D"
printf '{"summaryFrequency": "reduced"}\n' > "$R/.teamai/local.json"
tool "bash .teamai/hooks/summary-session.sh on all"
say "켠 뒤" "E"; OUT="$(po Stop)"
P="$(pending)"
check "켬(all): 끈 동안 대화까지 요약, 줄이기여도 다음 답변에 바로" "$([ "$(printf '%s\n' "$OUT" | sed -n 2p)" = "1" ] && printf '%s' "$P" | grep -q '깜빡한 작업' && ! printf '%s' "$P" | grep -q '비밀 잡담' && echo 1)"
printf '{"summaryFrequency": "every"}\n' > "$R/.teamai/local.json"
check "웹 값 받기: 서버의 summaryFrequency를 local.json에 적음" "$(python3 -c "
import sys, json; sys.path.insert(0, '$HOOKS'); import lib
lib.sync_summary_models('$R', server={'summaryFrequency': 'reduced'}, url='', key='')
a = json.load(open('$R/.teamai/local.json')).get('summaryFrequency')
lib.sync_summary_models('$R', server={'claudeCode': None}, url='', key='')
b = json.load(open('$R/.teamai/local.json')).get('summaryFrequency')
print(1 if a == 'reduced' and b == 'reduced' else 0)")"

# 9) 에이전트 표시 이름(local.json "agentLabel"). 요약용 에이전트(10번째 줄)는 실제 에이전트 그대로.
printf '{"agentLabel": "claude-code"}\n' > "$TMP/local-as.json"
AS="$(printf '{"session_id":"s-as","transcript_path":"%s"}' "$T" | TEAMAI_AGENT=codex python3 "$HOOKS/lib.py" parse UserPromptSubmit "$R" "$TMP/local-as.json")"
NO="$(printf '{"session_id":"s-as","transcript_path":"%s"}' "$T" | TEAMAI_AGENT=codex python3 "$HOOKS/lib.py" parse UserPromptSubmit "$R" "$TMP/local.json")"
check "에이전트 표시 이름: 설정하면 서버엔 그 이름, 요약용은 실제 에이전트, 설정 없으면 그대로" "$(printf '%s\n' "$AS" | sed -n 5p | grep -q '"agent":"claude-code"' && [ "$(printf '%s\n' "$AS" | sed -n 10p)" = "codex" ] && printf '%s\n' "$NO" | sed -n 5p | grep -q '"agent":"codex"' && echo 1)"

check "구간 기록은 바뀐 파일에서 빠짐" "$(python3 -c "import sys; sys.path.insert(0, '$HOOKS'); import lib; print(1 if lib.is_internal_path('.teamai/segments/x.json') else 0)")"

exit $FAIL
