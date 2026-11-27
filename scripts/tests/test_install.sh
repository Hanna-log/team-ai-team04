#!/usr/bin/env bash
# 쉬운 설치 시험: scripts/install-kit.sh(팀장)와 .teamai/setup.sh(팀원)
#   bash scripts/tests/test_install.sh
set -u
KIT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
SERVER_PID=""
cleanup() {
  if [ -n "$SERVER_PID" ]; then kill "$SERVER_PID" 2>/dev/null; wait "$SERVER_PID" 2>/dev/null; fi
  rm -rf "$WORK"
}
trap cleanup EXIT
PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); }
bad() { FAIL=$((FAIL + 1)); echo "FAIL: $1"; }
check() { if eval "$2"; then ok; else bad "$1"; fi; }

new_repo() {
  d="$WORK/$1"
  mkdir -p "$d"
  git -C "$d" init -q
  git -C "$d" config user.email t@example.com
  git -C "$d" config user.name tester
  echo "$d"
}
export TEAMAI_BACKUP_STAMP=T1

# ---- 1. 빈 저장소에 키트 넣기
R1="$(new_repo empty)"
OUT="$(bash "$KIT/scripts/install-kit.sh" "$R1" 2>&1)"
check "훅 복사" '[ -x "$R1/.teamai/hooks/send.sh" ] && [ -f "$R1/.teamai/hooks/lib.py" ]'
check "githooks 복사" '[ -x "$R1/.teamai/githooks/post-commit" ]'
check "setup.sh 복사" '[ -f "$R1/.teamai/setup.sh" ]'
check "규칙 예시 복사" '[ -f "$R1/.teamai/rules.json" ]'
check "시험 폴더는 안 복사" '[ ! -e "$R1/.teamai/hooks/tests" ]'
check "에이전트 설정" '[ -f "$R1/.claude/settings.json" ] && [ -f "$R1/.codex/hooks.json" ] && [ -f "$R1/.agents/hooks.json" ]'
check "키·local.json 안 복사" '[ ! -e "$R1/.teamai/key" ] && [ ! -e "$R1/.teamai/local.json" ]'
check "gitignore 키" 'grep -qxF ".teamai/key" "$R1/.gitignore" && grep -qxF ".teamai/local.json" "$R1/.gitignore"'
check "빈 저장소는 백업 없음" '[ ! -d "$R1/.teamai/backup-T1" ]'
check "커밋 안내" 'printf "%s" "$OUT" | grep -q "git add"'
check "커밋 안 함" '! git -C "$R1" rev-parse HEAD >/dev/null 2>&1'
check "claude 설정이 키트와 같음" 'python3 -c "import json,sys; sys.exit(0 if json.load(open(sys.argv[1]))==json.load(open(sys.argv[2])) else 1)" "$KIT/.claude/settings.json" "$R1/.claude/settings.json"'

# ---- 2. 두 번 돌려도 같음
SNAP1="$(cd "$R1" && find . -path ./.git -prune -o -type f -print | sort | xargs shasum)"
TEAMAI_BACKUP_STAMP=T2 bash "$KIT/scripts/install-kit.sh" "$R1" >/dev/null 2>&1
SNAP2="$(cd "$R1" && find . -path ./.git -prune -o -type f -print | sort | xargs shasum)"
check "두 번째 실행 결과 같음" '[ "$SNAP1" = "$SNAP2" ]'
check "두 번째 실행 백업 없음" '[ ! -d "$R1/.teamai/backup-T2" ]'

# ---- 3. 이미 설정이 있는 저장소: 합치기와 백업
R2="$(new_repo existing)"
mkdir -p "$R2/.claude" "$R2/.teamai/hooks" "$R2/.agents"
cat > "$R2/.claude/settings.json" <<'EOF'
{"permissions":{"allow":["Bash(npm test)"]},"hooks":{"PreToolUse":[{"matcher":"Bash","hooks":[{"type":"command","command":"./mine.sh"}]}],"Notification":[{"hooks":[{"type":"command","command":"say hi"}]}]}}
EOF
echo '{"other":{"Stop":[]}}' > "$R2/.agents/hooks.json"
echo "old" > "$R2/.teamai/hooks/send.sh"
echo '{"team":"rules"}' > "$R2/.teamai/rules.json"
printf 'node_modules/' > "$R2/.gitignore"
bash "$KIT/scripts/install-kit.sh" "$R2" >/dev/null 2>&1
S="$R2/.claude/settings.json"
check "팀 권한 유지" 'grep -q "npm test" "$S"'
check "팀 훅 유지" 'grep -q "./mine.sh" "$S" && grep -q "say hi" "$S"'
check "team-ai 훅 추가" 'grep -q "block-dangerous-git.sh" "$S" && grep -q "send.sh Stop" "$S"'
check "agents 다른 묶음 유지" 'grep -q "\"other\"" "$R2/.agents/hooks.json" && grep -q "\"team-ai\"" "$R2/.agents/hooks.json"'
check "백업: settings" 'grep -q "./mine.sh" "$R2/.teamai/backup-T1/.claude/settings.json" && ! grep -q "send.sh" "$R2/.teamai/backup-T1/.claude/settings.json"'
check "백업: 덮어쓴 훅" '[ "$(cat "$R2/.teamai/backup-T1/.teamai/hooks/send.sh")" = "old" ]'
check "새 훅으로 바뀜" 'cmp -s "$KIT/.teamai/hooks/send.sh" "$R2/.teamai/hooks/send.sh"'
check "팀 규칙 유지" 'grep -q "\"team\"" "$R2/.teamai/rules.json"'
check "gitignore 기존 줄 유지" 'grep -qxF "node_modules/" "$R2/.gitignore" && grep -qxF ".teamai/key" "$R2/.gitignore"'
check "백업 폴더 무시" 'git -C "$R2" check-ignore -q .teamai/backup-T1/x'
SNAPA="$(shasum "$S")"
TEAMAI_BACKUP_STAMP=T3 bash "$KIT/scripts/install-kit.sh" "$R2" >/dev/null 2>&1
check "합친 뒤 다시 돌려도 같음" '[ "$SNAPA" = "$(shasum "$S")" ] && [ ! -d "$R2/.teamai/backup-T3" ]'
check "team-ai 훅 중복 없음" '[ "$(grep -c "block-dangerous-git.sh" "$S")" = 1 ]'

# ---- 4. 팀원 설정
FAKEBIN="$WORK/bin"
mkdir -p "$FAKEBIN"
printf '#!/bin/sh\nexit 0\n' > "$FAKEBIN/codex"
chmod +x "$FAKEBIN/codex"
KEY="tai_m_SECRETKEYVALUE1234567890abcdWXYZ"
echo '{"sharePrompts": true, "summary": false, "serverUrl": "http://old"}' > "$R1/.teamai/local.json"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" TEAMAI_PLUGIN_URL="https://example.com/team-ai.zip" bash .teamai/setup.sh --server http://127.0.0.1:9 --web http://127.0.0.1:9/web --key "$KEY" 2>&1)"
check "키 저장" '[ "$(cat "$R1/.teamai/key")" = "$KEY" ]'
check "키 권한 600" '[ "$(stat -f %Lp "$R1/.teamai/key" 2>/dev/null || stat -c %a "$R1/.teamai/key")" = 600 ]'
check "키 원문 출력 안 함" '! printf "%s" "$OUT" | grep -q "SECRETKEYVALUE"'
check "키 끝 4글자 출력" 'printf "%s" "$OUT" | grep -q "…WXYZ"'
check "local.json 주소" 'python3 -c "import json,sys; c=json.load(open(sys.argv[1])); sys.exit(0 if c[\"serverUrl\"]==\"http://127.0.0.1:9\" and c[\"webUrl\"]==\"http://127.0.0.1:9/web\" else 1)" "$R1/.teamai/local.json"'
check "local.json 기존 값 유지" 'python3 -c "import json,sys; c=json.load(open(sys.argv[1])); sys.exit(0 if c[\"sharePrompts\"] is True and c[\"summary\"] is False else 1)" "$R1/.teamai/local.json"'
check "git 훅 켜짐" '[ "$(git -C "$R1" config core.hooksPath)" = ".teamai/githooks" ]'
check "codex 안내" 'printf "%s" "$OUT" | grep -q "/hooks에서"'
check "없는 claude 안내 안 함" '! printf "%s" "$OUT" | grep -q "Claude Code:"'
check "연결 실패 안내" 'printf "%s" "$OUT" | grep -q "서버에 연결하지 못했어요"'
check "연결 실패해도 설정 남음" '[ -f "$R1/.teamai/key" ] && [ -f "$R1/.teamai/local.json" ]'
check "확장 받는 곳" 'printf "%s" "$OUT" | grep -q "https://example.com/team-ai.zip"'
check "TEAMAI_PLUGIN_URL이 서버 주소보다 먼저" '! printf "%s" "$OUT" | grep -q "127.0.0.1:9/downloads/"'
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" bash .teamai/setup.sh --server http://127.0.0.1:9/ --key "$KEY" 2>&1)"
check "서버 내려받기 주소" 'printf "%s" "$OUT" | grep -q "받는 곳: http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip$"'
check "체크섬 주소" 'printf "%s" "$OUT" | grep -q "http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip.sha256"'
check "curl 받기 명령" 'printf "%s" "$OUT" | grep -q "curl -fLO http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip"'
check "체크섬 확인 명령" 'printf "%s" "$OUT" | grep -q "shasum -a 256 -c team-ai-intellij-latest.zip.sha256"'
check "팀장에게 받기 안내 안 함" '! printf "%s" "$OUT" | grep -q "팀장에게"'
python3 -c "import json,sys; p=sys.argv[1]; c=json.load(open(p)); c['pluginUrl']='https://files.example.com/p.zip'; json.dump(c, open(p,'w'))" "$R1/.teamai/local.json"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"
check "local.json pluginUrl이 먼저" 'printf "%s" "$OUT" | grep -q "받는 곳: https://files.example.com/p.zip" && ! printf "%s" "$OUT" | grep -q "/downloads/"'
python3 -c "import json,sys; p=sys.argv[1]; c=json.load(open(p)); c.pop('pluginUrl'); json.dump(c, open(p,'w'))" "$R1/.teamai/local.json"

# ---- 5. 에이전트가 없을 때, --key 없이(묻기), 다시 돌리기
mkdir -p "$WORK/nobin"
OUT="$(cd "$R1" && printf '\n' | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "에이전트 없음 안내" 'printf "%s" "$OUT" | grep -q "git 훅과 IntelliJ 확장만 있으면 돼요"'
check "키 물어봄" 'printf "%s" "$OUT" | grep -q "기록 키를 붙여 넣어 주세요"'
check "Enter면 기존 키 유지" '[ "$(cat "$R1/.teamai/key")" = "$KEY" ]'
check "다시 돌려도 주소 유지" 'grep -q "127.0.0.1:9/web" "$R1/.teamai/local.json"'
check "물을 때도 키 원문 없음" '! printf "%s" "$OUT" | grep -q "SECRETKEYVALUE"'
NEWKEY="tai_m_ANOTHERKEY000000000000000000QRST"
OUT="$(cd "$R1" && printf '%s\n' "$NEWKEY" | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "물어서 받은 키 저장" '[ "$(cat "$R1/.teamai/key")" = "$NEWKEY" ] && ! printf "%s" "$OUT" | grep -q "ANOTHERKEY"'
R3="$(new_repo nokey)"
bash "$KIT/scripts/install-kit.sh" "$R3" >/dev/null 2>&1
OUT="$(cd "$R3" && printf '\n' | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "키가 없으면 멈춤" '[ ! -e "$R3/.teamai/key" ] && printf "%s" "$OUT" | grep -q "기록 키가 없어요"'

# ---- 6. 서버 연결 성공(가짜 서버, 임의 포트)
PORTFILE="$WORK/port"
python3 - "$PORTFILE" <<'PY' &
import http.server, sys
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        good = self.path == "/api/me" and self.headers.get("Authorization") == "Bearer tai_m_ANOTHERKEY000000000000000000QRST"
        self.send_response(200 if good else 401)
        self.end_headers()
        self.wfile.write(b"{}")
    def log_message(self, *a):
        pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
open(sys.argv[1], "w").write(str(s.server_address[1]))
s.serve_forever()
PY
SERVER_PID=$!
i=0
while [ ! -s "$PORTFILE" ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
PORT="$(cat "$PORTFILE")"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server "http://127.0.0.1:$PORT" --key "$NEWKEY" 2>&1)"
check "연결 성공 안내" 'printf "%s" "$OUT" | grep -q "서버 연결 확인"'
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server "http://127.0.0.1:$PORT" --key tai_m_WRONG0000 2>&1)"
check "키 틀림 안내" 'printf "%s" "$OUT" | grep -q "기록 키가 맞지 않아요"'

echo "install: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
