#!/usr/bin/env bash
# Stop / SessionEnd 시 백그라운드로 실행되어 팀원 본인의 claude -p로 짧은 한국어 요약을 만들고
# POST /v1/sessions/{sessionId}/summary 로 전송한다.

set -u

export TEAMAI_SUMMARY=1

SERVER_URL="${1:-}"
SESSION_ID="${2:-}"
TRANSCRIPT_PATH="${3:-}"
PROJECT_ROOT="${4:-.}"
KEY="${TEAMAI_KEY:-}"

if [ -z "$SERVER_URL" ] || [ -z "$SESSION_ID" ] || [ -z "$TRANSCRIPT_PATH" ] || [ -z "$KEY" ]; then
  exit 0
fi

if [ ! -f "$TRANSCRIPT_PATH" ]; then
  exit 0
fi

CLAUDE_BIN="$(command -v claude 2>/dev/null || true)"
if [ -z "$CLAUDE_BIN" ] && [ -x "${HOME:-}/.local/bin/claude" ]; then
  CLAUDE_BIN="$HOME/.local/bin/claude"
fi
if [ -z "$CLAUDE_BIN" ] || ! command -v python3 >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  exit 0
fi

build_summary_json() {
  python3 - "$CLAUDE_BIN" "$TRANSCRIPT_PATH" "$PROJECT_ROOT" <<'PY' 2>/dev/null
import json
import os
import re
import subprocess
import sys

MASK = "[REDACTED]"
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


def mask(text):
    res = text
    for pattern, repl in MASK_RULES:
        res = pattern.sub(repl, res)
    return res


def extract_content(content):
    if isinstance(content, str):
        return [content.strip()] if content.strip() else []
    out = []
    if isinstance(content, list):
        for block in content:
            if isinstance(block, str) and block.strip():
                out.append(block.strip())
            elif isinstance(block, dict):
                btype = block.get("type")
                if btype == "text" and isinstance(block.get("text"), str) and block["text"].strip():
                    out.append(block["text"].strip())
                elif btype == "tool_use":
                    name = block.get("name", "tool")
                    inp = block.get("input") if isinstance(block.get("input"), dict) else {}
                    target = inp.get("file_path") or inp.get("command") or ""
                    out.append(f"[도구 {name}] {str(target)[:160]}".strip())
    return out


def read_transcript(path):
    entries = []
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        raw = f.read()
    lines = [ln.strip() for ln in raw.splitlines() if ln.strip()]
    parsed_any = False
    for ln in lines:
        try:
            obj = json.loads(ln)
        except Exception:
            continue
        if not isinstance(obj, dict):
            continue
        parsed_any = True
        role = obj.get("type") or obj.get("role")
        msg = obj.get("message") if isinstance(obj.get("message"), dict) else obj
        if isinstance(msg.get("role"), str):
            role = msg["role"]
        if role not in ("user", "assistant"):
            continue
        parts = extract_content(msg.get("content"))
        if parts:
            label = "사용자" if role == "user" else "에이전트"
            entries.append(f"{label}: " + " ".join(parts)[:600])
    if not parsed_any:
        entries.append(raw[:12000])
    joined = "\n".join(entries)
    if len(joined) > 12000:
        joined = joined[-12000:]
    return mask(joined).strip()


claude_bin, transcript_path, project_root = sys.argv[1], sys.argv[2], sys.argv[3]
excerpt = read_transcript(transcript_path)
if not excerpt:
    sys.exit(0)

prompt = (
    "다음은 개발자와 코딩 에이전트의 작업 기록 발췌입니다. "
    "팀원이 한눈에 파악할 수 있도록 한국어로 3~5줄 이내의 짧은 요약을 작성하세요.\n"
    "포함할 내용:\n"
    "1) 무엇을 요청했는지\n"
    "2) 무엇을 왜 바꿨는지 (주요 파일·기능·테스트 결과 중심)\n"
    "규칙: 비밀값·토큰·개인정보는 절대 적지 말고, 마크다운 제목 없이 요약 문장만 출력하세요.\n\n"
    f"--- 작업 기록 ---\n{excerpt}"
)

env = dict(os.environ)
env["TEAMAI_SUMMARY"] = "1"

try:
    proc = subprocess.run(
        [claude_bin, "-p", prompt],
        cwd=project_root if os.path.isdir(project_root) else None,
        env=env,
        stdin=subprocess.DEVNULL,
        capture_output=True,
        text=True,
        timeout=60,
    )
except Exception:
    sys.exit(0)

summary = mask((proc.stdout or "").strip())
if proc.returncode != 0 or not summary:
    sys.exit(0)

if len(summary) > 4000:
    summary = summary[:3999] + "…"

print(json.dumps({"summary": summary}, ensure_ascii=False, separators=(",", ":")))
PY
}

SUMMARY_BODY="$(build_summary_json)"
if [ -z "$SUMMARY_BODY" ]; then
  exit 0
fi

ENCODED_ID="$(python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1], safe=""))' "$SESSION_ID" 2>/dev/null || printf '%s' "$SESSION_ID")"

printf '%s' "$SUMMARY_BODY" | curl -sS -m 10 -o /dev/null \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -X POST --data-binary @- \
  "$SERVER_URL/v1/sessions/$ENCODED_ID/summary" 2>/dev/null || true

exit 0
