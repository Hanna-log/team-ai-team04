#!/usr/bin/env bash
# 팀원용: 이 저장소에서 team-ai를 쓰도록 한 번에 설정한다(다시 돌려도 안전).
#   bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key-file <웹에서 받은 키 파일> [--delete-key-file]
#   (--key <개인 키>도 되지만 키가 셸 기록에 남을 수 있어요)
#   bash .teamai/setup.sh --check      설정 진단(키는 끝 4글자만 보여요, 키트가 옛 버전이면 갱신 방법도). 공유 전에 키·주소·경로를 확인해 주세요.
# 하는 일: 필요한 도구(bash·파이썬 3·curl·git) 확인, .teamai/key(권한 600),
#          .teamai/local.json(serverUrl·webUrl·python, 다른 값은 유지), git 훅 켜기,
#          이 컴퓨터의 에이전트(claude·codex·agy) 안내, 서버 연결 확인, 웹 내 설정의 AI별 모델을 이 프로젝트에 반영,
#          IntelliJ 확장 안내.
# 키는 화면에 끝 4글자만 보인다. 사용자 전역 설정(~/.claude 등)은 건드리지 않는다.
# Windows는 Git Bash에서 실행한다(python3 대신 python·py -3도 찾는다).
if [ -z "${BASH_VERSION:-}" ]; then
  echo "bash로 실행해 주세요: bash .teamai/setup.sh ... (Windows는 Git Bash에서)" >&2
  exit 3
fi
set -Eeu

STEP="시작"
trap 'rc=$?; echo "✗ 설정이 \"$STEP\" 단계에서 멈췄어요(종료 코드 ${rc}). 이 화면을 팀장에게 보내 주세요(키는 끝 4글자만 보여요). 진단: bash .teamai/setup.sh --check" >&2' ERR

SERVER=""
WEB=""
KEY=""
KEY_FROM_ARG=0
KEY_SRC=""
KEY_SRC_GIVEN=0
DELETE_KEY_SRC=0
MODE="setup"
while [ $# -gt 0 ]; do
  case "$1" in
    --server) SERVER="${2:-}"; shift 2 ;;
    --server=*) SERVER="${1#*=}"; shift ;;
    --web) WEB="${2:-}"; shift 2 ;;
    --web=*) WEB="${1#*=}"; shift ;;
    --key) KEY="${2:-}"; KEY_FROM_ARG=1; shift 2 ;;
    --key=*) KEY="${1#*=}"; KEY_FROM_ARG=1; shift ;;
    --key-file) KEY_SRC="${2:-}"; KEY_SRC_GIVEN=1; shift 2 ;;
    --key-file=*) KEY_SRC="${1#*=}"; KEY_SRC_GIVEN=1; shift ;;
    --delete-key-file) DELETE_KEY_SRC=1; shift ;;
    --check) MODE="check"; shift ;;
    -h|--help)
      echo "사용법: bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key-file <받은 키 파일>"
      echo "        --delete-key-file   설정이 끝나면 받은 키 파일을 지워요"
      echo "        --key <개인 키>     대안(키가 셸 기록에 남을 수 있어요)"
      echo "        bash .teamai/setup.sh --check   (설정 진단)"
      exit 0 ;;
    *) echo "모르는 옵션이에요: $1" >&2; exit 2 ;;
  esac
done

tail4() { printf '%s' "$1" | tail -c 4; }

is_windows() {
  if [ -n "${TEAMAI_FORCE_WINDOWS:-}" ]; then return 0; fi
  case "$(uname -s 2>/dev/null || true)" in
    MINGW*|MSYS*|CYGWIN*) return 0 ;;
  esac
  return 1
}

# 0) 필요한 도구: 없으면 무엇이 없고 어떻게 설치하는지 알려 주고 멈춘다.
STEP="필요한 도구 확인"
MISSING=""
if ! command -v git >/dev/null 2>&1; then MISSING="$MISSING git"; fi
ROOT="$(git rev-parse --show-toplevel 2>/dev/null || true)"
if [ -z "$ROOT" ] && [ -z "$MISSING" ]; then
  echo "git 저장소 안에서 실행해 주세요(저장소 맨 위 폴더에서 bash .teamai/setup.sh ...)." >&2
  exit 2
fi
TEAMAI_DIR="${ROOT:-.}/.teamai"
KEY_FILE="$TEAMAI_DIR/key"
LOCAL_JSON="$TEAMAI_DIR/local.json"
PY_SH="$TEAMAI_DIR/hooks/py.sh"
if [ -f "$PY_SH" ]; then
  . "$PY_SH"
else
  echo "✗ .teamai/hooks/py.sh가 없어요. 팀장에게 키트를 다시 넣어 달라고 해 주세요(bash scripts/install-kit.sh)." >&2
  exit 3
fi
HAVE_PY=0
if teamai_find_python "${ROOT:-.}"; then HAVE_PY=1; else MISSING="$MISSING python3"; fi
if ! command -v curl >/dev/null 2>&1; then MISSING="$MISSING curl"; fi

if [ -n "$MISSING" ] && [ "$MODE" = "setup" ]; then
  echo "✗ 필요한 도구가 없어 설정을 멈췄어요:$MISSING" >&2
  case "$MISSING" in
    *python3*)
      echo "  - 파이썬 3: python3, python, py -3 중 실제로 돌아가는 것을 찾지 못했어요." >&2
      if is_windows; then
        echo "    Windows: https://www.python.org/downloads/ 에서 설치하고, 설치 첫 화면의 'Add python.exe to PATH'를 꼭 체크해요." >&2
        echo "    설정 → 앱 → 고급 앱 설정 → 앱 실행 별칭에서 python.exe·python3.exe(앱 설치 관리자)를 꺼요(Microsoft Store 가짜 별칭)." >&2
        echo "    설치 후 Git Bash를 새로 열고 'python --version'이 나오는지 확인해요." >&2
      else
        echo "    macOS: xcode-select --install 또는 brew install python / Linux: sudo apt install python3" >&2
      fi
      echo "    특정 파이썬을 쓰려면: TEAMAI_PYTHON=/경로/python bash .teamai/setup.sh ..." >&2 ;;
  esac
  case "$MISSING" in
    *curl*) echo "  - curl: Windows는 Git for Windows(Git Bash)에 들어 있어요. macOS·Linux는 패키지 관리자로 설치해요." >&2 ;;
  esac
  case "$MISSING" in
    *git*) echo "  - git: https://git-scm.com/downloads 에서 설치해요(Windows는 Git Bash가 함께 깔려요)." >&2 ;;
  esac
  if is_windows; then
    echo "  Windows는 PowerShell·cmd가 아니라 Git Bash에서 실행해 주세요." >&2
  fi
  exit 3
fi

# Windows: 줄 끝(CRLF)과 실행 권한 확인. CRLF면 bash가 '\r' 때문에 훅을 못 돌린다.
check_kit_files() {
  CRLF_FILES=""
  NOEXEC_FILES=""
  for f in "$TEAMAI_DIR"/setup.sh "$TEAMAI_DIR"/run.sh "$TEAMAI_DIR"/hooks/*.sh "$TEAMAI_DIR"/githooks/*; do
    [ -f "$f" ] || continue
    if grep -q $'\r' "$f" 2>/dev/null; then CRLF_FILES="$CRLF_FILES ${f#"$ROOT"/}"; fi
    case "$f" in
      "$TEAMAI_DIR"/githooks/*|"$TEAMAI_DIR"/hooks/send.sh|"$TEAMAI_DIR"/hooks/git-hook.sh)
        if [ ! -x "$f" ]; then NOEXEC_FILES="$NOEXEC_FILES ${f#"$ROOT"/}"; fi ;;
    esac
  done
}

if [ "$MODE" = "check" ]; then
  trap - ERR
  set +e
  echo "team-ai 진단 ($(uname -s 2>/dev/null || echo '?'))"
  KEYV=""
  if [ -s "$KEY_FILE" ]; then KEYV="$(head -n1 "$KEY_FILE" | tr -d '[:space:]')"; fi
  if [ -n "$KEYV" ]; then echo "  개인 키: …$(tail4 "$KEYV")"; else echo "  개인 키: 없음(.teamai/key)"; fi
  HP="$(git -C "$ROOT" config --get core.hooksPath 2>/dev/null)"
  echo "  git 훅 경로: ${HP:-(설정 안 됨: bash .teamai/setup.sh 를 다시 실행)}"
  if [ "$HAVE_PY" = 1 ]; then echo "  파이썬: $TEAMAI_PY_DESC"; else echo "  파이썬: 없음(python3·python·py -3 모두 실패)"; fi
  CURL_BIN="$(command -v curl 2>/dev/null)"
  echo "  curl: ${CURL_BIN:-없음}"
  SURL=""
  WURL=""
  if [ "$HAVE_PY" = 1 ] && [ -f "$LOCAL_JSON" ]; then
    SURL="$(teamai_py -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("serverUrl") or "")' "$LOCAL_JSON" 2>/dev/null)"
    WURL="$(teamai_py -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("webUrl") or "")' "$LOCAL_JSON" 2>/dev/null)"
  fi
  if [ -f "$LOCAL_JSON" ]; then
    echo "  local.json: 서버 ${SURL:-(없음)}, 웹 ${WURL:-(없음)}"
  else
    echo "  local.json: 없음"
  fi
  KIT_MINE=""
  if [ -f "$TEAMAI_DIR/VERSION" ]; then KIT_MINE="$(head -n1 "$TEAMAI_DIR/VERSION" | tr -d '[:space:]')"; fi
  KIT_LATEST=""
  if [ -n "$CURL_BIN" ] && [ -n "$SURL" ] && [ -n "$KEYV" ]; then
    ME_FILE="$(mktemp 2>/dev/null || echo "$TEAMAI_DIR/.me.tmp")"
    CODE="$(curl -sS -m 5 -o "$ME_FILE" -w '%{http_code}' -H "Authorization: Bearer $KEYV" "$SURL/api/me" 2>/dev/null)"
    case "$CODE" in
      200) echo "  서버 연결: 성공(HTTP 200)"
        if [ "$HAVE_PY" = 1 ]; then
          KIT_LATEST="$(teamai_py -c 'import json,sys; v=json.load(open(sys.argv[1], encoding="utf-8")).get("latestKitVersion") or ""; print(v if isinstance(v, str) else "")' "$ME_FILE" 2>/dev/null)"
        fi ;;
      401|403) echo "  서버 연결: 서버는 닿았지만 키가 맞지 않아요(HTTP $CODE)" ;;
      *) echo "  서버 연결: 실패(${CODE:-000})" ;;
    esac
    rm -f "$ME_FILE"
  else
    echo "  서버 연결: 확인 못 함(curl·서버 주소·키 중 없는 것이 있어요)"
  fi
  # 키트 버전: 이 저장소의 .teamai/VERSION과 서버가 아는 최신 키트를 견준다(ops/01).
  KIT_OLD=0
  if [ -n "$KIT_LATEST" ] && [ "$HAVE_PY" = 1 ]; then
    KIT_OLD="$(teamai_py -c '
import re, sys
def nums(v):
    return [int(p[:12]) for p in re.split(r"[^0-9]+", v) if p]
mine, latest = sys.argv[1], sys.argv[2]
a, b = nums(mine), nums(latest)
n = max(len(a), len(b))
a += [0] * (n - len(a)); b += [0] * (n - len(b))
print(1 if not mine or a < b else 0)' "$KIT_MINE" "$KIT_LATEST" 2>/dev/null)"
  fi
  if [ "$KIT_OLD" = 1 ]; then
    echo "  키트: 키트가 옛 버전이에요(이 저장소 ${KIT_MINE:-버전 없음}, 최신 $KIT_LATEST)."
    echo "    갱신 방법: 팀 저장소 맨 위에서 git pull 뒤 bash .teamai/setup.sh 를 다시 실행해요."
    echo "    git pull 뒤에도 그대로면 팀장에게 키트를 새로 넣어 달라고 해 주세요(자료실 '데이터 보관과 삭제'·'시작하기' 참고)."
  elif [ -n "$KIT_LATEST" ]; then
    echo "  키트: 최신이에요(${KIT_MINE})"
  else
    echo "  키트: ${KIT_MINE:-버전 없음}(최신 버전은 서버에 연결해야 알 수 있어요)"
  fi
  if [ "$HAVE_PY" = 1 ] && [ -f "$TEAMAI_DIR/hooks/lib.py" ]; then
    echo "  요약 모델(작업 모델은 각자 고른 값 그대로): $(teamai_py "$TEAMAI_DIR/hooks/lib.py" models-report "$ROOT" 2>/dev/null)"
  fi
  OB=0
  if [ -f "$TEAMAI_DIR/outbox.jsonl" ]; then OB="$(grep -c . "$TEAMAI_DIR/outbox.jsonl" 2>/dev/null)"; fi
  echo "  outbox 쌓인 이벤트: ${OB:-0}개"
  if [ -n "${CLAUDECODE:-}" ]; then
    echo "  AI 안에서 실행 중: 예(CLAUDECODE=${CLAUDECODE})"
  else
    echo "  AI 안에서 실행 중: 아니요"
  fi
  check_kit_files
  echo "  CRLF 셸 파일: ${CRLF_FILES:- 없음}"
  echo "  실행 권한 없는 훅: ${NOEXEC_FILES:- 없음}"
  if [ "$HAVE_PY" = 1 ] && [ -n "$CURL_BIN" ] && [ -n "$SURL" ] && [ -n "$KEYV" ]; then
    EV="$(teamai_py -c 'import json,re,sys,uuid,datetime; e={"eventId":str(uuid.uuid4()),"event":"SetupCheck","sessionId":"setup-check","occurredAt":datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3]+"Z"}; v=sys.argv[1]
if v and len(v) <= 30 and re.fullmatch(r"[0-9A-Za-z.+-]+", v): e["kitVersion"]=v
print(json.dumps(e))' "$KIT_MINE" 2>/dev/null)"
    TCODE="$(printf '%s' "$EV" | curl -sS -m 5 -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $KEYV" -H "Content-Type: application/json" -X POST --data-binary @- "$SURL/v1/events" 2>/dev/null)"
    case "$TCODE" in
      2*) echo "  시험 이벤트: 보냄(HTTP $TCODE)" ;;
      400) echo "  시험 이벤트: 실패(HTTP 400). 서버에서 새 진단 형식을 지원하는지 팀장에게 확인해 주세요." ;;
      *) echo "  시험 이벤트: 실패(${TCODE:-000})" ;;
    esac
  else
    echo "  시험 이벤트: 보내지 못함(파이썬·curl·서버 주소·키 중 없는 것이 있어요)"
  fi
  echo "팀장에게 공유할 때는 개인 키 끝 4글자, 로컬 경로와 토큰이 든 주소를 가려 주세요."
  exit 0
fi

mkdir -p "$TEAMAI_DIR"

if is_windows; then
  STEP="Windows 줄 끝·실행 권한 확인"
  check_kit_files
  if [ -n "$CRLF_FILES" ]; then
    echo "✗ 키트 셸 파일의 줄 끝이 Windows식(CRLF)이라 훅이 돌지 않아요:$CRLF_FILES" >&2
    echo "  고치기(저장소 맨 위에서): git config core.autocrlf false 후 sed -i 's/\\r\$//' <위 파일들>" >&2
    echo "  팀장은 .gitattributes에 '.teamai/**/*.sh text eol=lf'가 있는지 확인해 주세요." >&2
    exit 4
  fi
  if [ -n "$NOEXEC_FILES" ]; then
    echo "! 실행 권한이 없는 훅이 있어요:$NOEXEC_FILES (git update-index --chmod=+x <파일>로 고쳐요)"
  fi
fi

# 1) 개인 키
STEP="개인 키 저장"
# 키 파일 경로: ~, Windows 경로(C:\Users\..., C:/..., /c/Users/...)를 이 셸에서 열 수 있는 경로로 바꾼다.
# TEAMAI_DRIVE_ROOT는 시험용(드라이브 /c 대신 쓸 폴더).
resolve_key_path() {
  p="$1"
  case "$p" in
    "~") p="$HOME" ;;
    "~/"*|"~\\"*) p="$HOME/${p#\~?}" ;;
  esac
  case "$p" in
    [A-Za-z]:[\\/]*|[A-Za-z]:)
      if command -v cygpath >/dev/null 2>&1 && [ -z "${TEAMAI_DRIVE_ROOT:-}" ]; then
        p="$(cygpath -u "$p")"
      else
        drive="$(printf '%s' "${p%%:*}" | tr 'A-Z' 'a-z')"
        rest="${p#?:}"
        rest="${rest//\\//}"
        p="/$drive$rest"
      fi ;;
  esac
  case "$p" in
    /[A-Za-z]/*)
      if [ -n "${TEAMAI_DRIVE_ROOT:-}" ] && [ ! -e "$p" ]; then p="${TEAMAI_DRIVE_ROOT%/}$p"; fi ;;
  esac
  printf '%s' "$p"
}
if [ "$KEY_SRC_GIVEN" = 1 ]; then
  if [ "$KEY_FROM_ARG" = 1 ]; then
    echo "--key와 --key-file 중 하나만 써 주세요(--key-file을 권해요)." >&2
    exit 2
  fi
  if [ -z "$KEY_SRC" ]; then
    echo "✗ --key-file 뒤에 키 파일 경로를 적어 주세요. 예: --key-file ~/Downloads/teamai-key-이름.txt" >&2
    exit 2
  fi
  KEY_SRC="$(resolve_key_path "$KEY_SRC")"
  if [ ! -f "$KEY_SRC" ]; then
    echo "✗ 키 파일을 찾지 못했어요: $KEY_SRC" >&2
    echo "  웹 팀·키 관리에서 받은 teamai-key-<이름>.txt가 어디 있는지 확인하고 그 경로를 --key-file에 넣어 주세요." >&2
    echo "  경로에 빈칸이 있으면 따옴표로 감싸요. Windows Git Bash는 /c/Users/<이름>/Downloads/... 처럼 적어요." >&2
    exit 2
  fi
  KEY_LINE=""
  IFS= read -r KEY_LINE < "$KEY_SRC" || true
  KEY_LINE="${KEY_LINE#$'\xef\xbb\xbf'}"
  KEY="$(printf '%s' "$KEY_LINE" | tr -d '[:space:]')"
  if [ -z "$KEY" ]; then
    echo "✗ 키 파일이 비어 있어요: $KEY_SRC" >&2
    echo "  웹 팀·키 관리에서 키를 다시 발급하고 '키 파일 받기'로 새로 받아 주세요." >&2
    exit 2
  fi
  case "$KEY" in
    tai_t_*)
      echo "✗ 이 파일에는 팀 키(tai_t_…$(tail4 "$KEY"))가 들어 있어요. 팀원 개인 키(tai_m_)가 든 파일을 받아 주세요." >&2
      exit 2 ;;
    tai_m_*)
      if [ "${#KEY}" -lt 10 ] || printf '%s' "$KEY" | grep -q '[^A-Za-z0-9_-]'; then
        echo "✗ 키 파일의 첫 줄이 개인 키 모양이 아니에요(…$(tail4 "$KEY")). 파일을 고치지 말고 웹에서 다시 받아 주세요." >&2
        exit 2
      fi ;;
    *)
      echo "✗ 키 파일의 첫 줄이 개인 키(tai_m_로 시작) 모양이 아니에요. 웹 팀·키 관리에서 받은 파일이 맞는지 확인해 주세요." >&2
      exit 2 ;;
  esac
  echo "✓ 키 파일에서 개인 키를 읽었어요(…$(tail4 "$KEY"))."
elif [ "$KEY_FROM_ARG" = 1 ]; then
  echo "! --key로 넣은 키는 셸 기록에 남을 수 있어요. --key-file을 권해요."
fi
if [ -z "$KEY" ]; then
  HAVE=""
  if [ -s "$KEY_FILE" ]; then HAVE="$(head -n1 "$KEY_FILE" | tr -d '[:space:]')"; fi
  if [ -n "$HAVE" ]; then
    printf '개인 키를 붙여 넣어 주세요(그대로 두려면 Enter, 지금 키 …%s): ' "$(tail4 "$HAVE")"
  else
    printf '개인 키(tai_m_...)를 붙여 넣어 주세요: '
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
  echo "개인 키가 없어요. 웹 팀·키 관리에서 '키 파일 받기'로 받은 파일을 --key-file로 넣어 주세요." >&2
  exit 2
fi
case "$KEY" in
  tai_m_*) ;;
  *) echo "주의: 개인 키는 보통 tai_m_로 시작해요(팀 키 tai_t_는 넣지 마세요)." ;;
esac
OLD_UMASK="$(umask)"
umask 077
printf '%s\n' "$KEY" > "$KEY_FILE"
umask "$OLD_UMASK"
chmod 600 "$KEY_FILE"
echo "✓ 개인 키를 .teamai/key에 저장했어요(…$(tail4 "$KEY"), 권한 600)."

# 2) local.json: 주어진 serverUrl·webUrl과 찾은 python만 바꾸고 나머지는 그대로 둔다.
STEP="local.json 쓰기"
teamai_py - "$LOCAL_JSON" "$SERVER" "$WEB" "$TEAMAI_PY_DESC" <<'PY'
import json, os, sys
path, server, web, python = sys.argv[1:5]
cfg = {}
if os.path.isfile(path):
    try:
        with open(path, encoding="utf-8") as f:
            loaded = json.load(f)
        if isinstance(loaded, dict):
            cfg = loaded
    except Exception:
        os.replace(path, path + ".broken")
        print("local.json을 읽을 수 없어 local.json.broken으로 옮기고 새로 만들어요.")
if server:
    cfg["serverUrl"] = server.rstrip("/")
if web:
    cfg["webUrl"] = web.rstrip("/")
if python:
    cfg["python"] = python
cfg.setdefault("sharePrompts", False)
with open(path, "w", encoding="utf-8", newline="\n") as f:
    json.dump(cfg, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
SERVER_URL="$(teamai_py -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("serverUrl") or "http://localhost:8080")' "$LOCAL_JSON")"
WEB_URL="$(teamai_py -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("webUrl") or "")' "$LOCAL_JSON")"
echo "✓ .teamai/local.json: 서버 $SERVER_URL${WEB_URL:+, 웹 $WEB_URL} (원문 공유 등 다른 값은 그대로)"
echo "✓ 파이썬: $TEAMAI_PY_DESC (local.json python에 저장, 훅이 다시 찾지 않아요)"

# 3) git 훅
STEP="git 훅 켜기"
if [ -x "$TEAMAI_DIR/hooks/install-git-hooks.sh" ] || [ -f "$TEAMAI_DIR/hooks/install-git-hooks.sh" ]; then
  (cd "$ROOT" && bash "$TEAMAI_DIR/hooks/install-git-hooks.sh" >/dev/null)
  echo "✓ git 훅을 켰어요(core.hooksPath=.teamai/githooks). 직접 커밋한 파일도 팀 기록에 남아요."
else
  echo "! .teamai/hooks/install-git-hooks.sh가 없어요. 팀장에게 키트를 넣어 달라고 해 주세요."
fi

# 4) 이 컴퓨터의 에이전트
STEP="에이전트 안내"
find_bin() { # $1 = 이름. TEAMAI_AGENTS_PATH가 있으면 그 경로에서만 찾는다(시험용).
  search="${TEAMAI_AGENTS_PATH-$PATH}"
  old_ifs="$IFS"; IFS=:
  for d in $search; do
    if [ -n "$d" ] && { [ -x "$d/$1" ] || [ -x "$d/$1.exe" ] || [ -x "$d/$1.cmd" ]; }; then IFS="$old_ifs"; return 0; fi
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
  echo "  AI 에이전트가 없어요. AI를 안 쓰면 Git 훅으로 시작할 수 있어요. IntelliJ 확장은 선택 사항이에요."
fi

# 5) 서버 연결 확인(실패해도 설정은 남긴다)
STEP="서버 연결 확인"
echo
CODE="$(curl -sS -m 5 -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $KEY" "$SERVER_URL/api/me" 2>/dev/null || true)"
case "$CODE" in
  200) echo "✓ 서버 연결 확인: $SERVER_URL 에 개인 키로 접속했어요."
    # 요약 모델 안내(작업 모델은 team-ai가 건드리지 않아요). 바꾸려면 대화 중 /teamai-summary-model <모델>.
    MODELS_JSON="$(curl -sS -f -m 5 -H "Authorization: Bearer $KEY" "$SERVER_URL/api/me/models" 2>/dev/null || true)"
    if [ -n "$MODELS_JSON" ]; then
      printf '%s' "$MODELS_JSON" | teamai_py "$TEAMAI_DIR/hooks/lib.py" save-models "$ROOT" 2>/dev/null || true
      echo "✓ 요약 모델(바꾸려면 /teamai-summary-model <모델>): $(teamai_py "$TEAMAI_DIR/hooks/lib.py" models-report "$ROOT" 2>/dev/null)"
    fi ;;
  401|403) echo "✗ 서버는 닿았지만 개인 키가 맞지 않아요(HTTP $CODE). 웹에서 키를 다시 받아 이 명령을 다시 실행해 주세요. 설정은 남겨 뒀어요." ;;
  *) echo "✗ 서버에 연결하지 못했어요($SERVER_URL, ${CODE:-000}). 설정은 남겨 뒀고, 그동안의 기록은 .teamai/outbox.jsonl에 쌓였다가 연결되면 보내요." ;;
esac

# 6) IntelliJ 확장
STEP="IntelliJ 확장 안내"
echo
PLUGIN_URL="${TEAMAI_PLUGIN_URL:-$(teamai_py -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("pluginUrl") or "")' "$LOCAL_JSON")}"
if [ -z "$PLUGIN_URL" ] && [ -n "$SERVER" ]; then
  PLUGIN_URL="${SERVER%/}/downloads/team-ai-intellij-latest.zip"
fi
PLUGIN_ZIP="$(ls "$ROOT"/ide/intellij/build/distributions/team-ai-intellij-*.zip 2>/dev/null | grep -v -- '-latest\.zip$' | tail -n1 || true)"
echo "IntelliJ 확장(2025.3 이상, AI를 안 써도 겹침 경고를 봐요):"
if [ -n "$PLUGIN_URL" ]; then
  echo "  받는 곳: $PLUGIN_URL"
  echo "  체크섬: $PLUGIN_URL.sha256 (zip과 같은 폴더에 받아 두고 확인해요)"
  echo "  받기: curl -fLO $PLUGIN_URL && curl -fLO $PLUGIN_URL.sha256"
  echo "  확인: shasum -a 256 -c ${PLUGIN_URL##*/}.sha256 (Linux·Windows Git Bash는 sha256sum -c)"
elif [ -n "$PLUGIN_ZIP" ]; then
  echo "  파일: $PLUGIN_ZIP"
else
  echo "  팀장에게 team-ai-intellij-<버전>.zip과 .sha256 파일을 받아 주세요."
fi
echo "  설치 전 확인: shasum -a 256 -c <zip 이름>.sha256 (Linux·Windows Git Bash는 sha256sum -c) → '<zip 이름>: OK'가 나와야 해요."
echo "  Settings → Plugins → ⚙ → Install Plugin from Disk…로 zip을 고르고 IDE를 다시 시작해요. 따로 설정할 것은 없어요."

# 7) 받은 키 파일 지우기(키는 .teamai/key에 저장했으니 받은 파일은 필요 없다)
STEP="받은 키 파일 정리"
if [ "$KEY_SRC_GIVEN" = 1 ] && [ -f "$KEY_SRC" ]; then
  echo
  DEL="$DELETE_KEY_SRC"
  if [ "$DEL" != 1 ] && [ -t 0 ]; then
    printf '받은 키 파일을 지울까요? [y/N] '
    ANS=""
    IFS= read -r ANS || true
    case "$ANS" in y|Y|yes|YES|예|네) DEL=1 ;; esac
  fi
  if [ "$DEL" = 1 ]; then
    rm -f -- "$KEY_SRC"
    echo "✓ 받은 키 파일을 지웠어요: $KEY_SRC"
  else
    echo "! 받은 키 파일을 지워 주세요: $KEY_SRC (키는 이미 .teamai/key에 저장했어요)"
  fi
fi
echo
echo "끝났어요. 다시 실행해도 안전해요. 문제가 있으면: bash .teamai/setup.sh --check"
