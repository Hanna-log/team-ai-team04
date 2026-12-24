#!/usr/bin/env bash
# 카드 없이 연 AI 세션이 SessionStart·Stop에 지금 브랜치를 보내는지 시험: bash .teamai/hooks/tests/test_session_branch.sh
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }

mkdir -p "$TMP/repo"
git -C "$TMP/repo" init -q -b develop
git -C "$TMP/repo" -c user.email=t@t -c user.name=t commit -q --allow-empty -m init
printf '{"agent": "claude-code"}\n' > "$TMP/local.json"

parse() { printf '%s' "$2" | python3 "$HOOKS/lib.py" parse "$1" "$TMP/repo" "$TMP/local.json" | sed -n 5p; }
COMMON='"session_id":"br-1","transcript_path":null,"cwd":"'"$TMP/repo"'"'

OUT="$(parse SessionStart '{'"$COMMON"',"hook_event_name":"SessionStart","source":"startup"}')"
check "SessionStart → 지금 브랜치" "$(printf '%s' "$OUT" | field '1 if d.get("branch")=="develop" and "cardId" not in d else 0')"

git -C "$TMP/repo" checkout -q -b feat/user-165-login
OUT="$(parse Stop '{'"$COMMON"',"hook_event_name":"Stop","stop_hook_active":false}')"
check "세션 중 브랜치를 옮기면 Stop에 새 브랜치" "$(printf '%s' "$OUT" | field '1 if d.get("branch")=="feat/user-165-login" else 0')"

OUT="$(TEAMAI_CARD=c-1 parse SessionStart '{'"$COMMON"',"hook_event_name":"SessionStart","source":"startup"}')"
check "카드로 연 세션은 브랜치 대신 카드 ID" "$(printf '%s' "$OUT" | field '1 if d.get("cardId")=="c-1" and "branch" not in d else 0')"
OUT="$(TEAMAI_CARD=c-1 parse Stop '{'"$COMMON"',"hook_event_name":"Stop","stop_hook_active":false}')"
check "카드로 연 세션의 Stop엔 브랜치 없음" "$(printf '%s' "$OUT" | field '1 if "branch" not in d else 0')"

git -C "$TMP/repo" checkout -q --detach
OUT="$(parse Stop '{'"$COMMON"',"hook_event_name":"Stop","stop_hook_active":false}')"
check "분리된 HEAD면 브랜치 안 보냄" "$(printf '%s' "$OUT" | field '1 if "branch" not in d else 0')"

git -C "$TMP/repo" checkout -q -b feat/notification-108-notification-domain-events
OUT="$(parse Stop '{'"$COMMON"',"hook_event_name":"Stop","stop_hook_active":false}')"
check "32자 이상 긴 브랜치명도 [REDACTED]로 가리지 않고 그대로 보냄" "$(printf '%s' "$OUT" | field '1 if d.get("branch")=="feat/notification-108-notification-domain-events" else 0')"

git -C "$TMP/repo" checkout -q -b feat/ghp_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
OUT="$(parse Stop '{'"$COMMON"',"hook_event_name":"Stop","stop_hook_active":false}')"
check "명시적 비밀 토큰 접두사가 든 브랜치명은 여전히 가림" "$(printf '%s' "$OUT" | field '1 if d.get("branch")=="feat/[REDACTED]" else 0')"

OUT="$(parse PostToolUse '{'"$COMMON"',"hook_event_name":"PostToolUse","tool_name":"Read","tool_input":{"file_path":"a"}}')"
check "다른 이벤트엔 브랜치 없음" "$(printf '%s' "$OUT" | field '1 if "branch" not in d else 0')"

exit $FAIL
