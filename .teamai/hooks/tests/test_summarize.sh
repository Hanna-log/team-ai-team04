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

# 개인 필터(local.json summaryExclude · summaryFocus): 입력·프롬프트·출력 3중 적용
mkdir -p "$TMP/proj/.teamai"
cat > "$TMP/proj/.teamai/local.json" <<'JSON'
{
  "summaryExclude": ["비밀메모", "IGNORE_TAG"],
  "summaryFocus": "코드 구현과 설계 질문 중심으로만 요약하세요."
}
JSON
printf '%s\n' \
  '{"type":"user","message":{"role":"user","content":"비밀메모 파일 열어줘"}}' \
  '{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"비밀메모를 확인했습니다."}]}}' \
  '{"type":"user","message":{"role":"user","content":"BCrypt 72바이트 제한 이유 알려줘"}}' \
  '{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"UTF-8 72바이트 초과는 절단 오매칭 위험이 있어 사전 차단합니다."}]}}' > "$TMP/t_filter.jsonl"

printf '%s' '{"structured_output":{"headline":"ignore_tag 정리","status":"done","done":["BCrypt 72바이트 검증 이해","비밀메모 수정"],"decisions":["UTF-8 바이트 길이 검사 적용"]}}' > "$FAKE_OUT"
OUT_F="$(python3 "$HOOKS/lib.py" summarize "$TMP/claude" "$TMP/t_filter.jsonl" "$TMP/proj")"
check "summaryExclude: 입력에서 제외 키워드 줄 차단 + summaryFocus 프롬프트 주입" "$(! grep -q '비밀메모' "$FAKE_ARGS" && grep -q 'BCrypt 72바이트' "$FAKE_ARGS" && grep -q '개인 요약 초점(우선 적용): 코드 구현과 설계 질문 중심으로만 요약하세요.' "$FAKE_ARGS" && echo 1)"
check "summaryExclude: 출력 칸 필터링 및 headline 승격" "$(printf '%s' "$OUT_F" | field '1 if d["structured"]["headline"]=="BCrypt 72바이트 검증 이해" and d["structured"]["done"]==["BCrypt 72바이트 검증 이해"] and d["structured"]["decisions"]==["UTF-8 바이트 길이 검사 적용"] else 0')"

# 모든 대화 줄이 제외 키워드에 걸리면 요약 AI를 호출하지 않음
printf '%s\n' '{"type":"user","message":{"role":"user","content":"비밀메모만 볼게"}}' > "$TMP/t_only_excluded.jsonl"
rm -f "$FAKE_ARGS"
OUT_EMPTY="$(python3 "$HOOKS/lib.py" summarize "$TMP/claude" "$TMP/t_only_excluded.jsonl" "$TMP/proj")"
check "summaryExclude: 모든 줄이 제외되면 요약 호출 생략" "$([ -z "$OUT_EMPTY" ] && [ ! -f "$FAKE_ARGS" ] && echo 1)"

# 출력의 모든 칸이 제외 키워드면 전송 생략(자유 문장 fallback 누출 방지)
printf '%s' '{"structured_output":{"headline":"비밀메모 정리","done":["IGNORE_TAG 작업"]}}' > "$FAKE_OUT"
OUT_DROP="$(python3 "$HOOKS/lib.py" summarize "$TMP/claude" "$TMP/t_filter.jsonl" "$TMP/proj")"
check "summaryExclude: 출력 전 항목 제외 시 빈 출력 반환" "$([ -z "$OUT_DROP" ] && echo 1)"

# summaryHeadlineFromCommit: true일 때 새 커밋이 있으면 headline만 최근 커밋 제목으로 교체(나머지 칸 유지)
mkdir -p "$TMP/gitproj/.teamai"
git -C "$TMP/gitproj" init -q -b feat/user-37-signup
git -C "$TMP/gitproj" -c user.email=t@t -c user.name=t commit -q --allow-empty -m "feat(user) : [green] 회원가입 도메인 구현 [#37]"
printf '{"summaryHeadlineFromCommit": true}\n' > "$TMP/gitproj/.teamai/local.json"
printf '%s' '{"structured_output":{"headline":"AI가 만든 제목","status":"in_progress","done":["이메일 정규화 학습"],"decisions":["Locale.ROOT 사용"]}}' > "$FAKE_OUT"
OUT_CM="$(python3 "$HOOKS/lib.py" summarize "$TMP/claude" "$TMP/t.jsonl" "$TMP/gitproj")"
check "summaryHeadlineFromCommit: headline은 최근 커밋 제목, done·decisions는 AI 요약 유지" "$(printf '%s' "$OUT_CM" | field '1 if d["structured"]["headline"]=="feat(user) : [green] 회원가입 도메인 구현 [#37]" and d["structured"]["done"]==["이메일 정규화 학습"] and d["structured"]["decisions"]==["Locale.ROOT 사용"] else 0')"

exit $FAIL
