#!/usr/bin/env bash
set -euo pipefail

HOOK="$(cd "$(dirname "$0")/.." && pwd)/block-dangerous-git.sh"
PASS=0
FAIL=0

assert_blocked() {
  local cmd="$1"
  local rc=0
  printf '{"tool_input":{"command":"%s"}}' "$cmd" | bash "$HOOK" >/dev/null 2>&1 || rc=$?
  if [ "$rc" -eq 2 ]; then
    PASS=$((PASS + 1))
  else
    echo "FAIL (expected exit 2, got $rc): $cmd" >&2
    FAIL=$((FAIL + 1))
  fi
}

assert_allowed() {
  local cmd="$1"
  local rc=0
  printf '{"tool_input":{"command":"%s"}}' "$cmd" | bash "$HOOK" >/dev/null 2>&1 || rc=$?
  if [ "$rc" -eq 0 ]; then
    PASS=$((PASS + 1))
  else
    echo "FAIL (expected exit 0, got $rc): $cmd" >&2
    FAIL=$((FAIL + 1))
  fi
}

assert_blocked "git push --force"
assert_blocked "git push -f"
assert_blocked "git reset --hard"
assert_blocked "git clean -f"
assert_blocked "git checkout -- ."
assert_blocked "git branch -D feature"

assert_allowed "git status"
assert_allowed "git restore --staged ."

echo "block-dangerous-git: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
