#!/usr/bin/env bash
# Antigravity 훅 입력 시험(예시 입력·가짜 agy, 실제 agy를 부르지 않음): bash .teamai/hooks/tests/test_antigravity.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
ROOT="$(CDPATH= cd -- "$HOOKS/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }

mkdir -p "$TMP/repo/src"
git -C "$TMP/repo" init -q
git -C "$TMP/repo" -c user.email=t@t -c user.name=t commit -q --allow-empty -m init
printf '{"sharePrompts": true, "agent": "claude-code"}\n' > "$TMP/local.json"

# parse 결과의 줄 번호: 2=요약 여부, 5=payload, 7=겹침 확인, 10=agent
parse() { printf '%s' "$2" | TEAMAI_AGENT="${AGENT_ENV-antigravity}" python3 "$HOOKS/lib.py" parse "$1" "$TMP/repo" "$TMP/local.json"; }
line() { sed -n "${1}p"; }

cat > "$TMP/transcript.jsonl" <<'JSONL'
{"step_index":0,"source":"USER_EXPLICIT","type":"USER_INPUT","status":"DONE","content":"토큰 재발급 API 만들어 줘"}
{"step_index":1,"source":"MODEL","type":"PLANNER_RESPONSE","status":"DONE","tool_calls":[{"name":"run_command","args":{"CommandLine":"npm test"}},{"name":"write_file","args":{"Path":"src/Token.java","Content":"x"}}]}
{"step_index":2,"source":"MODEL","type":"GENERIC","status":"DONE","content":"도구 출력"}
{"step_index":3,"source":"MODEL","type":"PLANNER_RESPONSE","status":"DONE","content":"재발급 API를 추가했습니다."}
JSONL
COMMON='"conversationId":"ag-1","workspacePaths":["'"$TMP/repo"'"],"transcriptPath":"'"$TMP/transcript.jsonl"'","artifactDirectoryPath":"/x","modelName":"gemini","lastUserInput":"로그인 고쳐 줘"'

# SessionStart(추가 칸 없음) → agent antigravity, git 기준점
OUT="$(parse SessionStart '{'"$COMMON"'}')"
check "SessionStart → agent antigravity" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["agent"]=="antigravity" and d["event"]=="SessionStart" and d["sessionId"]=="ag-1" else 0')"
check "parse 10번째 줄 agent=antigravity" "$([ "$(printf '%s\n' "$OUT" | line 10)" = "antigravity" ] && echo 1)"
check "git 기준점 저장" "$(ls "$TMP/repo/.teamai/git-state/"*.json >/dev/null 2>&1 && echo 1)"

# PreInvocation → UserPromptSubmit: 첫 호출만 기록, 같은 프롬프트의 다음 호출은 건너뜀, 새 프롬프트는 기록
OUT="$(parse UserPromptSubmit '{'"$COMMON"',"invocationNum":0,"initialNumSteps":0}')"
check "PreInvocation 첫 호출 → 프롬프트 기록" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["event"]=="UserPromptSubmit" and d["prompt"]=="로그인 고쳐 줘" else 0')"
parse UserPromptSubmit '{'"$COMMON"',"invocationNum":1,"initialNumSteps":0}' >/dev/null; RC=$?
check "같은 프롬프트의 다음 모델 호출은 건너뜀" "$([ "$RC" = "2" ] && echo 1)"
OUT="$(parse UserPromptSubmit '{"conversationId":"ag-1","lastUserInput":"테스트도 돌려 줘","invocationNum":3}')"
check "lastUserInput이 바뀌면 새 프롬프트" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["prompt"]=="테스트도 돌려 줘" else 0')"

# local.json agent가 claude-code여도 conversationId면 antigravity
OUT="$(AGENT_ENV= parse Stop '{'"$COMMON"',"executionNum":0,"terminationReason":"model_stop","fullyIdle":true}')"
check "TEAMAI_AGENT 없어도 conversationId로 antigravity" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["agent"]=="antigravity" else 0')"

# PostToolUse(run_command 테스트) 성공·실패(error)
OUT="$(parse PostToolUse '{'"$COMMON"',"stepIdx":2,"toolCall":{"name":"run_command","args":{"CommandLine":"./gradlew test","Cwd":"'"$TMP/repo"'"}},"error":""}')"
check "run_command 테스트 통과" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["event"]=="PostToolUse" and d["toolName"]=="Bash" and d["testCommand"]=="./gradlew test" and d["testResult"]=="passed" else 0')"
OUT="$(parse PostToolUse '{'"$COMMON"',"stepIdx":3,"toolCall":{"name":"run_command","args":{"CommandLine":"npm test"}},"error":"exit status 1"}')"
check "error 있으면 PostToolUseFailure·실패" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["event"]=="PostToolUseFailure" and d["testResult"]=="failed" else 0')"

# PostToolUse(파일 편집) → filePath (문서 이름 TargetFile, CLI 이름 Path 둘 다)
printf 'x\n' > "$TMP/repo/src/App.java"
OUT="$(parse PostToolUse '{'"$COMMON"',"toolCall":{"name":"replace_file_content","args":{"TargetFile":"'"$TMP/repo"'/src/App.java"}}}')"
check "replace_file_content → Edit, filePath" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["toolName"]=="Edit" and d["filePath"]=="src/App.java" else 0')"
OUT="$(parse PostToolUse '{'"$COMMON"',"toolCall":{"name":"write_file","args":{"Path":"src/New.java"}}}')"
check "write_file → Write, filePath" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["toolName"]=="Write" and d["filePath"]=="src/New.java" else 0')"

# Stop → 바뀐 파일, 요약 켬(대화 기록 있음). 앞 Stop에서 첫 요약을 했으니 간격을 0으로 둔다.
OUT="$(TEAMAI_SUMMARY_INTERVAL=0 parse Stop '{'"$COMMON"',"executionNum":0,"terminationReason":"model_stop","fullyIdle":true}')"
check "Stop → changedFiles git 기준" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d["changedFiles"]==["src/App.java"] else 0')"
check "Stop → 요약 켬" "$([ "$(printf '%s\n' "$OUT" | line 2)" = "1" ] && echo 1)"

# 대화 기록 읽기
EXCERPT="$(python3 -c 'import sys; sys.path.insert(0, sys.argv[1]); import lib; print(lib.read_transcript(sys.argv[2]))' "$HOOKS" "$TMP/transcript.jsonl")"
check "transcript: 팀원·에이전트 글과 도구만" "$(printf '%s' "$EXCERPT" | grep -q '팀원: 토큰 재발급 API 만들어 줘' && printf '%s' "$EXCERPT" | grep -q '\[도구 run_command\] npm test' && printf '%s' "$EXCERPT" | grep -q '\[도구 write_file\] src/Token.java' && printf '%s' "$EXCERPT" | grep -q '에이전트: 재발급 API를 추가했습니다.' && ! printf '%s' "$EXCERPT" | grep -q '도구 출력' && echo 1)"

# 작업 전 겹침: Antigravity는 decision "ask"
printf '%s' '[{"cardId":"c9","title":"결제","memberName":"지민","fileScope":["src/App.java"],"changedFiles":[]}]' \
  | python3 "$HOOKS/lib.py" save-watch "$TMP/repo"
ASK="$(printf '%s' '{"conversationId":"ag-2","toolCall":{"name":"write_to_file","args":{"TargetFile":"src/App.java"}},"stepIdx":1}' \
  | TEAMAI_AGENT=antigravity python3 "$HOOKS/lib.py" pre-edit "$TMP/repo")"
check "겹침 → decision ask" "$(printf '%s' "$ASK" | field '1 if d["decision"]=="ask" and "지민" in d["reason"] else 0')"

# 카드 문맥 → injectSteps
CTX="$(printf '%s' '{"id":"c1","title":"로그인 고치기","fileScope":["src/**"]}' | TEAMAI_AGENT=antigravity python3 "$HOOKS/lib.py" card-context "$ROOT")"
check "카드 문맥 → injectSteps systemMessage" "$(printf '%s' "$CTX" | field '1 if "로그인 고치기" in d["injectSteps"][0]["systemMessage"]["systemMessage"] else 0')"

# Stop 겹침 알림: Antigravity는 Stop에 화면 알림 칸이 없어 출력하지 않고, 모아 두었다가 다음 질문 때 띄운다
W="$(printf '%s' '[{"withMemberName":"지민","withCardTitle":"결제","files":["a"]}]' | TEAMAI_AGENT=antigravity python3 "$HOOKS/lib.py" overlap-warning "$ROOT")"
check "Stop 겹침 알림 출력 없음" "$([ -z "$W" ] && echo 1)"
check "알림은 내부 폴더에 모아 둠(바뀐 파일에서 빠짐)" "$([ -f "$ROOT/.teamai/agy-notice/notice.json" ] && python3 -c "import sys; sys.path.insert(0, '$HOOKS'); import lib; print(1 if lib.is_internal_path('.teamai/agy-notice/notice.json') else 0)")"
N="$(python3 "$HOOKS/lib.py" agy-notice "$ROOT")"
check "다음 질문(PreInvocation) → 화면용 errorMessage로 겹침 알림" "$(printf '%s' "$N" | field '1 if "지민님의 카드 「결제」: a" in d["injectSteps"][0]["errorMessage"]["userMessage"] and "terminationBehavior" not in d else 0')"
check "한 번 띄운 알림은 다시 안 띄움" "$([ -z "$(python3 "$HOOKS/lib.py" agy-notice "$ROOT")" ] && echo 1)"
W="$(printf '%s' '[{"withMemberName":"지민","withCardTitle":"결제","files":["a"]}]' | python3 "$HOOKS/lib.py" overlap-warning "$ROOT")"
check "Claude Code는 그대로 바로 화면 알림" "$(printf '%s' "$W" | field '1 if "겹쳐요" in d["systemMessage"] else 0')"
check "Claude Code는 모아 두지 않음" "$([ ! -f "$ROOT/.teamai/agy-notice/notice.json" ] && echo 1)"

# 위험 git 명령 차단: run_command CommandLine → decision deny + 종료 코드 2
OUT="$(printf '%s' '{"conversationId":"ag-1","toolCall":{"name":"run_command","args":{"CommandLine":"git push origin main"}}}' | "$HOOKS/block-dangerous-git.sh" 2>/dev/null)"; RC=$?
check "git push 차단(deny, 2)" "$([ "$RC" = "2" ] && printf '%s' "$OUT" | field '1 if d["decision"]=="deny" else 0')"
printf '%s' '{"conversationId":"ag-1","toolCall":{"name":"run_command","args":{"CommandLine":"git status"}}}' | "$HOOKS/block-dangerous-git.sh" >/dev/null 2>&1; RC=$?
check "git status 허용" "$([ "$RC" = "0" ] && echo 1)"

# 요약: 가짜 agy가 받은 인자를 남기고 --output-format json 봉투를 낸다.
cat > "$TMP/agy" <<'SH'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$AGY_ARGS"; pwd > "$AGY_CWD"; echo "$TEAMAI_SUMMARY" > "$AGY_ENV"
echo '{"conversation_id":"x","status":"SUCCESS","response":"{}","structured_output":{"headline":"재발급 API 추가","status":"done","done":["재발급"],"decisions":[],"headsUp":[],"remaining":[]}}'
SH
chmod +x "$TMP/agy"
export AGY_ARGS="$TMP/args" AGY_CWD="$TMP/cwd" AGY_ENV="$TMP/env"
S="$(TEAMAI_AGY_MODEL=gemini-flash python3 "$HOOKS/lib.py" summarize-agy "$TMP/agy" "$TMP/transcript.jsonl" "$TMP/repo")"
check "agy 요약 → 정해진 칸" "$(printf '%s' "$S" | field '1 if d["structured"]["headline"]=="재발급 API 추가" and d["structured"]["status"]=="done" else 0')"
check "agy -p·json-schema·json 출력·가벼운 모델" "$(grep -qx -- '-p' "$TMP/args" && grep -qx -- '--json-schema' "$TMP/args" && grep -qx 'json' "$TMP/args" && grep -qx 'gemini-flash' "$TMP/args" && echo 1)"
AGY_DIR="$(cat "$TMP/cwd")"
check "재귀 방지: 저장소 밖 임시 폴더·TEAMAI_SUMMARY=1" "$([ "${AGY_DIR#"$TMP/repo"}" = "$AGY_DIR" ] && [ "${AGY_DIR#"$ROOT"}" = "$AGY_DIR" ] && [ "$(cat "$TMP/env")" = "1" ] && echo 1)"
rm -f "$TMP/args"
TEAMAI_SUMMARY=1 TEAMAI_KEY=k TEAMAI_AGY_BIN="$TMP/agy" "$HOOKS/summarize.sh" "http://127.0.0.1:9" ag-1 "$TMP/transcript.jsonl" "$TMP/repo" antigravity
check "summarize.sh antigravity → agy 호출" "$([ -f "$TMP/args" ] && echo 1)"
printf '{}' | TEAMAI_SUMMARY=1 "$HOOKS/send.sh" Stop; check "TEAMAI_SUMMARY=1이면 send.sh 즉시 종료" "$([ $? = 0 ] && echo 1)"

# 키트 설정 파일
check ".agents/hooks.json 형식" "$(python3 -c '
import json,sys; d=json.load(open(sys.argv[1]))["team-ai"]
ok = all(k in d for k in ("SessionStart","PreInvocation","PreToolUse","PostToolUse","Stop"))
ok = ok and all("TEAMAI_AGENT=antigravity" in h["command"] for k in ("SessionStart","PreInvocation","Stop") for h in d[k])
print(1 if ok else 0)' "$ROOT/.agents/hooks.json")"

exit $FAIL
