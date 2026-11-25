#!/usr/bin/env bash
# 정해진 칸 세션 요약 시험(실제 claude를 부르지 않고 가짜 실행 파일 사용): bash .teamai/hooks/tests/test_summarize.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }

printf '%s\n' '{"type":"user","message":{"role":"user","content":"토큰 재발급 API 만들어 줘"}}' \
  '{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"재발급 API를 추가했습니다."}]}}' > "$TMP/t.jsonl"

# 가짜 claude: FAKE_OUT 파일 내용을 그대로 출력하고, 받은 인자를 기록한다.
cat > "$TMP/claude" <<'SH'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$FAKE_ARGS"
printf '%s\n' "TEAMAI_SUMMARY=${TEAMAI_SUMMARY:-}" >> "$FAKE_ARGS"
cat "$FAKE_OUT"
SH
chmod +x "$TMP/claude"
export FAKE_ARGS="$TMP/args" FAKE_OUT="$TMP/out"
run() { printf '%s' "$1" > "$FAKE_OUT"; python3 "$HOOKS/lib.py" summarize "$TMP/claude" "$TMP/t.jsonl" "$TMP"; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }

# 정상: 구조화 출력 봉투의 structured_output을 정해진 칸으로 보낸다.
OUT="$(run '{"type":"result","result":"","structured_output":{"headline":"토큰 재발급 API 추가","status":"done","done":["재발급 API 추가"],"decisions":["키 해시만 저장"],"remaining":["만료 알림 남음"]}}')"
check "정상 → structured" "$(printf '%s' "$OUT" | field '1 if d["structured"]["headline"]=="토큰 재발급 API 추가" and d["structured"]["status"]=="done" and "summary" not in d else 0')"
check "구조화 출력 옵션·재귀 방지" "$(grep -q -- '--json-schema' "$FAKE_ARGS" && grep -q -- '--safe-mode' "$FAKE_ARGS" && grep -q 'TEAMAI_SUMMARY=1' "$FAKE_ARGS" && echo 1)"

# 봉투 없이 JSON 글만 와도(코드블록 포함) 받는다. 모르는 칸·틀린 상태는 버린다.
OUT="$(run '```json
{"headline":"로그인 고침","status":"finished","extra":"x","done":"401 처리"}
```')"
check "맨 JSON → structured, 틀린 상태·모르는 칸 버림" "$(printf '%s' "$OUT" | field '1 if d["structured"]=={"headline":"로그인 고침","done":["401 처리"]} else 0')"

# 깨짐 → 자유 문장
OUT="$(run '{"type":"result","result":"로그인 버그를 고쳤습니다. {깨진"}')"
check "깨진 JSON → 자유 문장" "$(printf '%s' "$OUT" | field '1 if d=={"summary":"로그인 버그를 고쳤습니다. {깨진"} else 0')"
OUT="$(run '그냥 문장 요약입니다.')"
check "봉투 없는 글 → 자유 문장" "$(printf '%s' "$OUT" | field '1 if d=={"summary":"그냥 문장 요약입니다."} else 0')"

# 길이·개수 넘침 → 자르기
LONG="$(python3 -c 'print("가"*100)')"
OUT="$(run "{\"structured_output\":{\"headline\":\"$LONG\",\"done\":[\"a\",\"b\",\"c\",\"d\"],\"decisions\":[\"$LONG\",\"x\",\"y\"]}}")"
check "한 줄 요약 60자로 자름" "$(printf '%s' "$OUT" | field '1 if len(d["structured"]["headline"])==60 and d["structured"]["headline"].endswith("…") else 0')"
check "한 일 3개·결정 2개·항목 80자" "$(printf '%s' "$OUT" | field '1 if len(d["structured"]["done"])==3 and len(d["structured"]["decisions"])==2 and len(d["structured"]["decisions"][0])==80 else 0')"

# 비밀 가리기: 칸마다
OUT="$(run '{"structured_output":{"headline":"키 sk-ant-abcdefghijklmnop1234 교체","headsUp":["password=hunter2 설정 바뀜"]}}')"
check "칸마다 비밀 가림" "$(printf '%s' "$OUT" | grep -q 'REDACTED' && ! printf '%s' "$OUT" | grep -q 'hunter2\|sk-ant-abc' && echo 1)"

# 인수인계: 정해진 칸이 있으면 남은 일·결정과 이유를 먼저
CTX="$(printf '%s' '{"id":"c1","title":"t","handoff":{"sessions":[{"memberName":"지민","summary":"자유 글","structured":{"headline":"재발급 추가","decisions":["해시만 저장"],"remaining":["만료 알림"]}}]}}' | python3 "$HOOKS/lib.py" card-context "$TMP" | python3 -c 'import json,sys; print(json.load(sys.stdin)["hookSpecificOutput"]["additionalContext"])')"
check "인수인계에 남은 일·결정 우선" "$(printf '%s' "$CTX" | grep -q '지민 · : 남은 일: 만료 알림 · 결정과 이유: 해시만 저장' && echo 1)"

exit $FAIL
