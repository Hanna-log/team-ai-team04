# team-ai 키트 공통: 파이썬 3 찾기. bash 스크립트에서 `. py.sh`로 읽어 쓴다(직접 실행하지 않는다).
#   teamai_find_python <저장소>   성공하면 0, TEAMAI_PY(배열)와 TEAMAI_PY_DESC(문자열)를 채운다.
#   teamai_py <인자...>          찾은 파이썬으로 실행한다.
# 찾는 순서: TEAMAI_PYTHON → .teamai/local.json "python" → python3 → python → py -3
# 후보마다 실제로 실행해 파이썬 3인지 확인한다(Windows Store 실행 별칭 같은 가짜는 여기서 걸러진다).
# Windows에는 python3가 없거나 가짜인 경우가 많아 이름 하나에 기대지 않는다.

TEAMAI_PY=()
TEAMAI_PY_DESC=""

# $1 = 명령 문자열. 실행 파일 경로면 한 낱말, 아니면 공백으로 나눈다(예: "py -3").
_teamai_py_try() {
  local spec="$1"
  local -a cand
  [ -n "$spec" ] || return 1
  if [ -f "$spec" ] || [ -x "$spec" ]; then
    cand=("$spec")
  else
    read -r -a cand <<<"$spec"
  fi
  [ "${#cand[@]}" -gt 0 ] || return 1
  command -v "${cand[0]}" >/dev/null 2>&1 || [ -x "${cand[0]}" ] || return 1
  "${cand[@]}" -c 'import sys; sys.exit(0 if sys.version_info[0]==3 else 1)' >/dev/null 2>&1 </dev/null || return 1
  # PATH 이름이면 절대 경로로 바꿔 둔다(저장해 두면 다음에 다시 찾지 않는다).
  local resolved
  resolved="$(command -v "${cand[0]}" 2>/dev/null || true)"
  case "$resolved" in
    /*) cand[0]="$resolved" ;;
  esac
  TEAMAI_PY=("${cand[@]}")
  TEAMAI_PY_DESC="${cand[*]}"
  return 0
}

# local.json의 "python" 값을 파이썬 없이 읽는다.
_teamai_py_from_local() {
  local file="$1"
  [ -f "$file" ] || return 0
  sed -n 's/.*"python"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$file" 2>/dev/null | head -n1 | sed 's/\\\\/\\/g'
}

teamai_find_python() {
  local root="${1:-.}"
  TEAMAI_PY=()
  TEAMAI_PY_DESC=""
  if [ -n "${TEAMAI_PYTHON:-}" ] && _teamai_py_try "$TEAMAI_PYTHON"; then return 0; fi
  local saved
  saved="$(_teamai_py_from_local "$root/.teamai/local.json")"
  if [ -n "$saved" ] && _teamai_py_try "$saved"; then return 0; fi
  _teamai_py_try python3 && return 0
  _teamai_py_try python && return 0
  _teamai_py_try "py -3" && return 0
  return 1
}

teamai_py() {
  "${TEAMAI_PY[@]}" "$@"
}
