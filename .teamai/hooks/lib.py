#!/usr/bin/env python3
"""team-ai 훅 공용 헬퍼(표준 라이브러리 전용: macOS/Linux 추가 설치 없음)."""

import datetime
import json
import os
import re
import subprocess
import sys
import urllib.parse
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


def single_line(value):
    return str(value or "").replace("\r", "").replace("\n", "").strip()


def cmd_parse(event_arg, project_root, local_cfg_path):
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
    server_url = single_line(os.environ.get("TEAMAI_URL") or cfg.get("serverUrl") or "http://localhost:8080").rstrip("/")
    agent = single_line(os.environ.get("TEAMAI_AGENT") or cfg.get("agent") or "claude-code")

    raw_stdin = sys.stdin.read()
    if not raw_stdin.strip():
        return 2

    try:
        data = json.loads(raw_stdin)
    except Exception:
        return 2

    if not isinstance(data, dict):
        return 2

    event_name = single_line(event_arg or data.get("hook_event_name"))
    if event_name not in ALLOWED_EVENTS:
        return 2

    session_id = single_line(data.get("session_id"))
    if not session_id:
        return 2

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

    transcript_path = single_line(data.get("transcript_path"))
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
    return 0


def cmd_read_outbox(path):
    lines = []
    with open(path, "r", encoding="utf-8") as f:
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
    return 0


def cmd_trim_outbox(path):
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
    return 0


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


def cmd_summarize(claude_bin, transcript_path, project_root):
    excerpt = read_transcript(transcript_path)
    if not excerpt:
        return 0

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
        return 0

    summary = mask((proc.stdout or "").strip())
    if proc.returncode != 0 or not summary:
        return 0

    if len(summary) > 4000:
        summary = summary[:3999] + "…"

    print(json.dumps({"summary": summary}, ensure_ascii=False, separators=(",", ":")))
    return 0


def main():
    if len(sys.argv) < 2:
        return 2
    sub = sys.argv[1]
    if sub == "parse" and len(sys.argv) >= 5:
        return cmd_parse(sys.argv[2], sys.argv[3], sys.argv[4])
    if sub == "read-outbox" and len(sys.argv) >= 3:
        return cmd_read_outbox(sys.argv[2])
    if sub == "trim-outbox" and len(sys.argv) >= 3:
        return cmd_trim_outbox(sys.argv[2])
    if sub == "summarize" and len(sys.argv) >= 5:
        return cmd_summarize(sys.argv[2], sys.argv[3], sys.argv[4])
    if sub == "urlencode" and len(sys.argv) >= 3:
        print(urllib.parse.quote(sys.argv[2], safe=""))
        return 0
    return 2


if __name__ == "__main__":
    sys.exit(main())
