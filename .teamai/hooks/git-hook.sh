#!/usr/bin/env bash
# 로컬 git 훅(post-commit·post-checkout·post-merge)에서 불린다. 그 시점의 바뀐 파일(작업 트리 + 마지막 커밋)을
# 사람 작업(HumanWork)으로 send.sh에 넘긴다. git을 막거나 느리게 하지 않도록 뒤에서 보내고 바로 끝난다.
# 서버가 꺼져 있으면 send.sh가 outbox에 쌓고, 개인 키가 없으면 조용히 끝난다.
set -u

HOOK_NAME="${1:-}"
# AI 세션 안의 git 명령은 AI 훅(Stop·SessionEnd)이 이미 바뀐 파일을 보낸다. 두 번 보내지 않는다.
if [ -n "${CLAUDECODE:-}" ] || [ "${TEAMAI_SUMMARY:-}" = "1" ]; then
  exit 0
fi
case "$HOOK_NAME" in
  post-commit|post-merge) ;;
  post-checkout)
    # 세 번째 인자가 1일 때만 브랜치 이동이다(파일 하나 checkout은 0).
    [ "${4:-0}" = "1" ] || exit 0
    ;;
  *) exit 0 ;;
esac

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || exit 0
[ -n "$ROOT" ] || exit 0
if [ -z "${TEAMAI_KEY:-}" ] && [ ! -s "$ROOT/.teamai/key" ]; then
  exit 0
fi

# 커밋이면 커밋 메시지 첫 줄·짧은 해시·브랜치도 보낸다(lib.py가 읽고 비밀을 가린다).
INPUT='{}'
[ "$HOOK_NAME" = "post-commit" ] && INPUT='{"git_hook":"post-commit"}'
if [ "${TEAMAI_GIT_HOOK_SYNC:-}" = "1" ]; then
  # 시험용: 끝날 때까지 기다린다.
  printf '%s' "$INPUT" | CLAUDE_PROJECT_DIR="$ROOT" bash "$SCRIPT_DIR/send.sh" HumanWork >/dev/null 2>&1 || true
else
  ( printf '%s' "$INPUT" | CLAUDE_PROJECT_DIR="$ROOT" nohup bash "$SCRIPT_DIR/send.sh" HumanWork >/dev/null 2>&1 & ) \
    </dev/null >/dev/null 2>&1
fi
exit 0
