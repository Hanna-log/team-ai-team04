#!/usr/bin/env bash
# 리뷰 보내기 Action 시험: bash templates/github/tests/test_review_sync.sh
# 워크플로 안의 스크립트를 꺼내 함수만 불러와 로컬에서 시험한다. 실제 GitHub·서버는 부르지 않는다.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)"
YML="$DIR/teamai-review-sync.yml"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
SCRIPT="$TMP/script.sh"
sed -n '/# --- teamai-script start ---/,/# --- teamai-script end ---/p' "$YML" | sed 's/^          //' >"$SCRIPT"
TEAMAI_SOURCE_ONLY=1 source "$SCRIPT"
set +e
fail=0
check() { if [ "$2" == "$3" ]; then echo "ok   $1"; else echo "FAIL $1: 기대 [$3] 실제 [$2]"; fail=1; fi; }

check "pull_request_review submitted" "$(grep -A1 -E '^  pull_request_review:' "$YML" | grep -c 'types: \[submitted\]')" "1"
check "pull_request_review_comment created" "$(grep -A1 -E '^  pull_request_review_comment:' "$YML" | grep -c 'types: \[created\]')" "1"
check "pull_request_target 없음" "$(grep -c 'pull_request_target' "$YML")" "0"
check "permissions: {}" "$(grep -cE '^permissions: \{\}$' "$YML")" "1"
bad_uses="$(grep -E '^\s*-?\s*uses:' "$YML" | grep -vE '@[0-9a-f]{40}\s+#' || true)"
check "uses: 는 SHA 고정(있다면)" "$bad_uses" ""
# 이벤트 내용(${{ github.event.* }}, head_ref)을 run 셸에 끼우지 않는다. 시크릿만 env로 넘긴다.
check "이벤트 내용을 식으로 끼우지 않음" "$(grep -cE '\$\{\{\s*github\.(event|head_ref)' "$YML")" "0"
check "식은 시크릿 두 개뿐" "$(grep -oE '\$\{\{[^}]*\}\}' "$YML" | sort -u | tr '\n' ' ')" '${{ secrets.TEAMAI_INTEGRATION_KEY }} ${{ secrets.TEAMAI_URL }} '

cat >"$TMP/review.json" <<'JSON'
{"review":{"id":91,"state":"CHANGES_REQUESTED","body":"$(rm -rf ~) `id` 고쳐 주세요","submitted_at":"2026-11-27T01:00:00Z",
 "user":{"login":"coderabbitai[bot]","type":"Bot"}},
 "pull_request":{"number":5,"html_url":"https://github.com/o/r/pull/5","head":{"ref":"card-12-$(whoami)"}}}
JSON
out="$(teamai_review_payload pull_request_review "$TMP/review.json")"
check "리뷰 이벤트 → 본문" "$(printf '%s' "$out" | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d["reviewId"], d["state"], d["author"], d["authorType"], d["prNumber"], d["branch"], d["body"])')" '91 changes_requested coderabbitai[bot] Bot 5 card-12-$(whoami) $(rm -rf ~) `id` 고쳐 주세요'

cat >"$TMP/comment.json" <<'JSON'
{"comment":{"id":301,"pull_request_review_id":91,"path":"src/A.java","line":12,"body":"null 검사","created_at":"2026-11-27T01:01:00Z",
 "user":{"login":"seoyeon","type":"User"}},
 "pull_request":{"number":5,"html_url":"https://github.com/o/r/pull/5","head":{"ref":"feature/card-12-x"}}}
JSON
out="$(teamai_review_payload pull_request_review_comment "$TMP/comment.json")"
check "줄 의견 이벤트 → 본문" "$(printf '%s' "$out" | python3 -c 'import json,sys; d=json.load(sys.stdin); c=d["comments"][0]; print(d["reviewId"], d["state"], c["id"], c["path"], c["line"], c["body"])')" "91 commented 301 src/A.java 12 null 검사"

TEAMAI_URL= TEAMAI_INTEGRATION_KEY= GITHUB_EVENT_NAME=pull_request_review GITHUB_EVENT_PATH="$TMP/review.json"
check "시크릿 없으면 경고만" "$(teamai_main; echo "rc=$?")" "::warning::TEAMAI_URL 또는 TEAMAI_INTEGRATION_KEY 시크릿이 없어 건너뜁니다(포크 PR이면 시크릿이 없어요).
rc=0"
exit $fail
