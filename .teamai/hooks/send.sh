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
LIB_PY="$SCRIPT_DIR/lib.py"

# 개인 키 읽기: TEAMAI_KEY 환경 변수 우선, 없으면 .teamai/key 파일 사용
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
REFRESH_MODELS="$(printf '%s\n' "$PARSED" | sed -n '11p')"
SUMMARY_JOBS="$(printf '%s\n' "$PARSED" | sed -n '12p')"
FLUSH_LEFTOVERS="$(printf '%s\n' "$PARSED" | sed -n '13p')"

if [ -z "$SERVER_URL" ] || [ -z "$PAYLOAD_JSON" ]; then
  exit 0
fi

# 먼저 아웃박스에 기록해 전송 도중 훅이 종료되어도 같은 ID로 재전송한다.
if printf '%s\n' "$PAYLOAD_JSON" | TEAMAI_KEY="$KEY" \
    teamai_py "$LIB_PY" deliver-outbox "$OUTBOX" "$SERVER_URL" 2>/dev/null; then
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
        printf '%s' "$OVERLAP_JSON" | teamai_py "$LIB_PY" overlap-warning "$PROJECT_ROOT" 2>/dev/null || true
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
    # 6) SessionStart·Stop·SessionEnd이면 웹 내 설정의 AI별 요약 모델을 받아 대화 중 명령으로 바꾼 값과 맞춘다(작업 모델 설정 파일은 건드리지 않음).
    #    백그라운드로 받아 세션을 막지 않는다. 서버가 꺼져 있거나 답이 틀리면 지난 값과 설정 파일을 그대로 둔다.
    if [ "$REFRESH_MODELS" = "1" ]; then
      ( MODELS_JSON="$(curl -sS -f --connect-timeout 1 -m 3 \
          -H "Authorization: Bearer $KEY" \
          "$SERVER_URL/api/me/models" 2>/dev/null || true)"
        if [ -n "$MODELS_JSON" ]; then
          printf '%s' "$MODELS_JSON" | TEAMAI_KEY="$KEY" TEAMAI_URL="$SERVER_URL" \
            teamai_py "$LIB_PY" save-models "$PROJECT_ROOT" 2>/dev/null || true
        fi ) </dev/null >/dev/null 2>&1 &
    fi
    # 7) 브랜치를 옮겼거나, 세션을 끝냈거나, 답변 끝에 요약할 때가 됐으면 백그라운드로 브랜치별 요약을 만들어 보낸다.
    if [ "$SHOULD_SUMMARIZE" = "1" ] && [ -x "$SCRIPT_DIR/summarize.sh" ]; then
      TEAMAI_SUMMARY=1 TEAMAI_KEY="$KEY" TEAMAI_SEG_JOBS="$SUMMARY_JOBS" nohup "$SCRIPT_DIR/summarize.sh" \
        "$SERVER_URL" "$SESSION_ID" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" "$AGENT" \
        </dev/null >/dev/null 2>&1 &
    fi
    # 8) 세션을 시작하면, 세션 끝 신호 없이 닫힌 지난 세션(Antigravity·강제 종료)의 남은 구간을 백그라운드로 요약한다.
    if [ "$FLUSH_LEFTOVERS" = "1" ]; then
      TEAMAI_SUMMARY=1 TEAMAI_KEY="$KEY" nohup "${TEAMAI_PY[@]}" "$LIB_PY" flush-leftovers "$PROJECT_ROOT" "$SERVER_URL" "$SESSION_ID" \
        </dev/null >/dev/null 2>&1 &
    fi
fi

# Antigravity의 새 질문(PreInvocation)이면 지난 답변 끝에 못 띄운 알림(겹침·검사 결과)을 화면에 띄운다. 서버가 꺼져 있어도 띄운다.
if [ "$AGENT" = "antigravity" ] && [ "$EVENT_ARG" = "UserPromptSubmit" ]; then
  teamai_py "$LIB_PY" agy-notice "$PROJECT_ROOT" 2>/dev/null || true
fi

exit 0
