#!/usr/bin/env bash
# 팀원용: 이 저장소에서 team-ai를 쓰도록 한 번에 설정한다(다시 돌려도 안전).
#   bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key <기록 키>
# 하는 일: .teamai/key(권한 600), .teamai/local.json(serverUrl·webUrl, 다른 값은 유지), git 훅 켜기,
#          이 컴퓨터의 에이전트(claude·codex·agy) 안내, 서버 연결 확인, IntelliJ 확장 안내.
# 키는 화면에 끝 4글자만 보인다. 사용자 전역 설정(~/.claude 등)은 건드리지 않는다.
set -eu

SERVER=""
WEB=""
KEY=""
while [ $# -gt 0 ]; do
  case "$1" in
    --server) SERVER="${2:-}"; shift 2 ;;
    --server=*) SERVER="${1#*=}"; shift ;;
    --web) WEB="${2:-}"; shift 2 ;;
    --web=*) WEB="${1#*=}"; shift ;;
    --key) KEY="${2:-}"; shift 2 ;;
    --key=*) KEY="${1#*=}"; shift ;;
    -h|--help)
      echo "사용법: bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key <기록 키>"
      exit 0 ;;
    *) echo "모르는 옵션이에요: $1" >&2; exit 2 ;;
  esac
done

ROOT="$(git rev-parse --show-toplevel 2>/dev/null || true)"
if [ -z "$ROOT" ]; then
  echo "git 저장소 안에서 실행해 주세요." >&2
  exit 2
fi
TEAMAI_DIR="$ROOT/.teamai"
KEY_FILE="$TEAMAI_DIR/key"
LOCAL_JSON="$TEAMAI_DIR/local.json"
mkdir -p "$TEAMAI_DIR"

tail4() { printf '%s' "$1" | tail -c 4; }

# 1) 기록 키
if [ -z "$KEY" ]; then
  HAVE=""
  if [ -s "$KEY_FILE" ]; then HAVE="$(head -n1 "$KEY_FILE" | tr -d '[:space:]')"; fi
  if [ -n "$HAVE" ]; then
    printf '기록 키를 붙여 넣어 주세요(그대로 두려면 Enter, 지금 키 …%s): ' "$(tail4 "$HAVE")"
  else
    printf '기록 키(tai_m_...)를 붙여 넣어 주세요: '
  fi
  if [ -t 0 ]; then
    IFS= read -rs KEY || true
    echo
  else
    IFS= read -r KEY || true
    echo
  fi
  KEY="$(printf '%s' "$KEY" | tr -d '[:space:]')"
  if [ -z "$KEY" ]; then KEY="$HAVE"; fi
fi
KEY="$(printf '%s' "$KEY" | tr -d '[:space:]')"
if [ -z "$KEY" ]; then
  echo "기록 키가 없어요. 웹 팀·키 관리에서 받은 키를 --key로 넣어 주세요." >&2
  exit 2
fi
case "$KEY" in
  tai_m_*) ;;
  *) echo "주의: 기록 키는 보통 tai_m_로 시작해요(팀 키 tai_t_는 넣지 마세요)." ;;
esac
OLD_UMASK="$(umask)"
umask 077
printf '%s\n' "$KEY" > "$KEY_FILE"
umask "$OLD_UMASK"
chmod 600 "$KEY_FILE"
echo "✓ 기록 키를 .teamai/key에 저장했어요(…$(tail4 "$KEY"), 권한 600)."

# 2) local.json: 주어진 serverUrl·webUrl만 바꾸고 나머지는 그대로 둔다.
python3 - "$LOCAL_JSON" "$SERVER" "$WEB" <<'PY'
import json, os, sys
path, server, web = sys.argv[1:4]
cfg = {}
if os.path.isfile(path):
    try:
        loaded = json.load(open(path, encoding="utf-8"))
        if isinstance(loaded, dict):
            cfg = loaded
    except Exception:
        os.replace(path, path + ".broken")
        print("local.json을 읽을 수 없어 local.json.broken으로 옮기고 새로 만들어요.")
if server:
    cfg["serverUrl"] = server.rstrip("/")
if web:
    cfg["webUrl"] = web.rstrip("/")
cfg.setdefault("sharePrompts", False)
with open(path, "w", encoding="utf-8") as f:
    json.dump(cfg, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
SERVER_URL="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("serverUrl") or "http://localhost:8080")' "$LOCAL_JSON")"
WEB_URL="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("webUrl") or "")' "$LOCAL_JSON")"
echo "✓ .teamai/local.json: 서버 $SERVER_URL${WEB_URL:+, 웹 $WEB_URL} (원문 공유 등 다른 값은 그대로)"

# 3) git 훅
if [ -x "$TEAMAI_DIR/hooks/install-git-hooks.sh" ] || [ -f "$TEAMAI_DIR/hooks/install-git-hooks.sh" ]; then
  (cd "$ROOT" && bash "$TEAMAI_DIR/hooks/install-git-hooks.sh" >/dev/null)
  echo "✓ git 훅을 켰어요(core.hooksPath=.teamai/githooks). 직접 커밋한 파일도 팀 기록에 남아요."
else
  echo "! .teamai/hooks/install-git-hooks.sh가 없어요. 팀장에게 키트를 넣어 달라고 해 주세요."
fi

# 4) 이 컴퓨터의 에이전트
find_bin() { # $1 = 이름. TEAMAI_AGENTS_PATH가 있으면 그 경로에서만 찾는다(시험용).
  search="${TEAMAI_AGENTS_PATH-$PATH}"
  old_ifs="$IFS"; IFS=:
  for d in $search; do
    if [ -n "$d" ] && [ -x "$d/$1" ]; then IFS="$old_ifs"; return 0; fi
  done
  IFS="$old_ifs"
  return 1
}
echo
echo "에이전트:"
FOUND=0
if find_bin claude; then
  FOUND=1
  echo "  - Claude Code: 따로 할 일 없어요. 저장소의 .claude/settings.json 훅이 바로 돌아요."
fi
if find_bin codex; then
  FOUND=1
  echo "  - Codex: 저장소 맨 위에서 codex를 열고 처음 한 번 /hooks에서 이 저장소 훅을 신뢰해 주세요(훅이 바뀌면 다시)."
fi
if find_bin agy; then
  FOUND=1
  echo "  - Antigravity: 저장소 맨 위에서 agy를 열고 /hooks에서 team-ai 훅이 보이는지 확인해 주세요."
fi
if [ "$FOUND" = 0 ]; then
  echo "  AI 에이전트가 없어요. AI를 안 쓰면 git 훅과 IntelliJ 확장만 있으면 돼요."
fi

# 5) 서버 연결 확인(실패해도 설정은 남긴다)
echo
if command -v curl >/dev/null 2>&1; then
  CODE="$(curl -sS -m 5 -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $KEY" "$SERVER_URL/api/me" 2>/dev/null || true)"
  case "$CODE" in
    200) echo "✓ 서버 연결 확인: $SERVER_URL 에 기록 키로 접속했어요." ;;
    401|403) echo "✗ 서버는 닿았지만 기록 키가 맞지 않아요(HTTP $CODE). 웹에서 키를 다시 받아 이 명령을 다시 실행해 주세요. 설정은 남겨 뒀어요." ;;
    *) echo "✗ 서버에 연결하지 못했어요($SERVER_URL, ${CODE:-000}). 설정은 남겨 뒀고, 그동안의 기록은 .teamai/outbox.jsonl에 쌓였다가 연결되면 보내요." ;;
  esac
else
  echo "! curl이 없어 서버 연결을 확인하지 못했어요."
fi

# 6) IntelliJ 확장
echo
PLUGIN_URL="${TEAMAI_PLUGIN_URL:-$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("pluginUrl") or "")' "$LOCAL_JSON")}"
if [ -z "$PLUGIN_URL" ] && [ -n "$SERVER" ]; then
  PLUGIN_URL="${SERVER%/}/downloads/team-ai-intellij-latest.zip"
fi
PLUGIN_ZIP="$(ls "$ROOT"/ide/intellij/build/distributions/team-ai-intellij-*.zip 2>/dev/null | grep -v -- '-latest\.zip$' | tail -n1 || true)"
echo "IntelliJ 확장(2025.3 이상, AI를 안 써도 겹침 경고를 봐요):"
if [ -n "$PLUGIN_URL" ]; then
  echo "  받는 곳: $PLUGIN_URL"
  echo "  체크섬: $PLUGIN_URL.sha256 (zip과 같은 폴더에 받아 두고 확인해요)"
  echo "  받기: curl -fLO $PLUGIN_URL && curl -fLO $PLUGIN_URL.sha256"
  echo "  확인: shasum -a 256 -c ${PLUGIN_URL##*/}.sha256 (Linux는 sha256sum -c)"
elif [ -n "$PLUGIN_ZIP" ]; then
  echo "  파일: $PLUGIN_ZIP"
else
  echo "  팀장에게 team-ai-intellij-<버전>.zip과 .sha256 파일을 받아 주세요."
fi
echo "  설치 전 확인: shasum -a 256 -c <zip 이름>.sha256 (Linux는 sha256sum -c) → '<zip 이름>: OK'가 나와야 해요."
echo "  Settings → Plugins → ⚙ → Install Plugin from Disk…로 zip을 고르고 IDE를 다시 시작해요. 따로 설정할 것은 없어요."
echo
echo "끝났어요. 다시 실행해도 안전해요."
