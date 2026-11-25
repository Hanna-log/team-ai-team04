#!/usr/bin/env bash
# 워크플로 안의 스크립트를 꺼내 함수만 불러와 로컬에서 시험한다. 실제 GitHub·서버는 부르지 않는다.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)"
SCRIPT="$(mktemp)"; trap 'rm -f "$SCRIPT"' EXIT
sed -n '/# --- teamai-script start ---/,/# --- teamai-script end ---/p' "$DIR/teamai-pr-summary.yml" | sed 's/^          //' >"$SCRIPT"
TEAMAI_SOURCE_ONLY=1 source "$SCRIPT"
set +e
fail=0
check() { if [ "$2" == "$3" ]; then echo "ok   $1"; else echo "FAIL $1: 기대 [$3] 실제 [$2]"; fail=1; fi; }

check "card-12-login" "$(teamai_card_number card-12-login)" "12"
check "feature/card-7-x" "$(teamai_card_number feature/card-7-x)" "7"
check "card-3 끝" "$(teamai_card_number card-3)" "3"
check "번호 없음" "$(teamai_card_number fix-typo)" ""
check "card 뒤 숫자 아님" "$(teamai_card_number card-abc)" ""
check "discard-5 는 아님" "$(teamai_card_number discard-5-x)" ""

body="$(teamai_comment_body $'### team-ai 작업 카드 #12 · 로그인\n\n- 담당자: 지민')"
check "본문 첫 줄은 표시 문자열" "$(printf '%s\n' "$body" | head -n1)" "<!-- teamai-pr-summary -->"
check "본문에 서버 Markdown" "$(printf '%s\n' "$body" | grep -c '작업 카드 #12')" "1"

comments='[{"id":1,"body":"좋아요"},{"id":42,"body":"<!-- teamai-pr-summary -->\nold"}]'
check "기존 코멘트 찾기" "$(printf '%s' "$comments" | teamai_find_comment)" "42"
check "기존 코멘트 없음" "$(printf '[{"id":1,"body":"x"}]' | teamai_find_comment)" ""

BRANCH=main TEAMAI_URL= TEAMAI_TEAM_KEY= REPO=x PR_NUMBER=1 GITHUB_TOKEN=x
check "번호 없으면 조용히 끝" "$(teamai_main; echo "rc=$?")" "브랜치 이름에 카드 번호가 없어 건너뜁니다: main
rc=0"
exit $fail
