#!/usr/bin/env bash
# team-ai 요약 모델 보기·바꾸기(이 프로젝트, 내 컴퓨터만). 작업 모델은 건드리지 않는다.
#   bash .teamai/hooks/summary-model.sh                 → Claude Code 요약 모델 보기
#   bash .teamai/hooks/summary-model.sh sonnet          → Claude Code 요약 모델을 sonnet으로
#   bash .teamai/hooks/summary-model.sh codex <모델>    → Codex 요약 모델(agy도 같은 방식)
#   bash .teamai/hooks/summary-model.sh default         → 기본값(Claude Code는 haiku)으로 되돌리기
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel 2>/dev/null || (cd "$SCRIPT_DIR/../.." && pwd))"
. "$SCRIPT_DIR/py.sh"
teamai_find_python "$ROOT" || { echo "✗ python을 찾지 못했어요."; exit 1; }
AGENT=claude
case "${1:-}" in
  claude|claude-code|codex|agy|antigravity) AGENT="$1"; shift ;;
esac
teamai_py "$SCRIPT_DIR/lib.py" summary-model "$ROOT" "$AGENT" "$@"
