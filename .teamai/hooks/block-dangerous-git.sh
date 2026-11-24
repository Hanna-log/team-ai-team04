#!/usr/bin/env bash
# Claude Code PreToolUse(Bash) 가드레일: 위험한 git 명령을 실행 전에 차단한다.
# macOS·Linux 기본 도구(bash, python3 표준 라이브러리)만 사용하며 추가 패키지 설치가 필요 없다.

set -u

if ! command -v python3 >/dev/null 2>&1; then
  INPUT="$(cat)"
  for pattern in \
    "git[[:space:]].*push" \
    "git[[:space:]].*reset[[:space:]].*--hard" \
    "git[[:space:]].*clean[[:space:]].*(-[A-Za-z]*f|--force)" \
    "git[[:space:]].*branch[[:space:]].*-D" \
    "git[[:space:]].*checkout[[:space:]].*\." \
    "git[[:space:]].*restore[[:space:]].*\."
  do
    if printf '%s\n' "$INPUT" | grep -qE "$pattern"; then
      printf "BLOCKED: command matches dangerous pattern '%s'. 이 저장소에서는 위험한 git 명령 실행이 차단되어 있습니다.\n" "$pattern" >&2
      exit 2
    fi
  done
  exit 0
fi

exec python3 -c '
import json
import re
import shlex
import sys

GIT_ARG_OPTS = {
    "-C",
    "-c",
    "--git-dir",
    "--work-tree",
    "--namespace",
    "--super-prefix",
    "--config-env",
}
ENV_ASSIGN_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*=")
OPERATORS = {";", "&", "&&", "|", "||", "(", ")"}

FALLBACK_PATTERNS = [
    (re.compile(r"\bgit\b[^\n;&|]*\bpush\b"), "git push"),
    (re.compile(r"\bgit\b[^\n;&|]*\breset\b[^\n;&|]*--hard\b"), "git reset --hard"),
    (re.compile(r"\bgit\b[^\n;&|]*\bclean\b[^\n;&|]*(?:-[A-Za-z]*f|--force)\b"), "git clean -f"),
    (re.compile(r"\bgit\b[^\n;&|]*\bbranch\b[^\n;&|]*-D\b"), "git branch -D"),
    (re.compile(r"\bgit\b[^\n;&|]*\bcheckout\b[^\n;&|]*(?:--\s+)?\.(?:\s|$|[;&|)])"), "git checkout ."),
    (re.compile(r"\bgit\b[^\n;&|]*\brestore\b[^\n;&|]*(?:--\s+)?\.(?:\s|$|[;&|)])"), "git restore ."),
]


def split_options(args):
    if "--" in args:
        idx = args.index("--")
        return args[:idx], args[idx + 1 :]
    opts = [a for a in args if a.startswith("-") and a != "-"]
    rest = [a for a in args if not (a.startswith("-") and a != "-")]
    return opts, rest


def check_git_invocation(tokens):
    i = 1
    while i < len(tokens):
        tok = tokens[i]
        if tok in GIT_ARG_OPTS:
            i += 2
            continue
        if tok.startswith("-"):
            i += 1
            continue
        break

    if i >= len(tokens):
        return None

    subcmd = tokens[i]
    args = tokens[i + 1 :]
    opts, rest = split_options(args)

    if subcmd == "push":
        return "git push"

    if subcmd == "reset" and "--hard" in opts:
        return "git reset --hard"

    if subcmd == "clean":
        for opt in opts:
            if opt == "--force":
                return "git clean -f"
            if not opt.startswith("--") and "f" in opt[1:]:
                return "git clean -fd" if "d" in opt[1:] else "git clean -f"

    if subcmd == "branch":
        for opt in opts:
            if not opt.startswith("--") and "D" in opt[1:]:
                return "git branch -D"
        has_delete = "--delete" in opts or any(not o.startswith("--") and "d" in o[1:] for o in opts)
        has_force = "--force" in opts or any(not o.startswith("--") and "f" in o[1:] for o in opts)
        if has_delete and has_force:
            return "git branch -D"

    has_dot = any(a in (".", "./") for a in rest) or any(a in (".", "./") for a in args)

    if subcmd == "checkout" and has_dot:
        return "git checkout ."

    if subcmd == "restore" and has_dot:
        staged = "--staged" in opts or any(not o.startswith("--") and "S" in o[1:] for o in opts)
        worktree = "--worktree" in opts or any(not o.startswith("--") and "W" in o[1:] for o in opts)
        if not (staged and not worktree):
            return "git restore ."

    return None


def strip_wrappers(seg):
    idx = 0
    while idx < len(seg):
        tok = seg[idx]
        if ENV_ASSIGN_RE.match(tok):
            idx += 1
            continue
        if tok in ("command", "nohup", "time"):
            idx += 1
            continue
        if tok in ("sudo", "env"):
            idx += 1
            while idx < len(seg) and (seg[idx].startswith("-") or ENV_ASSIGN_RE.match(seg[idx])):
                idx += 1
            continue
        break
    return seg[idx:]


def check_command_text(text, depth=0):
    if not text or depth > 4:
        return None

    for sub in re.findall(r"\$\(([^()]+)\)", text) + re.findall(r"`([^`]+)`", text):
        hit = check_command_text(sub, depth + 1)
        if hit:
            return hit

    try:
        lexer = shlex.shlex(text, posix=True, punctuation_chars=";&|()")
        lexer.whitespace_split = True
        raw_tokens = list(lexer)
    except ValueError:
        for regex, label in FALLBACK_PATTERNS:
            if regex.search(text):
                return label
        return None

    segments = []
    cur = []
    for tok in raw_tokens:
        if any(ch in tok for ch in "\r\n"):
            parts = re.split(r"[\r\n]+", tok)
            for idx, part in enumerate(parts):
                if part:
                    cur.append(part)
                if idx < len(parts) - 1 and cur:
                    segments.append(cur)
                    cur = []
            continue
        if tok in OPERATORS or set(tok) <= {";", "&", "|", "(", ")"}:
            if cur:
                segments.append(cur)
                cur = []
            continue
        cur.append(tok)
    if cur:
        segments.append(cur)

    for seg in segments:
        cleaned = strip_wrappers(seg)
        if not cleaned:
            continue
        prog = cleaned[0]
        base = prog.rsplit("/", 1)[-1]

        if base == "git":
            hit = check_git_invocation(cleaned)
            if hit:
                return hit
        elif base in ("sh", "bash", "zsh", "dash"):
            for i, arg in enumerate(cleaned[1:], start=1):
                if arg.startswith("-") and not arg.startswith("--") and "c" in arg[1:] and i + 1 < len(cleaned):
                    hit = check_command_text(cleaned[i + 1], depth + 1)
                    if hit:
                        return hit
                    break
        elif base == "eval" and len(cleaned) > 1:
            hit = check_command_text(" ".join(cleaned[1:]), depth + 1)
            if hit:
                return hit

    return None


def main():
    raw = sys.stdin.read()
    if not raw.strip():
        return 0
    try:
        payload = json.loads(raw)
    except Exception:
        return 0
    if not isinstance(payload, dict):
        return 0
    tool_input = payload.get("tool_input")
    if not isinstance(tool_input, dict):
        return 0
    command = tool_input.get("command")
    if not isinstance(command, str) or not command.strip():
        return 0

    matched = check_command_text(command)
    if matched:
        single_line = " ".join(command.splitlines()).strip()
        sys.stderr.write(
            f"BLOCKED: \x27{single_line}\x27 matches dangerous pattern \x27{matched}\x27. "
            "이 저장소에서는 위험한 git 명령 실행이 차단되어 있습니다.\n"
        )
        return 2
    return 0


sys.exit(main())
'
