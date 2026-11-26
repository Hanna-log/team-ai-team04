#!/usr/bin/env bash
# Codex 훅 입력 시험(예시 입력·가짜 codex, 실제 codex를 부르지 않음): bash .teamai/hooks/tests/test_codex.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
ROOT="$(CDPATH= cd -- "$HOOKS/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }

# 임시 git 저장소(바뀐 파일은 git 기준)
mkdir -p "$TMP/repo/src"
git -C "$TMP/repo" init -q
git -C "$TMP/repo" -c user.email=t@t -c user.name=t commit -q --allow-empty -m init
printf '{"sharePrompts": true, "agent": "claude-code"}\n' > "$TMP/local.json"

# parse 결과의 줄 번호: 2=요약 여부, 5=payload, 7=겹침 확인, 10=agent
parse() { printf '%s' "$2" | TEAMAI_AGENT="${AGENT_ENV-codex}" python3 "$HOOKS/lib.py" parse "$1" "$TMP/repo" "$TMP/local.json"; }
line() { sed -n "${1}p"; }

COMMON='"session_id":"cx-1","transcript_path":null,"cwd":"'"$TMP/repo"'","model":"gpt-5"'

# SessionStart 없이 UserPromptSubmit이 첫 이벤트여도 기준점이 생기고 agent=codex로 기록된다.
OUT="$(parse UserPromptSubmit '{'"$COMMON"',"hook_event_name":"UserPromptSubmit","turn_id":"t1","prompt":"로그인 고쳐 줘"}')"
check "UserPromptSubmit → agent codex, 원문 공유 켬" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["agent"]=="codex" and d["event"]=="UserPromptSubmit" and d["prompt"]=="로그인 고쳐 줘" else 0')"
check "parse 10번째 줄 agent=codex" "$([ "$(printf '%s\n' "$OUT" | line 10)" = "codex" ] && echo 1)"
check "첫 이벤트로 git 기준점 저장" "$(ls "$TMP/repo/.teamai/git-state/"*.json >/dev/null 2>&1 && echo 1)"

# local.json agent가 claude-code여도 Codex 입력(turn_id)이면 codex
OUT="$(AGENT_ENV= parse Stop '{'"$COMMON"',"hook_event_name":"Stop","turn_id":"t1","stop_hook_active":false}')"
check "TEAMAI_AGENT 없어도 turn_id로 codex" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["agent"]=="codex" else 0')"

# PostToolUse(Bash 테스트 명령) → 테스트 결과
OUT="$(parse PostToolUse '{'"$COMMON"',"hook_event_name":"PostToolUse","turn_id":"t1","tool_name":"Bash","tool_use_id":"c1","tool_input":{"command":"./gradlew test"},"tool_response":{"exit_code":1,"output":"BUILD FAILED"}}')"
check "Bash 테스트 실패 기록" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["toolName"]=="Bash" and d["testCommand"]=="./gradlew test" and d["testResult"]=="failed" else 0')"
OUT="$(parse PostToolUse '{'"$COMMON"',"hook_event_name":"PostToolUse","turn_id":"t1","tool_name":"Bash","tool_input":{"command":["bash","-lc","npm test"]},"tool_response":"ok"}')"
check "배열 명령도 테스트로 봄" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["testCommand"]=="bash -lc npm test" and d["testResult"]=="passed" else 0')"

# PostToolUse(apply_patch) → 패치 본문에서 파일 경로
printf 'x\n' > "$TMP/repo/src/App.java"
PATCH='*** Begin Patch\n*** Update File: src/App.java\n@@\n-a\n+b\n*** Add File: src/New.java\n+x\n*** End Patch'
OUT="$(parse PostToolUse '{'"$COMMON"',"hook_event_name":"PostToolUse","turn_id":"t1","tool_name":"apply_patch","tool_input":{"command":"'"$PATCH"'"},"tool_response":"Success"}')"
check "apply_patch → filePath" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["toolName"]=="apply_patch" and d["filePath"]=="src/App.java" else 0')"

# Stop → 바뀐 파일(git 기준)과 겹침 확인
OUT="$(parse Stop '{'"$COMMON"',"hook_event_name":"Stop","turn_id":"t1","stop_hook_active":false,"last_assistant_message":"done"}')"
check "Stop → changedFiles git 기준" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["changedFiles"]==["src/App.java"] else 0')"
check "Stop → 겹침 확인 켬" "$([ "$(printf '%s\n' "$OUT" | line 7)" = "1" ] && echo 1)"

# SessionEnd(reason other)
OUT="$(parse SessionEnd '{'"$COMMON"',"hook_event_name":"SessionEnd","reason":"other"}')"
check "SessionEnd → reason, changedFiles" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["reason"]=="other" and d["changedFiles"]==["src/App.java"] else 0')"

# Claude Code 입력은 그대로 claude-code
OUT="$(AGENT_ENV= parse Stop '{"session_id":"cc-1","hook_event_name":"Stop","stop_hook_active":false}')"
check "Claude Code 입력은 claude-code 유지" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["agent"]=="claude-code" else 0')"

# 작업 전 겹침 경고: Codex는 ask 대신 막지 않는 경고(systemMessage + additionalContext)
printf '%s' '[{"cardId":"c9","title":"결제","memberName":"지민","fileScope":["src/App.java"],"changedFiles":[]}]' \
  | python3 "$HOOKS/lib.py" save-watch "$TMP/repo"
WARN="$(printf '%s' '{"session_id":"cx-2","hook_event_name":"PreToolUse","turn_id":"t1","tool_name":"apply_patch","tool_input":{"command":"*** Begin Patch\n*** Update File: src/App.java\n*** End Patch"}}' \
  | TEAMAI_AGENT=codex python3 "$HOOKS/lib.py" pre-edit "$TMP/repo")"
check "Codex 겹침 → 경고만(ask 없음)" "$(printf '%s' "$WARN" | field '1 if "지민" in d["systemMessage"] and d["hookSpecificOutput"]["additionalContext"] and "permissionDecision" not in d["hookSpecificOutput"] else 0')"

# Codex 대화 기록(rollout JSONL) 읽기: 주입 문맥은 빼고 메시지·도구 호출만
cat > "$TMP/rollout.jsonl" <<'JSONL'
{"type":"session_meta","payload":{"id":"cx-1"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"<environment_context>\n<cwd>/x</cwd>\n</environment_context>"}]}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"토큰 재발급 API 만들어 줘"}]}}
{"type":"event_msg","payload":{"type":"user_message","message":"토큰 재발급 API 만들어 줘"}}
{"type":"response_item","payload":{"type":"function_call","name":"shell","arguments":"{\"command\":[\"bash\",\"-lc\",\"npm test\"]}"}}
{"type":"response_item","payload":{"type":"custom_tool_call","name":"apply_patch","input":"*** Begin Patch\n*** Update File: src/Token.java\n*** End Patch"}}
{"type":"response_item","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"재발급 API를 추가했습니다."}]}}
JSONL
EXCERPT="$(python3 -c 'import sys; sys.path.insert(0, sys.argv[1]); import lib; print(lib.read_transcript(sys.argv[2]))' "$HOOKS" "$TMP/rollout.jsonl")"
check "rollout: 팀원·에이전트 글과 도구만" "$(printf '%s' "$EXCERPT" | grep -q '팀원: 토큰 재발급 API 만들어 줘' && printf '%s' "$EXCERPT" | grep -q '\[도구 apply_patch\] src/Token.java' && printf '%s' "$EXCERPT" | grep -q '\[도구 shell\] bash -lc npm test' && ! printf '%s' "$EXCERPT" | grep -q 'environment_context' && [ "$(printf '%s\n' "$EXCERPT" | grep -c '토큰 재발급 API 만들어 줘')" = "1" ] && echo 1)"

# 요약: 가짜 codex가 -o 파일에 마지막 메시지를 쓴다.
cat > "$TMP/codex" <<'SH'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$FAKE_ARGS"
printf '%s\n' "TEAMAI_SUMMARY=${TEAMAI_SUMMARY:-}" "PWD=$PWD" >> "$FAKE_ARGS"
out=""; schema=""; prev=""
for a in "$@"; do
  [ "$prev" = "-o" ] && out="$a"
  [ "$prev" = "--output-schema" ] && schema="$a"
  prev="$a"
done
cp "$schema" "$FAKE_SCHEMA"
cat "$FAKE_OUT" > "$out"
SH
chmod +x "$TMP/codex"
export FAKE_ARGS="$TMP/args" FAKE_OUT="$TMP/out" FAKE_SCHEMA="$TMP/schema.json"
printf '%s' '{"headline":"토큰 재발급 API 추가","status":"done","done":["재발급 API 추가"],"decisions":["키 해시만 저장"],"headsUp":[],"remaining":["만료 알림 남음"]}' > "$FAKE_OUT"
OUT="$(python3 "$HOOKS/lib.py" summarize-codex "$TMP/codex" "$TMP/rollout.jsonl" "$TMP/repo")"
check "codex 요약 → structured(빈 칸 버림)" "$(printf '%s' "$OUT" | field '1 if d["structured"]["headline"]=="토큰 재발급 API 추가" and d["structured"]["status"]=="done" and "headsUp" not in d["structured"] else 0')"
check "codex exec·구조화 출력·임시 세션·재귀 방지" "$(grep -qx 'exec' "$FAKE_ARGS" && grep -qx -- '--output-schema' "$FAKE_ARGS" && grep -qx -- '--ephemeral' "$FAKE_ARGS" && grep -qx 'TEAMAI_SUMMARY=1' "$FAKE_ARGS" && ! grep -q "PWD=$TMP/repo" "$FAKE_ARGS" && echo 1)"
check "엄격 스키마: 모든 칸 required" "$(field '1 if sorted(d["required"])==sorted(d["properties"]) and d["additionalProperties"] is False else 0' < "$FAKE_SCHEMA")"
printf '%s' '비밀 password=hunter2 바꿈' > "$FAKE_OUT"
OUT="$(python3 "$HOOKS/lib.py" summarize-codex "$TMP/codex" "$TMP/rollout.jsonl" "$TMP/repo")"
check "JSON 아님 → 자유 문장, 비밀 가림" "$(printf '%s' "$OUT" | field '1 if "summary" in d and "hunter2" not in d["summary"] else 0')"

# summarize.sh: agent=codex이면 codex를 부른다(서버 대신 가짜 curl 없이 인자만 확인)
rm -f "$FAKE_ARGS"
TEAMAI_KEY=tai_m_test TEAMAI_CODEX_BIN="$TMP/codex" bash "$HOOKS/summarize.sh" "http://127.0.0.1:9" "cx-1" "$TMP/rollout.jsonl" "$TMP/repo" codex
check "summarize.sh codex 분기" "$(grep -qx 'exec' "$FAKE_ARGS" 2>/dev/null && echo 1)"

# hooks.json: 모양과 이벤트
check ".codex/hooks.json 이벤트·send.sh·codex 표시" "$(python3 -c '
import json,sys
h=json.load(open(sys.argv[1]))["hooks"]
need={"SessionStart","UserPromptSubmit","PostToolUse","Stop","SessionEnd","PreToolUse"}
cmds=[x["command"] for ev in h.values() for g in ev for x in g["hooks"]]
ok=need<=set(h) and all("TEAMAI_AGENT=codex" in c for c in cmds) and any("send.sh\" Stop" in c for c in cmds) and all(x["timeout"]<=3 for g in h["SessionEnd"] for x in g["hooks"])
print(1 if ok else 0)' "$ROOT/.codex/hooks.json")"

exit $FAIL
