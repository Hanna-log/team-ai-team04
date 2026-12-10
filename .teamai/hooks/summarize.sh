#!/usr/bin/env bash
# 요약할 때가 되면(브랜치를 옮김·세션 끝·답변 끝에 30분 지남) 백그라운드로 실행되어 팀원 본인의 AI로 짧은 한국어 요약을 만들고
# POST /v1/sessions/{sessionId}/summary 로 전송한다. TEAMAI_SEG_JOBS(브랜치 목록 JSON)가 있으면 브랜치마다
# 아직 요약하지 않은 구간을 이전 요약과 합쳐 <세션ID>@<브랜치> 세션으로 보낸다.

set -u

export TEAMAI_SUMMARY=1

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
LIB_PY="$SCRIPT_DIR/lib.py"

SERVER_URL="${1:-}"
SESSION_ID="${2:-}"
TRANSCRIPT_PATH="${3:-}"
PROJECT_ROOT="${4:-.}"
AGENT="${5:-claude-code}"
KEY="${TEAMAI_KEY:-}"

if [ -z "$SERVER_URL" ] || [ -z "$SESSION_ID" ] || [ -z "$TRANSCRIPT_PATH" ] || [ -z "$KEY" ]; then
  exit 0
fi

if [ ! -f "$TRANSCRIPT_PATH" ] || [ ! -f "$LIB_PY" ]; then
  exit 0
fi

if ! command -v curl >/dev/null 2>&1 || [ ! -f "$SCRIPT_DIR/py.sh" ]; then
  exit 0
fi
. "$SCRIPT_DIR/py.sh"
teamai_find_python "$PROJECT_ROOT" || exit 0

# Codex 세션은 codex exec, Antigravity 세션은 agy -p, 그 밖은 claude -p로 팀원 본인이 요약한다(ADR 0004·0009·0010).
if [ "$AGENT" = "antigravity" ]; then
  AI_BIN="${TEAMAI_AGY_BIN:-$(command -v agy 2>/dev/null || true)}"
  SUB=summarize-agy
elif [ "$AGENT" = "codex" ]; then
  AI_BIN="${TEAMAI_CODEX_BIN:-$(command -v codex 2>/dev/null || true)}"
  SUB=summarize-codex
else
  AI_BIN="$(command -v claude 2>/dev/null || true)"
  if [ -z "$AI_BIN" ] && [ -x "${HOME:-}/.local/bin/claude" ]; then
    AI_BIN="$HOME/.local/bin/claude"
  fi
  SUB=summarize
fi
if [ -z "$AI_BIN" ]; then
  exit 0
fi

if [ -n "${TEAMAI_SEG_JOBS:-}" ] && [ "${TEAMAI_SEG_JOBS:-}" != "[]" ]; then
  TEAMAI_KEY="$KEY" teamai_py "$LIB_PY" summarize-segments "$AGENT" "$AI_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" \
    "$SERVER_URL" "$SESSION_ID" "$TEAMAI_SEG_JOBS" >/dev/null 2>&1 || true
  exit 0
fi

SUMMARY_BODY="$(teamai_py "$LIB_PY" "$SUB" "$AI_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" 2>/dev/null || true)"
if [ -z "$SUMMARY_BODY" ]; then
  exit 0
fi

ENCODED_ID="$(teamai_py "$LIB_PY" urlencode "$SESSION_ID" 2>/dev/null || printf '%s' "$SESSION_ID")"

printf '%s' "$SUMMARY_BODY" | curl -sS -m 10 -o /dev/null \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -X POST --data-binary @- \
  "$SERVER_URL/v1/sessions/$ENCODED_ID/summary" 2>/dev/null || true

exit 0
