#!/usr/bin/env bash
# Stop / SessionEnd 시 백그라운드로 실행되어 팀원 본인의 claude -p로 짧은 한국어 요약을 만들고
# POST /v1/sessions/{sessionId}/summary 로 전송한다.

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

if ! command -v python3 >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  exit 0
fi

# Codex 세션은 codex exec, Antigravity 세션은 agy -p, 그 밖은 claude -p로 팀원 본인이 요약한다(ADR 0004·0009·0010).
if [ "$AGENT" = "antigravity" ]; then
  AGY_BIN="${TEAMAI_AGY_BIN:-$(command -v agy 2>/dev/null || true)}"
  if [ -z "$AGY_BIN" ]; then
    exit 0
  fi
  SUMMARY_BODY="$(python3 "$LIB_PY" summarize-agy "$AGY_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" 2>/dev/null || true)"
elif [ "$AGENT" = "codex" ]; then
  CODEX_BIN="${TEAMAI_CODEX_BIN:-$(command -v codex 2>/dev/null || true)}"
  if [ -z "$CODEX_BIN" ]; then
    exit 0
  fi
  SUMMARY_BODY="$(python3 "$LIB_PY" summarize-codex "$CODEX_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" 2>/dev/null || true)"
else
  CLAUDE_BIN="$(command -v claude 2>/dev/null || true)"
  if [ -z "$CLAUDE_BIN" ] && [ -x "${HOME:-}/.local/bin/claude" ]; then
    CLAUDE_BIN="$HOME/.local/bin/claude"
  fi
  if [ -z "$CLAUDE_BIN" ]; then
    exit 0
  fi
  SUMMARY_BODY="$(python3 "$LIB_PY" summarize "$CLAUDE_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" 2>/dev/null || true)"
fi
if [ -z "$SUMMARY_BODY" ]; then
  exit 0
fi

ENCODED_ID="$(python3 "$LIB_PY" urlencode "$SESSION_ID" 2>/dev/null || printf '%s' "$SESSION_ID")"

printf '%s' "$SUMMARY_BODY" | curl -sS -m 10 -o /dev/null \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -X POST --data-binary @- \
  "$SERVER_URL/v1/sessions/$ENCODED_ID/summary" 2>/dev/null || true

exit 0
