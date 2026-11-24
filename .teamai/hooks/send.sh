#!/usr/bin/env bash
# Claude Code 훅 이벤트를 정제·마스킹하여 team-ai 서버로 전송한다.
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

# 개인 키 읽기: TEAMAI_KEY 환경 변수 우선, 없으면 .teamai/key 파일 사용
KEY="${TEAMAI_KEY:-}"
if [ -z "$KEY" ] && [ -f "$TEAMAI_DIR/key" ]; then
  KEY="$(awk 'NF && $0 !~ /^[[:space:]]*#/ { gsub(/\r/, ""); gsub(/^[[:space:]]+|[[:space:]]+$/, ""); print; exit }' "$TEAMAI_DIR/key" 2>/dev/null || true)"
fi
if [ -z "$KEY" ]; then
  exit 0
fi

if ! command -v python3 >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  exit 0
fi

parse_hook_stdin() {
  python3 - "$EVENT_ARG" "$PROJECT_ROOT" "$LOCAL_CFG" <<'PY' 2>/dev/null
import datetime
import json
import os
import re
import sys
import uuid

MASK = "[REDACTED]"
ALLOWED_EVENTS = {
    "SessionStart",
    "UserPromptSubmit",
    "PostToolUse",
    "PostToolUseFailure",
    "Stop",
    "SessionEnd",
}

MASK_RULES = [
    (
        re.compile(
            r"""(?i)(["']?[A-Za-z0-9_.-]*(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret)["']?)(\s*[=:]\s*)("[^"]*"|'[^']*'|[^\s,;&"']+)"""
        ),
        r"\1\2" + MASK,
    ),
    (re.compile(r"(?i)\b(bearer)\s+[A-Za-z0-9._~+/=-]{8,}"), r"\1 " + MASK),
    (re.compile(r"\bsk-[A-Za-z0-9_-]{16,}"), MASK),
    (re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}"), MASK),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}"), MASK),
    (re.compile(r"\bAKIA[0-9A-Z]{16}\b"), MASK),
    (re.compile(r"\bxox[abprs]-[A-Za-z0-9-]{10,}"), MASK),
    (re.compile(r"\bAIza[0-9A-Za-z_-]{30,}"), MASK),
    (re.compile(r"\btai_[mt]_[A-Za-z0-9]{16,}"), MASK),
    (
        re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
        MASK,
    ),
    (re.compile(r"\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}"), MASK),
    (
        re.compile(
            r"(?<![A-Za-z0-9_-])(?![0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?![A-Za-z0-9_-]))(?=[A-Za-z0-9_-]*[0-9])(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])"
        ),
        MASK,
    ),
]

TEST_CMD_RE = re.compile(
    r"(?i)(?:(?:\./)?gradlew\b.*\b(?:test|check|build)\b"
    r"|\bmvnw?\b.*\b(?:test|verify)\b"
    r"|\b(?:npm|pnpm|yarn|bun)\s+(?:run\s+)?test\b"
    r"|\b(?:vitest|jest|pytest|rspec|phpunit|mocha)\b"
    r"|\bgo\s+test\b"
    r"|\bcargo\s+test\b"
    r"|\bdotnet\s+test\b"
    r"|\bpython3?\s+-m\s+(?:pytest|unittest)\b)"
)

FAIL_TEXT_RE = re.compile(
    r"(?:Exit code [1-9]\d*|BUILD FAILED|FAIL\s+\S|FAILED\s+\(|Tests run:.*Failures:\s*[1-9])"
)


def mask(value):
    if not isinstance(value, str) or not value:
        return value
    res = value
    for pattern, repl in MASK_RULES:
        res = pattern.sub(repl, res)
    return res


def mask_and_truncate(value, max_len):
    masked = mask(value)
    if not isinstance(masked, str):
        return None
    masked = masked.strip()
    if not masked:
        return None
    if len(masked) <= max_len:
        return masked
    return masked[: max_len - 1] + "…"


def normalize_path(path, root):
    if not isinstance(path, str) or not path.strip():
        return None
    p = path.strip()
    try:
        real_root = os.path.realpath(root)
        real_p = os.path.realpath(p) if os.path.isabs(p) else os.path.realpath(os.path.join(root, p))
        if real_p == real_root or real_p.startswith(real_root + os.sep):
            p = os.path.relpath(real_p, real_root)
    except OSError:
        pass
    return mask_and_truncate(p.replace("\\", "/"), 1000)


def detect_test_result(event_name, tool_response):
    if event_name == "PostToolUseFailure":
        return "failed"
    if isinstance(tool_response, dict):
        for key in ("exit_code", "exitCode", "return_code", "returnCode"):
            if key in tool_response and isinstance(tool_response[key], int):
                return "passed" if tool_response[key] == 0 else "failed"
        if tool_response.get("is_error") is True or tool_response.get("isError") is True:
            return "failed"
        if tool_response.get("interrupted") is True or tool_response.get("success") is False:
            return "failed"
        combined = "\n".join(
            str(tool_response.get(k, "")) for k in ("stderr", "stdout", "error", "message") if tool_response.get(k)
        )
        if combined and FAIL_TEXT_RE.search(combined):
            return "failed"
        return "passed"
    if isinstance(tool_response, str) and FAIL_TEXT_RE.search(tool_response):
        return "failed"
    return "passed"


event_arg = sys.argv[1]
project_root = sys.argv[2]
local_cfg_path = sys.argv[3]

cfg = {}
if os.path.isfile(local_cfg_path):
    try:
        with open(local_cfg_path, "r", encoding="utf-8") as f:
            loaded = json.load(f)
            if isinstance(loaded, dict):
                cfg = loaded
    except Exception:
        cfg = {}

share_prompts = cfg.get("sharePrompts") is True
summary_enabled = cfg.get("summary", True) is not False
server_url = (os.environ.get("TEAMAI_URL") or cfg.get("serverUrl") or "http://localhost:8080").strip().rstrip("/")
agent = (os.environ.get("TEAMAI_AGENT") or cfg.get("agent") or "claude-code").strip()

raw_stdin = sys.stdin.read()
if not raw_stdin.strip():
    sys.exit(2)

try:
    data = json.loads(raw_stdin)
except Exception:
    sys.exit(2)

if not isinstance(data, dict):
    sys.exit(2)

event_name = (event_arg or data.get("hook_event_name") or "").strip()
if event_name not in ALLOWED_EVENTS:
    sys.exit(2)

session_id = str(data.get("session_id") or "").strip()
if not session_id:
    sys.exit(2)

payload = {
    "eventId": str(uuid.uuid4()),
    "event": event_name,
    "agent": agent,
    "sessionId": session_id[:100],
    "occurredAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z",
}

if event_name == "SessionStart":
    src = mask_and_truncate(data.get("source"), 100)
    if src:
        payload["source"] = src
elif event_name == "SessionEnd":
    reason = mask_and_truncate(data.get("reason"), 100)
    if reason:
        payload["reason"] = reason
elif event_name == "UserPromptSubmit":
    if share_prompts:
        prompt = mask_and_truncate(data.get("prompt"), 20000)
        if prompt:
            payload["prompt"] = prompt
elif event_name in ("PostToolUse", "PostToolUseFailure"):
    tool_name = mask_and_truncate(data.get("tool_name"), 100)
    if tool_name:
        payload["toolName"] = tool_name
    tool_input = data.get("tool_input") if isinstance(data.get("tool_input"), dict) else {}
    file_path = normalize_path(tool_input.get("file_path") or tool_input.get("notebook_path"), project_root)
    if file_path:
        payload["filePath"] = file_path
    if tool_name == "Bash":
        cmd = tool_input.get("command")
        if isinstance(cmd, str) and TEST_CMD_RE.search(cmd):
            masked_cmd = mask_and_truncate(cmd, 1000)
            if masked_cmd:
                payload["testCommand"] = masked_cmd
                payload["testResult"] = detect_test_result(event_name, data.get("tool_response"))

transcript_path = str(data.get("transcript_path") or "").strip()
stop_hook_active = data.get("stop_hook_active") is True
should_summarize = (
    event_name in ("Stop", "SessionEnd")
    and summary_enabled
    and not stop_hook_active
    and bool(transcript_path)
    and os.path.isfile(transcript_path)
)

print(server_url)
print("1" if should_summarize else "0")
print(session_id)
print(transcript_path)
print(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))
PY
}

read_outbox_batch() {
  python3 - "$OUTBOX" <<'PY' 2>/dev/null
import json
import sys

lines = []
with open(sys.argv[1], "r", encoding="utf-8") as f:
    for line in f:
        s = line.strip()
        if not s:
            continue
        try:
            lines.append(json.loads(s))
        except Exception:
            continue
        if len(lines) >= 500:
            break
if lines:
    print(json.dumps(lines, ensure_ascii=False, separators=(",", ":")))
PY
}

trim_outbox_batch() {
  python3 - "$OUTBOX" <<'PY' 2>/dev/null
import os
import sys

path = sys.argv[1]
with open(path, "r", encoding="utf-8") as f:
    remaining = []
    skipped = 0
    for line in f:
        s = line.strip()
        if not s:
            continue
        if skipped < 500:
            skipped += 1
            continue
        remaining.append(s)
if remaining:
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        f.write("\n".join(remaining) + "\n")
    os.replace(tmp, path)
else:
    try:
        os.remove(path)
    except OSError:
        pass
PY
}

PARSED="$(parse_hook_stdin)" || exit 0

SERVER_URL="$(printf '%s\n' "$PARSED" | sed -n '1p')"
SHOULD_SUMMARIZE="$(printf '%s\n' "$PARSED" | sed -n '2p')"
SESSION_ID="$(printf '%s\n' "$PARSED" | sed -n '3p')"
TRANSCRIPT_PATH="$(printf '%s\n' "$PARSED" | sed -n '4p')"
PAYLOAD_JSON="$(printf '%s\n' "$PARSED" | sed -n '5p')"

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
      BATCH_JSON="$(read_outbox_batch)"
      if [ -n "$BATCH_JSON" ]; then
        BATCH_STATUS="$(printf '%s' "$BATCH_JSON" | curl -sS -m 3 -o /dev/null -w '%{http_code}' \
          -H "Authorization: Bearer $KEY" \
          -H "Content-Type: application/json" \
          -X POST --data-binary @- \
          "$SERVER_URL/v1/events/batch" 2>/dev/null)" || BATCH_STATUS="000"
        case "$BATCH_STATUS" in
          2*)
            trim_outbox_batch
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
    # 3) Stop 또는 SessionEnd이면 백그라운드로 세션 요약을 생성해 전송한다.
    if [ "$SHOULD_SUMMARIZE" = "1" ] && [ -x "$SCRIPT_DIR/summarize.sh" ]; then
      TEAMAI_SUMMARY=1 TEAMAI_KEY="$KEY" nohup "$SCRIPT_DIR/summarize.sh" \
        "$SERVER_URL" "$SESSION_ID" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" \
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
