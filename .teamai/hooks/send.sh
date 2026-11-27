#!/usr/bin/env bash
# Claude Code·Codex·Antigravity 훅 이벤트를 정제·마스킹하여 team-ai 서버로 전송한다.
# 서버가 응답하지 않아도 작업을 막지 않고 .teamai/outbox.jsonl에 적재한 뒤 다음 훅에서 재전송한다.

set -u

# 요약용 claude -p 세션이 다시 기록되지 않도록 즉시 종료한다.
if [ "${TEAMAI_SUMMARY:-}" = "1" ]; then
  exit 0
fi

EVENT_ARG="${1:-}"
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
DEFAULT_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PROJECT_ROOT="${CLAUDE_PROJECT_DIR:-$DEFAULT_ROOT}"
TEAMAI_DIR="$PROJECT_ROOT/.teamai"
LOCAL_CFG="$TEAMAI_DIR/local.json"
OUTBOX="$TEAMAI_DIR/outbox.jsonl"
OUTBOX_LOCK="$TEAMAI_DIR/.outbox.lock"
LIB_PY="$SCRIPT_DIR/lib.py"

# 기록 키 읽기: TEAMAI_KEY 환경 변수 우선, 없으면 .teamai/key 파일 사용
KEY="${TEAMAI_KEY:-}"
if [ -z "$KEY" ] && [ -f "$TEAMAI_DIR/key" ]; then
  KEY="$(awk 'NF && $0 !~ /^[[:space:]]*#/ { gsub(/\r/, ""); gsub(/^[[:space:]]+|[[:space:]]+$/, ""); print; exit }' "$TEAMAI_DIR/key" 2>/dev/null || true)"
fi
if [ -z "$KEY" ]; then
  exit 0
fi

if ! command -v curl >/dev/null 2>&1 || [ ! -f "$LIB_PY" ] || [ ! -f "$SCRIPT_DIR/py.sh" ]; then
  exit 0
fi
. "$SCRIPT_DIR/py.sh"
teamai_find_python "$PROJECT_ROOT" || exit 0

PARSED="$(teamai_py "$LIB_PY" parse "$EVENT_ARG" "$PROJECT_ROOT" "$LOCAL_CFG" 2>/dev/null)" || exit 0

SERVER_URL="$(printf '%s\n' "$PARSED" | sed -n '1p')"
SHOULD_SUMMARIZE="$(printf '%s\n' "$PARSED" | sed -n '2p')"
SESSION_ID="$(printf '%s\n' "$PARSED" | sed -n '3p')"
TRANSCRIPT_PATH="$(printf '%s\n' "$PARSED" | sed -n '4p')"
PAYLOAD_JSON="$(printf '%s\n' "$PARSED" | sed -n '5p')"
ENCODED_CARD_ID="$(printf '%s\n' "$PARSED" | sed -n '6p')"
CHECK_OVERLAP="$(printf '%s\n' "$PARSED" | sed -n '7p')"
ENCODED_SESSION_ID="$(printf '%s\n' "$PARSED" | sed -n '8p')"
REFRESH_WATCH="$(printf '%s\n' "$PARSED" | sed -n '9p')"
AGENT="$(printf '%s\n' "$PARSED" | sed -n '10p')"

if [ -z "$SERVER_URL" ] || [ -z "$PAYLOAD_JSON" ]; then
  exit 0
fi

acquire_lock() {
  mkdir -p "$TEAMAI_DIR" 2>/dev/null || return 1
  local attempt=0
  while ! mkdir "$OUTBOX_LOCK" 2>/dev/null; do
    attempt=$((attempt + 1))
    if [ "$attempt" -ge 10 ]; then
      if [ -n "$(find "$OUTBOX_LOCK" -maxdepth 0 -mmin +1 2>/dev/null)" ]; then
        rmdir "$OUTBOX_LOCK" 2>/dev/null || true
      else
        return 1
      fi
    fi
    sleep 0.05
  done
  return 0
}

release_lock() {
  rmdir "$OUTBOX_LOCK" 2>/dev/null || true
}

queue_event() {
  mkdir -p "$TEAMAI_DIR" 2>/dev/null || true
  if acquire_lock; then
    printf '%s\n' "$PAYLOAD_JSON" >> "$OUTBOX" 2>/dev/null || true
    release_lock
  else
    printf '%s\n' "$PAYLOAD_JSON" >> "$OUTBOX" 2>/dev/null || true
  fi
}

# 1) outbox에 밀린 이벤트가 있으면 먼저 일괄 재전송한다.
FLUSH_FAILED=0
if [ -s "$OUTBOX" ]; then
  if acquire_lock; then
    if [ -s "$OUTBOX" ]; then
      BATCH_JSON="$(teamai_py "$LIB_PY" read-outbox "$OUTBOX" 2>/dev/null || true)"
      if [ -n "$BATCH_JSON" ]; then
        BATCH_STATUS="$(printf '%s' "$BATCH_JSON" | curl -sS -m 3 -o /dev/null -w '%{http_code}' \
          -H "Authorization: Bearer $KEY" \
          -H "Content-Type: application/json" \
          -X POST --data-binary @- \
          "$SERVER_URL/v1/events/batch" 2>/dev/null)" || BATCH_STATUS="000"
        case "$BATCH_STATUS" in
          2*)
            teamai_py "$LIB_PY" trim-outbox "$OUTBOX" 2>/dev/null || true
            ;;
          *)
            # 서버가 여전히 응답하지 않으면 현재 이벤트도 outbox에 쌓고 바로 종료한다.
            printf '%s\n' "$PAYLOAD_JSON" >> "$OUTBOX" 2>/dev/null || true
            FLUSH_FAILED=1
            ;;
        esac
      fi
    fi
    release_lock
  fi
fi

if [ "$FLUSH_FAILED" = "1" ]; then
  exit 0
fi

# 2) 현재 이벤트를 POST /v1/events로 전송한다.
HTTP_CODE="$(printf '%s' "$PAYLOAD_JSON" | curl -sS -m 3 -o /dev/null -w '%{http_code}' \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -X POST --data-binary @- \
  "$SERVER_URL/v1/events" 2>/dev/null)" || HTTP_CODE="000"

case "$HTTP_CODE" in
  2*)
    # 3) TEAMAI_CARD로 시작한 SessionStart이면 짧은 제한 시간 안에 카드와 공용 규칙 문맥을 내보낸다.
    if [ -n "$ENCODED_CARD_ID" ]; then
      # 공용 규칙 주의(승인 대기·숨은 지시 의심) 건수를 카드와 동시에 읽는다. 늦거나 실패하면 비워 두고 그냥 시작한다.
      ATTENTION_FILE="$(mktemp 2>/dev/null || true)"
      if [ -n "$ATTENTION_FILE" ]; then
        curl -sS -f --connect-timeout 1 -m 2 -o "$ATTENTION_FILE" \
          -H "Authorization: Bearer $KEY" \
          "$SERVER_URL/v1/rules/attention" >/dev/null 2>&1 &
        ATTENTION_PID=$!
      fi
      CARD_JSON="$(curl -sS -f --connect-timeout 1 -m 2 \
        -H "Authorization: Bearer $KEY" \
        "$SERVER_URL/api/cards/$ENCODED_CARD_ID" 2>/dev/null || true)"
      TEAMAI_RULES_ATTENTION=""
      if [ -n "$ATTENTION_FILE" ]; then
        wait "$ATTENTION_PID" 2>/dev/null || true
        TEAMAI_RULES_ATTENTION="$(cat "$ATTENTION_FILE" 2>/dev/null || true)"
        rm -f "$ATTENTION_FILE"
      fi
      if [ -n "$CARD_JSON" ]; then
        printf '%s' "$CARD_JSON" | TEAMAI_RULES_ATTENTION="$TEAMAI_RULES_ATTENTION" \
          teamai_py "$LIB_PY" card-context "$PROJECT_ROOT" 2>/dev/null || true
      fi
    fi
    # 4) Stop 또는 SessionEnd에서 바뀐 파일을 보냈으면 겹침을 짧은 제한 시간으로 읽어 화면 알림만 띄운다(막지 않음).
    if [ "$CHECK_OVERLAP" = "1" ] && [ -n "$ENCODED_SESSION_ID" ]; then
      OVERLAP_JSON="$(curl -sS -f --connect-timeout 1 -m 2 \
        -H "Authorization: Bearer $KEY" \
        "$SERVER_URL/v1/sessions/$ENCODED_SESSION_ID/overlaps" 2>/dev/null || true)"
      if [ -n "$OVERLAP_JSON" ]; then
        printf '%s' "$OVERLAP_JSON" | teamai_py "$LIB_PY" overlap-warning 2>/dev/null || true
      fi
    fi
    # 5) SessionStart·UserPromptSubmit이면 작업 전 겹침 검사 목록을 받아 둔다(실패하면 이전 목록을 그대로 쓴다).
    if [ "$REFRESH_WATCH" = "1" ]; then
      # 백그라운드로 받아 훅 응답 시간을 늘리지 않는다. 저장은 바꿔 끼우기라 반쯤 쓴 목록을 읽지 않는다.
      ( WATCH_JSON="$(curl -sS -f --connect-timeout 1 -m 3 \
          -H "Authorization: Bearer $KEY" \
          "$SERVER_URL/v1/overlap-watch" 2>/dev/null || true)"
        if [ -n "$WATCH_JSON" ]; then
          printf '%s' "$WATCH_JSON" | teamai_py "$LIB_PY" save-watch "$PROJECT_ROOT" 2>/dev/null || true
        fi ) </dev/null >/dev/null 2>&1 &
    fi
    # 6) Stop 또는 SessionEnd이면 백그라운드로 세션 요약을 생성해 전송한다.
    if [ "$SHOULD_SUMMARIZE" = "1" ] && [ -x "$SCRIPT_DIR/summarize.sh" ]; then
      TEAMAI_SUMMARY=1 TEAMAI_KEY="$KEY" nohup "$SCRIPT_DIR/summarize.sh" \
        "$SERVER_URL" "$SESSION_ID" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" "$AGENT" \
        </dev/null >/dev/null 2>&1 &
    fi
    ;;
  000|429|5*)
    queue_event
    ;;
  *)
    # 401/403/400 등 클라이언트 오류는 무한 재전송을 피하고 조용히 종료한다.
    ;;
esac

exit 0
