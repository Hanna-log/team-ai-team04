#!/usr/bin/env bash
# 이슈 동기화 워크플로 스크립트를 꺼내 함수만 불러와 로컬에서 시험한다. 실제 GitHub·서버는 부르지 않는다.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)"
SCRIPT="$(mktemp)"; trap 'rm -f "$SCRIPT"' EXIT
sed -n '/# --- teamai-script start ---/,/# --- teamai-script end ---/p' "$DIR/teamai-issue-sync.yml" | sed 's/^          //' >"$SCRIPT"
TEAMAI_SOURCE_ONLY=1 source "$SCRIPT"
set +e
fail=0
check() { if [ "$2" == "$3" ]; then echo "ok   $1"; else echo "FAIL $1: 기대 [$3] 실제 [$2]"; fail=1; fi; }

TEAMAI_URL= TEAMAI_INTEGRATION_KEY= ISSUE_NUMBER=7
check "시크릿 없으면 경고만" "$(teamai_main; echo "rc=$?")" "::warning::TEAMAI_URL 또는 TEAMAI_INTEGRATION_KEY 시크릿이 없어 건너뜁니다.
rc=0"

TEAMAI_URL=https://example.test/ TEAMAI_INTEGRATION_KEY=tai_i_x
curl() { printf '%s\n' "$@" >"$SCRIPT.args"; printf '200'; }
ISSUE_NUMBER=165
check "열린 이슈 맞춤" "$(teamai_main)" "이슈 #165 카드를 맞췄습니다."
check "주소" "$(tail -n1 "$SCRIPT.args")" "https://example.test/v1/github/issues/165/sync"
check "연동 키로 인증" "$(grep -c '^Authorization: Bearer tai_i_x$' "$SCRIPT.args")" "1"

curl() { printf '204'; }
check "카드 없는 닫힌 이슈" "$(teamai_main)" "이슈 #165는 닫혀 있고 카드가 없어 건너뜁니다."
curl() { printf '404'; }
check "서버 오류는 경고만" "$(teamai_main; echo "rc=$?")" "::warning::team-ai 서버가 이슈 #165 동기화에 404로 답했습니다.
rc=0"

ISSUE_NUMBER='1; rm -rf /'
check "숫자가 아닌 이슈 번호는 건너뜀" "$(teamai_main)" "::warning::이슈 번호를 읽지 못해 건너뜁니다."
rm -f "$SCRIPT.args"
exit $fail
