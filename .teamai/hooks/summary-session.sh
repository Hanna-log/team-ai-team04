#!/usr/bin/env bash
# team-ai 이 세션 기록 끄기·켜기(AI 대화 안에서 실행).
# 기본은 새 세션마다 켜진 상태로 시작하며, .teamai/local.json에 "defaultOff": true를 넣으면 새 세션이 꺼진 상태로 시작한다.
#   bash .teamai/hooks/summary-session.sh off      → 이 세션 기록 끄기(요약·활동 기록 모두 안 보냄)
#   bash .teamai/hooks/summary-session.sh on       → 켠 시점부터 기록·요약(끈 동안의 대화는 빠짐)
#   bash .teamai/hooks/summary-session.sh on all   → 끈 동안의 대화까지 다시 읽어 요약 + 계속 기록
# 실제 전환은 이 명령을 실행한 도구 호출의 훅(PostToolUse)이 세션 ID로 한다.
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel 2>/dev/null || (cd "$SCRIPT_DIR/../.." && pwd))"
. "$SCRIPT_DIR/py.sh"
teamai_find_python "$ROOT" || { echo "✗ python을 찾지 못했어요."; exit 1; }
teamai_py "$SCRIPT_DIR/lib.py" summary-session "$@"
