#!/usr/bin/env bash
# deploy.sh의 rsync 제외 목록과 .env 만들기를 임시 폴더로 시험한다(ssh 없음).
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi; }

dest="$tmp/remote"
mkdir -p "$dest"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=203.0.113.10 bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out1" 2>&1

check "compose 파일이 올라감" "[ -f '$dest/deploy/compose.prod.yaml' ]"
check "server 소스가 올라감" "[ -d '$dest/server/src' ]"
for p in .git node_modules web/node_modules server/build build .gradle .teamai/key .teamai/local.json ide/intellij/build web/dist; do
  check "제외: $p" "[ ! -e '$dest/$p' ]"
done
if ls "$repo"/ide/intellij/build/distributions/team-ai-intellij-*.zip > /dev/null 2>&1; then
  check "확장 zip이 downloads에" "ls '$dest'/deploy/downloads/team-ai-intellij-*.zip > /dev/null 2>&1"
  check "확장 체크섬이 함께 올라가고 맞음" "(cd '$dest/deploy/downloads' && shasum -a 256 -c team-ai-intellij-*.zip.sha256 > /dev/null)"
fi
check ".env 생성" "[ -f '$dest/deploy/.env' ]"
check ".env 권한 600" "[ \"\$(stat -f %Lp '$dest/deploy/.env' 2>/dev/null || stat -c %a '$dest/deploy/.env')\" = 600 ]"
check "비밀번호 32자" "grep -Eq '^POSTGRES_PASSWORD=[A-Za-z0-9]{32}$' '$dest/deploy/.env'"
pw="$(grep '^POSTGRES_PASSWORD=' "$dest/deploy/.env" | cut -d= -f2)"
check "비밀번호 화면 미출력" "! grep -q '$pw' '$tmp/out1'"
check "앱 비밀번호 32자, 슈퍼유저와 다름" "grep -Eq '^TEAMAI_APP_DB_PASSWORD=[A-Za-z0-9]{32}$' '$dest/deploy/.env' && ! grep -q '^TEAMAI_APP_DB_PASSWORD=$pw$' '$dest/deploy/.env'"
check "IP면 TEAMAI_TLS=ip" "grep -q '^TEAMAI_TLS=ip$' '$dest/deploy/.env'"
check "TEAMAI_HOST 채움" "grep -q '^TEAMAI_HOST=203.0.113.10$' '$dest/deploy/.env'"

cp "$dest/deploy/.env" "$tmp/env.before"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=other.example.xyz bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out2" 2>&1
check "다시 돌려도 .env 그대로" "cmp -s '$tmp/env.before' '$dest/deploy/.env'"

rm "$dest/deploy/.env"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=team.example.xyz bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out3" 2>&1
check "도메인이면 TEAMAI_TLS=auto" "grep -q '^TEAMAI_TLS=auto$' '$dest/deploy/.env'"

rm "$dest/deploy/.env"
set +e
TEAMAI_RSYNC_DEST="$dest" bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out4" 2>&1
code=$?
set -e
check "주소 없이 처음이면 멈추고 안내(3)" "[ $code = 3 ]"

exit $fail
