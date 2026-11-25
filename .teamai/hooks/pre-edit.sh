#!/usr/bin/env bash
# PreToolUse(Edit·Write·MultiEdit): 받아 둔 겹침 검사 목록(.teamai/overlap-watch.json)과만 비교한다.
# 네트워크를 쓰지 않으며, 목록이 없거나 깨졌으면 경고 없이 통과한다. 겹치면 계속할지 사람에게 묻는다(같은 세션·같은 파일은 한 번).

set -u

if [ "${TEAMAI_SUMMARY:-}" = "1" ]; then
  exit 0
fi

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
DEFAULT_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PROJECT_ROOT="${CLAUDE_PROJECT_DIR:-$DEFAULT_ROOT}"

if [ ! -f "$PROJECT_ROOT/.teamai/overlap-watch.json" ] || ! command -v python3 >/dev/null 2>&1; then
  exit 0
fi

python3 "$SCRIPT_DIR/lib.py" pre-edit "$PROJECT_ROOT" 2>/dev/null || true
exit 0
