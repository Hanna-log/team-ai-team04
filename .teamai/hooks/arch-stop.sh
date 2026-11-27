#!/usr/bin/env bash
# Stop 훅: arch_stop.py를 py.sh로 찾은 파이썬으로 실행한다(Windows에서 python3 이름이 없어도 돈다).
# 파이썬을 못 찾으면 막지 않고 끝난다. 훅 입력 JSON(stdin)과 인자는 그대로 넘긴다.
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
. "$SCRIPT_DIR/py.sh" 2>/dev/null || exit 0
ROOT="${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel 2>/dev/null || printf '%s' "$SCRIPT_DIR/../..")}"
teamai_find_python "$ROOT" || exit 0
exec "${TEAMAI_PY[@]}" "$SCRIPT_DIR/arch_stop.py" "$@"
