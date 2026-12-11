#!/usr/bin/env bash
# team-ai 요약 횟수 보기·바꾸기(팀원마다, 웹 내 설정에도 올림). 웹과 이 명령 중 마지막에 바꾼 값을 쓴다.
#   bash .teamai/hooks/summary-frequency.sh           → 지금 값 보기
#   bash .teamai/hooks/summary-frequency.sh every     → 답변이 끝날 때마다·세션 끝(기본, 원래 방식)
#   bash .teamai/hooks/summary-frequency.sh reduced   → 줄이기(30분마다·브랜치 바꿀 때·세션 끝, Antigravity는 10분마다)
#   bash .teamai/hooks/summary-frequency.sh minimal   → 최소(1시간마다·브랜치 바꿀 때·세션 끝, Antigravity는 30분마다)
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel 2>/dev/null || (cd "$SCRIPT_DIR/../.." && pwd))"
. "$SCRIPT_DIR/py.sh"
teamai_find_python "$ROOT" || { echo "✗ python을 찾지 못했어요."; exit 1; }
teamai_py "$SCRIPT_DIR/lib.py" summary-frequency "$ROOT" "$@"
