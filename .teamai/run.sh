#!/usr/bin/env bash
# team-ai 세션 시작 도우미: 웹 내 설정의 AI별 모델·노력치를 실행 옵션으로 붙여 AI를 켠다(그 세션에만, 저장 안 함).
#   bash .teamai/run.sh [claude|codex|agy] [--card <카드 ID>] [--continue | --resume [<세션 ID>]] [AI에 넘길 인자...]
#   에이전트를 생략하면 TEAMAI_AGENT → local.json agent → 웹에 등록된 내 에이전트 → 이 컴퓨터에 하나만 깔린 AI 순으로 고른다.
#   --card      카드로 시작(TEAMAI_CARD를 이 스크립트 안에서 설정하므로 PowerShell·cmd에서도 같은 명령을 쓴다)
#   --continue  마지막 대화 이어하기, --resume <ID> 그 대화 이어하기(이어할 때도 옵션을 붙인다)
#   --          그 뒤 인자는 모두 AI에 그대로 넘긴다(나머지 모르는 인자도 그대로 넘긴다).
# 붙이는 옵션: claude --model --effort / codex -m -c model_reasoning_effort= / agy --model <노력치 붙은 ID>
# 웹 값이 비면 옵션 없이 실행한다. 실행 직전 서버에서 최신 값을 짧게(2초) 받아 보고, 실패하면 마지막으로 받은 값을 쓴다.
# Windows는 Git Bash에서 실행한다(python3 대신 python·py -3도 찾는다).
if [ -z "${BASH_VERSION:-}" ]; then
  echo "bash로 실행해 주세요: bash .teamai/run.sh ... (Windows는 Git Bash에서)" >&2
  exit 3
fi
set -u

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel 2>/dev/null || (CDPATH= cd -- "$SCRIPT_DIR/.." && pwd))"
TEAMAI_DIR="$ROOT/.teamai"
LIB_PY="$TEAMAI_DIR/hooks/lib.py"
LOCAL_CFG="$TEAMAI_DIR/local.json"

usage() {
  sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
}

AGENT=""
CARD=""
MODE=""
RESUME_ID=""
EXTRA=()
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --card)
      if [ $# -lt 2 ] || [ -z "$2" ]; then echo "✗ --card 뒤에 카드 ID를 적어 주세요." >&2; exit 2; fi
      CARD="$2"; shift 2 ;;
    --card=*) CARD="${1#*=}"; shift ;;
    --continue) MODE="continue"; shift ;;
    --resume)
      MODE="resume"; shift
      if [ $# -gt 0 ] && [ "${1#-}" = "$1" ]; then RESUME_ID="$1"; shift; fi ;;
    --resume=*) MODE="resume"; RESUME_ID="${1#*=}"; shift ;;
    --) shift; EXTRA+=("$@"); break ;;
    claude|claude-code|codex|agy|antigravity)
      if [ -z "$AGENT" ] && [ "${#EXTRA[@]}" -eq 0 ]; then AGENT="$1"; else EXTRA+=("$1"); fi
      shift ;;
    *) EXTRA+=("$1"); shift ;;
  esac
done

if [ ! -f "$LIB_PY" ] || [ ! -f "$TEAMAI_DIR/hooks/py.sh" ]; then
  echo "✗ .teamai/hooks가 없어요. 팀장에게 키트를 넣어 달라고 해 주세요." >&2
  exit 3
fi
. "$TEAMAI_DIR/hooks/py.sh"
if ! teamai_find_python "$ROOT"; then
  echo "✗ 파이썬 3을 찾지 못했어요. bash .teamai/setup.sh --check 로 확인해 주세요." >&2
  exit 3
fi

# 서버 주소와 개인 키(없으면 서버를 묻지 않고 마지막 값만 쓴다).
SERVER_URL="${TEAMAI_URL:-}"
if [ -z "$SERVER_URL" ] && [ -f "$LOCAL_CFG" ]; then
  SERVER_URL="$(teamai_py -c 'import json,sys
try:
    v = json.load(open(sys.argv[1], encoding="utf-8")).get("serverUrl") or ""
except Exception:
    v = ""
print(v if isinstance(v, str) else "")' "$LOCAL_CFG" 2>/dev/null)"
fi
SERVER_URL="${SERVER_URL%/}"
KEY="${TEAMAI_KEY:-}"
if [ -z "$KEY" ] && [ -f "$TEAMAI_DIR/key" ]; then
  KEY="$(awk 'NF && $0 !~ /^[[:space:]]*#/ { gsub(/\r/, ""); gsub(/^[[:space:]]+|[[:space:]]+$/, ""); print; exit }' "$TEAMAI_DIR/key" 2>/dev/null || true)"
fi
TIMEOUT="${TEAMAI_RUN_TIMEOUT:-2}"

fetch() { # $1 = 경로
  [ -n "$SERVER_URL" ] && [ -n "$KEY" ] && command -v curl >/dev/null 2>&1 || return 1
  curl -sS -f --connect-timeout 1 -m "$TIMEOUT" -H "Authorization: Bearer $KEY" "$SERVER_URL$1" 2>/dev/null
}

# 1) 내 설정 받기(실패하면 .teamai/models.json 마지막 값). 작업 모델은 붙이지 않는다(각자 기본값·/model로 고른 값).
SOURCE="마지막으로 받은 값"
MODELS_JSON="$(fetch /api/me/models || true)"
if [ -n "$MODELS_JSON" ]; then
  printf '%s' "$MODELS_JSON" | teamai_py "$LIB_PY" save-models "$ROOT" 2>/dev/null || true
  SOURCE="서버에서 방금 받은 값"
fi

# 2) 에이전트 고르기
find_ai() { # $1 = claude|codex|agy → 실행 파일 경로
  local name="$1" override=""
  case "$name" in
    claude) override="${TEAMAI_CLAUDE_BIN:-}" ;;
    codex) override="${TEAMAI_CODEX_BIN:-}" ;;
    agy) override="${TEAMAI_AGY_BIN:-}" ;;
  esac
  if [ -n "$override" ]; then printf '%s' "$override"; return 0; fi
  if command -v "$name" >/dev/null 2>&1; then command -v "$name"; return 0; fi
  if [ "$name" = claude ] && [ -x "${HOME:-}/.local/bin/claude" ]; then printf '%s' "$HOME/.local/bin/claude"; return 0; fi
  return 1
}
if [ -n "$AGENT" ]; then
  AGENT="$(teamai_py -c 'import sys; m={"claude":"claude","claude-code":"claude","codex":"codex","agy":"agy","antigravity":"agy"}; print(m.get(sys.argv[1],""))' "$AGENT")"
else
  AGENT="$(teamai_py "$LIB_PY" run-agent "$ROOT" "$LOCAL_CFG" 2>/dev/null || true)"
  if [ -z "$AGENT" ]; then
    ME_JSON="$(fetch /api/me || true)"
    if [ -n "$ME_JSON" ]; then
      AGENT="$(printf '%s' "$ME_JSON" | teamai_py "$LIB_PY" save-agent "$ROOT" 2>/dev/null || true)"
    fi
  fi
  if [ -z "$AGENT" ]; then
    FOUND=()
    for a in claude codex agy; do
      if find_ai "$a" >/dev/null; then FOUND+=("$a"); fi
    done
    if [ "${#FOUND[@]}" -eq 1 ]; then AGENT="${FOUND[0]}"; fi
  fi
  if [ -z "$AGENT" ]; then
    echo "✗ 어떤 AI로 시작할지 모르겠어요. bash .teamai/run.sh claude 처럼 claude·codex·agy 중 하나를 붙여 주세요." >&2
    exit 2
  fi
fi
BIN="$(find_ai "$AGENT" || true)"
if [ -z "$BIN" ]; then
  echo "✗ $AGENT 명령을 찾지 못했어요. 설치했는지, PATH에 있는지 확인해 주세요." >&2
  exit 2
fi

# 3) 옵션 조립(웹 값이 비면 옵션 없이)
ARGS=()
INFO=""
FIRST=1
while IFS= read -r -d '' item; do
  if [ "$FIRST" = 1 ]; then INFO="$item"; FIRST=0; else ARGS+=("$item"); fi
done < <(teamai_py "$LIB_PY" run-args "$ROOT" "$AGENT" "$MODE" "$RESUME_ID" ${EXTRA[@]+"${EXTRA[@]}"} 2>/dev/null)
if [ "$FIRST" = 1 ]; then
  echo "✗ 실행 옵션을 만들지 못했어요. bash .teamai/setup.sh --check 로 확인해 주세요." >&2
  exit 3
fi

LINE="team-ai: $AGENT ${INFO} · $SOURCE"
case "$MODE" in
  continue) LINE="$LINE · 이어하기" ;;
  resume) LINE="$LINE · 이어하기${RESUME_ID:+ $RESUME_ID}" ;;
esac
if [ -n "$CARD" ]; then
  export TEAMAI_CARD="$CARD"
  LINE="$LINE · 카드 $CARD"
fi
echo "$LINE"
cd "$ROOT" || exit 3
exec "$BIN" ${ARGS[@]+"${ARGS[@]}"}
