#!/usr/bin/env bash
# 작업 전 겹침 경고 훅 시험: bash .teamai/hooks/tests/test_pre_edit.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
run() { printf '%s' "$2" | CLAUDE_PROJECT_DIR="$1" bash "$HOOKS/pre-edit.sh"; }
input() { printf '{"session_id":"%s","tool_name":"%s","tool_input":{"file_path":"%s"}}' "$1" "$2" "$3"; }

REPO="$TMP/repo"; mkdir -p "$REPO/.teamai" "$REPO/auth" "$REPO/web"

# 목록 없음: 경고 없이 통과
OUT="$(run "$REPO" "$(input s1 Edit "$REPO/auth/Login.java")")"; RC=$?
check "목록 없음 → 출력 없이 통과" "$([ $RC = 0 ] && [ -z "$OUT" ] && echo 1)"

# 깨진 목록: 경고 없이 통과
echo '{not json' > "$REPO/.teamai/overlap-watch.json"
OUT="$(run "$REPO" "$(input s1 Edit "$REPO/auth/Login.java")")"; RC=$?
check "깨진 목록 → 출력 없이 통과" "$([ $RC = 0 ] && [ -z "$OUT" ] && echo 1)"

# save-watch: 서버 응답을 저장하고, 깨진 응답은 이전 목록을 그대로 둔다
printf '[{"cardId":"c-auth","title":"로그인 API 고치기","memberId":"m2","memberName":"서준","fileScope":["auth/**"],"changedFiles":["server/Config.java"]}]' \
  | python3 "$HOOKS/lib.py" save-watch "$REPO"
printf '<html>oops' | python3 "$HOOKS/lib.py" save-watch "$REPO"
check "깨진 응답은 이전 목록 유지" "$(grep -q c-auth "$REPO/.teamai/overlap-watch.json" && echo 1)"

# 겹침(범위): 상대 팀원·카드·파일을 보여 주고 사람에게 묻는다
OUT="$(run "$REPO" "$(input s1 Edit "$REPO/auth/Login.java")")"
check "범위 겹침 → ask + 팀원·카드·파일" "$(printf '%s' "$OUT" | python3 -c '
import json,sys; o=json.load(sys.stdin)["hookSpecificOutput"]; r=o["permissionDecisionReason"]
print(1 if o["permissionDecision"]=="ask" and "서준" in r and "로그인 API 고치기" in r and "auth/Login.java" in r else 0)')"

# 같은 세션 같은 파일 두 번째: 묻지 않음
OUT="$(run "$REPO" "$(input s1 Write "$REPO/auth/Login.java")")"
check "같은 세션 같은 파일 → 다시 묻지 않음" "$([ -z "$OUT" ] && echo 1)"

# 다른 세션이면 다시 묻는다
OUT="$(run "$REPO" "$(input s2 Edit "$REPO/auth/Login.java")")"
check "다른 세션 → 다시 묻는다" "$(printf '%s' "$OUT" | grep -q '"ask"' && echo 1)"

# 겹침(상대 세션의 바뀐 파일)
OUT="$(run "$REPO" "$(input s1 MultiEdit "$REPO/server/Config.java")")"
check "바뀐 파일 겹침 → ask" "$(printf '%s' "$OUT" | grep -q 'server/Config.java' && echo 1)"

# 겹치지 않음 / 다른 도구
OUT="$(run "$REPO" "$(input s1 Edit "$REPO/web/App.tsx")")"
check "겹치지 않음 → 출력 없음" "$([ -z "$OUT" ] && echo 1)"
OUT="$(run "$REPO" "$(input s3 Read "$REPO/auth/Login.java")")"
check "Edit·Write·MultiEdit 외 도구 → 검사 안 함" "$([ -z "$OUT" ] && echo 1)"

# 계속하기 뒤 PostToolUse에는 상대 카드가 한 번만 실린다
post() { printf '{"session_id":"s1","tool_name":"Edit","tool_input":{"file_path":"%s"}}' "$1" \
  | python3 "$HOOKS/lib.py" parse PostToolUse "$REPO" "$REPO/.teamai/local.json" | sed -n '5p'; }
check "계속하기 → overlapContinuedCards" "$(post "$REPO/auth/Login.java" | grep -q '"overlapContinuedCards":\["c-auth"\]' && echo 1)"
check "같은 파일 두 번째 PostToolUse → 싣지 않음" "$(post "$REPO/auth/Login.java" | grep -qv overlapContinuedCards && echo 1)"

# 경로 맞추기 공통 예시(서버 PathPatternsTest와 같은 파일)
python3 "$HOOKS/lib.py" path-cases "$HOOKS/tests/path-pattern-cases.json"
check "경로 맞추기 공통 예시 = 서버 결과" "$([ $? = 0 ] && echo 1)"

exit $FAIL
