#!/usr/bin/env bash
# 키트 버전·원문 공유 상태 싣기 시험(ops/01): bash .teamai/hooks/tests/test_kit_version.sh
# 이벤트에 .teamai/VERSION과 원문 공유 켬·끔이 실리고, 원문 공유가 꺼져 있으면(기본) 원문은 실리지 않는다.
set -u
HOOKS="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }
line() { sed -n "${1}p"; }

mkdir -p "$TMP/repo/.teamai"
git -C "$TMP/repo" init -q
git -C "$TMP/repo" -c user.email=t@t -c user.name=t commit -q --allow-empty -m init
printf '2026.12.11.1\n' > "$TMP/repo/.teamai/VERSION"
printf '{}\n' > "$TMP/off.json"
printf '{"sharePrompts": true}\n' > "$TMP/on.json"

parse() { printf '%s' "$3" | python3 "$HOOKS/lib.py" parse "$1" "$TMP/repo" "$2"; }
PROMPT='{"session_id":"k-1","hook_event_name":"UserPromptSubmit","prompt":"비밀 아닌 질문"}'

OUT="$(parse UserPromptSubmit "$TMP/off.json" "$PROMPT")"
check "기본: 키트 버전 실림" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d.get("kitVersion")=="2026.12.11.1" else 0')"
check "기본: 원문 공유 끔으로 실림" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d.get("sharePrompts") is False else 0')"
check "기본: 원문은 안 실림" "$(printf '%s\n' "$OUT" | line 5 | field '1 if "prompt" not in d else 0')"

OUT="$(parse UserPromptSubmit "$TMP/on.json" "$PROMPT")"
check "켬: 원문 공유 켬과 원문" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d.get("sharePrompts") is True and d.get("prompt")=="비밀 아닌 질문" else 0')"

OUT="$(parse SessionStart "$TMP/off.json" '{"session_id":"k-2","hook_event_name":"SessionStart","source":"startup"}')"
check "다른 이벤트에도 키트 버전" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d.get("kitVersion")=="2026.12.11.1" else 0')"

printf 'x' > "$TMP/repo/a.txt"
OUT="$(parse HumanWork "$TMP/off.json" '{"git_hook":"post-checkout"}')"
check "직접 작업(git 훅)에도 키트 버전" "$(printf '%s\n' "$OUT" | line 5 | field '1 if d.get("kitVersion")=="2026.12.11.1" and d.get("sharePrompts") is False else 0')"

# 옛 키트처럼 VERSION이 없거나 모양이 이상하면 버전 칸을 싣지 않는다(서버가 옛 키트로 본다).
rm "$TMP/repo/.teamai/VERSION"
OUT="$(parse SessionStart "$TMP/off.json" '{"session_id":"k-3","hook_event_name":"SessionStart"}')"
check "VERSION 없음 → 버전 칸 없음" "$(printf '%s\n' "$OUT" | line 5 | field '1 if "kitVersion" not in d else 0')"
printf 'rm -rf /; echo\n' > "$TMP/repo/.teamai/VERSION"
OUT="$(parse SessionStart "$TMP/off.json" '{"session_id":"k-4","hook_event_name":"SessionStart"}')"
check "이상한 VERSION → 버전 칸 없음" "$(printf '%s\n' "$OUT" | line 5 | field '1 if "kitVersion" not in d else 0')"

exit "$FAIL"
